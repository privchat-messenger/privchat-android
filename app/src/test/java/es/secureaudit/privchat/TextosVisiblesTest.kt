package es.secureaudit.privchat

import es.secureaudit.privchat.chat.TextosMotor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * La regla de la 2.22.1 (docs/implementacion.md §4.125): **ningún texto
 * visible literal en el código**. Esta prueba lee las fuentes y los
 * `strings.xml` y falla si se vuelve atrás:
 *
 * 1. Cada [TextosMotor.Clave] tiene su cadena en `PrivChatApp.textoMotor`, y
 *    esa cadena existe en los cuatro idiomas con los mismos argumentos.
 * 2. Las cadenas nuevas de la 2.22.1 están en los cuatro idiomas con los
 *    mismos `%n$s`/`%n$d` que la base.
 * 3. Patrones que ya se arreglaron una vez y no deben volver: `Text("…")`
 *    con palabras, `contentDescription = "…"`, las excepciones de copia y
 *    mudanza con frase literal, el contacto de prueba contestando en español
 *    y los nombres automáticos literales en el motor.
 */
class TextosVisiblesTest {

    /** La raíz del proyecto: las pruebas de :app corren con `app/` como directorio. */
    private val raiz: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private val idiomas = listOf("values", "values-es", "values-ru", "values-zh-rCN")

