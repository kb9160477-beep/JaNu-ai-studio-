package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.BannerPreset
import com.example.model.ContentLanguageMode
import com.example.model.LogoStyle
import com.example.model.PosterLayout
import com.example.model.PosterStyle
import com.example.model.SocialContentResult
import com.example.model.SocialPlatform
import com.example.model.SocialTone
import com.example.model.VideoAdPlan
import com.example.model.VideoScenePlan
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiStudioEngine"
private const val PRIMARY_TEXT_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_TEXT_MODEL = "gemini-3.5-flash-lite"
private const val IMAGE_MODEL = "gemini-nano-banana-2.1"

private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class PromptArtDirection(
    val expandedPrompt: String,
    val suggestedHeadline: String,
    val modelUsed: String
)

data class ImageGenerationOutput(
    val bitmap: Bitmap,
    val expandedPrompt: String,
    val suggestedHeadline: String,
    val modelUsed: String
)

class AiStudioEngine {
    private val socialSchema = Schema.obj(
        properties = mapOf(
            "headline" to Schema.string(description = "Catchy promotional headline"),
            "caption" to Schema.string(description = "Engaging social media ad caption"),
            "shortPromo" to Schema.string(description = "Short SMS or WhatsApp promo line"),
            "productDescription" to Schema.string(description = "Persuasive product description"),
            "callToAction" to Schema.string(description = "Clear action prompt"),
            "hashtags" to Schema.array(
                items = Schema.string(),
                description = "8 to 12 relevant hashtags including # prefix"
            )
        )
    )

    private val artDirectionSchema = Schema.obj(
        properties = mapOf(
            "expandedPrompt" to Schema.string(description = "Detailed English visual art direction prompt for commercial graphic generation, specifying composition, lighting, colors, textures, and negative space"),
            "suggestedHeadline" to Schema.string(description = "Short punchy commercial headline in requested language")
        )
    )

