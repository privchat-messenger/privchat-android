package es.secureaudit.privchat.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** De dónde salió la copia: decide si la app avisa de versiones nuevas (docs/diseno-fdroid.md §5, C1). */
class VersionNuevaCanalTest {

    @Test
    fun `cada instalador va a su canal`() {
        assertEquals(VersionNueva.Canal.PLAY, VersionNueva.canalDe("com.android.vending"))
        for (cliente in listOf("org.fdroid.fdroid", "org.fdroid.fdroid.privileged", "org.fdroid.basic", "com.looker.droidify", "com.machiav3elli.fdroid")) {
            assertEquals(cliente, VersionNueva.Canal.FDROID, VersionNueva.canalDe(cliente))
        }
    }

    @Test
    fun `a mano o desde el navegador es descarga directa`() {
        for (otro in listOf(null, "", "com.google.android.packageinstaller", "com.android.chrome", "org.fdroid.fdroid.falso")) {
            assertEquals(VersionNueva.Canal.DIRECTA, VersionNueva.canalDe(otro))
        }
    }
}