    private fun cadenas(dir: String): Map<String, String> {
        val xml = File(raiz, "app/src/main/res/$dir/strings.xml").readText()
        return Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun argumentos(texto: String): List<String> =
        Regex("""%(\d+)\$([sd])""").findAll(texto).map { it.value }.sorted().toList()

    @Test
    fun cadaClaveDelMotorTieneSuCadenaEnLosCuatroIdiomas() {
        val fuente = File(raiz, "app/src/main/java/es/secureaudit/privchat/PrivChatApp.kt").readText()
        val porIdioma = idiomas.associateWith { cadenas(it) }
        for (clave in TextosMotor.Clave.entries) {
            val linea = Regex("""TextosMotor\.Clave\.${clave.name}\s*->[^\n]*R\.string\.(\w+)""").find(fuente)
                ?: Regex("""TextosMotor\.Clave\.${clave.name}\s*->[^\n]*\n\s*R\.string\.(\w+)""").find(fuente)
            assertTrue("La clave ${clave.name} no tiene cadena en PrivChatApp.textoMotor", linea != null)
            val nombre = linea!!.groupValues[1]
            val base = porIdioma.getValue("values")[nombre]
            assertTrue("Falta $nombre en values", base != null)
            assertEquals(
                "La cadena $nombre no lleva los ${clave.argumentos} argumentos de ${clave.name}",
                clave.argumentos, argumentos(base!!).size,
            )
            for (d in idiomas) {
                val t = porIdioma.getValue(d)[nombre]
                assertTrue("Falta $nombre en $d", t != null)
                assertEquals("Argumentos distintos de $nombre en $d", argumentos(base), argumentos(t!!))
            }
        }
    }

    @Test
    fun lasCadenasNuevasEstanEnLosCuatroIdiomasConSusArgumentos() {
        val porIdioma = idiomas.associateWith { cadenas(it) }
        val base = porIdioma.getValue("values")
        val prefijos = listOf("motor_", "peer_prueba_", "copia_err_", "mudanza_err_", "lista_vacia_", "disfraz_", "calc_")
        val nuevas = base.keys.filter { k -> prefijos.any { k.startsWith(it) } } +
            listOf("error_generico", "error_leer_fichero", "canal_err_invitacion", "malla_fallo_caida", "load_identidad_ilegible")
        assertTrue(nuevas.size > 40)
        for (k in nuevas) for (d in idiomas) {
            val t = porIdioma.getValue(d)[k]
            assertTrue("Falta $k en $d", !t.isNullOrBlank())
            assertEquals("Argumentos distintos de $k en $d", argumentos(base.getValue(k)), argumentos(t!!))
        }
    }

    @Test
    fun noVuelvenLosLiteralesQueYaSeArreglaron() {
        val fuentes = File(raiz, "app/src/main/java").walkTopDown().filter { it.extension == "kt" } +
            File(raiz, "nucleo/src/commonMain").walkTopDown().filter { it.extension == "kt" }
        val prohibidos = listOf(
            // Un Text() con una palabra escrita a mano (los símbolos y «PIN» no son de ningún idioma).
            Regex("""\bText\("(?!PIN")[A-Za-zÁÉÍÓÚáéíóúñÑ¿¡]{2,}"""),
            Regex("""contentDescription\s*=\s*"[A-Za-zÁÉÍÓÚáéíóúñ]"""),
            Regex("""(CopiaImposible|MudanzaImposible)\("[A-Za-zÁÉÍÓÚáéíóú]"""),
            Regex(""""Miembro \$\{"""),
            Regex(""""Peer \$\{"""),
            Regex(""""\[adjunto\]"""),
            Regex(""""Recibido: \\""""),
            Regex(""""Adjunto: \$"""),
        )
        val fallos = mutableListOf<String>()
        for (f in fuentes) {
            if (f.name == "TextosMotor.kt") continue // el español de reserva vive ahí, a propósito
            f.readLines().forEachIndexed { i, linea ->
                val codigo = linea.trim()
                if (codigo.startsWith("//") || codigo.startsWith("*") || codigo.startsWith("/*")) return@forEachIndexed
                if (prohibidos.any { it.containsMatchIn(linea) }) fallos += "${f.name}:${i + 1}: $codigo"
            }
        }
        assertTrue("Textos visibles literales (pásalos por strings.xml):\n" + fallos.joinToString("\n"), fallos.isEmpty())
    }

    @Test
    fun lasMarcasGuardadasSePintanTraducidasYLoDemasTalCual() {
        val peer = "ab12cd34ef56"
        TextosMotor.traductor = { clave, a -> "[${clave.name}:${a.joinToString(",")}]" }
        try {
            assertEquals("[MIEMBRO:ab12cd34]", TextosMotor.nombreParaPintar(TextosMotor.marcaMiembro(peer), peer))
            assertEquals("[CONTACTO_SIN_NOMBRE:ab12cd34]", TextosMotor.nombreParaPintar(TextosMotor.marcaSinNombre(peer), peer))
            assertEquals("[MI_BUZON:]", TextosMotor.nombreParaPintar(TextosMotor.MARCA_BUZON, peer))
            assertEquals("[PEER_PRUEBA:]", TextosMotor.nombreParaPintar(TextosMotor.MARCA_PEER_PRUEBA, peer))
            assertEquals("Ana", TextosMotor.nombreParaPintar("Ana", peer))
            // Un «Miembro …» de OTRO peer lo escribió el usuario: no se toca.
            assertEquals("Miembro 00000000", TextosMotor.nombreParaPintar("Miembro 00000000", peer))
            assertEquals("[MIEMBRO:ab12cd34]", TextosMotor.etiquetaParaPintar("Miembro ab12cd34"))
            assertEquals("[BUZON_DESCARTADOS:3,2]", TextosMotor.cuerpoParaPintar(TextosMotor.marcaBuzonDescartados(3, 2)))
            assertEquals("hola", TextosMotor.cuerpoParaPintar("hola"))
            assertEquals("[CANAL_SIN_NOMBRE:]", TextosMotor.nombreCanalParaPintar(TextosMotor.MARCA_CANAL))
        } finally {
            TextosMotor.traductor = null
        }
        // Sin traductor, el español de reserva con sus argumentos.
        for (clave in TextosMotor.Clave.entries) {
            val args = List(clave.argumentos) { "X$it" }.toTypedArray()
            val t = TextosMotor.texto(clave, *args)
            assertTrue("Reserva vacía para $clave", t.isNotBlank())
            for (a in args) assertTrue("La reserva de $clave no usa $a", t.contains(a))
        }
    }
}
