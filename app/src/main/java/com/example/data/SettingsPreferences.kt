package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "voxpad_settings")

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

    suspend fun setCustomModelsJson(json: String) {
        context.dataStore.edit { it[Keys.CUSTOM_MODELS_JSON] = json }
    }
}
