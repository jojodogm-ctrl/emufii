package eu.emufii.app.azahar

import eu.emufii.app.netplay.NetplayUi
import java.net.BindException
import java.net.DatagramSocket
import java.net.InetAddress

internal fun azaharHostPort(hostIp: String, preferred: Int = NetplayUi.DEFAULT_PORT): Int {
    val address = InetAddress.getByName(hostIp)
    return try {
        DatagramSocket(preferred, address).use { it.localPort }
    } catch (_: BindException) {
        DatagramSocket(0, address).use { it.localPort }
    }
}
