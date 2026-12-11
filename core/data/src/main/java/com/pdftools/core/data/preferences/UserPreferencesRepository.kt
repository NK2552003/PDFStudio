package com.pdftools.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolViewMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "pdf_tools_preferences"
)

@Serializable
data class FullAppBackupBundle(
  val schemaVersion: Int = 1,
  val exportedAtMillis: Long = System.currentTimeMillis(),
  val themeMode: String = ThemeMode.DARK.name,
  val viewMode: String = ToolViewMode.LARGE_GRID.name,
  val languageTag: String = AppLanguage.ENGLISH.tag,
  val favoriteToolIds: List<String> = emptyList(),
  val usageCounts: Map<String, Int> = emptyMap(),
  val serverBaseUrl: String = "",
  val autoDeleteTempFiles: Boolean = true,
  val reduceMotion: Boolean = false,
  val useSystemFont: Boolean = true,
  val showDockBar: Boolean = true,
  val defaultPageSize: String = "A4",
  val defaultImageQuality: Int = 85,
  val keepOriginalDates: Boolean = false,
  val maxParallelJobs: Int = 2,
  val batterySaverMode: Boolean = false,
  val defaultOcrLanguage: String = "eng",
  val defaultOcrEngine: String = "ML_KIT",
  val crashReportsOptIn: Boolean = false,
  val appLockEnabled: Boolean = false,
  val invoiceAppLockEnabled: Boolean = false,
  val appLockTimeoutSeconds: Int = 60,
  val notificationsEnabled: Boolean = true,
  val invoicesBackupJson: String? = null,
)

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.DARK,
  val viewMode: ToolViewMode = ToolViewMode.LARGE_GRID,
  val language: AppLanguage = AppLanguage.ENGLISH,
  val favorites: Set<String> = emptySet(),
  val usageCounts: Map<String, Int> = emptyMap(),
  val serverBaseUrl: String = "",
  val autoDeleteTempFiles: Boolean = true,
  val analyticsOptIn: Boolean = false,
  val crashReportsOptIn: Boolean = false,
  val reduceMotion: Boolean = false,
  val useSystemFont: Boolean = true,
  val showDockBar: Boolean = true,
  val hasCompletedOnboarding: Boolean = false,
  val appLockEnabled: Boolean = false,
  val invoiceAppLockEnabled: Boolean = false,
  val appLockTimeoutSeconds: Int = 60,
  val defaultOutputFolderUri: String = "",
  val defaultOutputFolderLabel: String = "",
  val defaultPageSize: String = "A4",
  val defaultImageQuality: Int = 85,
  val keepOriginalDates: Boolean = false,
  val maxParallelJobs: Int = 2,
  val batterySaverMode: Boolean = false,
  val defaultOcrLanguage: String = "eng",
  val defaultOcrEngine: String = "ML_KIT",
  val notificationsEnabled: Boolean = true,
  val serverAskBeforeSending: Boolean = true,
  val serverConsentedHosts: Set<String> = emptySet(),
  val serverCertPinSha256: String = "",
  val serverWaitForWifiOver20Mb: Boolean = true,
  val disabledToolIds: Set<String> = emptySet(),
)

