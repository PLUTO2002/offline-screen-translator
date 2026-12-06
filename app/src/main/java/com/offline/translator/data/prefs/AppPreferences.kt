package com.offline.translator.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.offline.translator.domain.model.OverlayDisplayStyle
import com.offline.translator.domain.model.SourceLanguage
import com.offline.translator.domain.model.TranslationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "offline_translator_prefs")

data class TranslatorSettings(
    val sourceLanguage: SourceLanguage = SourceLanguage.AUTO,
    val translationMode: TranslationMode = TranslationMode.BOTH,
    val liveIntervalSeconds: Int = 2,
    val overlayDisplayStyle: OverlayDisplayStyle = OverlayDisplayStyle.ORIGINAL_AND_TRANSLATION,
    val overlayFontSizeSp: Float = 14f,
    val overlayBgAlpha: Float = 0.88f,
    val overlayBgColorHex: Long = 0xFF161B22,
    val overlayTextColorHex: Long = 0xFFF0F6FC,
    val floatingButtonSizeDp: Float = 54f,
    val floatingButtonAlpha: Float = 0.90f,
    val floatingButtonX: Int = 40,
    val floatingButtonY: Int = 360,
    val selectAreaLeft: Int = 80,
    val selectAreaTop: Int = 300,
    val selectAreaRight: Int = 920,
    val selectAreaBottom: Int = 780,
    val avoidGameControlsBottomZone: Boolean = true
)

class AppPreferencesRepository(private val context: Context) {
    private object Keys {
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TRANS_MODE = stringPreferencesKey("trans_mode")
        val LIVE_INTERVAL = intPreferencesKey("live_interval")
        val OVERLAY_STYLE = stringPreferencesKey("overlay_style")
        val OVERLAY_FONT_SIZE = floatPreferencesKey("overlay_font_size")
        val OVERLAY_BG_ALPHA = floatPreferencesKey("overlay_bg_alpha")
        val OVERLAY_BG_COLOR = longPreferencesKey("overlay_bg_color")
        val OVERLAY_TEXT_COLOR = longPreferencesKey("overlay_text_color")
        val BTN_SIZE = floatPreferencesKey("btn_size")
        val BTN_ALPHA = floatPreferencesKey("btn_alpha")
        val BTN_X = intPreferencesKey("btn_x")
        val BTN_Y = intPreferencesKey("btn_y")
        val AREA_LEFT = intPreferencesKey("area_left")
        val AREA_TOP = intPreferencesKey("area_top")
        val AREA_RIGHT = intPreferencesKey("area_right")
        val AREA_BOTTOM = intPreferencesKey("area_bottom")
        val AVOID_BOTTOM = booleanPreferencesKey("avoid_bottom")
    }

    val settingsFlow: Flow<TranslatorSettings> = context.settingsDataStore.data.map { prefs ->
        TranslatorSettings(
            sourceLanguage = SourceLanguage.entries.find { it.code == prefs[Keys.SOURCE_LANG] }
                ?: SourceLanguage.AUTO,
            translationMode = TranslationMode.entries.find { it.id == prefs[Keys.TRANS_MODE] }
                ?: TranslationMode.BOTH,
            liveIntervalSeconds = prefs[Keys.LIVE_INTERVAL] ?: 2,
            overlayDisplayStyle = OverlayDisplayStyle.entries.find { it.id == prefs[Keys.OVERLAY_STYLE] }
                ?: OverlayDisplayStyle.ORIGINAL_AND_TRANSLATION,
            overlayFontSizeSp = prefs[Keys.OVERLAY_FONT_SIZE] ?: 14f,
            overlayBgAlpha = prefs[Keys.OVERLAY_BG_ALPHA] ?: 0.88f,
            overlayBgColorHex = prefs[Keys.OVERLAY_BG_COLOR] ?: 0xFF161B22,
            overlayTextColorHex = prefs[Keys.OVERLAY_TEXT_COLOR] ?: 0xFFF0F6FC,
            floatingButtonSizeDp = prefs[Keys.BTN_SIZE] ?: 54f,
            floatingButtonAlpha = prefs[Keys.BTN_ALPHA] ?: 0.90f,
            floatingButtonX = prefs[Keys.BTN_X] ?: 40,
            floatingButtonY = prefs[Keys.BTN_Y] ?: 360,
            selectAreaLeft = prefs[Keys.AREA_LEFT] ?: 80,
            selectAreaTop = prefs[Keys.AREA_TOP] ?: 300,
            selectAreaRight = prefs[Keys.AREA_RIGHT] ?: 920,
            selectAreaBottom = prefs[Keys.AREA_BOTTOM] ?: 780,
            avoidGameControlsBottomZone = prefs[Keys.AVOID_BOTTOM] ?: true
        )
    }

    suspend fun updateSourceLanguage(lang: SourceLanguage) {
        context.settingsDataStore.edit { it[Keys.SOURCE_LANG] = lang.code }
    }

    suspend fun updateTranslationMode(mode: TranslationMode) {
        context.settingsDataStore.edit { it[Keys.TRANS_MODE] = mode.id }
    }

    suspend fun updateLiveInterval(seconds: Int) {
        context.settingsDataStore.edit { it[Keys.LIVE_INTERVAL] = seconds.coerceIn(1, 10) }
    }

    suspend fun updateOverlayStyle(style: OverlayDisplayStyle) {
        context.settingsDataStore.edit { it[Keys.OVERLAY_STYLE] = style.id }
    }

    suspend fun updateOverlayAppearance(fontSize: Float, bgAlpha: Float, bgColor: Long, textColor: Long) {
        context.settingsDataStore.edit {
            it[Keys.OVERLAY_FONT_SIZE] = fontSize
            it[Keys.OVERLAY_BG_ALPHA] = bgAlpha
            it[Keys.OVERLAY_BG_COLOR] = bgColor
            it[Keys.OVERLAY_TEXT_COLOR] = textColor
        }
    }

    suspend fun updateFloatingButtonStyle(sizeDp: Float, alpha: Float) {
        context.settingsDataStore.edit {
            it[Keys.BTN_SIZE] = sizeDp
            it[Keys.BTN_ALPHA] = alpha
        }
    }

    suspend fun updateFloatingButtonPosition(x: Int, y: Int) {
        context.settingsDataStore.edit {
            it[Keys.BTN_X] = x
            it[Keys.BTN_Y] = y
        }
    }

    suspend fun updateSelectArea(left: Int, top: Int, right: Int, bottom: Int) {
        context.settingsDataStore.edit {
            it[Keys.AREA_LEFT] = left
            it[Keys.AREA_TOP] = top
            it[Keys.AREA_RIGHT] = right
            it[Keys.AREA_BOTTOM] = bottom
        }
    }

    suspend fun updateAvoidBottomZone(avoid: Boolean) {
        context.settingsDataStore.edit { it[Keys.AVOID_BOTTOM] = avoid }
    }
}