    private val videoPlanSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Commercial campaign title"),
            "musicMood" to Schema.string(description = "Background music mood such as Luxury Warm or Upbeat Modern"),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "sceneNumber" to Schema.integer(description = "1-indexed scene order"),
                        "headline" to Schema.string(description = "Short 3-6 word on-screen headline"),
                        "subtitle" to Schema.string(description = "Supporting 4-8 word callout"),
                        "voiceoverLine" to Schema.string(description = "Natural 1-sentence voiceover script in requested language"),
                        "visualPrompt" to Schema.string(description = "Detailed English visual scene prompt for commercial photography or 3D studio render, no embedded text"),
                        "transitionType" to Schema.string(description = "Transition name: fade, zoom, or slide"),
                        "durationSeconds" to Schema.integer(description = "Duration in seconds, 3 or 4")
                    )
                ),
                description = "Exactly 3 cohesive commercial scenes"
            )
        )
    )

    private fun createStructuredModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 4096
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private val primarySocialModel by lazy {
        createStructuredModel(PRIMARY_TEXT_MODEL, ThinkingLevel.LOW, socialSchema)
    }
    private val fallbackSocialModel by lazy {
        createStructuredModel(FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL, socialSchema)
    }

    private val primaryArtModel by lazy {
        createStructuredModel(PRIMARY_TEXT_MODEL, ThinkingLevel.LOW, artDirectionSchema)
    }
    private val fallbackArtModel by lazy {
        createStructuredModel(FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL, artDirectionSchema)
    }

    private val primaryVideoPlanModel by lazy {
        createStructuredModel(PRIMARY_TEXT_MODEL, ThinkingLevel.LOW, videoPlanSchema, maxTokens = 8192)
    }
    private val fallbackVideoPlanModel by lazy {
        createStructuredModel(FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL, videoPlanSchema, maxTokens = 8192)
    }

    private fun createImageModel(aspectRatioCode: String): GenerativeModel {
        val ratio = when (aspectRatioCode) {
            "16:9" -> AspectRatio.LANDSCAPE_16x9
            "9:16" -> AspectRatio.PORTRAIT_9x16
            "3:4" -> AspectRatio.PORTRAIT_3x4
            "4:3" -> AspectRatio.LANDSCAPE_4x3
            else -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai.generativeModel(
            modelName = IMAGE_MODEL,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(ratio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runTextWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, PRIMARY_TEXT_MODEL) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary text model timed out; failing over to $FALLBACK_TEXT_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary text model transient failure; failing over to $FALLBACK_TEXT_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, FALLBACK_TEXT_MODEL) }
    }

    private suspend fun streamStructuredJson(
        model: GenerativeModel,
        prompt: String,
        onPartialUpdate: ((String) -> Unit)? = null
    ): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                onPartialUpdate?.invoke(buffer.toString())
            }
        }
        val result = buffer.toString()
        if (result.isBlank()) error("AI model returned an empty response.")
        return result
    }

    suspend fun generateSocialContent(
        businessName: String,
        product: String,
        offer: String,
        description: String,
        platform: SocialPlatform,
        tone: SocialTone,
        languageMode: ContentLanguageMode,
        onPartialUpdate: ((String) -> Unit)? = null
    ): Pair<SocialContentResult, String> {
        val languageInstruction = when (languageMode) {
            ContentLanguageMode.URDU -> "Write ALL fields (headline, caption, shortPromo, productDescription, callToAction, and hashtags) in natural, persuasive Urdu script (اردو)."
            ContentLanguageMode.BILINGUAL -> "Write natural bilingual Pakistani/international marketing copy mixing crisp Urdu (اردو) and English naturally."
            ContentLanguageMode.ENGLISH -> "Write ALL fields in polished commercial English."
        }
        val prompt = """
            You are a senior advertising copywriter for ${platform.labelEn}.
            Business Name: $businessName
            Product/Service: $product
            Offer/Pricing: $offer
            Details: $description
            Brand Tone: ${tone.labelEn}
            $languageInstruction
            Make the copy ready to post immediately with high conversion impact.
        """.trimIndent()

        return runTextWithFallback(primarySocialModel, fallbackSocialModel) { model, usedModel ->
            val jsonStr = streamStructuredJson(model, prompt, onPartialUpdate)
            val json = JSONObject(jsonStr)
            val tagsArray = json.optJSONArray("hashtags")
            val hashtags = if (tagsArray != null) {
                (0 until tagsArray.length()).map { tagsArray.getString(it) }
            } else {
                emptyList()
            }
            SocialContentResult(
                headline = json.optString("headline"),
                caption = json.optString("caption"),
                shortPromo = json.optString("shortPromo"),
                productDescription = json.optString("productDescription"),
                callToAction = json.optString("callToAction"),
                hashtags = hashtags
            ) to usedModel
        }
    }

    private suspend fun buildArtDirection(
        briefPrompt: String
    ): PromptArtDirection {
        return runTextWithFallback(primaryArtModel, fallbackArtModel) { model, usedModel ->
            val jsonStr = streamStructuredJson(model, briefPrompt)
            val json = JSONObject(jsonStr)
            PromptArtDirection(
                expandedPrompt = json.getString("expandedPrompt"),
                suggestedHeadline = json.optString("suggestedHeadline"),
                modelUsed = usedModel
            )
        }
    }

    private suspend fun generateImageBitmap(
        prompt: String,
        aspectRatioCode: String
    ): Bitmap {
        val imageModel = createImageModel(aspectRatioCode)
        return withTimeout(IMAGE_TIMEOUT_MS) {
            val response = imageModel.generateContent(prompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image ?: error("Image model did not return an image.")
        }
    }

    suspend fun generatePoster(
        businessName: String,
        product: String,
        offer: String,
        phone: String,
        description: String,
        style: PosterStyle,
        layout: PosterLayout,
        languageMode: ContentLanguageMode
    ): ImageGenerationOutput {
        val artBrief = """
            Create an art direction prompt for an advertising poster image generator.
            Business: $businessName
            Product: $product
            Offer: $offer
            Phone: $phone
            Description: $description
            Visual Style: ${style.promptHint}
            Layout Aspect Ratio: ${layout.aspectRatioCode}
            Language for suggestedHeadline: ${languageMode.labelEn}.
            IMPORTANT for expandedPrompt: Describe a luxurious, high-impact commercial advertising poster composition with hero product/subject photography or graphic illustration, rich lighting, and clean uncluttered space at the top and bottom margins for brand typography. Do NOT ask the image model to render small phone numbers or dense Urdu text inside pixels; keep visual artwork pristine.
        """.trimIndent()

        val art = buildArtDirection(artBrief)
        val finalImagePrompt = "${art.expandedPrompt}, ${style.promptHint}, commercial advertising poster design, ultra sharp studio quality, balanced composition, clean margins"
        val bitmap = generateImageBitmap(finalImagePrompt, layout.aspectRatioCode)
        return ImageGenerationOutput(
            bitmap = bitmap,
            expandedPrompt = finalImagePrompt,
            suggestedHeadline = art.suggestedHeadline.ifBlank { businessName },
            modelUsed = IMAGE_MODEL
        )
    }

    suspend fun generateLogo(
        businessName: String,
        tagline: String,
        description: String,
        style: LogoStyle,
        colorPalette: String
    ): ImageGenerationOutput {
        val artBrief = """
            Create an art direction prompt for a professional business logo mark.
            Brand Name: $businessName
            Tagline: $tagline
            Industry & Vision: $description
            Logo Style: ${style.promptHint}
            Preferred Colors: $colorPalette
            IMPORTANT for expandedPrompt: Design a clean, iconic, centered vector-style logo emblem/symbol on a solid uncluttered studio background. Focus on memorable geometric symbolism and crisp silhouette.
        """.trimIndent()

        val art = buildArtDirection(artBrief)
        val finalImagePrompt = "${art.expandedPrompt}, ${style.promptHint}, color palette: $colorPalette, centered minimalist brand logo mark, crisp vector edges, studio presentation"
        val bitmap = generateImageBitmap(finalImagePrompt, "1:1")
        return ImageGenerationOutput(
            bitmap = bitmap,
            expandedPrompt = finalImagePrompt,
            suggestedHeadline = businessName,
            modelUsed = IMAGE_MODEL
        )
    }

    suspend fun generateBanner(
        businessName: String,
        headline: String,
        description: String,
        preset: BannerPreset,
        style: PosterStyle,
        languageMode: ContentLanguageMode
    ): ImageGenerationOutput {
        val artBrief = """
            Create an art direction prompt for a wide commercial banner / cover graphic.
            Brand: $businessName
            Headline Theme: $headline
            Details: $description
            Banner Format: ${preset.labelEn} (${preset.aspectRatioCode})
            Visual Style: ${style.promptHint}
            Language for suggestedHeadline: ${languageMode.labelEn}.
            IMPORTANT for expandedPrompt: Compose a sleek commercial banner background with focal subject offset cleanly so central/side typography remains spacious and uncluttered. Avoid garbled small text.
        """.trimIndent()

        val art = buildArtDirection(artBrief)
        val finalImagePrompt = "${art.expandedPrompt}, ${style.promptHint}, wide commercial cover banner, studio lighting, crisp depth"
        val bitmap = generateImageBitmap(finalImagePrompt, preset.aspectRatioCode)
        return ImageGenerationOutput(
            bitmap = bitmap,
            expandedPrompt = finalImagePrompt,
            suggestedHeadline = headline.ifBlank { art.suggestedHeadline.ifBlank { businessName } },
            modelUsed = IMAGE_MODEL
        )
    }

    suspend fun generateVideoAdPlan(
        businessName: String,
        description: String,
        offer: String,
        languageCode: String,
        onPartialUpdate: ((String) -> Unit)? = null
    ): Pair<VideoAdPlan, String> {
        val langPrompt = if (languageCode == "ur") {
            "Write headline, subtitle, and voiceoverLine in natural persuasive Urdu (اردو). Keep visualPrompt in English."
        } else {
            "Write headline, subtitle, voiceoverLine, and visualPrompt in crisp commercial English."
        }
        val prompt = """
            You are a commercial video director. Plan a 3-scene vertical mobile video advertisement (around 10-12 seconds total).
            Business Name: $businessName
            Offer/Product: $offer
            Description: $description
            $langPrompt
            Ensure visualPrompt describes rich cinematic commercial imagery with no embedded text, suitable for luxury dark & gold advertising.
        """.trimIndent()

        return runTextWithFallback(primaryVideoPlanModel, fallbackVideoPlanModel) { model, usedModel ->
            val jsonStr = streamStructuredJson(model, prompt, onPartialUpdate)
            val json = JSONObject(jsonStr)
            val scenesArr = json.getJSONArray("scenes")
            val scenes = (0 until scenesArr.length()).map { idx ->
                val obj = scenesArr.getJSONObject(idx)
                VideoScenePlan(
                    sceneNumber = obj.optInt("sceneNumber", idx + 1),
                    headline = obj.optString("headline"),
                    subtitle = obj.optString("subtitle"),
                    voiceoverLine = obj.optString("voiceoverLine"),
                    visualPrompt = obj.optString("visualPrompt"),
                    transitionType = obj.optString("transitionType", "fade"),
                    durationSeconds = obj.optInt("durationSeconds", 3).coerceIn(3, 5)
                )
            }
            VideoAdPlan(
                title = json.optString("title", "$businessName Ad"),
                businessName = businessName,
                languageCode = languageCode,
                musicMood = json.optString("musicMood", "Luxury Warm"),
                scenes = scenes
            ) to usedModel
        }
    }

    suspend fun generateVideoSceneBitmap(visualPrompt: String): Bitmap {
        val prompt = "$visualPrompt, cinematic luxury commercial photography, dramatic warm gold rim light, dark moody studio atmosphere, vertical 9:16 framing, no text, no watermarks"
        return generateImageBitmap(prompt, "9:16")
    }
}
