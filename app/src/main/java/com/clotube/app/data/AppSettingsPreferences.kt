package com.clotube.app.data

import android.content.Context
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

private val Context.appSettingsDataStore by preferencesDataStore(name = "clotube_app_settings")

@Keep
@Immutable
data class AppSettingsState(
    val seekStepSeconds: Int = 10,              // 5, 10, 30
    val bufferDepthMs: Int = 3000,              // 1500, 3000, 5000
    val defaultSpeed: Float = 1.0f,             // 0.75f, 1.0f, 1.25f, 1.5f, 2.0f
    val autoPlayNextEpisode: Boolean = true,
    val nextEpisodeCountdownSeconds: Int = 30,  // 10, 20, 30, 45, 60
    val resumePlayback: Boolean = true,
    val cinemaColorEnhancement: Boolean = false,
    val groupMoviesByLanguage: Boolean = true,
    val defaultSubtitleState: String = SUBTITLE_AUTO, // "AUTO", "ON", "OFF"
    val preferredAudioLanguage: String = AUDIO_AUTO   // "auto", "en", "hi", "bn", "te", "ta", "ja", "ko"
) {
    companion object {
        const val SUBTITLE_AUTO = "AUTO"
        const val SUBTITLE_ON = "ON"
        const val SUBTITLE_OFF = "OFF"
        const val AUDIO_AUTO = "auto"

        val ALLOWED_SEEK_STEPS = listOf(5, 10, 30)
        val ALLOWED_BUFFER_DEPTHS_MS = listOf(1500, 3000, 5000)
        val ALLOWED_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val ALLOWED_COUNTDOWNS_SEC = listOf(10, 20, 30, 45, 60)
        val ALLOWED_SUBTITLE_STATES = listOf(SUBTITLE_AUTO, SUBTITLE_ON, SUBTITLE_OFF)
        val ALLOWED_AUDIO_LANGUAGES = listOf(
            "auto" to "Auto",
            "en" to "English",
            "hi" to "Hindi",
            "bn" to "Bengali",
            "te" to "Telugu",
            "ta" to "Tamil",
            "ja" to "Japanese",
            "ko" to "Korean"
        )
    }
}

@Keep
object AppSettingsPreferences {

    @Volatile
    var cachedBufferDepthMs: Int = AppSettingsState().bufferDepthMs
        private set

    private val KEY_SEEK_STEP_SECONDS = intPreferencesKey("seek_step_seconds")
    private val KEY_BUFFER_DEPTH_MS = intPreferencesKey("buffer_depth_ms")
    private val KEY_DEFAULT_SPEED = floatPreferencesKey("default_speed")
    private val KEY_AUTO_PLAY_NEXT_EPISODE = booleanPreferencesKey("auto_play_next_episode")
    private val KEY_NEXT_EPISODE_COUNTDOWN_SEC = intPreferencesKey("next_episode_countdown_seconds")
    private val KEY_RESUME_PLAYBACK = booleanPreferencesKey("resume_playback")
    private val KEY_CINEMA_COLOR_ENHANCEMENT = booleanPreferencesKey("cinema_color_enhancement")
    private val KEY_GROUP_MOVIES_BY_LANGUAGE = booleanPreferencesKey("group_movies_by_language")
    private val KEY_DEFAULT_SUBTITLE_STATE = stringPreferencesKey("default_subtitle_state")
    private val KEY_PREFERRED_AUDIO_LANGUAGE = stringPreferencesKey("preferred_audio_language")

    private fun sanitizeState(prefs: Preferences): AppSettingsState {
        val defaults = AppSettingsState()

        val seekStep = prefs[KEY_SEEK_STEP_SECONDS]?.takeIf {
            it in AppSettingsState.ALLOWED_SEEK_STEPS
        } ?: defaults.seekStepSeconds

        val bufferDepth = prefs[KEY_BUFFER_DEPTH_MS]?.takeIf {
            it in AppSettingsState.ALLOWED_BUFFER_DEPTHS_MS
        } ?: defaults.bufferDepthMs
        cachedBufferDepthMs = bufferDepth

        val rawSpeed = prefs[KEY_DEFAULT_SPEED] ?: defaults.defaultSpeed
        val defaultSpeed = AppSettingsState.ALLOWED_SPEEDS.firstOrNull {
            kotlin.math.abs(it - rawSpeed) < 0.01f
        } ?: defaults.defaultSpeed

        val autoPlayNext = prefs[KEY_AUTO_PLAY_NEXT_EPISODE] ?: defaults.autoPlayNextEpisode

        val countdown = prefs[KEY_NEXT_EPISODE_COUNTDOWN_SEC]?.takeIf {
            it in AppSettingsState.ALLOWED_COUNTDOWNS_SEC
        } ?: defaults.nextEpisodeCountdownSeconds

        val resume = prefs[KEY_RESUME_PLAYBACK] ?: defaults.resumePlayback
        val cinemaBoost = prefs[KEY_CINEMA_COLOR_ENHANCEMENT] ?: defaults.cinemaColorEnhancement
        val groupByLanguage = prefs[KEY_GROUP_MOVIES_BY_LANGUAGE] ?: defaults.groupMoviesByLanguage

        val rawSubState = prefs[KEY_DEFAULT_SUBTITLE_STATE]?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val subtitleState = rawSubState.takeIf {
            it in AppSettingsState.ALLOWED_SUBTITLE_STATES
        } ?: defaults.defaultSubtitleState

        val rawAudioLang = prefs[KEY_PREFERRED_AUDIO_LANGUAGE]?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val allowedCodes = AppSettingsState.ALLOWED_AUDIO_LANGUAGES.map { it.first }
        val audioLang = rawAudioLang.takeIf { it in allowedCodes } ?: defaults.preferredAudioLanguage

        return AppSettingsState(
            seekStepSeconds = seekStep,
            bufferDepthMs = bufferDepth,
            defaultSpeed = defaultSpeed,
            autoPlayNextEpisode = autoPlayNext,
            nextEpisodeCountdownSeconds = countdown,
            resumePlayback = resume,
            cinemaColorEnhancement = cinemaBoost,
            groupMoviesByLanguage = groupByLanguage,
            defaultSubtitleState = subtitleState,
            preferredAudioLanguage = audioLang
        )
    }

