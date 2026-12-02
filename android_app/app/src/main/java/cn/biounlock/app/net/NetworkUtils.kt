package cn.biounlock.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

enum class WifiState {
    CONNECTED,
    WIFI_DISABLED,
    NOT_CONNECTED_TO_WIFI,
}

object NetworkUtils {
    @Suppress("DEPRECATION")
    fun getWifiState(context: Context): WifiState {
        val appCtx = context.applicationContext
        val wifiMgr = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifiMgr != null && !wifiMgr.isWifiEnabled) {
            return WifiState.WIFI_DISABLED
        }

        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return WifiState.CONNECTED

        val activeCaps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (activeCaps != null &&
            (activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        ) {
            return WifiState.CONNECTED
        }

        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) {
                return WifiState.CONNECTED
            }
        }

        return WifiState.NOT_CONNECTED_TO_WIFI
    }
}
