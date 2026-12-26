package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "voxpad_settings")

object PerAppLanguageCodec {
    fun deserialize(json: String): Map<String, Pair<String, String>> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val raw = obj.optString(pkg, "")
                    val idx = raw.indexOf('|')
                    if (pkg.isNotBlank() && idx > 0 && idx < raw.lastIndex) {
                        put(pkg, raw.substring(0, idx) to raw.substring(idx + 1))
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun serialize(map: Map<String, Pair<String, String>>): String {
        val obj = JSONObject()
        map.forEach { (pkg, pair) ->
            if (pkg.isNotBlank() && pair.first.isNotBlank() && pair.second.isNotBlank()) {
                obj.put(pkg, "${pair.first}|${pair.second}")
            }
        }
        return obj.toString()
    }

    fun putEntry(json: String, packageName: String, modelId: String, langCode: String): String {
        if (packageName.isBlank()) return json
        val updated = deserialize(json).toMutableMap()
        updated[packageName] = modelId to langCode
        return serialize(updated)
    }
}

data class UserPreferences(
    val activeModelId: String = "en-ru-uk",
    val activeLangCode: String = "en",
    val switchSlotAModelId: String = "en-ru-uk",
    val switchSlotALangCode: String = "en",
    val switchSlotBModelId: String = "ar",
    val switchSlotBLangCode: String = "ar",
    val keyboardHeightScale: Float = 1.0f,
    val autoPunctuation: Boolean = true,
    val autoCapitalize: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val pushToTalkMode: Boolean = false,
    val dynamicColor: Boolean = true,
    val audioWatcherEnabled: Boolean = false,
    val autoPromptOnPlayback: Boolean = true,
    val preferInternalAudio: Boolean = true,
    val autoSaveHistory: Boolean = true,
    val decodingBeamWidth: Int = 2,
    val audioPreprocessingEnabled: Boolean = true,
    val customCorrectionsText: String = "",
    val captionGroupGapSeconds: Float = 4.0f,
    val perAppLanguageMapJson: String = "{}",
    val customModelsJson: String = "[]"
)

class SettingsPreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        val ACTIVE_LANG_CODE = stringPreferencesKey("active_lang_code")
        val SWITCH_SLOT_A_MODEL = stringPreferencesKey("switch_slot_a_model")
        val SWITCH_SLOT_A_LANG = stringPreferencesKey("switch_slot_a_lang")
        val SWITCH_SLOT_B_MODEL = stringPreferencesKey("switch_slot_b_model")
        val SWITCH_SLOT_B_LANG = stringPreferencesKey("switch_slot_b_lang")
        val KEYBOARD_HEIGHT_SCALE = floatPreferencesKey("keyboard_height_scale")
        val AUTO_PUNCTUATION = booleanPreferencesKey("auto_punctuation")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val PUSH_TO_TALK = booleanPreferencesKey("push_to_talk")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AUDIO_WATCHER_ENABLED = booleanPreferencesKey("audio_watcher_enabled")
        val AUTO_PROMPT_ON_PLAYBACK = booleanPreferencesKey("auto_prompt_on_playback")
        val PREFER_INTERNAL_AUDIO = booleanPreferencesKey("prefer_internal_audio")
        val AUTO_SAVE_HISTORY = booleanPreferencesKey("auto_save_history")
        val DECODING_BEAM_WIDTH = intPreferencesKey("decoding_beam_width")
        val AUDIO_PREPROCESSING = booleanPreferencesKey("audio_preprocessing_enabled")
        val CUSTOM_CORRECTIONS = stringPreferencesKey("custom_corrections_text")
        val CAPTION_GROUP_GAP_SEC = floatPreferencesKey("caption_group_gap_seconds")
        val PER_APP_LANGUAGE_MAP = stringPreferencesKey("per_app_language_map_json")
        val CUSTOM_MODELS_JSON = stringPreferencesKey("custom_models_json")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            activeModelId = prefs[Keys.ACTIVE_MODEL_ID] ?: "en-ru-uk",
            activeLangCode = prefs[Keys.ACTIVE_LANG_CODE] ?: "en",
            switchSlotAModelId = prefs[Keys.SWITCH_SLOT_A_MODEL] ?: "en-ru-uk",
            switchSlotALangCode = prefs[Keys.SWITCH_SLOT_A_LANG] ?: "en",
            switchSlotBModelId = prefs[Keys.SWITCH_SLOT_B_MODEL] ?: "ar",
            switchSlotBLangCode = prefs[Keys.SWITCH_SLOT_B_LANG] ?: "ar",
            keyboardHeightScale = (prefs[Keys.KEYBOARD_HEIGHT_SCALE] ?: 1.0f).coerceIn(0.75f, 1.35f),
            autoPunctuation = prefs[Keys.AUTO_PUNCTUATION] ?: true,
            autoCapitalize = prefs[Keys.AUTO_CAPITALIZE] ?: true,
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            pushToTalkMode = prefs[Keys.PUSH_TO_TALK] ?: false,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            audioWatcherEnabled = prefs[Keys.AUDIO_WATCHER_ENABLED] ?: false,
            autoPromptOnPlayback = prefs[Keys.AUTO_PROMPT_ON_PLAYBACK] ?: true,
            preferInternalAudio = prefs[Keys.PREFER_INTERNAL_AUDIO] ?: true,
            autoSaveHistory = prefs[Keys.AUTO_SAVE_HISTORY] ?: true,
            decodingBeamWidth = (prefs[Keys.DECODING_BEAM_WIDTH] ?: 2).let { if (it in setOf(1, 2, 4)) it else 2 },
            audioPreprocessingEnabled = prefs[Keys.AUDIO_PREPROCESSING] ?: true,
            customCorrectionsText = prefs[Keys.CUSTOM_CORRECTIONS] ?: "",
            captionGroupGapSeconds = (prefs[Keys.CAPTION_GROUP_GAP_SEC] ?: 4.0f).coerceIn(2.0f, 10.0f),
            perAppLanguageMapJson = prefs[Keys.PER_APP_LANGUAGE_MAP] ?: "{}",
            customModelsJson = prefs[Keys.CUSTOM_MODELS_JSON] ?: "[]"
        )
    }

    suspend fun setActiveLanguage(modelId: String, langCode: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_MODEL_ID] = modelId
            prefs[Keys.ACTIVE_LANG_CODE] = langCode
        }
    }

    suspend fun setSwitchSlotA(modelId: String, langCode: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SWITCH_SLOT_A_MODEL] = modelId
            prefs[Keys.SWITCH_SLOT_A_LANG] = langCode
        }
    }

    suspend fun setSwitchSlotB(modelId: String, langCode: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SWITCH_SLOT_B_MODEL] = modelId
            prefs[Keys.SWITCH_SLOT_B_LANG] = langCode
        }
    }

    suspend fun setKeyboardHeightScale(scale: Float) {
        context.dataStore.edit { prefs ->
            prefs[Keys.KEYBOARD_HEIGHT_SCALE] = scale.coerceIn(0.75f, 1.35f)
        }
    }

    suspend fun setAutoPunctuation(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PUNCTUATION] = enabled }
    }

    suspend fun setAutoCapitalize(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CAPITALIZE] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setPushToTalkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PUSH_TO_TALK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAudioWatcherEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_WATCHER_ENABLED] = enabled }
    }

    suspend fun setAutoPromptOnPlayback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PROMPT_ON_PLAYBACK] = enabled }
    }

    suspend fun setPreferInternalAudio(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PREFER_INTERNAL_AUDIO] = enabled }
    }

    suspend fun setAutoSaveHistory(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SAVE_HISTORY] = enabled }
    }

    suspend fun setDecodingBeamWidth(beamWidth: Int) {
        val safe = when {
            beamWidth <= 1 -> 1
            beamWidth >= 4 -> 4
            else -> 2
        }
        context.dataStore.edit { it[Keys.DECODING_BEAM_WIDTH] = safe }
    }

    suspend fun setAudioPreprocessingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_PREPROCESSING] = enabled }
    }

    suspend fun setCustomCorrectionsText(text: String) {
        context.dataStore.edit { it[Keys.CUSTOM_CORRECTIONS] = text }
    }

    suspend fun setCaptionGroupGapSeconds(seconds: Float) {
        context.dataStore.edit { it[Keys.CAPTION_GROUP_GAP_SEC] = seconds.coerceIn(2.0f, 10.0f) }
    }

    suspend fun savePerAppLanguage(packageName: String, modelId: String, langCode: String) {
        if (packageName.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.PER_APP_LANGUAGE_MAP] ?: "{}"
            prefs[Keys.PER_APP_LANGUAGE_MAP] = PerAppLanguageCodec.putEntry(current, packageName, modelId, langCode)
        }
    }

    suspend fun setCustomModelsJson(json: String) {
        context.dataStore.edit { it[Keys.CUSTOM_MODELS_JSON] = json }
    }
}
