package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

private object WayStoneDataStoreRegistry {
    private val instances = ConcurrentHashMap<String, DataStore<Preferences>>()

    fun get(context: Context): DataStore<Preferences> {
        val appContext = context.applicationContext ?: context
        val file = appContext.preferencesDataStoreFile("waystone39_prefs")
        file.parentFile?.mkdirs()
        val key = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return instances.computeIfAbsent(key) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { file }
            )
        }
    }
}

private val Context.dataStore: DataStore<Preferences>
    get() = WayStoneDataStoreRegistry.get(this)

data class LocalAiSession(
    val uid: String = "",
    val email: String = "",
    val displayName: String = ""
) {
    val isActive: Boolean get() = uid.isNotBlank()
}

data class UserPreferences(
    val isDarkMode: Boolean = false,
    val isOnlineMode: Boolean = true,
    val drawerOnRight: Boolean = false,
    val avgStopMinutes: Int = 4,
    val autoArchiveEnabled: Boolean = true,
    val autoArchiveHour: Int = 0,
    val autoArchiveMinute: Int = 0,
    val lastAutoArchivedDayKey: String = "",
    val tutorialsDisabledAll: Boolean = false,
    val seenTutorials: Set<String> = emptySet(),
    val soundEffectsEnabled: Boolean = true,
    val persistentNotificationEnabled: Boolean = true,
    val preferredNavEngine: String = "GOOGLE_MAPS", // "GOOGLE_MAPS" or "IN_APP" (solo lista)
    val floatingOverlayEnabled: Boolean = true,
    val useAiScan: Boolean = true,
    val autoUpdateEnabled: Boolean = true,
    val updateFrequencyHours: Int = 24,
    val updateCheckHour: Int = 8,
    val updateCheckMinute: Int = 0,
    val lastUpdateCheckAt: Long = 0L,
    val latestKnownVersion: String = "",
    val latestReleaseUrl: String = ""
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val ONLINE_MODE = booleanPreferencesKey("online_mode")
        val DRAWER_ON_RIGHT = booleanPreferencesKey("drawer_on_right")
        val AVG_STOP_MINUTES = intPreferencesKey("avg_stop_minutes")
        val AUTO_ARCHIVE_ENABLED = booleanPreferencesKey("auto_archive_enabled")
        val AUTO_ARCHIVE_HOUR = intPreferencesKey("auto_archive_hour")
        val AUTO_ARCHIVE_MINUTE = intPreferencesKey("auto_archive_minute")
        val LAST_AUTO_ARCHIVED_DAY = stringPreferencesKey("last_auto_archived_day")
        val TUTORIALS_DISABLED_ALL = booleanPreferencesKey("tutorials_disabled_all")
        val SEEN_TUTORIALS = stringSetPreferencesKey("seen_tutorials")
        val SOUND_EFFECTS_ENABLED = booleanPreferencesKey("sound_effects_enabled")
        val PERSISTENT_NOTIFICATION_ENABLED = booleanPreferencesKey("persistent_notification_enabled")
        val PREFERRED_NAV_ENGINE = stringPreferencesKey("preferred_nav_engine")
        val FLOATING_OVERLAY_ENABLED = booleanPreferencesKey("floating_overlay_enabled")
        val USE_AI_SCAN = booleanPreferencesKey("use_ai_scan")
        val AUTO_UPDATE_ENABLED = booleanPreferencesKey("auto_update_enabled")
        val UPDATE_FREQUENCY_HOURS = intPreferencesKey("update_frequency_hours")
        val UPDATE_CHECK_HOUR = intPreferencesKey("update_check_hour")
        val UPDATE_CHECK_MINUTE = intPreferencesKey("update_check_minute")
        val LAST_UPDATE_CHECK_AT = longPreferencesKey("last_update_check_at")
        val LATEST_KNOWN_VERSION = stringPreferencesKey("latest_known_version")
        val LATEST_RELEASE_URL = stringPreferencesKey("latest_release_url")

        fun personalAiKeyForUser(uid: String) = stringPreferencesKey("personal_ai_key_$uid")
        fun personalAiSetupDoneForUser(uid: String) = booleanPreferencesKey("personal_ai_setup_done_$uid")

        val LOCAL_AI_SESSION_UID = stringPreferencesKey("local_ai_session_uid")
        val LOCAL_AI_SESSION_EMAIL = stringPreferencesKey("local_ai_session_email")
        val LOCAL_AI_SESSION_NAME = stringPreferencesKey("local_ai_session_name")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            isDarkMode = prefs[Keys.DARK_MODE] ?: false,
            isOnlineMode = prefs[Keys.ONLINE_MODE] ?: true,
            drawerOnRight = prefs[Keys.DRAWER_ON_RIGHT] ?: false,
            avgStopMinutes = prefs[Keys.AVG_STOP_MINUTES] ?: 4,
            autoArchiveEnabled = prefs[Keys.AUTO_ARCHIVE_ENABLED] ?: true,
            autoArchiveHour = prefs[Keys.AUTO_ARCHIVE_HOUR] ?: 0,
            autoArchiveMinute = prefs[Keys.AUTO_ARCHIVE_MINUTE] ?: 0,
            lastAutoArchivedDayKey = prefs[Keys.LAST_AUTO_ARCHIVED_DAY] ?: "",
            tutorialsDisabledAll = prefs[Keys.TUTORIALS_DISABLED_ALL] ?: false,
            seenTutorials = prefs[Keys.SEEN_TUTORIALS] ?: emptySet(),
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS_ENABLED] ?: true,
            persistentNotificationEnabled = prefs[Keys.PERSISTENT_NOTIFICATION_ENABLED] ?: true,
            preferredNavEngine = prefs[Keys.PREFERRED_NAV_ENGINE] ?: "GOOGLE_MAPS",
            floatingOverlayEnabled = prefs[Keys.FLOATING_OVERLAY_ENABLED] ?: true,
            useAiScan = prefs[Keys.USE_AI_SCAN] ?: true,
            autoUpdateEnabled = prefs[Keys.AUTO_UPDATE_ENABLED] ?: true,
            updateFrequencyHours = prefs[Keys.UPDATE_FREQUENCY_HOURS] ?: 24,
            updateCheckHour = prefs[Keys.UPDATE_CHECK_HOUR] ?: 8,
            updateCheckMinute = prefs[Keys.UPDATE_CHECK_MINUTE] ?: 0,
            lastUpdateCheckAt = prefs[Keys.LAST_UPDATE_CHECK_AT] ?: 0L,
            latestKnownVersion = prefs[Keys.LATEST_KNOWN_VERSION] ?: "",
            latestReleaseUrl = prefs[Keys.LATEST_RELEASE_URL] ?: ""
        )
    }

    fun observePersonalApiKey(uid: String): Flow<String> = context.dataStore.data.map { prefs ->
        if (uid.isBlank()) "" else prefs[Keys.personalAiKeyForUser(uid)].orEmpty()
    }

    fun observePersonalApiKeySetupDone(uid: String): Flow<Boolean> = context.dataStore.data.map { prefs ->
        if (uid.isBlank()) true else prefs[Keys.personalAiSetupDoneForUser(uid)] ?: false
    }

    suspend fun setPersonalApiKey(uid: String, apiKey: String) {
        if (uid.isBlank()) return
        val cleaned = apiKey.trim()
        context.dataStore.edit { prefs ->
            val key = Keys.personalAiKeyForUser(uid)
            if (cleaned.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = cleaned
                prefs[Keys.personalAiSetupDoneForUser(uid)] = true
            }
        }
    }

    val localAiSessionFlow: Flow<LocalAiSession> = context.dataStore.data.map { prefs ->
        LocalAiSession(
            uid = prefs[Keys.LOCAL_AI_SESSION_UID].orEmpty(),
            email = prefs[Keys.LOCAL_AI_SESSION_EMAIL].orEmpty(),
            displayName = prefs[Keys.LOCAL_AI_SESSION_NAME].orEmpty()
        )
    }

    suspend fun activateLocalAiSession(
        apiKey: String,
        accountLabel: String = ""
    ): String {
        val cleanedKey = apiKey.trim()
        val cleanedLabel = accountLabel.trim()
        val normalizedUid = if (cleanedLabel.isNotBlank()) {
            val slug = cleanedLabel.lowercase()
                .replace(Regex("[^a-z0-9._-]"), "_")
                .take(48)
                .ifBlank { "account" }
            "local_$slug"
        } else {
            "local_ai_account"
        }
        val email = if (cleanedLabel.contains("@")) cleanedLabel else ""
        val displayName = when {
            cleanedLabel.isBlank() -> "Account AI locale"
            email.isNotBlank() -> cleanedLabel.substringBefore("@").ifBlank { cleanedLabel }
            else -> cleanedLabel
        }
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_AI_SESSION_UID] = normalizedUid
            prefs[Keys.LOCAL_AI_SESSION_EMAIL] = email
            prefs[Keys.LOCAL_AI_SESSION_NAME] = displayName
            if (cleanedKey.isNotEmpty()) {
                prefs[Keys.personalAiKeyForUser(normalizedUid)] = cleanedKey
                prefs[Keys.personalAiSetupDoneForUser(normalizedUid)] = true
            }
        }
        return normalizedUid
    }

    suspend fun clearLocalAiSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LOCAL_AI_SESSION_UID)
            prefs.remove(Keys.LOCAL_AI_SESSION_EMAIL)
            prefs.remove(Keys.LOCAL_AI_SESSION_NAME)
        }
    }

    suspend fun markPersonalApiKeySetupDone(uid: String, done: Boolean = true) {
        if (uid.isBlank()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.personalAiSetupDoneForUser(uid)] = done
        }
    }

    suspend fun setPreferredNavEngine(engine: String) {
        val normalized = if (engine == "IN_APP") "IN_APP" else "GOOGLE_MAPS"
        context.dataStore.edit { it[Keys.PREFERRED_NAV_ENGINE] = normalized }
    }

    suspend fun setFloatingOverlayEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FLOATING_OVERLAY_ENABLED] = enabled }
    }

    suspend fun setUseAiScan(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_AI_SCAN] = enabled }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setOnlineMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONLINE_MODE] = enabled }
    }

    suspend fun setDrawerOnRight(onRight: Boolean) {
        context.dataStore.edit { it[Keys.DRAWER_ON_RIGHT] = onRight }
    }

    suspend fun setAvgStopMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.AVG_STOP_MINUTES] = minutes.coerceIn(1, 45) }
    }

    suspend fun setAutoArchive(enabled: Boolean, hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.AUTO_ARCHIVE_ENABLED] = enabled
            it[Keys.AUTO_ARCHIVE_HOUR] = hour.coerceIn(0, 23)
            it[Keys.AUTO_ARCHIVE_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setLastAutoArchivedDayKey(dayKey: String) {
        context.dataStore.edit { it[Keys.LAST_AUTO_ARCHIVED_DAY] = dayKey }
    }

    suspend fun markTutorialSeen(tutorialId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SEEN_TUTORIALS] ?: emptySet()
            prefs[Keys.SEEN_TUTORIALS] = current + tutorialId
        }
    }

    suspend fun disableAllTutorials() {
        context.dataStore.edit { it[Keys.TUTORIALS_DISABLED_ALL] = true }
    }

    suspend fun resetAllTutorials() {
        context.dataStore.edit {
            it[Keys.TUTORIALS_DISABLED_ALL] = false
            it[Keys.SEEN_TUTORIALS] = emptySet()
        }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SOUND_EFFECTS_ENABLED] = enabled }
    }

    suspend fun setPersistentNotificationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PERSISTENT_NOTIFICATION_ENABLED] = enabled }
    }

    suspend fun setUpdateSchedule(
        enabled: Boolean,
        frequencyHours: Int,
        hour: Int,
        minute: Int
    ) {
        context.dataStore.edit {
            it[Keys.AUTO_UPDATE_ENABLED] = enabled
            it[Keys.UPDATE_FREQUENCY_HOURS] = frequencyHours.coerceIn(1, 720)
            it[Keys.UPDATE_CHECK_HOUR] = hour.coerceIn(0, 23)
            it[Keys.UPDATE_CHECK_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun recordUpdateCheckResult(
        checkedAt: Long,
        latestVersion: String,
        releaseUrl: String
    ) {
        context.dataStore.edit {
            it[Keys.LAST_UPDATE_CHECK_AT] = checkedAt
            it[Keys.LATEST_KNOWN_VERSION] = latestVersion
            it[Keys.LATEST_RELEASE_URL] = releaseUrl
        }
    }
}
