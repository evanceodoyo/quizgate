package dev.lockfeed.app.data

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
import dev.lockfeed.app.quiz.QuizSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class Settings(
    val onboardingDone: Boolean = false,
    val protectionOn: Boolean = true,
    val quiz: QuizSettings = QuizSettings(),
    val cooldownEndsElapsed: Long? = null,
    val cooldownBootCount: Int? = null,
    /** ISO date (yyyy-MM-dd) of the last emergency unlock. */
    val lastEmergencyDate: String? = null,
    /** The user chose the UsageStats fallback detector. */
    val useFallback: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.dataStore)

    private object Keys {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val protectionOn = booleanPreferencesKey("protection_on")
        val questionCount = intPreferencesKey("question_count")
        val passMark = intPreferencesKey("pass_mark")
        val unlockMinutes = intPreferencesKey("unlock_minutes")
        val cooldownMinutes = intPreferencesKey("cooldown_minutes")
        val difficulties = stringSetPreferencesKey("difficulties")
        val cooldownEndsElapsed = longPreferencesKey("cooldown_ends_elapsed")
        val cooldownBootCount = intPreferencesKey("cooldown_boot_count")
        val lastEmergencyDate = stringPreferencesKey("last_emergency_date")
        val useFallback = booleanPreferencesKey("use_fallback")
    }

    val settings: Flow<Settings> = store.data.map { p ->
        val defaults = QuizSettings()
        Settings(
            onboardingDone = p[Keys.onboardingDone] ?: false,
            protectionOn = p[Keys.protectionOn] ?: true,
            quiz = QuizSettings(
                questionCount = p[Keys.questionCount] ?: defaults.questionCount,
                passMark = p[Keys.passMark] ?: defaults.passMark,
                unlockMinutes = p[Keys.unlockMinutes] ?: defaults.unlockMinutes,
                cooldownMinutes = p[Keys.cooldownMinutes] ?: defaults.cooldownMinutes,
                difficulties = p[Keys.difficulties]?.mapNotNull { it.toIntOrNull() }?.toSet()?.takeIf { it.isNotEmpty() }
                    ?: defaults.difficulties,
            ),
            cooldownEndsElapsed = p[Keys.cooldownEndsElapsed],
            cooldownBootCount = p[Keys.cooldownBootCount],
            lastEmergencyDate = p[Keys.lastEmergencyDate],
            useFallback = p[Keys.useFallback] ?: false,
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setOnboardingDone() = store.edit { it[Keys.onboardingDone] = true }

    suspend fun setProtectionOn(on: Boolean) = store.edit { it[Keys.protectionOn] = on }

    suspend fun setUseFallback(on: Boolean) = store.edit { it[Keys.useFallback] = on }

    suspend fun setQuizSettings(q: QuizSettings) = store.edit {
        it[Keys.questionCount] = q.questionCount
        it[Keys.passMark] = q.passMark
        it[Keys.unlockMinutes] = q.unlockMinutes
        it[Keys.cooldownMinutes] = q.cooldownMinutes
        it[Keys.difficulties] = q.difficulties.map(Int::toString).toSet()
    }

    suspend fun setCooldown(endsElapsed: Long, bootCount: Int) = store.edit {
        it[Keys.cooldownEndsElapsed] = endsElapsed
        it[Keys.cooldownBootCount] = bootCount
    }

    suspend fun clearCooldown() = store.edit {
        it.remove(Keys.cooldownEndsElapsed)
        it.remove(Keys.cooldownBootCount)
    }

    suspend fun setLastEmergencyDate(date: String) = store.edit { it[Keys.lastEmergencyDate] = date }
}
