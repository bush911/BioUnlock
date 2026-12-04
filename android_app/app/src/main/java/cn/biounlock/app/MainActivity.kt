package cn.biounlock.app

import android.content.Context
import android.content.res.Resources
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import cn.biounlock.app.crypto.KeystoreCrypto
import cn.biounlock.app.crypto.KeystoreKeyInvalidatedException
import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.BioUnlockPrefs
import cn.biounlock.app.data.PairedPcInfo
import cn.biounlock.app.data.ThemeColor
import cn.biounlock.app.data.ThemeMode
import cn.biounlock.app.net.ActionResult
import cn.biounlock.app.net.DiscoveredPc
import cn.biounlock.app.net.LanClient
import cn.biounlock.app.net.LanErrorKind
import cn.biounlock.app.net.LanException
import cn.biounlock.app.net.LanProtocol
import cn.biounlock.app.net.NetworkUtils
import cn.biounlock.app.net.PcStatus
import cn.biounlock.app.net.ServerMessageKey
import cn.biounlock.app.net.WifiState
import cn.biounlock.app.ui.AboutScreen
import cn.biounlock.app.ui.BioUnlockTheme
import cn.biounlock.app.ui.LocalBioPalette
import cn.biounlock.app.ui.ToolsScreen
import cn.biounlock.app.ui.getLocalizedResources
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

enum class AppScreen { HOME, TOOLS, ABOUT }

data class MainUiState(
    val pairedPc: PairedPcInfo? = null,
    val pcStatus: PcStatus? = null,
    val pcOnline: Boolean = false,
    val wifiState: WifiState = WifiState.CONNECTED,
    val isRefreshing: Boolean = false,
    val isBusy: Boolean = false,
    val autoPromptBiometric: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeColor: ThemeColor = ThemeColor.EMERALD,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val currentScreen: AppScreen = AppScreen.HOME,
    val feedbackText: String = "",
    val feedbackIsError: Boolean = false,
    val offlineUnpaired: Boolean = false,
    val isBiometricShowing: Boolean = false,
    val feedbackSeq: Int = 0,
    // Pairing fields
    val discoveredPcs: List<DiscoveredPc> = emptyList(),
    val hostInput: String = "",
    val portInput: String = "47891",
    val pairingCodeInput: String = "",
    val isScanning: Boolean = false,
)

class MainActivity : FragmentActivity() {

    private lateinit var prefs: BioUnlockPrefs
    private lateinit var crypto: KeystoreCrypto
    private val lanClient = LanClient()
    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool()
    private val refreshSeq = AtomicInteger(0)

