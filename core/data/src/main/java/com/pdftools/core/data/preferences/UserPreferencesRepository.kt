package com.pdftools.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolViewMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "pdf_tools_preferences"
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
  val reduceMotion: Boolean = false,
  val useSystemFont: Boolean = true,
  val hasCompletedOnboarding: Boolean = false,
  val invoiceAppLockEnabled: Boolean = false,
)

@Singleton
class UserPreferencesRepository @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val json = Json { ignoreUnknownKeys = true }

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val VIEW_MODE = stringPreferencesKey("view_mode")
    val LANGUAGE = stringPreferencesKey("language")
    val FAVORITES = stringSetPreferencesKey("favorites")
    val USAGE_COUNTS_JSON = stringPreferencesKey("usage_counts_json")
    val SERVER_BASE_URL = stringPreferencesKey("server_base_url")
    val AUTO_DELETE_TEMP = booleanPreferencesKey("auto_delete_temp_files")
    val ANALYTICS_OPT_IN = booleanPreferencesKey("analytics_opt_in")
    val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    val USE_SYSTEM_FONT = booleanPreferencesKey("use_system_font")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val INVOICE_APP_LOCK = booleanPreferencesKey("invoice_app_lock")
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
        reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false,
        useSystemFont = prefs[Keys.USE_SYSTEM_FONT] ?: true,
        hasCompletedOnboarding = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        invoiceAppLockEnabled = prefs[Keys.INVOICE_APP_LOCK] ?: false,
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

  suspend fun setReduceMotion(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.REDUCE_MOTION] = enabled }
  }

  suspend fun setUseSystemFont(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.USE_SYSTEM_FONT] = enabled }
  }

  suspend fun setOnboardingCompleted(completed: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
  }

  suspend fun setInvoiceAppLockEnabled(enabled: Boolean) {
    context.userPreferencesDataStore.edit { it[Keys.INVOICE_APP_LOCK] = enabled }
  }
}
