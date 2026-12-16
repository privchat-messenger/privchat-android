package es.secureaudit.p2pmsg.storage

import es.secureaudit.p2pmsg.assertTrue
import java.io.File

private fun ficheroTemporal(bytes: ByteArray): File =
    File.createTempFile("privchat-borrado", null).apply {
        deleteOnExit()
        writeBytes(bytes)
    }

/**
 * El caso que esta prueba protege: que la sobrescritura se quede en nada sin
 * que nadie se entere. `wipe` se traga los errores a proposito —mejor
 * desenlazar sin sobrescribir que dejar el fichero entero— y eso significa que
 * un fallo aqui seria completamente silencioso.
 */
fun test_secure_delete_replaces_the_contents() {
    val original = "linea 0 de un documento de prueba para PrivChat".repeat(50).toByteArray()
    val file = ficheroTemporal(original)

    SecureDelete.overwrite(file)

    val despues = file.readBytes()
    assertTrue(despues.size == original.size, "sobrescribir no debe cambiar el tamano del fichero")
    assertTrue(!despues.contentEquals(original), "el contenido original no puede seguir ahi")
    file.delete()
}

/**
 * Con un fichero mayor que el trozo de 64 KiB: si el bucle se pasa o se queda
 * corto, quedaria una cola del documento original sin tocar, que es justo lo
 * que se queria borrar.
 */
fun test_secure_delete_covers_a_file_larger_than_one_chunk() {
    val marca = "SECRETO".toByteArray()
    val original = ByteArray(200 * 1024) { marca[it % marca.size] }
    val file = ficheroTemporal(original)

    SecureDelete.overwrite(file)

    val despues = file.readBytes()
    assertTrue(despues.size == original.size, "el tamano debe mantenerse")
    // La cola es lo que se salvaria de un bucle que parase antes de tiempo.
    val colaOriginal = original.copyOfRange(original.size - 4096, original.size)
    val colaDespues = despues.copyOfRange(despues.size - 4096, despues.size)
    assertTrue(!colaDespues.contentEquals(colaOriginal), "el final del fichero tambien debe sobrescribirse")
    file.delete()
}

fun test_secure_delete_removes_the_file_and_the_directory() {
    val dir = File.createTempFile("privchat-outbox", null).let {
        it.delete()
        it.mkdirs()
        it
    }
    val dentro = File(dir, "adjunto.txt").apply { writeBytes(ByteArray(1024) { 7 }) }

    SecureDelete.wipeDirectory(dir)

    assertTrue(!dentro.exists(), "el fichero debe desaparecer")
    assertTrue(!dir.exists(), "y el directorio tambien")
}

/** Un directorio que ya no esta no es un error: al arrancar lo normal es que no exista. */
fun test_secure_delete_tolerates_a_missing_directory() {
    val dir = File.createTempFile("privchat-outbox", null).apply { delete() }
    SecureDelete.wipeDirectory(dir)
    assertTrue(!dir.exists(), "no debe crearlo ni lanzar")
}
