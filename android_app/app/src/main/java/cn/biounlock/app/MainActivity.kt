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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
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
import cn.biounlock.app.ui.BioUnlockTheme
import cn.biounlock.app.ui.GuideBottomSheet
import cn.biounlock.app.ui.LocalBioPalette
import cn.biounlock.app.ui.SettingsScreen
import cn.biounlock.app.ui.getLocalizedResources
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class MainUiState(
    val pairedPc: PairedPcInfo? = null,
    val pcStatus: PcStatus? = null,
    val pcOnline: Boolean = false,
    val wifiState: WifiState = WifiState.CONNECTED,
    val isRefreshing: Boolean = false,
    val isBusy: Boolean = false,
    val autoPromptBiometric: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val showSettings: Boolean = false,
    val showGuideDialog: Boolean = false,
    val feedbackText: String = "",
    val feedbackIsError: Boolean = false,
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
                    val res = currentRes()
                    uiState = uiState.copy(
                        wifiState = currentWifi,
                        isRefreshing = false,
                        pcOnline = false,
                        pcStatus = null,
                        feedbackText = wifiMessage(res, currentWifi),
                        feedbackIsError = true,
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
            appLanguage = prefs.getAppLanguage(),
            wifiState = NetworkUtils.getWifiState(this),
            hostInput = paired?.host ?: "",
            portInput = (paired?.port ?: 47891).toString(),
        )

        setContent {
            val res = remember(uiState.appLanguage) {
                getLocalizedResources(this@MainActivity, uiState.appLanguage)
            }
            BioUnlockTheme(themeMode = uiState.themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    if (uiState.showSettings) {
                        BackHandler { uiState = uiState.copy(showSettings = false) }
                        SettingsScreen(
                            res = res,
                            themeMode = uiState.themeMode,
                            language = uiState.appLanguage,
                            pairedPc = uiState.pairedPc,
                            isBusy = uiState.isBusy,
                            hostInput = uiState.hostInput,
                            portInput = uiState.portInput,
                            onBack = { uiState = uiState.copy(showSettings = false) },
                            onSelectTheme = { mode ->
                                prefs.setThemeMode(mode)
                                uiState = uiState.copy(themeMode = mode)
                            },
                            onSelectLanguage = { lang ->
                                prefs.setAppLanguage(lang)
                                uiState = uiState.copy(appLanguage = lang, feedbackText = "", feedbackIsError = false)
                            },
                            onRediscoverIp = {
                                uiState = uiState.copy(showSettings = false)
                                rediscoverPairedPcHost()
                            },
                            onHostInputChanged = { uiState = uiState.copy(hostInput = it) },
                            onPortInputChanged = { uiState = uiState.copy(portInput = it) },
                            onSaveManualHost = { h, p -> updateManualHost(h, p) },
                            onConfirmUnpair = { unpairPc() },
                        )
                    } else {
                        BioUnlockHomeScreen(
                            res = res,
                            state = uiState,
                            onOpenGuide = { uiState = uiState.copy(showGuideDialog = true) },
                            onOpenSettings = { uiState = uiState.copy(showSettings = true) },
                            onDismissFeedback = { uiState = uiState.copy(feedbackText = "", feedbackIsError = false) },
                            onRefreshStatus = {
                                refreshPairedStatus(allowAutoPrompt = false, userInitiated = true, autoRediscoverOnFail = true)
                            },
                            onUnlockClick = { startFingerprintUnlock() },
                            onLockClick = { triggerRemoteLock() },
                            onToggleAutoPrompt = { enabled ->
                                prefs.setAutoPromptBiometric(enabled)
                                uiState = uiState.copy(autoPromptBiometric = enabled)
                            },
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

                    if (uiState.showGuideDialog) {
                        GuideBottomSheet(
                            res = res,
                            onDismiss = { uiState = uiState.copy(showGuideDialog = false) },
                        )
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
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            refreshSeq.incrementAndGet()
            uiState = uiState.copy(
                wifiState = wState,
                isRefreshing = false,
                pcOnline = false,
                pcStatus = null,
                feedbackText = wifiMessage(res, wState),
                feedbackIsError = true,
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
                        hostInput = updatedPc.host,
                        portInput = updatedPc.port.toString(),
                        feedbackText = newFeedback,
                        feedbackIsError = newIsError,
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
                        feedbackText = formatLanFailure(latestRes, activePc.host, activePc.port, failure),
                        feedbackIsError = true,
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
                feedbackText = wifiMessage(res, wState),
                feedbackIsError = true,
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
                    )
                    refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                } else {
                    uiState = uiState.copy(
                        isBusy = false,
                        feedbackText = latestRes.getString(R.string.msg_pc_rediscover_not_found, pc.pcName),
                        feedbackIsError = true,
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
            uiState = uiState.copy(wifiState = wState, feedbackText = wifiMessage(res, wState), feedbackIsError = true)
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
                                        )
                                        if (actionRes.ok) {
                                            confirmStatusAfterAction(activePc, expectedLocked = false)
                                        } else {
                                            refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                                        }
                                    }.onFailure { err ->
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
                        },
                        onError = { errMsg ->
                            uiState = uiState.copy(isBusy = false, feedbackText = errMsg, feedbackIsError = true)
                        },
                    )
                }.onFailure { err ->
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

    private fun triggerRemoteLock() {
        val pc = uiState.pairedPc ?: return
        if (uiState.isBusy) return
        val res = currentRes()
        val wState = NetworkUtils.getWifiState(this)
        if (wState != WifiState.CONNECTED) {
            uiState = uiState.copy(wifiState = wState, feedbackText = wifiMessage(res, wState), feedbackIsError = true)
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
                    )
                    if (actionRes.ok) {
                        confirmStatusAfterAction(pc, expectedLocked = true)
                    } else {
                        refreshPairedStatus(allowAutoPrompt = false, userInitiated = false, autoRediscoverOnFail = false)
                    }
                }.onFailure { err ->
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

    private fun unpairPc() {
        prefs.clearPairedPc()
        refreshSeq.incrementAndGet()
        val res = currentRes()
        uiState = uiState.copy(
            pairedPc = null,
            pcStatus = null,
            pcOnline = false,
            isRefreshing = false,
            showSettings = false,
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

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isBiometricPromptShowing = false
                    val unlockedSig = result.cryptoObject?.signature
                    if (unlockedSig != null) {
                        onSuccess(unlockedSig)
                    } else {
                        onError(currentRes().getString(R.string.bio_no_crypto_obj))
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isBiometricPromptShowing = false
                    val latestRes = currentRes()
                    val msg = when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> latestRes.getString(R.string.bio_canceled)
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
        val used = sizes.sum() + gapPx * (sizes.size - 1).coerceAtLeast(0)
        val extra = (totalSize - used).coerceAtLeast(0)
        val topExtra = (extra * 0.58f).toInt()
        val bottomExtra = extra - topExtra
        var y = 0
        for (i in sizes.indices) {
            if (i == 1 && sizes.size >= 3) {
                y += topExtra
            } else if (i == 2 && sizes.size >= 3) {
                y += bottomExtra
            }
            outPositions[i] = y
            y += sizes[i] + gapPx
        }
    }
}

@Composable
private fun BioUnlockHomeScreen(
    res: Resources,
    state: MainUiState,
    onOpenGuide: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissFeedback: () -> Unit,
    onRefreshStatus: () -> Unit,
    onUnlockClick: () -> Unit,
    onLockClick: () -> Unit,
    onToggleAutoPrompt: (Boolean) -> Unit,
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
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp),
            verticalArrangement = if (state.pairedPc != null) ThumbZoneArrangement else Arrangement.spacedBy(14.dp),
        ) {
            // Top Group: Header + Dismissible Banner + PC Status Card (when paired)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Header with comfortable top-bar touch targets
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = res.getString(R.string.app_name),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = cs.onBackground,
                        )
                        Text(
                            text = res.getString(R.string.app_subtitle),
                            fontSize = 12.sp,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(
                            onClick = onOpenGuide,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurfaceVariant,
                            ),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = res.getString(R.string.cd_help),
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onOpenSettings,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurfaceVariant,
                            ),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = res.getString(R.string.cd_settings),
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }

                // Dismissible feedback banner
                if (state.feedbackText.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (state.feedbackIsError) cs.errorContainer else cs.primaryContainer,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        ) {
                            Text(
                                text = state.feedbackText,
                                color = if (state.feedbackIsError) cs.onErrorContainer else cs.onPrimaryContainer,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onDismissFeedback,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = res.getString(R.string.cd_dismiss),
                                    tint = if (state.feedbackIsError) cs.onErrorContainer else cs.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                if (state.pairedPc != null) {
                    PcStatusCard(
                        res = res,
                        state = state,
                        pc = state.pairedPc,
                        onRefreshStatus = onRefreshStatus,
                    )
                }
            }

            if (state.pairedPc != null) {
                // Hero Fingerprint Unlock Action Card (sits naturally in one-handed thumb zone)
                HeroUnlockCard(
                    res = res,
                    state = state,
                    onUnlockClick = onUnlockClick,
                    onLockClick = onLockClick,
                )

                // Compact Auto-Prompt Setting Card at bottom
                AutoPromptCard(
                    res = res,
                    checked = state.autoPromptBiometric,
                    onToggleAutoPrompt = onToggleAutoPrompt,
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

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Rounded.Computer,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = pc.pcName,
                            color = cs.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${pc.host}:${pc.port}",
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshStatus,
                    enabled = !state.isRefreshing,
                    modifier = Modifier.size(44.dp),
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            color = cs.primary,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = res.getString(R.string.cd_refresh),
                            tint = cs.primary,
                        )
                    }
                }
            }

            val badgeBg: Color
            val badgeFg: Color
            val badgeIcon: androidx.compose.ui.graphics.vector.ImageVector
            val badgeText: String

            when {
                state.isRefreshing -> {
                    badgeBg = cs.surfaceVariant
                    badgeFg = cs.onSurfaceVariant
                    badgeIcon = Icons.Rounded.Refresh
                    badgeText = res.getString(R.string.status_checking)
                }
                state.wifiState == WifiState.WIFI_DISABLED -> {
                    badgeBg = cs.errorContainer
                    badgeFg = cs.onErrorContainer
                    badgeIcon = Icons.Rounded.WifiOff
                    badgeText = res.getString(R.string.status_wifi_off)
                }
                state.wifiState == WifiState.NOT_CONNECTED_TO_WIFI -> {
                    badgeBg = cs.errorContainer
                    badgeFg = cs.onErrorContainer
                    badgeIcon = Icons.Rounded.WifiOff
                    badgeText = res.getString(R.string.status_not_wifi)
                }
                !state.pcOnline -> {
                    badgeBg = cs.surfaceVariant
                    badgeFg = cs.onSurfaceVariant
                    badgeIcon = Icons.Rounded.Lock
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

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeBg)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = badgeText,
                    color = badgeFg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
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

@Composable
private fun HeroUnlockCard(
    res: Resources,
    state: MainUiState,
    onUnlockClick: () -> Unit,
    onLockClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val locked = state.pcStatus?.locked == true
    val isUnlockedOnline = state.pcOnline && !locked
    val showLockButton = !(state.pcOnline && locked)

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 26.dp, horizontal = 18.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(cs.primary)
                    .clickable(enabled = !state.isBusy) { onUnlockClick() },
            ) {
                if (state.isBusy) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = res.getString(R.string.btn_fingerprint_unlock),
                        tint = Color.White,
                        modifier = Modifier.size(66.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = res.getString(R.string.btn_fingerprint_unlock),
                color = cs.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = res.getString(R.string.btn_fingerprint_subtitle),
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )

            AnimatedVisibility(
                visible = showLockButton,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(20.dp))
                    FilledTonalButton(
                        onClick = onLockClick,
                        enabled = !state.isBusy && isUnlockedOnline,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isUnlockedOnline) cs.primaryContainer else cs.surfaceVariant,
                            contentColor = if (isUnlockedOnline) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            disabledContainerColor = cs.surfaceVariant,
                            disabledContentColor = cs.onSurfaceVariant,
                        ),
                        border = if (isUnlockedOnline) {
                            BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f))
                        } else {
                            null
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (isUnlockedOnline) 1f else 0.55f),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(res.getString(R.string.btn_remote_lock), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoPromptCard(
    res: Resources,
    checked: Boolean,
    onToggleAutoPrompt: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = res.getString(R.string.toggle_auto_prompt_title),
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = res.getString(R.string.toggle_auto_prompt_desc),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onToggleAutoPrompt,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = cs.primary,
                    checkedThumbColor = Color.White,
                ),
            )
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
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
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
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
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
                    shape = RoundedCornerShape(12.dp),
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
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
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
                shape = RoundedCornerShape(12.dp),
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
