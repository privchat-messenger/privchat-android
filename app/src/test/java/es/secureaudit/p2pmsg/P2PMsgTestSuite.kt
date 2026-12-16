package es.secureaudit.p2pmsg

import es.secureaudit.p2pmsg.crypto.main as cryptoMain
import org.junit.Test

class P2PMsgTestSuite {
    @Test
    fun runAllP2PMsgTests() {
        cryptoMain()
    }
}