@Singleton
class UserPreferencesRepository @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val json = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
  }

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val VIEW_MODE = stringPreferencesKey("view_mode")
    val LANGUAGE = stringPreferencesKey("language")
    val FAVORITES = stringSetPreferencesKey("favorites")
    val USAGE_COUNTS_JSON = stringPreferencesKey("usage_counts_json")
    val SERVER_BASE_URL = stringPreferencesKey("server_base_url")
    val AUTO_DELETE_TEMP = booleanPreferencesKey("auto_delete_temp_files")
    val ANALYTICS_OPT_IN = booleanPreferencesKey("analytics_opt_in")
    val CRASH_REPORTS_OPT_IN = booleanPreferencesKey("crash_reports_opt_in")
    val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    val USE_SYSTEM_FONT = booleanPreferencesKey("use_system_font")
    val SHOW_DOCK_BAR = booleanPreferencesKey("show_dock_bar")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
    val INVOICE_APP_LOCK = booleanPreferencesKey("invoice_app_lock")
    val APP_LOCK_TIMEOUT_SECONDS = intPreferencesKey("app_lock_timeout_seconds")
    val DEFAULT_OUTPUT_FOLDER_URI = stringPreferencesKey("default_output_folder_uri")
    val DEFAULT_OUTPUT_FOLDER_LABEL = stringPreferencesKey("default_output_folder_label")
    val DEFAULT_PAGE_SIZE = stringPreferencesKey("default_page_size")
    val DEFAULT_IMAGE_QUALITY = intPreferencesKey("default_image_quality")
    val KEEP_ORIGINAL_DATES = booleanPreferencesKey("keep_original_dates")
    val MAX_PARALLEL_JOBS = intPreferencesKey("max_parallel_jobs")
    val BATTERY_SAVER_MODE = booleanPreferencesKey("battery_saver_mode")
    val DEFAULT_OCR_LANGUAGE = stringPreferencesKey("default_ocr_language")
    val DEFAULT_OCR_ENGINE = stringPreferencesKey("default_ocr_engine")
    val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
    val SERVER_ASK_BEFORE_SENDING = booleanPreferencesKey("server_ask_before_sending")
    val SERVER_CONSENTED_HOSTS = stringSetPreferencesKey("server_consented_hosts")
    val SERVER_CERT_PIN_SHA256 = stringPreferencesKey("server_cert_pin_sha256")
    val SERVER_WAIT_FOR_WIFI_20MB = booleanPreferencesKey("server_wait_for_wifi_20mb")
    val DISABLED_TOOL_IDS = stringSetPreferencesKey("disabled_tool_ids")
  }

  val preferencesFlow: Flow<UserPreferences> =
    context.userPreferencesDataStore.data.map { prefs ->
      val theme =
        prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
          ?: ThemeMode.DARK
      val view =
        prefs[Keys.VIEW_MODE]?.let { runCatching { ToolViewMode.valueOf(it) }.getOrNull() }
          ?: ToolViewMode.LARGE_GRID
      val lang =
        prefs[Keys.LANGUAGE]?.let { tag ->
          AppLanguage.entries.firstOrNull { it.tag == tag }
        } ?: AppLanguage.ENGLISH
      val favorites = prefs[Keys.FAVORITES] ?: emptySet()
      val usageMap =
        prefs[Keys.USAGE_COUNTS_JSON]?.let { raw ->
          runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull()
        } ?: emptyMap()

      UserPreferences(
        themeMode = theme,
        viewMode = view,
        language = lang,
        favorites = favorites,
        usageCounts = usageMap,
        serverBaseUrl = prefs[Keys.SERVER_BASE_URL] ?: "",
        autoDeleteTempFiles = prefs[Keys.AUTO_DELETE_TEMP] ?: true,
        analyticsOptIn = prefs[Keys.ANALYTICS_OPT_IN] ?: false,
        crashReportsOptIn = prefs[Keys.CRASH_REPORTS_OPT_IN] ?: false,
        reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false,
        useSystemFont = prefs[Keys.USE_SYSTEM_FONT] ?: true,
        showDockBar = prefs[Keys.SHOW_DOCK_BAR] ?: true,
        hasCompletedOnboarding = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
        invoiceAppLockEnabled = prefs[Keys.INVOICE_APP_LOCK] ?: false,
        appLockTimeoutSeconds = prefs[Keys.APP_LOCK_TIMEOUT_SECONDS] ?: 60,
        defaultOutputFolderUri = prefs[Keys.DEFAULT_OUTPUT_FOLDER_URI] ?: "",
        defaultOutputFolderLabel = prefs[Keys.DEFAULT_OUTPUT_FOLDER_LABEL] ?: "",
        defaultPageSize = prefs[Keys.DEFAULT_PAGE_SIZE] ?: "A4",
        defaultImageQuality = prefs[Keys.DEFAULT_IMAGE_QUALITY] ?: 85,
        keepOriginalDates = prefs[Keys.KEEP_ORIGINAL_DATES] ?: false,
        maxParallelJobs = prefs[Keys.MAX_PARALLEL_JOBS] ?: 2,
        batterySaverMode = prefs[Keys.BATTERY_SAVER_MODE] ?: false,
        defaultOcrLanguage = prefs[Keys.DEFAULT_OCR_LANGUAGE] ?: "eng",
        defaultOcrEngine = prefs[Keys.DEFAULT_OCR_ENGINE] ?: "ML_KIT",
        notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
        serverAskBeforeSending = prefs[Keys.SERVER_ASK_BEFORE_SENDING] ?: true,
        serverConsentedHosts = prefs[Keys.SERVER_CONSENTED_HOSTS] ?: emptySet(),
        serverCertPinSha256 = prefs[Keys.SERVER_CERT_PIN_SHA256] ?: "",
        serverWaitForWifiOver20Mb = prefs[Keys.SERVER_WAIT_FOR_WIFI_20MB] ?: true,
        disabledToolIds = prefs[Keys.DISABLED_TOOL_IDS] ?: emptySet(),
      )
    }

  suspend fun setThemeMode(mode: ThemeMode) {
    context.userPreferencesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun cycleThemeMode(current: ThemeMode) {
    val next =
      when (current) {
        ThemeMode.DARK -> ThemeMode.LIGHT
        ThemeMode.LIGHT -> ThemeMode.SYSTEM
        ThemeMode.SYSTEM -> ThemeMode.DARK
      }
    setThemeMode(next)
  }

  suspend fun setViewMode(mode: ToolViewMode) {
    context.userPreferencesDataStore.edit { it[Keys.VIEW_MODE] = mode.name }
  }

  suspend fun setLanguage(language: AppLanguage) {
    context.userPreferencesDataStore.edit { it[Keys.LANGUAGE] = language.tag }
  }

  suspend fun toggleFavorite(toolId: String) {
    context.userPreferencesDataStore.edit { prefs ->
      val current = prefs[Keys.FAVORITES]?.toMutableSet() ?: mutableSetOf()
      if (!current.add(toolId)) {
        current.remove(toolId)
      }
      prefs[Keys.FAVORITES] = current
    }
  }

  suspend fun recordToolUsage(toolId: String) {
    context.userPreferencesDataStore.edit { prefs ->
      val current =
        prefs[Keys.USAGE_COUNTS_JSON]?.let { raw ->
          runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull()
        }?.toMutableMap() ?: mutableMapOf()
      current[toolId] = (current[toolId] ?: 0) + 1
      prefs[Keys.USAGE_COUNTS_JSON] = json.encodeToString(current)
    }
  }

  suspend fun setServerBaseUrl(url: String) {
    context.userPreferencesDataStore.edit { it[Keys.SERVER_BASE_URL] = url.trim() }
  }

  suspend fun setAutoDeleteTempFiles(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.AUTO_DELETE_TEMP] = enabled }
  }

  suspend fun setAnalyticsOptIn(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.ANALYTICS_OPT_IN] = enabled }
  }

  suspend fun setCrashReportsOptIn(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.CRASH_REPORTS_OPT_IN] = enabled }
  }

  suspend fun setReduceMotion(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.REDUCE_MOTION] = enabled }
  }

  suspend fun setUseSystemFont(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.USE_SYSTEM_FONT] = enabled }
  }

  suspend fun setShowDockBar(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.SHOW_DOCK_BAR] = enabled }
  }

  suspend fun setOnboardingCompleted(completed: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
  }

  suspend fun setAppLockEnabled(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
  }

  suspend fun setInvoiceAppLockEnabled(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.INVOICE_APP_LOCK] = enabled }
  }

  suspend fun setAppLockTimeoutSeconds(seconds: Int) {
    context.userPreferencesDataStore.edit {
      it[Keys.APP_LOCK_TIMEOUT_SECONDS] = seconds.coerceIn(0, 3600)
    }
  }

  suspend fun setDefaultOutputFolder(uriString: String, label: String) {
    context.userPreferencesDataStore.edit {
      it[Keys.DEFAULT_OUTPUT_FOLDER_URI] = uriString
      it[Keys.DEFAULT_OUTPUT_FOLDER_LABEL] = label
    }
  }

  suspend fun setDefaultPageSize(pageSize: String) {
    context.userPreferencesDataStore.edit { it[Keys.DEFAULT_PAGE_SIZE] = pageSize }
  }

  suspend fun setDefaultImageQuality(quality: Int) {
    context.userPreferencesDataStore.edit { it[Keys.DEFAULT_IMAGE_QUALITY] = quality.coerceIn(30, 100) }
  }

  suspend fun setKeepOriginalDates(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.KEEP_ORIGINAL_DATES] = enabled }
  }

  suspend fun setMaxParallelJobs(maxJobs: Int) {
    context.userPreferencesDataStore.edit { it[Keys.MAX_PARALLEL_JOBS] = maxJobs.coerceIn(1, 4) }
  }

  suspend fun setBatterySaverMode(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.BATTERY_SAVER_MODE] = enabled }
  }

  suspend fun setDefaultOcrLanguage(langCode: String) {
    context.userPreferencesDataStore.edit { it[Keys.DEFAULT_OCR_LANGUAGE] = langCode }
  }

  suspend fun setDefaultOcrEngine(engine: String) {
    context.userPreferencesDataStore.edit { it[Keys.DEFAULT_OCR_ENGINE] = engine }
  }

  suspend fun setNotificationsEnabled(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
  }

  suspend fun setServerAskBeforeSending(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.SERVER_ASK_BEFORE_SENDING] = enabled }
  }

  suspend fun addConsentedServerHost(host: String) {
    val norm = host.trim().lowercase()
    if (norm.isBlank()) return
    context.userPreferencesDataStore.edit { prefs ->
      val current = prefs[Keys.SERVER_CONSENTED_HOSTS]?.toMutableSet() ?: mutableSetOf()
      current.add(norm)
      prefs[Keys.SERVER_CONSENTED_HOSTS] = current
    }
  }

  suspend fun clearConsentedServerHosts() {
    context.userPreferencesDataStore.edit { it[Keys.SERVER_CONSENTED_HOSTS] = emptySet() }
  }

  suspend fun setServerCertPinSha256(pin: String) {
    context.userPreferencesDataStore.edit { it[Keys.SERVER_CERT_PIN_SHA256] = pin.trim() }
  }

  suspend fun setServerWaitForWifiOver20Mb(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.SERVER_WAIT_FOR_WIFI_20MB] = enabled }
  }

  suspend fun setToolDisabled(toolId: String, disabled: Boolean) {
    context.userPreferencesDataStore.edit { prefs ->
      val current = prefs[Keys.DISABLED_TOOL_IDS]?.toMutableSet() ?: mutableSetOf()
      if (disabled) current.add(toolId) else current.remove(toolId)
      prefs[Keys.DISABLED_TOOL_IDS] = current
    }
  }

  suspend fun exportSettingsBackupJson(invoicesBackupJson: String? = null): String {
    val current = preferencesFlow.first()
    val bundle = FullAppBackupBundle(
      themeMode = current.themeMode.name,
      viewMode = current.viewMode.name,
      languageTag = current.language.tag,
      favoriteToolIds = current.favorites.sorted(),
      usageCounts = current.usageCounts,
      serverBaseUrl = current.serverBaseUrl,
      autoDeleteTempFiles = current.autoDeleteTempFiles,
      reduceMotion = current.reduceMotion,
      useSystemFont = current.useSystemFont,
      showDockBar = current.showDockBar,
      defaultPageSize = current.defaultPageSize,
      defaultImageQuality = current.defaultImageQuality,
      keepOriginalDates = current.keepOriginalDates,
      maxParallelJobs = current.maxParallelJobs,
      batterySaverMode = current.batterySaverMode,
      defaultOcrLanguage = current.defaultOcrLanguage,
      defaultOcrEngine = current.defaultOcrEngine,
      crashReportsOptIn = current.crashReportsOptIn,
      appLockEnabled = current.appLockEnabled,
      invoiceAppLockEnabled = current.invoiceAppLockEnabled,
      appLockTimeoutSeconds = current.appLockTimeoutSeconds,
      notificationsEnabled = current.notificationsEnabled,
      invoicesBackupJson = invoicesBackupJson,
    )
    return json.encodeToString(bundle)
  }

  suspend fun importSettingsBackupJson(rawJson: String): FullAppBackupBundle {
    val bundle = json.decodeFromString<FullAppBackupBundle>(rawJson)
    context.userPreferencesDataStore.edit { prefs ->
      prefs[Keys.THEME_MODE] =
        runCatching { ThemeMode.valueOf(bundle.themeMode).name }.getOrDefault(ThemeMode.DARK.name)
      prefs[Keys.VIEW_MODE] =
        runCatching { ToolViewMode.valueOf(bundle.viewMode).name }.getOrDefault(ToolViewMode.LARGE_GRID.name)
      prefs[Keys.LANGUAGE] =
        AppLanguage.entries.firstOrNull { it.tag == bundle.languageTag }?.tag ?: AppLanguage.ENGLISH.tag
      prefs[Keys.FAVORITES] = bundle.favoriteToolIds.toSet()
      prefs[Keys.USAGE_COUNTS_JSON] = json.encodeToString(bundle.usageCounts)
      prefs[Keys.SERVER_BASE_URL] = bundle.serverBaseUrl.trim()
      prefs[Keys.AUTO_DELETE_TEMP] = bundle.autoDeleteTempFiles
      prefs[Keys.REDUCE_MOTION] = bundle.reduceMotion
      prefs[Keys.USE_SYSTEM_FONT] = bundle.useSystemFont
      prefs[Keys.SHOW_DOCK_BAR] = bundle.showDockBar
      prefs[Keys.DEFAULT_PAGE_SIZE] = bundle.defaultPageSize
      prefs[Keys.DEFAULT_IMAGE_QUALITY] = bundle.defaultImageQuality.coerceIn(30, 100)
      prefs[Keys.KEEP_ORIGINAL_DATES] = bundle.keepOriginalDates
      prefs[Keys.MAX_PARALLEL_JOBS] = bundle.maxParallelJobs.coerceIn(1, 4)
      prefs[Keys.BATTERY_SAVER_MODE] = bundle.batterySaverMode
      prefs[Keys.DEFAULT_OCR_LANGUAGE] = bundle.defaultOcrLanguage
      prefs[Keys.DEFAULT_OCR_ENGINE] = bundle.defaultOcrEngine
      prefs[Keys.CRASH_REPORTS_OPT_IN] = bundle.crashReportsOptIn
      prefs[Keys.APP_LOCK_ENABLED] = bundle.appLockEnabled
      prefs[Keys.INVOICE_APP_LOCK] = bundle.invoiceAppLockEnabled
      prefs[Keys.APP_LOCK_TIMEOUT_SECONDS] = bundle.appLockTimeoutSeconds.coerceIn(0, 3600)
      prefs[Keys.NOTIFICATIONS_ENABLED] = bundle.notificationsEnabled
    }
    return bundle
  }
}
