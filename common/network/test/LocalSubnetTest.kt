package tv.airplay.network

import java.net.Inet4Address
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalSubnetTest {
    @Test
    fun subnetUsesActualInterfacePrefixAndNumericPeer() {
        val subnet = LocalSubnet(InetAddress.getByName("192.168.3.190") as Inet4Address, 25)
        assertTrue(subnet.contains("192.168.3.128"))
        assertTrue(subnet.contains("192.168.3.252"))
        for (remote in listOf("192.168.3.127", "192.168.4.190", "192.168.3.400", "localhost", "::1")) {
            assertFalse(subnet.contains(remote), remote)
        }
    }
}
