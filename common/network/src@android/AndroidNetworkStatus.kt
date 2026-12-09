package tv.airplay.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build

class AndroidNetworkStatus(private val context: Context) : NetworkStatus {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    @Volatile private var wifiInfo: Pair<Network, WifiInfo>? = null
    private var trackingWifiInfo = false

    override fun current(): LocalNetwork {
        val network = manager.activeNetwork
        val capabilities = manager.getNetworkCapabilities(network)
        val ethernet = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val wifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val locationGranted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        // Android 12 redacts location-sensitive Wi-Fi details from a default callback.
        // Request the unredacted details only after the user has granted location access.
        if (wifi && locationGranted && !trackingWifiInfo && Build.VERSION.SDK_INT >= 31) {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback(
                ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO,
            ) {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val info = capabilities.transportInfo as? WifiInfo
                    wifiInfo = info?.let { network to it }
                }

                override fun onLost(network: Network) {
                    if (wifiInfo?.first == network) wifiInfo = null
                }
            })
            trackingWifiInfo = true
        }
        val ssid = if (wifi) {
            wifiInfo?.takeIf { locationGranted && it.first == network }?.second?.ssid.visibleSsid()
                ?: if (Build.VERSION.SDK_INT >= 29) runCatching {
                    (capabilities.transportInfo as? WifiInfo)?.ssid.visibleSsid()
                }.getOrNull() else null
        } else null
        @Suppress("DEPRECATION")
        val networkName = ssid ?: if (wifi) runCatching {
            context.getSystemService(WifiManager::class.java).connectionInfo?.ssid.visibleSsid()
        }.getOrNull() else null
        val permissionMissing = wifi && networkName == null && !locationGranted
        return LocalNetwork(wifi || ethernet, networkName ?: if (ethernet) "Домашняя сеть" else "Wi-Fi", ethernet, permissionMissing)
    }

    private fun String?.visibleSsid(): String? =
        this?.trim('"')?.takeUnless { it.isBlank() || it == WifiManager.UNKNOWN_SSID }
}