    fun settingsFlow(context: Context): Flow<AppSettingsState> {
        return context.applicationContext.appSettingsDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> sanitizeState(prefs) }
            .distinctUntilChanged()
    }

    fun groupMoviesByLanguageFlow(context: Context): Flow<Boolean> {
        return settingsFlow(context)
            .map { it.groupMoviesByLanguage }
            .distinctUntilChanged()
    }

    suspend fun getSnapshot(context: Context): AppSettingsState = withContext(Dispatchers.IO) {
        settingsFlow(context).first()
    }

    suspend fun setSeekStepSeconds(context: Context, seconds: Int) = withContext(Dispatchers.IO) {
        val valid = seconds.takeIf { it in AppSettingsState.ALLOWED_SEEK_STEPS } ?: 10
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_SEEK_STEP_SECONDS] = valid
        }
    }

    suspend fun setBufferDepthMs(context: Context, depthMs: Int) = withContext(Dispatchers.IO) {
        val valid = depthMs.takeIf { it in AppSettingsState.ALLOWED_BUFFER_DEPTHS_MS } ?: 3000
        cachedBufferDepthMs = valid
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_BUFFER_DEPTH_MS] = valid
        }
    }

    suspend fun setDefaultSpeed(context: Context, speed: Float) = withContext(Dispatchers.IO) {
        val valid = AppSettingsState.ALLOWED_SPEEDS.firstOrNull {
            kotlin.math.abs(it - speed) < 0.01f
        } ?: 1.0f
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_DEFAULT_SPEED] = valid
        }
    }

    suspend fun setAutoPlayNextEpisode(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_AUTO_PLAY_NEXT_EPISODE] = enabled
        }
    }

    suspend fun setNextEpisodeCountdownSeconds(context: Context, seconds: Int) = withContext(Dispatchers.IO) {
        val valid = seconds.takeIf { it in AppSettingsState.ALLOWED_COUNTDOWNS_SEC } ?: 30
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_NEXT_EPISODE_COUNTDOWN_SEC] = valid
        }
    }

    suspend fun setResumePlayback(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_RESUME_PLAYBACK] = enabled
        }
    }

    suspend fun setCinemaColorEnhancement(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_CINEMA_COLOR_ENHANCEMENT] = enabled
        }
    }

    suspend fun setGroupMoviesByLanguage(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_GROUP_MOVIES_BY_LANGUAGE] = enabled
        }
    }

    suspend fun setDefaultSubtitleState(context: Context, state: String) = withContext(Dispatchers.IO) {
        val normalized = state.trim().uppercase(Locale.ROOT)
        val valid = normalized.takeIf { it in AppSettingsState.ALLOWED_SUBTITLE_STATES }
            ?: AppSettingsState.SUBTITLE_AUTO
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_DEFAULT_SUBTITLE_STATE] = valid
        }
    }

    suspend fun setPreferredAudioLanguage(context: Context, languageCode: String) = withContext(Dispatchers.IO) {
        val normalized = languageCode.trim().lowercase(Locale.ROOT)
        val allowedCodes = AppSettingsState.ALLOWED_AUDIO_LANGUAGES.map { it.first }
        val valid = normalized.takeIf { it in allowedCodes } ?: AppSettingsState.AUDIO_AUTO
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_PREFERRED_AUDIO_LANGUAGE] = valid
        }
    }

    suspend fun resetToDefaults(context: Context) = withContext(Dispatchers.IO) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    fun formatAudioLanguageDisplay(languageCode: String): String {
        val clean = languageCode.trim().lowercase(Locale.ROOT)
        return AppSettingsState.ALLOWED_AUDIO_LANGUAGES
            .firstOrNull { it.first == clean }
            ?.second
            ?: "Auto"
    }
}
