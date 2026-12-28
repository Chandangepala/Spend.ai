package com.basic.spendai.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.basic.spendai.reminders.CheckIn
import java.time.LocalDate

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.settingsDataStore

    val currency: Flow<AppCurrency> = dataStore.data.map { prefs ->
        AppCurrency.fromCode(prefs[CURRENCY_KEY]) ?: AppCurrency.default()
    }

    val smsImportEnabled: Flow<Boolean> = dataStore.data.map { it[SMS_IMPORT_KEY] ?: false }

    /** Master switch for on-device AI; when off every feature uses its rules. */
    val aiEnabled: Flow<Boolean> = dataStore.data.map { it[AI_ENABLED_KEY] ?: true }

    /** Weekly summary notification; off until the user turns it on (and grants permission). */
    val insightsNotify: Flow<Boolean> = dataStore.data.map { it[INSIGHTS_NOTIFY_KEY] ?: false }

    /** Inbox messages up to this time have already been scanned; null before the first scan. */
    val lastSmsScanAt: Flow<Long?> = dataStore.data.map { it[LAST_SMS_SCAN_KEY] }

    suspend fun setCurrency(currency: AppCurrency) {
        dataStore.edit { it[CURRENCY_KEY] = currency.code }
    }

    suspend fun setSmsImportEnabled(enabled: Boolean) {
        dataStore.edit { it[SMS_IMPORT_KEY] = enabled }
    }

    suspend fun setAiEnabled(enabled: Boolean) {
        dataStore.edit { it[AI_ENABLED_KEY] = enabled }
    }

    suspend fun setInsightsNotify(enabled: Boolean) {
        dataStore.edit { it[INSIGHTS_NOTIFY_KEY] = enabled }
    }

    /** Daily reminder to add or review the day's spending; off until the user turns it on. */
    val reminderEnabled: Flow<Boolean> = dataStore.data.map { it[REMINDER_ENABLED_KEY] ?: false }

    /** Reminder time in minutes after midnight; null until the user (or the suggestion) picks one. */
    val reminderMinutes: Flow<Int?> = dataStore.data.map { it[REMINDER_MINUTES_KEY] }

    suspend fun setReminderEnabled(enabled: Boolean) {
        dataStore.edit { it[REMINDER_ENABLED_KEY] = enabled }
    }

    suspend fun setReminderMinutes(minutes: Int) {
        dataStore.edit { it[REMINDER_MINUTES_KEY] = minutes }
    }

    /** The day (ISO date) the daily reminder last ran, so it runs at most once a day. */
    val lastReminderDay: Flow<String?> = dataStore.data.map { it[LAST_REMINDER_DAY_KEY] }

    suspend fun setLastReminderDay(day: String) {
        dataStore.edit { it[LAST_REMINDER_DAY_KEY] = day }
    }

    /** Full-screen check-in instead of the reminder notification; off until the user turns it on. */
    val checkInEnabled: Flow<Boolean> = dataStore.data.map { it[CHECK_IN_ENABLED_KEY] ?: false }

    suspend fun setCheckInEnabled(enabled: Boolean) {
        dataStore.edit { it[CHECK_IN_ENABLED_KEY] = enabled }
    }

    /** How often the latest day's check-in was put off, waited or came back. */
    val checkInDay: Flow<CheckIn.Day?> = dataStore.data.map { CheckIn.Day.decode(it[CHECK_IN_DAY_KEY]) }

    suspend fun setCheckInDay(day: CheckIn.Day) {
        dataStore.edit { it[CHECK_IN_DAY_KEY] = day.encode() }
    }

    /** Days (ISO dates) the user said they spent nothing; only the last week is kept. */
    val spentNothingDays: Flow<Set<String>> = dataStore.data.map { it[SPENT_NOTHING_KEY].orEmpty() }

    suspend fun addSpentNothingDay(day: LocalDate) {
        val oldest = day.minusDays(7).toString()
        // ISO dates sort as text.
        dataStore.edit { it[SPENT_NOTHING_KEY] = it[SPENT_NOTHING_KEY].orEmpty().filter { d -> d >= oldest }.toSet() + day.toString() }
    }

    /** The user tapped "Not now" on Home's one-time Gemma offer (Settings still has the download). */
    val gemmaOfferDismissed: Flow<Boolean> = dataStore.data.map { it[GEMMA_OFFER_DISMISSED_KEY] ?: false }

    suspend fun dismissGemmaOffer() {
        dataStore.edit { it[GEMMA_OFFER_DISMISSED_KEY] = true }
    }

    suspend fun setLastSmsScanAt(timestamp: Long) {
        dataStore.edit { it[LAST_SMS_SCAN_KEY] = timestamp }
    }

    private companion object {
        val CURRENCY_KEY = stringPreferencesKey("currency")
        val SMS_IMPORT_KEY = booleanPreferencesKey("sms_import_enabled")
        val LAST_SMS_SCAN_KEY = longPreferencesKey("last_sms_scan_at")
        val AI_ENABLED_KEY = booleanPreferencesKey("ai_enabled")
        val INSIGHTS_NOTIFY_KEY = booleanPreferencesKey("insights_notify")
        val GEMMA_OFFER_DISMISSED_KEY = booleanPreferencesKey("gemma_offer_dismissed")
        val REMINDER_ENABLED_KEY = booleanPreferencesKey("reminder_enabled")
        val REMINDER_MINUTES_KEY = intPreferencesKey("reminder_minutes")
        val CHECK_IN_ENABLED_KEY = booleanPreferencesKey("check_in_enabled")
        val CHECK_IN_DAY_KEY = stringPreferencesKey("check_in_day")
        val SPENT_NOTHING_KEY = stringSetPreferencesKey("spent_nothing_days")
        val LAST_REMINDER_DAY_KEY = stringPreferencesKey("last_reminder_day")
    }
}