    private var uiState by mutableStateOf(MainUiState())
    private var hasAutoPromptedThisSession = false
    private var isBiometricPromptShowing = false

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallbackRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val wifiReconnectRunnable = Runnable {
        if (uiState.pairedPc != null && NetworkUtils.getWifiState(this@MainActivity) == WifiState.CONNECTED) {
            refreshPairedStatus(
                allowAutoPrompt = false,
                userInitiated = false,
                autoRediscoverOnFail = true,
                silentRetryCount = 2,
            )
        }
    }

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                val wasDisconnected = uiState.wifiState != WifiState.CONNECTED
                uiState = uiState.copy(wifiState = WifiState.CONNECTED)
                if (wasDisconnected) {
                    if (uiState.feedbackIsError) {
                        uiState = uiState.copy(feedbackText = "", feedbackIsError = false)
                    }
                    if (uiState.pairedPc != null) {
                        uiState = uiState.copy(isRefreshing = true)
                        mainHandler.removeCallbacks(wifiReconnectRunnable)
                        mainHandler.postDelayed(wifiReconnectRunnable, 850L)
                    }
                }
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val hasIpv4 = linkProperties.linkAddresses.any { it.address is Inet4Address }
            if (!hasIpv4) return
            runOnUiThread {
                val shouldReconnect = uiState.wifiState != WifiState.CONNECTED || (!uiState.pcOnline && uiState.isRefreshing)
                uiState = uiState.copy(wifiState = WifiState.CONNECTED)
                if (shouldReconnect && uiState.pairedPc != null) {
                    if (uiState.feedbackIsError) {
                        uiState = uiState.copy(feedbackText = "", feedbackIsError = false)
                    }
                    uiState = uiState.copy(isRefreshing = true)
                    mainHandler.removeCallbacks(wifiReconnectRunnable)
                    mainHandler.postDelayed(wifiReconnectRunnable, 350L)
                }
            }
        }

        override fun onLost(network: Network) {
            runOnUiThread {
                val currentWifi = NetworkUtils.getWifiState(this@MainActivity)
                if (currentWifi != WifiState.CONNECTED) {
                    mainHandler.removeCallbacks(wifiReconnectRunnable)
                    refreshSeq.incrementAndGet()
                    uiState = uiState.copy(
                        wifiState = currentWifi,
                        isRefreshing = false,
                        pcOnline = false,
                        pcStatus = null,
                        offlineUnpaired = false,
                        feedbackText = "",
                        feedbackIsError = false,
                    )
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        prefs = BioUnlockPrefs(this)
        crypto = KeystoreCrypto()
        connectivityManager = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        val paired = prefs.getPairedPc()
        uiState = uiState.copy(
            pairedPc = paired,
            autoPromptBiometric = prefs.getAutoPromptBiometric(),
            themeMode = prefs.getThemeMode(),
            themeColor = prefs.getThemeColor(),
            appLanguage = prefs.getAppLanguage(),
            wifiState = NetworkUtils.getWifiState(this),
            hostInput = paired?.host ?: "",
            portInput = (paired?.port ?: 47891).toString(),
        )

        setContent {
            val res = remember(uiState.appLanguage) {
                getLocalizedResources(this@MainActivity, uiState.appLanguage)
            }
            BioUnlockTheme(themeMode = uiState.themeMode, themeColor = uiState.themeColor) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    when (uiState.currentScreen) {
                        AppScreen.ABOUT -> {
                            BackHandler { uiState = uiState.copy(currentScreen = AppScreen.TOOLS) }
                            AboutScreen(
                                res = res,
                                onBack = { uiState = uiState.copy(currentScreen = AppScreen.TOOLS) },
                            )
                        }
                        AppScreen.TOOLS -> {
                            BackHandler { uiState = uiState.copy(currentScreen = AppScreen.HOME) }
                            ToolsScreen(
                                res = res,
                                themeMode = uiState.themeMode,
                                themeColor = uiState.themeColor,
                                language = uiState.appLanguage,
                                autoPromptBiometric = uiState.autoPromptBiometric,
                                pairedPc = uiState.pairedPc,
                                isBusy = uiState.isBusy,
                                hostInput = uiState.hostInput,
                                portInput = uiState.portInput,
                                onBack = { uiState = uiState.copy(currentScreen = AppScreen.HOME) },
                                onSelectTheme = { mode ->
                                    prefs.setThemeMode(mode)
                                    uiState = uiState.copy(themeMode = mode)
                                },
                                onSelectThemeColor = { color ->
                                    prefs.setThemeColor(color)
                                    uiState = uiState.copy(themeColor = color)
                                },
                                onSelectLanguage = { lang ->
                                    prefs.setAppLanguage(lang)
                                    uiState = uiState.copy(appLanguage = lang, feedbackText = "", feedbackIsError = false)
                                },
                                onToggleAutoPrompt = { enabled ->
                                    prefs.setAutoPromptBiometric(enabled)
                                    uiState = uiState.copy(autoPromptBiometric = enabled)
                                },
                                onRediscoverIp = {
                                    uiState = uiState.copy(currentScreen = AppScreen.HOME)
                                    rediscoverPairedPcHost()
                                },
                                onHostInputChanged = { uiState = uiState.copy(hostInput = it) },
                                onPortInputChanged = { uiState = uiState.copy(portInput = it) },
                                onSaveManualHost = { h, p -> updateManualHost(h, p) },
                                onConfirmUnpair = { unpairPc() },
                                onOpenAbout = { uiState = uiState.copy(currentScreen = AppScreen.ABOUT) },
                            )
                        }
                        AppScreen.HOME -> {
                            BioUnlockHomeScreen(
                                res = res,
                                state = uiState,
                                onOpenTools = { uiState = uiState.copy(currentScreen = AppScreen.TOOLS) },
                                onDismissFeedback = { uiState = uiState.copy(feedbackText = "", feedbackIsError = false) },
                                onRefreshStatus = {
                                    refreshPairedStatus(allowAutoPrompt = false, userInitiated = true, autoRediscoverOnFail = true)
                                },
                                onUnlockClick = { startFingerprintUnlock() },
                                onLockClick = { triggerRemoteLock() },
                                onScanLan = { scanLanForPairing() },
                                onSelectDiscoveredPc = { pc ->
                                    uiState = uiState.copy(
                                        hostInput = pc.ip,
                                        portInput = pc.port.toString(),
                                        feedbackText = res.getString(R.string.pair_pc_selected, pc.pcName, pc.ip),
                                        feedbackIsError = false,
                                    )
                                },
                                onHostInputChanged = { uiState = uiState.copy(hostInput = it) },
                                onPortInputChanged = { uiState = uiState.copy(portInput = it) },
                                onPairingCodeChanged = { v ->
                                    if (v.length <= 6 && v.all { it.isDigit() }) {
                                        uiState = uiState.copy(pairingCodeInput = v)
                                    }
                                },
                                onStartPair = { startBiometricPairing() },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        registerWifiCallback()
    }

    override fun onResume() {
        super.onResume()
        val wState = NetworkUtils.getWifiState(this)
        uiState = uiState.copy(wifiState = wState)
        if (uiState.pairedPc != null) {
            refreshPairedStatus(allowAutoPrompt = true, userInitiated = false, autoRediscoverOnFail = true)
        } else if (wState == WifiState.CONNECTED && uiState.discoveredPcs.isEmpty()) {
            scanLanForPairing()
        } else if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(
                feedbackText = wifiMessage(currentRes(), wState),
                feedbackIsError = true,
            )
        }
    }

    override fun onStop() {
        super.onStop()
        hasAutoPromptedThisSession = false
        mainHandler.removeCallbacks(wifiReconnectRunnable)
        unregisterWifiCallback()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(wifiReconnectRunnable)
        ioExecutor.shutdownNow()
    }

    private fun currentRes(): Resources =
        getLocalizedResources(this, uiState.appLanguage)

    private fun registerWifiCallback() {
        if (networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, wifiNetworkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun unregisterWifiCallback() {
        if (!networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            cm.unregisterNetworkCallback(wifiNetworkCallback)
        }
        networkCallbackRegistered = false
    }

    private fun wifiMessage(res: Resources, state: WifiState): String = when (state) {
        WifiState.WIFI_DISABLED -> res.getString(R.string.msg_turn_on_wifi)
        WifiState.NOT_CONNECTED_TO_WIFI -> res.getString(R.string.msg_connect_same_wifi)
        WifiState.CONNECTED -> ""
    }

    private fun isOfflineFailure(err: Throwable): Boolean {
        if (NetworkUtils.getWifiState(this) != WifiState.CONNECTED) return true
        return err is LanException && (
            err.kind == LanErrorKind.TIMEOUT ||
                err.kind == LanErrorKind.UNREACHABLE ||
                err.kind == LanErrorKind.UNKNOWN_DEVICE
            )
    }

    private fun localizeServerCode(res: Resources, rawCode: String?): String? {
        val key = LanProtocol.resolveServerCode(rawCode) ?: return null
        return when (key) {
            ServerMessageKey.UNLOCK_SUCCESS -> res.getString(R.string.msg_unlock_success)
            ServerMessageKey.LOCK_SUCCESS -> res.getString(R.string.msg_lock_success)
            ServerMessageKey.LOCK_SYSTEM_FAILED -> res.getString(R.string.msg_lock_system_failed)
            ServerMessageKey.UNKNOWN_DEVICE -> res.getString(R.string.msg_err_unknown_device)
            ServerMessageKey.NO_PASSWORD -> res.getString(R.string.srv_no_password)
            ServerMessageKey.NOT_LOCKED -> res.getString(R.string.srv_not_locked)
            ServerMessageKey.PIPE_WRITE_FAILED -> res.getString(R.string.srv_pipe_write_failed)
            ServerMessageKey.UNLOCK_TIMEOUT -> res.getString(R.string.srv_unlock_timeout)
            ServerMessageKey.NTSTATUS_LOGON_FAILURE -> res.getString(R.string.srv_logon_failed)
            ServerMessageKey.NTSTATUS_WRONG_PASSWORD -> res.getString(R.string.srv_wrong_password)
            ServerMessageKey.NTSTATUS_NO_SUCH_USER -> res.getString(R.string.srv_no_such_user)
            ServerMessageKey.NTSTATUS_ACCOUNT_DISABLED -> res.getString(R.string.srv_account_disabled)
            ServerMessageKey.NTSTATUS_ACCOUNT_LOCKED_OUT -> res.getString(R.string.srv_account_locked)
            ServerMessageKey.NTSTATUS_INVALID_PARAMETER -> res.getString(R.string.srv_invalid_param)
            ServerMessageKey.NTSTATUS_OTHER -> res.getString(R.string.srv_ntstatus_other, rawCode?.trim().orEmpty())
            ServerMessageKey.BAD_JSON -> res.getString(R.string.srv_bad_json)
            ServerMessageKey.MISSING_FIELDS -> res.getString(R.string.srv_missing_fields)
            ServerMessageKey.INVALID_KEY -> res.getString(R.string.srv_invalid_key)
            ServerMessageKey.INVALID_PAIRING_CODE -> res.getString(R.string.srv_invalid_pairing_code)
            ServerMessageKey.BAD_ACTION -> res.getString(R.string.srv_bad_action)
            ServerMessageKey.INVALID_CHALLENGE -> res.getString(R.string.srv_invalid_challenge)
            ServerMessageKey.BAD_SIGNATURE -> res.getString(R.string.srv_bad_signature)
            ServerMessageKey.DPAPI_ERROR -> res.getString(R.string.srv_dpapi_error)
            ServerMessageKey.NOT_FOUND -> res.getString(R.string.srv_not_found)
        }
    }

    private fun localizeUnlockResult(res: Resources, actionRes: ActionResult): String {
        if (actionRes.ok) {
            return res.getString(R.string.msg_unlock_success)
        }
        return localizeServerCode(res, actionRes.code)
            ?: res.getString(
                R.string.msg_unlock_failed,
                actionRes.code.ifBlank { res.getString(R.string.srv_unknown_error) },
            )
    }

    private fun localizeLockResult(res: Resources, actionRes: ActionResult): String {
        if (actionRes.ok) {
            return res.getString(R.string.msg_lock_success)
        }
        return localizeServerCode(res, actionRes.code)
            ?: res.getString(
                R.string.msg_lock_failed,
                actionRes.code.ifBlank { res.getString(R.string.srv_unknown_error) },
            )
    }

    private fun formatLanFailure(res: Resources, host: String, port: Int, err: Throwable): String {
        val currentWifi = NetworkUtils.getWifiState(this)
        if (currentWifi != WifiState.CONNECTED) {
            return wifiMessage(res, currentWifi)
        }
        if (err is LanException) {
            return when (err.kind) {
                LanErrorKind.TIMEOUT -> res.getString(R.string.msg_err_timeout, host, port)
                LanErrorKind.UNREACHABLE -> res.getString(R.string.msg_err_unreachable, host, port)
                LanErrorKind.UNKNOWN_DEVICE -> res.getString(R.string.msg_err_unknown_device)
                LanErrorKind.SERVER_ERROR -> {
                    localizeServerCode(res, err.errorCode)
                        ?: res.getString(
                            R.string.msg_err_generic,
                            host,
                            port,
                            err.errorCode?.ifBlank { null } ?: res.getString(R.string.srv_unknown_error),
                        )
                }
            }
        }
        return res.getString(R.string.msg_err_generic, host, port, res.getString(R.string.srv_unknown_error))
    }

    private fun checkStrongBiometricReady(res: Resources): String? {
        val bm = BiometricManager.from(this)
        return when (bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> null
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> res.getString(R.string.bio_none_enrolled)
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> res.getString(R.string.bio_no_hardware)
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> res.getString(R.string.bio_hw_unavailable)
            else -> res.getString(R.string.bio_abnormal)
        }
    }

    private fun refreshPairedStatus(
        allowAutoPrompt: Boolean,
        userInitiated: Boolean,
        autoRediscoverOnFail: Boolean,
        silentRetryCount: Int = 0,
    ) {
        val pc = uiState.pairedPc ?: return
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            refreshSeq.incrementAndGet()
            uiState = uiState.copy(
                wifiState = wState,
                isRefreshing = false,
                pcOnline = false,
                pcStatus = null,
                offlineUnpaired = false,
                feedbackText = "",
                feedbackIsError = false,
            )
            return
        }

        val seq = refreshSeq.incrementAndGet()
        uiState = uiState.copy(
            wifiState = WifiState.CONNECTED,
            isRefreshing = true,
            feedbackText = if (userInitiated && uiState.feedbackIsError) "" else uiState.feedbackText,
            feedbackIsError = if (userInitiated && uiState.feedbackIsError) false else uiState.feedbackIsError,
        )

        val deviceId = prefs.getOrCreateDeviceId()
        ioExecutor.execute {
            var activePc = pc
            var autoUpdatedIp = false
            var result = lanClient.getStatus(activePc.host, activePc.port, deviceId)

            var retriesLeft = silentRetryCount
            while (result.isFailure && retriesLeft > 0) {
                if (seq != refreshSeq.get() || NetworkUtils.getWifiState(this) != WifiState.CONNECTED) {
                    return@execute
                }
                val err = result.exceptionOrNull()
                if (err !is LanException ||
                    (err.kind != LanErrorKind.TIMEOUT && err.kind != LanErrorKind.UNREACHABLE)
                ) {
                    break
                }
                try {
                    Thread.sleep(900L)
                } catch (_: InterruptedException) {
                    return@execute
                }
                if (seq != refreshSeq.get() || NetworkUtils.getWifiState(this) != WifiState.CONNECTED) {
                    return@execute
                }
                retriesLeft--
                result = lanClient.getStatus(activePc.host, activePc.port, deviceId)
            }

            val err = result.exceptionOrNull()
            if (autoRediscoverOnFail && err is LanException &&
                (err.kind == LanErrorKind.TIMEOUT || err.kind == LanErrorKind.UNREACHABLE) &&
                NetworkUtils.getWifiState(this) == WifiState.CONNECTED
            ) {
                val found = lanClient.discoverPcs(1200)
                val match = found.firstOrNull { it.pcId == pc.pcId }
                if (match != null && (match.ip != pc.host || match.port != pc.port)) {
                    activePc = pc.copy(host = match.ip, port = match.port, pcName = match.pcName)
                    prefs.savePairedPc(activePc)
                    autoUpdatedIp = true
                    result = lanClient.getStatus(activePc.host, activePc.port, deviceId)
                }
            }

            runOnUiThread {
                if (seq != refreshSeq.get()) return@runOnUiThread
                val latestRes = currentRes()
                val latestWifi = NetworkUtils.getWifiState(this)

                result.onSuccess { st ->
                    val updatedPc = activePc.copy(pcName = st.pcName)
                    prefs.savePairedPc(updatedPc)
                    val newFeedback: String
                    val newIsError: Boolean
                    if (autoUpdatedIp) {
                        newFeedback = latestRes.getString(R.string.msg_ip_auto_updated, updatedPc.host, updatedPc.port)
                        newIsError = false
                    } else if (uiState.feedbackIsError) {
                        newFeedback = ""
                        newIsError = false
                    } else {
                        newFeedback = uiState.feedbackText
                        newIsError = false
                    }

                    uiState = uiState.copy(
                        pairedPc = updatedPc,
                        pcStatus = st,
                        pcOnline = true,
                        wifiState = WifiState.CONNECTED,
                        isRefreshing = false,
                        offlineUnpaired = false,
                        hostInput = updatedPc.host,
                        portInput = updatedPc.port.toString(),
                        feedbackText = newFeedback,
                        feedbackIsError = newIsError,
                        feedbackSeq = if (autoUpdatedIp) uiState.feedbackSeq + 1 else uiState.feedbackSeq,
                    )
                    if (allowAutoPrompt && st.locked && uiState.autoPromptBiometric && !hasAutoPromptedThisSession) {
                        hasAutoPromptedThisSession = true
                        startFingerprintUnlock()
                    }
                }.onFailure { failure ->
                    uiState = uiState.copy(
                        wifiState = latestWifi,
                        isRefreshing = false,
                        pcOnline = false,
                        pcStatus = null,
                        offlineUnpaired = (failure as? LanException)?.kind == LanErrorKind.UNKNOWN_DEVICE,
                        feedbackText = "",
                        feedbackIsError = false,
                    )
                }
            }
        }
    }

    private fun confirmStatusAfterAction(pc: PairedPcInfo, expectedLocked: Boolean) {
        val currentStatus = uiState.pcStatus
        uiState = uiState.copy(
            pcOnline = true,
            isRefreshing = false,
            pcStatus = currentStatus?.copy(locked = expectedLocked)
                ?: PcStatus(pc.pcId, pc.pcName, expectedLocked, cpInstalled = true, hasPassword = true),
        )

        val seq = refreshSeq.incrementAndGet()
        val deviceId = prefs.getOrCreateDeviceId()
        ioExecutor.execute {
            val delays = longArrayOf(700L, 900L, 1000L)
            for (i in delays.indices) {
                try {
                    Thread.sleep(delays[i])
                } catch (_: InterruptedException) {
                    return@execute
                }
                if (seq != refreshSeq.get()) return@execute
                if (NetworkUtils.getWifiState(this) != WifiState.CONNECTED) return@execute

                val res = lanClient.getStatus(pc.host, pc.port, deviceId)
                val st = res.getOrNull() ?: continue
                if (st.locked == expectedLocked || i == delays.lastIndex) {
                    runOnUiThread {
                        if (seq != refreshSeq.get()) return@runOnUiThread
                        uiState = uiState.copy(
                            pcOnline = true,
                            pcStatus = st,
                            isRefreshing = false,
                        )
                    }
                    return@execute
                }
            }
        }
    }

    private fun rediscoverPairedPcHost() {
        val pc = uiState.pairedPc ?: return
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(
                wifiState = wState,
                pcOnline = false,
                pcStatus = null,
                offlineUnpaired = false,
                feedbackText = "",
                feedbackIsError = false,
            )
            return
        }

        uiState = uiState.copy(
            isBusy = true,
            feedbackText = res.getString(R.string.msg_pc_rediscovering, pc.pcName),
            feedbackIsError = false,
        )
        ioExecutor.execute {
            val found = lanClient.discoverPcs(1500)
            val match = found.firstOrNull { it.pcId == pc.pcId }
            runOnUiThread {
                val latestRes = currentRes()
                if (match != null) {
                    val updated = pc.copy(host = match.ip, port = match.port, pcName = match.pcName)
                    prefs.savePairedPc(updated)
                    uiState = uiState.copy(
                        pairedPc = updated,
                        hostInput = updated.host,
                        portInput = updated.port.toString(),
                        isBusy = false,
                        feedbackText = latestRes.getString(R.string.msg_host_updated, updated.host, updated.port),
                        feedbackIsError = false,
                        feedbackSeq = uiState.feedbackSeq + 1,
                    )
                    refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                } else {
                    uiState = uiState.copy(
                        isBusy = false,
                        pcOnline = false,
                        pcStatus = null,
                        offlineUnpaired = false,
                        feedbackText = "",
                        feedbackIsError = false,
                    )
                }
            }
        }
    }

    private fun updateManualHost(newHost: String, newPortStr: String) {
        val pc = uiState.pairedPc ?: return
        val port = newPortStr.trim().toIntOrNull() ?: 47891
        val host = newHost.trim()
        if (host.isBlank()) return
        val updated = pc.copy(host = host, port = port)
        prefs.savePairedPc(updated)
        uiState = uiState.copy(
            pairedPc = updated,
            hostInput = host,
            portInput = port.toString(),
            feedbackText = currentRes().getString(R.string.msg_host_updated, host, port),
            feedbackIsError = false,
            feedbackSeq = uiState.feedbackSeq + 1,
        )
        refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
    }

    private fun scanLanForPairing() {
        if (uiState.isScanning) return
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(
                wifiState = wState,
                feedbackText = wifiMessage(res, wState),
                feedbackIsError = true,
            )
            return
        }

        uiState = uiState.copy(
            wifiState = WifiState.CONNECTED,
            isScanning = true,
            feedbackText = res.getString(R.string.pair_scanning_msg),
            feedbackIsError = false,
        )
        ioExecutor.execute {
            val list = lanClient.discoverPcs(1500)
            runOnUiThread {
                val latestRes = currentRes()
                val autoPicked = if (uiState.hostInput.isBlank() && list.isNotEmpty()) list.first() else null
                uiState = uiState.copy(
                    isScanning = false,
                    discoveredPcs = list,
                    hostInput = autoPicked?.ip ?: uiState.hostInput,
                    portInput = autoPicked?.port?.toString() ?: uiState.portInput,
                    feedbackText = if (list.isEmpty()) {
                        latestRes.getString(R.string.pair_scan_empty)
                    } else {
                        latestRes.getString(R.string.pair_scan_found, list.size)
                    },
                    feedbackIsError = false,
                )
            }
        }
    }

    private fun startBiometricPairing() {
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(wifiState = wState, feedbackText = wifiMessage(res, wState), feedbackIsError = true)
            return
        }

        val host = uiState.hostInput.trim()
        val port = uiState.portInput.trim().toIntOrNull() ?: 47891
        val code = uiState.pairingCodeInput.trim()
        if (host.isBlank()) {
            uiState = uiState.copy(feedbackText = res.getString(R.string.pair_err_no_ip), feedbackIsError = true)
            return
        }
        if (code.length != 6) {
            uiState = uiState.copy(feedbackText = res.getString(R.string.pair_err_bad_code), feedbackIsError = true)
            return
        }
        val bioErr = checkStrongBiometricReady(res)
        if (bioErr != null) {
            uiState = uiState.copy(feedbackText = bioErr, feedbackIsError = true)
            return
        }

        val sig = try {
            crypto.createUnlockSignatureForBiometric()
        } catch (_: KeystoreKeyInvalidatedException) {
            crypto.regenerateKeys()
            try {
                crypto.createUnlockSignatureForBiometric()
            } catch (ex: Exception) {
                uiState = uiState.copy(
                    feedbackText = res.getString(R.string.bio_key_init_failed, ex.message ?: ""),
                    feedbackIsError = true,
                )
                return
            }
        } catch (e: Exception) {
            uiState = uiState.copy(
                feedbackText = res.getString(R.string.bio_key_init_failed, e.message ?: ""),
                feedbackIsError = true,
            )
            return
        }

        showBiometricPrompt(
            res = res,
            title = res.getString(R.string.prompt_pair_title),
            subtitle = res.getString(R.string.prompt_pair_subtitle),
            signature = sig,
            onSuccess = { unlockedSig ->
                crypto.signWithUnlockedSignature(unlockedSig, "pair-check".toByteArray(Charsets.UTF_8))
                val unlockPk = crypto.getUnlockPublicKeySpkiB64()
                val lockPk = crypto.getLockPublicKeySpkiB64()
                val deviceId = prefs.getOrCreateDeviceId()
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

                uiState = uiState.copy(
                    isBusy = true,
                    feedbackText = currentRes().getString(R.string.pair_progress),
                    feedbackIsError = false,
                )
                ioExecutor.execute {
                    val pairCall = lanClient.pair(host, port, code, deviceId, deviceName, unlockPk, lockPk)
                    runOnUiThread {
                        val latestRes = currentRes()
                        pairCall.onSuccess { pairRes ->
                            val pcInfo = PairedPcInfo(
                                pcId = pairRes.pcId,
                                pcName = pairRes.pcName,
                                host = host,
                                port = port,
                            )
                            prefs.savePairedPc(pcInfo)
                            uiState = uiState.copy(
                                pairedPc = pcInfo,
                                isBusy = false,
                                pairingCodeInput = "",
                                feedbackText = latestRes.getString(R.string.pair_success, pairRes.pcName),
                                feedbackIsError = false,
                            )
                            refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                        }.onFailure { err ->
                            uiState = uiState.copy(
                                isBusy = false,
                                feedbackText = latestRes.getString(
                                    R.string.pair_failed,
                                    formatLanFailure(latestRes, host, port, err),
                                ),
                                feedbackIsError = true,
                            )
                        }
                    }
                }
            },
            onError = { errMsg ->
                uiState = uiState.copy(feedbackText = errMsg, feedbackIsError = true)
            },
        )
    }

    private fun startFingerprintUnlock() {
        val pc = uiState.pairedPc ?: return
        if (uiState.isBusy || isBiometricPromptShowing) return

        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(
                wifiState = wState,
                isBusy = false,
                pcOnline = false,
                pcStatus = null,
                offlineUnpaired = false,
                feedbackText = "",
                feedbackIsError = false,
            )
            return
        }

        val bioErr = checkStrongBiometricReady(res)
        if (bioErr != null) {
            uiState = uiState.copy(feedbackText = bioErr, feedbackIsError = true)
            return
        }

        val sig = try {
            crypto.createUnlockSignatureForBiometric()
        } catch (_: KeystoreKeyInvalidatedException) {
            crypto.regenerateKeys()
            uiState = uiState.copy(feedbackText = res.getString(R.string.bio_key_invalidated), feedbackIsError = true)
            return
        } catch (e: Exception) {
            uiState = uiState.copy(
                feedbackText = res.getString(R.string.bio_key_init_failed, e.message ?: ""),
                feedbackIsError = true,
            )
            return
        }

        val deviceId = prefs.getOrCreateDeviceId()
        uiState = uiState.copy(
            isBusy = true,
            feedbackText = res.getString(R.string.msg_requesting_challenge),
            feedbackIsError = false,
        )
        ioExecutor.execute {
            var activePc = pc
            var chRes = lanClient.requestChallenge(activePc.host, activePc.port, deviceId, "unlock")
            val chErr = chRes.exceptionOrNull()
            if (chErr is LanException &&
                (chErr.kind == LanErrorKind.TIMEOUT || chErr.kind == LanErrorKind.UNREACHABLE) &&
                NetworkUtils.getWifiState(this) == WifiState.CONNECTED
            ) {
                val found = lanClient.discoverPcs(1100)
                val match = found.firstOrNull { it.pcId == pc.pcId }
                if (match != null && (match.ip != pc.host || match.port != pc.port)) {
                    activePc = pc.copy(host = match.ip, port = match.port, pcName = match.pcName)
                    prefs.savePairedPc(activePc)
                    chRes = lanClient.requestChallenge(activePc.host, activePc.port, deviceId, "unlock")
                }
            }

            runOnUiThread {
                val latestRes = currentRes()
                if (activePc != uiState.pairedPc) {
                    uiState = uiState.copy(
                        pairedPc = activePc,
                        hostInput = activePc.host,
                        portInput = activePc.port.toString(),
                    )
                }
                chRes.onSuccess { challenge ->
                    uiState = uiState.copy(isBusy = false)
                    showBiometricPrompt(
                        res = latestRes,
                        title = latestRes.getString(R.string.prompt_unlock_title, activePc.pcName),
                        subtitle = latestRes.getString(R.string.prompt_unlock_subtitle),
                        signature = sig,
                        onSuccess = { unlockedSig ->
                            val payload = LanProtocol.buildSignedPayload(
                                challenge.challengeId,
                                challenge.nonceB64,
                                "unlock",
                            )
                            val sigB64 = crypto.signWithUnlockedSignature(unlockedSig, payload)
                            uiState = uiState.copy(
                                isBusy = true,
                                feedbackText = currentRes().getString(R.string.msg_verifying_signature),
                                feedbackIsError = false,
                            )
                            ioExecutor.execute {
                                val submitRes = lanClient.submitUnlock(
                                    activePc.host,
                                    activePc.port,
                                    deviceId,
                                    challenge.challengeId,
                                    sigB64,
                                )
                                runOnUiThread {
                                    val r = currentRes()
                                    submitRes.onSuccess { actionRes ->
                                        uiState = uiState.copy(
                                            isBusy = false,
                                            feedbackText = localizeUnlockResult(r, actionRes),
                                            feedbackIsError = !actionRes.ok,
                                            feedbackSeq = uiState.feedbackSeq + 1,
                                        )
                                        if (actionRes.ok) {
                                            confirmStatusAfterAction(activePc, expectedLocked = false)
                                        } else {
                                            refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                                        }
                                    }.onFailure { err ->
                                        if (isOfflineFailure(err)) {
                                            uiState = uiState.copy(
                                                isBusy = false,
                                                wifiState = NetworkUtils.getWifiState(this@MainActivity),
                                                pcOnline = false,
                                                pcStatus = null,
                                                offlineUnpaired = (err as? LanException)?.kind == LanErrorKind.UNKNOWN_DEVICE,
                                                feedbackText = "",
                                                feedbackIsError = false,
                                            )
                                        } else {
                                            uiState = uiState.copy(
                                                isBusy = false,
                                                feedbackText = r.getString(
                                                    R.string.msg_unlock_failed,
                                                    formatLanFailure(r, activePc.host, activePc.port, err),
                                                ),
                                                feedbackIsError = true,
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        onError = { errMsg ->
                            uiState = uiState.copy(isBusy = false, feedbackText = errMsg, feedbackIsError = true)
                        },
                    )
                }.onFailure { err ->
                    if (isOfflineFailure(err)) {
                        uiState = uiState.copy(
                            isBusy = false,
                            wifiState = NetworkUtils.getWifiState(this@MainActivity),
                            pcOnline = false,
                            pcStatus = null,
                            offlineUnpaired = (err as? LanException)?.kind == LanErrorKind.UNKNOWN_DEVICE,
                            feedbackText = "",
                            feedbackIsError = false,
                        )
                    } else {
                        uiState = uiState.copy(
                            isBusy = false,
                            feedbackText = latestRes.getString(
                                R.string.msg_challenge_failed,
                                formatLanFailure(latestRes, activePc.host, activePc.port, err),
                            ),
                            feedbackIsError = true,
                        )
                    }
                }
            }
        }
    }

    private fun triggerRemoteLock() {
        val pc = uiState.pairedPc ?: return
        if (uiState.isBusy) return
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(
                wifiState = wState,
                isBusy = false,
                pcOnline = false,
                pcStatus = null,
                offlineUnpaired = false,
                feedbackText = "",
                feedbackIsError = false,
            )
            return
        }

        val deviceId = prefs.getOrCreateDeviceId()
        uiState = uiState.copy(
            isBusy = true,
            feedbackText = res.getString(R.string.msg_sending_lock),
            feedbackIsError = false,
        )
        ioExecutor.execute {
            val chRes = lanClient.requestChallenge(pc.host, pc.port, deviceId, "lock")
            val lockResult = chRes.mapCatching { ch ->
                val payload = LanProtocol.buildSignedPayload(ch.challengeId, ch.nonceB64, "lock")
                val sigB64 = crypto.signLockPayload(payload)
                lanClient.submitLock(pc.host, pc.port, deviceId, ch.challengeId, sigB64).getOrThrow()
            }
            runOnUiThread {
                val r = currentRes()
                lockResult.onSuccess { actionRes ->
                    uiState = uiState.copy(
                        isBusy = false,
                        feedbackText = localizeLockResult(r, actionRes),
                        feedbackIsError = !actionRes.ok,
                        feedbackSeq = uiState.feedbackSeq + 1,
                    )
                    if (actionRes.ok) {
                        confirmStatusAfterAction(pc, expectedLocked = true)
                    } else {
                        refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                    }
                }.onFailure { err ->
                    if (isOfflineFailure(err)) {
                        uiState = uiState.copy(
                            isBusy = false,
                            wifiState = NetworkUtils.getWifiState(this@MainActivity),
                            pcOnline = false,
                            pcStatus = null,
                            offlineUnpaired = (err as? LanException)?.kind == LanErrorKind.UNKNOWN_DEVICE,
                            feedbackText = "",
                            feedbackIsError = false,
                        )
                    } else {
                        uiState = uiState.copy(
                            isBusy = false,
                            feedbackText = r.getString(
                                R.string.msg_lock_failed,
                                formatLanFailure(r, pc.host, pc.port, err),
                            ),
                            feedbackIsError = true,
                        )
                    }
                }
            }
        }
    }

    private fun unpairPc() {
        prefs.clearPairedPc()
        refreshSeq.incrementAndGet()
        val res = currentRes()
        uiState = uiState.copy(
            pairedPc = null,
            pcStatus = null,
            pcOnline = false,
            isRefreshing = false,
            offlineUnpaired = false,
            currentScreen = AppScreen.HOME,
            hostInput = "",
            portInput = "47891",
            pairingCodeInput = "",
            discoveredPcs = emptyList(),
            feedbackText = res.getString(R.string.msg_unpaired),
            feedbackIsError = false,
        )
        if (NetworkUtils.getWifiState(this) == WifiState.CONNECTED) {
            scanLanForPairing()
        }
    }

    private fun showBiometricPrompt(
        res: Resources,
        title: String,
        subtitle: String,
        signature: java.security.Signature,
        onSuccess: (java.security.Signature) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (isFinishing || isDestroyed) return
        isBiometricPromptShowing = true
        uiState = uiState.copy(isBiometricShowing = true)

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isBiometricPromptShowing = false
                    uiState = uiState.copy(isBiometricShowing = false)
                    val unlockedSig = result.cryptoObject?.signature
                    if (unlockedSig != null) {
                        onSuccess(unlockedSig)
                    } else {
                        onError(currentRes().getString(R.string.bio_no_crypto_obj))
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isBiometricPromptShowing = false
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                        uiState = uiState.copy(
                            isBusy = false,
                            isBiometricShowing = false,
                            feedbackText = "",
                            feedbackIsError = false,
                        )
                        return
                    }
                    uiState = uiState.copy(isBiometricShowing = false)
                    val latestRes = currentRes()
                    val msg = when (errorCode) {
                        BiometricPrompt.ERROR_LOCKOUT -> latestRes.getString(R.string.bio_err_lockout)
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> latestRes.getString(R.string.bio_err_lockout_permanent)
                        BiometricPrompt.ERROR_TIMEOUT -> latestRes.getString(R.string.bio_err_timeout)
                        BiometricPrompt.ERROR_HW_UNAVAILABLE -> latestRes.getString(R.string.bio_hw_unavailable)
                        BiometricPrompt.ERROR_NO_BIOMETRICS -> latestRes.getString(R.string.bio_none_enrolled)
                        BiometricPrompt.ERROR_HW_NOT_PRESENT -> latestRes.getString(R.string.bio_no_hardware)
                        else -> latestRes.getString(R.string.bio_interrupted, errorCode, errString.toString())
                    }
                    onError(msg)
                }

                override fun onAuthenticationFailed() {
                    // System prompt remains open and lets user retry finger
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText(res.getString(R.string.action_cancel))
            .build()

        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(signature))
    }
}

private object ThumbZoneArrangement : Arrangement.Vertical {
    override val spacing = 14.dp
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val gapPx = spacing.roundToPx()
        if (sizes.size == 2) {
            outPositions[0] = 0
            val bottomMargin = (totalSize * 0.09f).toInt()
            val minHeroY = sizes[0] + gapPx
            val targetHeroY = totalSize - sizes[1] - bottomMargin
            outPositions[1] = maxOf(minHeroY, targetHeroY)
        } else {
            var y = 0
            for (i in sizes.indices) {
                outPositions[i] = y
                y += sizes[i] + gapPx
            }
        }
    }
}

@Composable
private fun BioUnlockHomeScreen(
    res: Resources,
    state: MainUiState,
    onOpenTools: () -> Unit,
    onDismissFeedback: () -> Unit,
    onRefreshStatus: () -> Unit,
    onUnlockClick: () -> Unit,
    onLockClick: () -> Unit,
    onScanLan: () -> Unit,
    onSelectDiscoveredPc: (DiscoveredPc) -> Unit,
    onHostInputChanged: (String) -> Unit,
    onPortInputChanged: (String) -> Unit,
    onPairingCodeChanged: (String) -> Unit,
    onStartPair: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        val minContentHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minContentHeight)
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
            verticalArrangement = if (state.pairedPc != null) ThumbZoneArrangement else Arrangement.spacedBy(16.dp),
        ) {
            // Top Group: Minimal Header + Dismissible Banner + Dashboard PC Status Card
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                ) {
                    Text(
                        text = res.getString(R.string.app_name),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.onBackground,
                    )
                    Surface(
                        color = cs.surfaceContainer,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenTools),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = res.getString(R.string.cd_settings),
                                tint = cs.onSurface,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }

                // Dismissible feedback banner with automatic fade-out once settled positive status appears
                val showBanner = state.feedbackText.isNotBlank() && (state.pairedPc == null || state.pcOnline)
                val canAutoDismiss = state.pairedPc != null &&
                    showBanner &&
                    !state.feedbackIsError &&
                    !state.isBusy &&
                    !state.isScanning &&
                    !state.isBiometricShowing

                LaunchedEffect(state.feedbackSeq, state.feedbackText, canAutoDismiss) {
                    if (canAutoDismiss) {
                        delay(2800L)
                        onDismissFeedback()
                    }
                }

                var bannerSnapshot by remember { mutableStateOf(state.feedbackText to state.feedbackIsError) }
                if (state.feedbackText.isNotBlank()) {
                    bannerSnapshot = state.feedbackText to state.feedbackIsError
                }

                AnimatedVisibility(
                    visible = showBanner,
                    enter = expandVertically(
                        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = tween(durationMillis = 200)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 180)) + shrinkVertically(
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Top,
                    ),
                ) {
                    val (bannerText, bannerIsError) = bannerSnapshot
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (bannerIsError) cs.errorContainer else cs.primaryContainer,
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                            ) {
                                Text(
                                    text = bannerText,
                                    color = if (bannerIsError) cs.onErrorContainer else cs.onPrimaryContainer,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = onDismissFeedback,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = res.getString(R.string.cd_dismiss),
                                        tint = if (bannerIsError) cs.onErrorContainer else cs.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.pairedPc != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    PcStatusCard(
                        res = res,
                        state = state,
                        pc = state.pairedPc,
                        onRefreshStatus = onRefreshStatus,
                    )
                }
            }

            if (state.pairedPc != null) {
                HeroUnlockCard(
                    res = res,
                    state = state,
                    onUnlockClick = onUnlockClick,
                    onLockClick = onLockClick,
                    onRefreshStatus = onRefreshStatus,
                )
            } else {
                PairingView(
                    res = res,
                    state = state,
                    onScanLan = onScanLan,
                    onSelectDiscoveredPc = onSelectDiscoveredPc,
                    onHostInputChanged = onHostInputChanged,
                    onPortInputChanged = onPortInputChanged,
                    onPairingCodeChanged = onPairingCodeChanged,
                    onStartPair = onStartPair,
                )
            }
        }
    }
}

