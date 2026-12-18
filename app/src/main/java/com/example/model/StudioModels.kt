package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AppLanguage(val code: String, val labelEn: String, val labelUr: String) {
    ENGLISH("en", "English", "انگریزی"),
    URDU("ur", "Urdu", "اردو");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class StudioCategory(val firestoreValue: String) {
    POSTER("POSTER"),
    LOGO("LOGO"),
    BANNER("BANNER"),
    VIDEO("VIDEO"),
    SOCIAL("SOCIAL");

    companion object {
        fun fromRaw(raw: String?): StudioCategory =
            entries.firstOrNull { it.firestoreValue == raw } ?: POSTER
    }
}

enum class PosterStyle(val labelEn: String, val labelUr: String, val promptHint: String) {
    LUXURY_GOLD("Luxury Gold", "لگژری گولڈ", "opulent dark obsidian and brushed metallic gold luxury editorial advertising aesthetic, dramatic rim lighting"),
    MODERN_MINIMAL("Modern Minimal", "جدید سادہ", "ultra-clean Swiss modern minimal commercial product design, crisp negative space, studio lighting"),
    VIBRANT_RETAIL("Vibrant Retail", "شوخ کمرشل", "bold high-energy retail sale poster with dynamic geometric accents, rich vibrant contrast"),
    TRADITIONAL_DESI("Cultural & Festive", "ثقافتی و تہواری", "ornate South Asian royal gold filigree motifs, emerald and saffron highlights, celebratory elegance"),
    CORPORATE_PRO("Corporate Clean", "کارپوریٹ", "trustworthy executive corporate design, deep navy and champagne accents, sleek architectural geometry")
}

enum class PosterLayout(val labelEn: String, val labelUr: String, val aspectRatioCode: String) {
    PORTRAIT_POSTER("Poster (3:4)", "پوسٹر (3:4)", "3:4"),
    SQUARE_FLYER("Square Ad (1:1)", "مربع اشتہار (1:1)", "1:1"),
    STORY_VERTICAL("Story / Reel (9:16)", "اسٹوری (9:16)", "9:16")
}

enum class LogoStyle(val labelEn: String, val labelUr: String, val promptHint: String) {
    LUXURY_EMBLEM("Luxury Emblem", "لگژری ایمبلم", "prestigious crest and monogram brand mark in metallic gold on clean dark slate background, centered vector badge"),
    MINIMAL_MONOGRAM("Minimal Monogram", "سادہ مونوگرام", "ultra-minimalist geometric monogram icon, timeless flat vector branding, balanced symmetry"),
    MODERN_GEOMETRIC("Modern Geometric", "جدید جیومیٹرک", "sharp futuristic geometric tech emblem, clean vector curves, bold iconic silhouette"),
    CALLIGRAPHY_INSPIRED("Calligraphy Art", "خطاطی انداز", "elegant flowing ribbon and calligraphy-inspired abstract brand mark, artistic strokes, luxury studio finish"),
    MASCOT_BADGE("Boutique Seal", "بوتیک مہر", "refined boutique seal logo mark, crisp clean vector shapes, high contrast")
}

enum class BannerPreset(
    val labelEn: String,
    val labelUr: String,
    val aspectRatioCode: String,
    val exportWidth: Int,
    val exportHeight: Int
) {
    YOUTUBE_BANNER("YouTube Banner (2560×1440)", "یوٹیوب بینر (2560×1440)", "16:9", 2560, 1440),
    FACEBOOK_COVER("Facebook Cover (1640×624)", "فیس بک کور (1640×624)", "16:9", 1640, 624),
    SHOP_SIGNBOARD("Shop Board (1920×1080)", "دکان کا بورڈ (1920×1080)", "16:9", 1920, 1080),
    INSTAGRAM_FEED("Instagram Post (1080×1080)", "انسٹاگرام پوسٹ (1080×1080)", "1:1", 1080, 1080),
    WHATSAPP_STATUS("WhatsApp Status (1080×1920)", "واٹس ایپ اسٹیٹس (1080×1920)", "9:16", 1080, 1920)
}

enum class SocialPlatform(val labelEn: String, val labelUr: String) {
    INSTAGRAM("Instagram", "انسٹاگرام"),
    FACEBOOK("Facebook", "فیس بک"),
    TIKTOK("TikTok / Reels", "ٹک ٹاک / ریلز"),
    WHATSAPP("WhatsApp Business", "واٹس ایپ بزنس"),
    LINKEDIN("LinkedIn", "لنکڈ ان")
}

enum class SocialTone(val labelEn: String, val labelUr: String) {
    LUXURY("Luxury & Premium", "پرتعیش اور معیاری"),
    URGENT_SALE("Urgent Offer / Sale", "فوری آفر / سیل"),
    FRIENDLY("Warm & Friendly", "دوستانہ اور دلکش"),
    PROFESSIONAL("Corporate & Trustworthy", "پیشہ ورانہ")
}

enum class ContentLanguageMode(val code: String, val labelEn: String, val labelUr: String) {
    ENGLISH("en", "English", "انگریزی"),
    URDU("ur", "Urdu (اردو)", "اردو"),
    BILINGUAL("bilingual", "Urdu + English", "اردو + انگریزی")
}

data class SocialContentResult(
    val headline: String,
    val caption: String,
    val shortPromo: String,
    val productDescription: String,
    val callToAction: String,
    val hashtags: List<String>
) {
    fun toFormattedText(): String = buildString {
        appendLine(headline)
        appendLine()
        appendLine(caption)
        appendLine()
        appendLine("Short Promo: $shortPromo")
        appendLine()
        appendLine("Product Description: $productDescription")
        appendLine()
        appendLine("CTA: $callToAction")
        appendLine()
        appendLine(hashtags.joinToString(" "))
    }
}

data class VideoScenePlan(
    val sceneNumber: Int,
    val headline: String,
    val subtitle: String,
    val voiceoverLine: String,
    val visualPrompt: String,
    val transitionType: String,
    val durationSeconds: Int
)

data class VideoAdPlan(
    val title: String,
    val businessName: String,
    val languageCode: String,
    val musicMood: String,
    val scenes: List<VideoScenePlan>
) {
    fun toScriptSummary(): String = buildString {
        appendLine(title)
        appendLine("Mood: $musicMood")
        appendLine()
        scenes.forEach { scene ->
            appendLine("Scene ${scene.sceneNumber} (${scene.durationSeconds}s • ${scene.transitionType})")
            appendLine("Headline: ${scene.headline}")
            appendLine("Voiceover: ${scene.voiceoverLine}")
            appendLine()
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val preferredLanguage: String = "en",
    val dailyLimit: Long = 25L,
    val generationsToday: Long = 0L,
    val lastUsageDate: String = "",
    val role: String = "user",
    val blocked: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CreationItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = "POSTER",
    val businessName: String = "",
    val description: String = "",
    val promptUsed: String = "",
    val language: String = "en",
    val aspectRatio: String = "3:4",
    val localFileName: String = "",
    val textContent: String = "",
    val hasMedia: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): StudioCategory = StudioCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class ApiUsageLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val featureType: String = "POSTER",
    val modelName: String = "",
    val status: String = "SUCCESS",
    val errorMessage: String = "",
    val latencyMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Idle : UiState<Nothing>
    data object Loading : UiState<Nothing>
    data class Streaming(val partialText: String) : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
