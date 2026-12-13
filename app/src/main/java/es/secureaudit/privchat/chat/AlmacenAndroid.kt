package es.secureaudit.privchat.chat

import android.content.Context
import android.database.Cursor
import es.secureaudit.p2pmsg.storage.Almacen
import es.secureaudit.p2pmsg.storage.ClaveBaseDerivada
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.storage.Filas
import es.secureaudit.p2pmsg.storage.KeystoreVault
import es.secureaudit.p2pmsg.storage.SecureStorage
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook

/**
 * La cara Android de las costuras del nucleo (docs/diseno-bots.md §4.2):
 * [Almacen] sobre sqlcipher-android, y el [DatabaseKey] montado con el
 * Keystore. Todo lo que hay aqui hacia exactamente lo mismo dentro de
 * `SecureStorage` y `DatabaseKey` hasta la 1.9.0; se movio, no se cambio.
 */
class AlmacenSqlcipherAndroid private constructor(private val db: SQLiteDatabase) : Almacen {

    companion object {
        fun abrir(ruta: String, passphrase: CharArray): AlmacenSqlcipherAndroid {
            // sqlcipher-android ya no trae loadLibs: la .so se carga a mano y no
            // necesita Context para nada.
            System.loadLibrary("sqlcipher")
            // Los PRAGMA de cifrado tienen que ejecutarse justo despues de aplicar
            // la clave y antes de la primera lectura, que es exactamente lo que
            // hace postKey del hook. Ademas devuelven una fila, asi que van por
            // executeRaw y no por execute (que rechaza sentencias con resultados).
            val pragmas = object : SQLiteDatabaseHook {
                override fun preKey(connection: SQLiteConnection) = Unit
                override fun postKey(connection: SQLiteConnection) {
                    connection.executeRaw("PRAGMA cipher_page_size = 4096", emptyArray(), null)
                    connection.executeRaw("PRAGMA secure_delete = ON", emptyArray(), null)
                }
            }
            // La passphrase va como BYTES, no como `String`: un String de
            // Java no se puede borrar y vive hasta que el recolector quiera,
            // y esta es la clave que abre la base entera (auditoria 2026-09,
            // B-6). Son los ASCII de los 64 caracteres hex de siempre, asi
            // que en disco no cambia absolutamente nada — lo comprueba
            // ClaveBaseDerivadaTest abriendo una base creada por la version
            // anterior.
            val clave = aBytes(passphrase)
            try {
                return AlmacenSqlcipherAndroid(
                    SQLiteDatabase.openOrCreateDatabase(ruta, clave, null, null, pragmas),
                )
            } finally {
                java.util.Arrays.fill(clave, 0)
            }
        }
    }

    override fun ejecutar(sql: String, args: Array<out Any?>) {
        if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, args)
    }

    override fun consultar(sql: String, args: Array<out Any?>): Filas =
        // rawQuery solo admite cadenas (por eso el `CAST(? AS REAL)` del fallo
        // 3): el almacen ya se las pasa asi.
        FilasCursor(db.rawQuery(sql, Array(args.size) { args[it]?.toString() }))

    override fun cambiarPassphrase(nueva: CharArray) {
        val clave = aBytes(nueva)
        try {
            db.changePassword(clave)
        } finally {
            java.util.Arrays.fill(clave, 0)
        }
        // El VACUUM ya NO va aqui (fallo 124): era un punto de corte propio
        // despues de un recifrado ya hecho. Ver [compactar].
    }

    override fun compactar() = db.rawExecSQL("VACUUM")

    override fun cerrar() = db.close()

    private class FilasCursor(private val c: Cursor) : Filas {
        override fun siguiente(): Boolean = c.moveToNext()
        override fun primera(): Boolean = c.moveToFirst()
        override fun texto(i: Int): String? = c.getString(i)
        override fun bytes(i: Int): ByteArray? = c.getBlob(i)
        override fun entero(i: Int): Int = c.getInt(i)
        override fun largo(i: Int): Long = c.getLong(i)
        override fun real(i: Int): Double = c.getDouble(i)
        override fun esNulo(i: Int): Boolean = c.isNull(i)
        override fun columna(nombre: String): Int = c.getColumnIndex(nombre)
        override fun close() = c.close()
    }
}

/**
 * Los caracteres hex de la passphrase como bytes ASCII. Son 0-9 y a-f, asi
 * que el byte es el propio codigo del caracter y no hace falta un `Charset`
 * (ni el `String` intermedio que este cambio existe para quitar).
 */
private fun aBytes(passphrase: CharArray) = ByteArray(passphrase.size) { passphrase[it].code.toByte() }

/** El almacen cifrado de la app: la base [dbName] en `databases/`, abierta con sqlcipher-android. */
fun abrirSecureStorage(context: Context, dbName: String, passphrase: CharArray): SecureStorage {
    val app = context.applicationContext
    val ruta = app.getDatabasePath(dbName)
    ruta.parentFile?.mkdirs()
    return SecureStorage(AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, passphrase))
}

/** El material de clave de la app: `db_key.bin` en `filesDir`, sellado por el Keystore. */
fun clavesDe(context: Context): DatabaseKey =
    DatabaseKey(context.applicationContext.filesDir, KeystoreVault)

/**
 * Las bases de la app, para la migración de B-6. Son dos y no una: la del
 * peer de prueba solo existe en `debug` (en release R8 se lleva por delante
 * todo el grafo de `TestPeer`), pero si el fichero está, tiene que migrar
 * como la otra — si no, el material subiría a v3 dejándola atrás y luego no
 * habría con qué abrirla.
 */
private val BASES_DE_LA_APP = listOf("privchat.db", "test_peer.db")

/**
 * Pasa las bases que sigan cifradas con el secreto de dispositivo en crudo a
 * la passphrase derivada, y solo entonces sube el material a v3
 * (`docs/diseno-clave-base-derivada.md` §2.2; auditoría 2026-09, B-6).
 *
 * No hace nada cuando no hay nada que hacer: con PIN, con el material ya en
 * v3, o en una instalación nueva. Y es idempotente: morir a mitad deja cada
 * base diciendo por sí misma en cuál está, y la próxima apertura sigue donde
 * lo dejó.
 *
 * Bloquea lo que tarde el `PRAGMA rekey` + `VACUUM` de cada base (segundos
 * por cada cien MB): va en el mismo hilo de IO que abre el almacén.
 */
fun migrarBasesALaClaveDerivada(context: Context, claves: DatabaseKey, derivada: CharArray) {
    val cruda = claves.passphraseCruda() ?: return
    val app = context.applicationContext
    try {
        for (nombre in BASES_DE_LA_APP) {
            val ruta = app.getDatabasePath(nombre)
            if (!ruta.exists()) continue
            val (almacen, recifrada) = ClaveBaseDerivada.abrirMigrando(derivada, cruda) {
                AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, it)
            }
            almacen.cerrar()
            if (recifrada) {
                android.util.Log.i("PrivChatServices", "Base $nombre recifrada con la clave derivada")
            }
        }
        claves.commitDerivada()
    } finally {
        java.util.Arrays.fill(cruda, '\u0000')
    }
}
