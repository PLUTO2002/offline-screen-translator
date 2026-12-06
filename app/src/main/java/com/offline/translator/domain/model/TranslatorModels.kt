package com.offline.translator.domain.model

import android.graphics.Rect

enum class SourceLanguage(val code: String, val displayNameTh: String, val scriptLabel: String) {
    AUTO("auto", "ตรวจจับอัตโนมัติ (EN/JA/ZH/KO)", "Multi-Script"),
    ENGLISH("en", "อังกฤษ (English)", "Latin"),
    JAPANESE("ja", "ญี่ปุ่น (Japanese)", "Japanese"),
    CHINESE("zh", "จีนตัวย่อ (Chinese Simplified)", "Chinese"),
    KOREAN("ko", "เกาหลี (Korean)", "Korean")
}

enum class TargetLanguage(val code: String, val displayNameTh: String) {
    THAI("th", "ไทย (Thai)")
}

enum class TranslationMode(val id: String, val titleTh: String, val descTh: String) {
    TAP("tap", "Mode A: แตะเพื่อแปล (Tap)", "แตะปุ่มลอยเพื่อแปลข้อความทั้งหน้าจอทันที"),
    LIVE("live", "Mode B: แปลอัตโนมัติ (Live)", "ตรวจจับและแปลซ้ำตามรอบเวลาเมื่อข้อความเปลี่ยน"),
    AREA("area", "Mode C: เลือกพื้นที่ (Select Area)", "ลากกรอบเลือกเฉพาะจุดบนหน้าจอเพื่อแปล"),
    BOTH("both", "Mode Both (Tap + Select Area)", "กดปุ่มลอยเพื่อแปลทั้งจอ หรือกดค้าง/สลับกรอบเลือกพื้นที่ได้ทันที")
}

enum class OverlayDisplayStyle(val id: String, val labelTh: String) {
    TRANSLATION_ONLY("trans_only", "แสดงเฉพาะคำแปลภาษาไทย"),
    ORIGINAL_AND_TRANSLATION("both_text", "แสดงข้อความต้นฉบับพร้อมคำแปล")
}

data class TranslatedBlock(
    val id: Int,
    val originalText: String,
    val translatedText: String,
    val detectedLang: SourceLanguage,
    val boundingBox: Rect,
    val isFallbackNotice: Boolean = false
)

data class BundledModelInfo(
    val pairCode: String,
    val sourceLang: SourceLanguage,
    val targetLang: TargetLanguage,
    val assetFileName: String,
    val expectedSizeMb: Double,
    val isInstalledInAssets: Boolean,
    val isExtractedToInternal: Boolean,
    val actualSizeBytes: Long
) {
    val isReadyOffline: Boolean
        get() = isInstalledInAssets || isExtractedToInternal
}