private class ScallopedShape(
    private val petals: Int = 12,
    private val amplitude: Float = 0.068f,
    private val phaseRadians: Float = 0f,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val maxRadius = minOf(cx, cy)
        val baseRadius = maxRadius / (1f + amplitude)
        val steps = 360
        val path = Path()
        for (i in 0 until steps) {
            val theta = (2.0 * Math.PI * i) / steps
            val r = baseRadius * (1f + amplitude * cos(petals * theta + phaseRadians).toFloat())
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

@Composable
private fun PcStatusCard(
    res: Resources,
    state: MainUiState,
    pc: PairedPcInfo,
    onRefreshStatus: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val palette = LocalBioPalette.current
    val locked = state.pcStatus?.locked == true

    val badgeBg: Color
    val badgeFg: Color
    val badgeIcon: androidx.compose.ui.graphics.vector.ImageVector
    val badgeText: String

    when {
        state.isRefreshing -> {
            badgeBg = cs.surfaceContainerHigh
            badgeFg = cs.onSurfaceVariant
            badgeIcon = Icons.Rounded.Refresh
            badgeText = res.getString(R.string.status_checking)
        }
        state.wifiState == WifiState.WIFI_DISABLED -> {
            badgeBg = cs.surfaceContainerHigh
            badgeFg = cs.onSurfaceVariant
            badgeIcon = Icons.Rounded.WifiOff
            badgeText = res.getString(R.string.status_wifi_off)
        }
        state.wifiState == WifiState.NOT_CONNECTED_TO_WIFI -> {
            badgeBg = cs.surfaceContainerHigh
            badgeFg = cs.onSurfaceVariant
            badgeIcon = Icons.Rounded.WifiOff
            badgeText = res.getString(R.string.status_not_wifi)
        }
        !state.pcOnline -> {
            badgeBg = cs.surfaceContainerHigh
            badgeFg = cs.onSurfaceVariant
            badgeIcon = Icons.Rounded.WifiOff
            badgeText = res.getString(R.string.status_offline)
        }
        locked -> {
            badgeBg = palette.lockedBadgeBg
            badgeFg = palette.lockedBadgeFg
            badgeIcon = Icons.Rounded.Lock
            badgeText = res.getString(R.string.status_locked)
        }
        else -> {
            badgeBg = palette.unlockedBadgeBg
            badgeFg = palette.unlockedBadgeFg
            badgeIcon = Icons.Rounded.LockOpen
            badgeText = res.getString(R.string.status_unlocked)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Subtle organic corner wash echoing the 12-petal Material 3 scalloped motif
            val washColor = if (state.pcOnline) {
                palette.cardAccentWash
            } else {
                cs.onSurfaceVariant.copy(alpha = if (palette.isDark) 0.06f else 0.05f)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 28.dp, y = (-28).dp)
                    .size(138.dp)
                    .clip(ScallopedShape(petals = 12, amplitude = 0.068f))
                    .background(washColor),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Computer,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = res.getString(R.string.label_status_header),
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(badgeBg)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = badgeText,
                                color = badgeFg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    Surface(
                        color = cs.surfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !state.isRefreshing, onClick = onRefreshStatus),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (state.isRefreshing) {
                                CircularProgressIndicator(
                                    color = cs.primary,
                                    strokeWidth = 2.2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = res.getString(R.string.cd_refresh),
                                    tint = if (state.pcOnline) cs.primary else cs.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    text = pc.pcName,
                    color = cs.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )

                val metaPillBg = if (palette.isDark) Color(0xFF1A2025) else Color(0xFFF6F8FA)
                val metaPillFg = cs.onSurfaceVariant.copy(alpha = 0.72f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = metaPillBg,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = res.getString(R.string.pill_ip, pc.host),
                            color = metaPillFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    Surface(
                        color = metaPillBg,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = res.getString(R.string.pill_port, pc.port),
                            color = metaPillFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                if (state.pcOnline && state.pcStatus != null) {
                    if (!state.pcStatus.cpInstalled) {
                        Text(
                            text = res.getString(R.string.hint_cp_not_installed),
                            color = palette.warningText,
                            fontSize = 12.sp,
                        )
                    } else if (!state.pcStatus.hasPassword) {
                        Text(
                            text = res.getString(R.string.hint_no_password),
                            color = palette.warningText,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineMonitorIcon(
    tint: Color,
    cutoutColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(64.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 3.dp.toPx()
            val monW = 46.dp.toPx()
            val monH = 33.dp.toPx()
            val left = (size.width - monW) / 2f
            val top = 11.dp.toPx()
            drawRoundRect(
                color = tint,
                topLeft = Offset(left, top),
                size = Size(monW, monH),
                cornerRadius = CornerRadius(5.5.dp.toPx(), 5.5.dp.toPx()),
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val cx = size.width / 2f
            val standBottom = 51.5.dp.toPx()
            drawLine(
                color = tint,
                start = Offset(cx, top + monH),
                end = Offset(cx, standBottom),
                strokeWidth = strokePx,
            )
            drawLine(
                color = tint,
                start = Offset(cx - 10.dp.toPx(), standBottom),
                end = Offset(cx + 10.dp.toPx(), standBottom),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )

            val badgeCenter = Offset(left + monW - 2.dp.toPx(), top + 2.dp.toPx())
            drawCircle(
                color = cutoutColor,
                radius = 10.5.dp.toPx(),
                center = badgeCenter,
            )
            drawCircle(
                color = tint,
                radius = 8.5.dp.toPx(),
                center = badgeCenter,
            )
            drawLine(
                color = cutoutColor,
                start = Offset(badgeCenter.x, badgeCenter.y - 4.2.dp.toPx()),
                end = Offset(badgeCenter.x, badgeCenter.y + 0.8.dp.toPx()),
                strokeWidth = 2.1.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = cutoutColor,
                radius = 1.2.dp.toPx(),
                center = Offset(badgeCenter.x, badgeCenter.y + 4.1.dp.toPx()),
            )
        }
        Icon(
            imageVector = Icons.Rounded.WifiOff,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(20.dp)
                .offset(y = (-4.5).dp),
        )
    }
}

@Composable
private fun HeroUnlockCard(
    res: Resources,
    state: MainUiState,
    onUnlockClick: () -> Unit,
    onLockClick: () -> Unit,
    onRefreshStatus: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val palette = LocalBioPalette.current
    val isUnlockedOnline = state.pcOnline && state.pcStatus?.locked == false

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(30.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 38.dp, horizontal = 22.dp),
        ) {
            if (state.pcOnline) {
                val actionTitle = res.getString(
                    if (isUnlockedOnline) R.string.btn_hero_lock_title else R.string.btn_fingerprint_unlock,
                )
                val actionSubtitle = res.getString(
                    if (isUnlockedOnline) R.string.btn_hero_lock_subtitle else R.string.btn_fingerprint_subtitle,
                )
                val actionIcon = if (isUnlockedOnline) Icons.Rounded.Lock else Icons.Rounded.Fingerprint
                val actionIconSize = if (isUnlockedOnline) 56.dp else 64.dp

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(204.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(204.dp)
                            .clip(
                                ScallopedShape(
                                    petals = 12,
                                    amplitude = 0.062f,
                                    phaseRadians = (Math.PI / 12.0).toFloat(),
                                ),
                            )
                            .background(cs.primary.copy(alpha = if (palette.isDark) 0.08f else 0.065f)),
                    )
                    Box(
                        modifier = Modifier
                            .size(168.dp)
                            .clip(ScallopedShape(petals = 12, amplitude = 0.068f))
                            .background(cs.primary.copy(alpha = if (palette.isDark) 0.17f else 0.14f)),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(134.dp)
                            .clip(ScallopedShape(petals = 12, amplitude = 0.068f))
                            .background(cs.primary)
                            .clickable(enabled = !state.isBusy) {
                                if (isUnlockedOnline) onLockClick() else onUnlockClick()
                            },
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(color = cs.onPrimary, strokeWidth = 3.dp)
                        } else {
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = actionTitle,
                                tint = cs.onPrimary,
                                modifier = Modifier.size(actionIconSize),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = actionTitle,
                    color = cs.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = actionSubtitle,
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
            } else {
                val outerAuraBg = Color(0xFF94A3B8).copy(alpha = if (palette.isDark) 0.05f else 0.07f)
                val midHaloBg = Color(0xFF94A3B8).copy(alpha = if (palette.isDark) 0.10f else 0.14f)
                val coreBadgeBg = if (palette.isDark) Color(0xFF21282F) else Color(0xFFE8EDF2)
                val offlineFg = if (palette.isDark) Color(0xFF8B9BB0) else Color(0xFF64748B)

                val offlineTitle = res.getString(
                    if (state.isRefreshing) R.string.hero_connecting_title else R.string.hero_offline_title,
                )
                val offlineSubtitle = when {
                    state.isRefreshing -> res.getString(R.string.hero_connecting_subtitle)
                    state.wifiState == WifiState.WIFI_DISABLED -> res.getString(R.string.hero_offline_sub_wifi_off)
                    state.wifiState == WifiState.NOT_CONNECTED_TO_WIFI -> res.getString(R.string.hero_offline_sub_not_wifi)
                    state.offlineUnpaired -> res.getString(R.string.hero_offline_sub_unpaired)
                    else -> res.getString(R.string.hero_offline_sub_unreachable)
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(204.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(204.dp)
                            .clip(
                                ScallopedShape(
                                    petals = 12,
                                    amplitude = 0.062f,
                                    phaseRadians = (Math.PI / 12.0).toFloat(),
                                ),
                            )
                            .background(outerAuraBg),
                    )
                    Box(
                        modifier = Modifier
                            .size(168.dp)
                            .clip(ScallopedShape(petals = 12, amplitude = 0.068f))
                            .background(midHaloBg),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(134.dp)
                            .clip(ScallopedShape(petals = 12, amplitude = 0.068f))
                            .background(coreBadgeBg)
                            .clickable(enabled = !state.isRefreshing && !state.isBusy) {
                                onRefreshStatus()
                            },
                    ) {
                        if (state.isRefreshing || state.isBusy) {
                            CircularProgressIndicator(
                                color = offlineFg,
                                strokeWidth = 2.8.dp,
                                modifier = Modifier.size(38.dp),
                            )
                        } else {
                            OfflineMonitorIcon(
                                tint = offlineFg,
                                cutoutColor = coreBadgeBg,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = offlineTitle,
                    color = cs.onSurface.copy(alpha = 0.85f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = offlineSubtitle,
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Surface(
                    color = if (palette.isDark) Color(0xFF1B2228) else Color(0xFFF5F7F9),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = !state.isRefreshing && !state.isBusy) { onRefreshStatus() },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = offlineFg,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = res.getString(
                                if (state.isRefreshing) R.string.btn_retrying_connection else R.string.btn_retry_connection,
                            ),
                            color = cs.onSurface.copy(alpha = 0.82f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingView(
    res: Resources,
    state: MainUiState,
    onScanLan: () -> Unit,
    onSelectDiscoveredPc: (DiscoveredPc) -> Unit,
    onHostInputChanged: (String) -> Unit,
    onPortInputChanged: (String) -> Unit,
    onPairingCodeChanged: (String) -> Unit,
    onStartPair: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = res.getString(R.string.pair_step1_title),
                color = cs.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Button(
                onClick = onScanLan,
                enabled = !state.isScanning,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                if (state.isScanning) {
                    CircularProgressIndicator(
                        color = cs.onPrimary,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isScanning) res.getString(R.string.pair_scanning_btn) else res.getString(R.string.pair_scan_btn),
                )
            }

            for (pc in state.discoveredPcs) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = cs.surfaceContainerHigh),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDiscoveredPc(pc) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pc.pcName, color = cs.onSurface, fontWeight = FontWeight.SemiBold)
                            Text("${pc.ip}:${pc.port}", color = cs.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Text(
                            text = if (pc.pairingActive) res.getString(R.string.pair_status_ready) else res.getString(R.string.pair_status_select),
                            color = cs.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.hostInput,
                    onValueChange = onHostInputChanged,
                    label = { Text(res.getString(R.string.label_pc_ip)) },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = state.portInput,
                    onValueChange = onPortInputChanged,
                    label = { Text(res.getString(R.string.label_port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = res.getString(R.string.pair_step2_title),
                color = cs.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = state.pairingCodeInput,
                onValueChange = onPairingCodeChanged,
                label = { Text(res.getString(R.string.label_pairing_code)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onStartPair,
                enabled = !state.isBusy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(res.getString(R.string.pair_submit_btn), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
