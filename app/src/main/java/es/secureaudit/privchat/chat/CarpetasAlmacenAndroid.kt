package es.secureaudit.privchat.chat

import android.content.Context
import es.secureaudit.p2pmsg.monero.AlmacenMonedero
import java.io.File

/**
 * Las carpetas de Ajustes → Almacenamiento en Android (19-11-2026): dónde
 * vive cada parte de lo que ocupa la app ([CarpetasAlmacen]). La medida y el
 * borrado son comunes ([Almacenamiento]).
 *
 * Mensajes es la base (`databases/`), las claves de `files/` y las
 * preferencias. Los temporales son la caché de la app menos la de Tor, que
 * cuesta volver a bajar, y las páginas de un escaneo, que un envío largo
 * puede seguir necesitando.
 */
internal fun carpetasAlmacen(context: Context): CarpetasAlmacen {
    val files = context.filesDir
    val datos = File(context.applicationInfo.dataDir)
    return CarpetasAlmacen(
        mensajes = listOf(
            File(datos, "databases"),
            File(datos, "shared_prefs"),
            context.noBackupFilesDir,
        ) + (files.listFiles()?.filter { it.isFile } ?: emptyList()),
        archivos = File(files, "attachments"),
        canales = listOf(File(files, "canales")),
        directos = listOf(File(files, PrivChatServices.DIRECTOS_DIR)),
        mapas = listOf(File(files, PrivChatServices.MAPAS_DIR)),
        monedero = listOf(File(files, AlmacenMonedero.CARPETA)),
        redTor = listOf(File(files, PrivChatServices.TOR_STATE_DIR), File(context.cacheDir, PrivChatServices.TOR_CACHE_DIR)),
        temporales = listOf(context.cacheDir),
        nuncaVaciar = setOf(PrivChatServices.TOR_CACHE_DIR, "escaner"),
    )
}
