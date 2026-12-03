package cn.biounlock.app.data

import android.content.Context
import java.util.UUID

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class ThemeColor(val key: String) {
    DYNAMIC("dynamic"),
    EMERALD("emerald"),
    BLUE("blue"),
    VIOLET("violet"),
    ROSE("rose"),
    AMBER("amber"),
    SLATE("slate");

    companion object {
        fun fromKey(key: String?): ThemeColor =
            entries.firstOrNull { it.key == key } ?: EMERALD
    }
}

enum class AppLanguage(val key: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    companion object {
        fun fromKey(key: String?): AppLanguage =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

data class PairedPcInfo(
    val pcId: String,
    val pcName: String,
    val host: String,
    val port: Int,
)

class BioUnlockPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("biounlock_prefs", Context.MODE_PRIVATE)

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) {
            return existing
        }
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getPairedPc(): PairedPcInfo? {
        val pcId = prefs.getString(KEY_PC_ID, null) ?: return null
        val host = prefs.getString(KEY_PC_HOST, null) ?: return null
        if (pcId.isBlank() || host.isBlank()) return null
        return PairedPcInfo(
            pcId = pcId,
            pcName = prefs.getString(KEY_PC_NAME, "Windows PC") ?: "Windows PC",
            host = host,
            port = prefs.getInt(KEY_PC_PORT, 47891),
        )
    }

    fun savePairedPc(info: PairedPcInfo) {
        prefs.edit()
            .putString(KEY_PC_ID, info.pcId)
            .putString(KEY_PC_NAME, info.pcName)
            .putString(KEY_PC_HOST, info.host)
            .putInt(KEY_PC_PORT, info.port)
            .apply()
    }

    fun clearPairedPc() {
        prefs.edit()
            .remove(KEY_PC_ID)
            .remove(KEY_PC_NAME)
            .remove(KEY_PC_HOST)
            .remove(KEY_PC_PORT)
            .apply()
    }

    fun getAutoPromptBiometric(): Boolean =
        prefs.getBoolean(KEY_AUTO_PROMPT, true)

    fun setAutoPromptBiometric(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PROMPT, enabled).apply()
    }

    fun getThemeMode(): ThemeMode =
        ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.key))

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
    }

    fun getThemeColor(): ThemeColor =
        ThemeColor.fromKey(prefs.getString(KEY_THEME_COLOR, ThemeColor.EMERALD.key))

    fun setThemeColor(color: ThemeColor) {
        prefs.edit().putString(KEY_THEME_COLOR, color.key).apply()
    }

    fun getAppLanguage(): AppLanguage =
        AppLanguage.fromKey(prefs.getString(KEY_APP_LANGUAGE, AppLanguage.SYSTEM.key))

    fun setAppLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_APP_LANGUAGE, language.key).apply()
    }

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_PC_ID = "pc_id"
        private const val KEY_PC_NAME = "pc_name"
        private const val KEY_PC_HOST = "pc_host"
        private const val KEY_PC_PORT = "pc_port"
        private const val KEY_AUTO_PROMPT = "auto_prompt_biometric"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_COLOR = "theme_color"
        private const val KEY_APP_LANGUAGE = "app_language"
    }
}
