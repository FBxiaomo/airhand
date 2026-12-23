package app.airhand.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanSetupTest {
    private val fp = "ab".repeat(32)

    @Test
    fun privateIpv4AndCompleteFingerprintOnly() {
        for (server in listOf("10.0.1.2:4433", "172.31.2.3:1", "192.168.1.25:65535")) {
            assertEquals(LanSetup(server, fp), LanSetup.parse(" airhand-lan-v1 " + server + " " + fp.uppercase() + "\n"))
        }
        for (server in listOf("8.8.8.8:4433", "172.32.1.1:4433", "172.15.1.1:4433",
            "192.168.1.256:4433", "192.168.01.2:4433", "192.168.1.2:0", "192.168.1.2:65536",
            "192.168.1.2:04433", "127.0.0.1:4433", "[::1]:4433", "relay.example:4433")) {
            assertNull(server, LanSetup.parse("airhand-lan-v1 $server $fp"))
        }
    }

    @Test
    fun noAutomaticTrustOrPartialImport() {
        for (invalid in listOf("192.168.1.25:4433", "airhand-lan-v1 192.168.1.25:4433 ",
            "airhand-lan-v1 192.168.1.25:4433 " + fp.drop(2),
            "airhand-lan-v1 192.168.1.25:4433 $fp 123456", "airhand-lan-v1 192.168.1.25:4433\n$fp",
            "airhand-lan-v2 192.168.1.25:4433 $fp")) {
            assertNull(invalid, LanSetup.parse(invalid))
        }
    }
}
