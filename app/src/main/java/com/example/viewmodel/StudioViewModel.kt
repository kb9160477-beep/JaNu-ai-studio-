package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiStudioEngine
import com.example.data.FirestoreStudioRepository
import com.example.data.LocalCreationsRepository
import com.example.data.PreferencesRepository
import com.example.localization.StudioLocalization
import com.example.media.BrandOverlayRenderer
import com.example.media.VideoAdComposer
import com.example.model.ApiUsageLog
import com.example.model.AppLanguage
import com.example.model.BannerPreset
import com.example.model.ContentLanguageMode
import com.example.model.CreationItem
import com.example.model.LogoStyle
import com.example.model.PosterLayout
import com.example.model.PosterStyle
import com.example.model.SocialContentResult
import com.example.model.SocialPlatform
import com.example.model.SocialTone
import com.example.model.StudioCategory
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.VideoAdPlan
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "StudioViewModel"
private const val ADMIN_EMAIL = "kb9160477@gmail.com"

data class GeneratedDesignArtifact(
    val bitmap: Bitmap,
    val title: String,
    val category: StudioCategory,
    val businessName: String,
    val description: String,
    val promptUsed: String,
    val languageCode: String,
    val aspectRatio: String,
    val suggestedHeadline: String
)

data class GeneratedVideoArtifact(
    val plan: VideoAdPlan,
    val mp4File: File,
    val sceneBitmaps: List<Bitmap>,
    val businessName: String,
    val description: String
)

class StudioViewModel(
    private val aiEngine: AiStudioEngine,
    private val localRepo: LocalCreationsRepository,
    private val prefsRepo: PreferencesRepository,
    private val videoComposer: VideoAdComposer,
    private val firestoreRepo: FirestoreStudioRepository?,
    private val currentUserId: String?,
    private val currentUserEmail: String?
) : ViewModel() {

    val isGuestMode: Boolean get() = currentUserId == null || firestoreRepo == null

    val languageState: StateFlow<AppLanguage> = prefsRepo.languageFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppLanguage.ENGLISH)

    val isAdminUser: Boolean = currentUserEmail.equals(ADMIN_EMAIL, ignoreCase = true)

    val userProfileState: StateFlow<UserProfile?> = if (firestoreRepo != null && currentUserId != null) {
        flow {
            emitAll(firestoreRepo.observeUserProfile(currentUserId))
        }.catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            Log.w(TAG, "Profile observation failed", fsErr ?: error)
            emit(null)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)
    } else {
        MutableStateFlow<UserProfile?>(null).asStateFlow()
    }

    val creationsState: StateFlow<UiState<List<CreationItem>>> =
        if (firestoreRepo != null && currentUserId != null) {
            firestoreRepo.observeCreations(currentUserId)
                .map<List<CreationItem>, UiState<List<CreationItem>>> { UiState.Success(it) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val root = fsErr ?: error
                    Log.w(TAG, "Creations stream failed", root)
                    emit(UiState.Error(root.message ?: "Failed to load creations"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
        } else {
            localRepo.observeGuestCreations()
                .map<List<CreationItem>, UiState<List<CreationItem>>> { UiState.Success(it) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
        }

    val adminUsersState: StateFlow<UiState<List<UserProfile>>> =
        if (firestoreRepo != null && isAdminUser) {
            firestoreRepo.observeAllUsersForAdmin()
                .map<List<UserProfile>, UiState<List<UserProfile>>> { UiState.Success(it) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(UiState.Error((fsErr ?: error).message ?: "Failed to load users"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
        } else {
            MutableStateFlow<UiState<List<UserProfile>>>(UiState.Idle).asStateFlow()
        }

    val adminLogsState: StateFlow<UiState<List<ApiUsageLog>>> =
        if (firestoreRepo != null && isAdminUser) {
            firestoreRepo.observeAllApiLogsForAdmin()
                .map<List<ApiUsageLog>, UiState<List<ApiUsageLog>>> { UiState.Success(it) }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(UiState.Error((fsErr ?: error).message ?: "Failed to load API logs"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
        } else {
            MutableStateFlow<UiState<List<ApiUsageLog>>>(UiState.Idle).asStateFlow()
        }

    private val _posterState = MutableStateFlow<UiState<GeneratedDesignArtifact>>(UiState.Idle)
    val posterState: StateFlow<UiState<GeneratedDesignArtifact>> = _posterState.asStateFlow()

    private val _logoState = MutableStateFlow<UiState<GeneratedDesignArtifact>>(UiState.Idle)
    val logoState: StateFlow<UiState<GeneratedDesignArtifact>> = _logoState.asStateFlow()

    private val _bannerState = MutableStateFlow<UiState<GeneratedDesignArtifact>>(UiState.Idle)
    val bannerState: StateFlow<UiState<GeneratedDesignArtifact>> = _bannerState.asStateFlow()

    private val _videoState = MutableStateFlow<UiState<GeneratedVideoArtifact>>(UiState.Idle)
    val videoState: StateFlow<UiState<GeneratedVideoArtifact>> = _videoState.asStateFlow()

    private val _videoProgress = MutableStateFlow(0f)
    val videoProgress: StateFlow<Float> = _videoProgress.asStateFlow()

    private val _socialState = MutableStateFlow<UiState<SocialContentResult>>(UiState.Idle)
    val socialState: StateFlow<UiState<SocialContentResult>> = _socialState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        if (firestoreRepo != null && currentUserId != null) {
            viewModelScope.launch {
                val langCode = languageState.value.code
                firestoreRepo.ensureUserProfile(langCode)
            }
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            prefsRepo.setLanguage(language)
            firestoreRepo?.updatePreferredLanguage(language.code)
        }
    }

    private fun checkQuotaOrBlocked(): String? {
        val strings = StudioLocalization.get(languageState.value)
        val profile = userProfileState.value ?: return null
        if (profile.blocked) return strings.accountBlockedError
        if (profile.generationsToday >= profile.dailyLimit) return strings.quotaExceededError
        return null
    }

    private suspend fun logTelemetry(
        featureType: StudioCategory,
        modelName: String,
        status: String,
        errorMessage: String,
        startMs: Long
    ) {
        if (firestoreRepo == null) return
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        firestoreRepo.recordGenerationUsage(
            featureType = featureType.firestoreValue,
            modelName = modelName,
            status = status,
            errorMessage = errorMessage,
            latencyMs = latency
        )
    }

    fun generatePoster(
        businessName: String,
        product: String,
        offer: String,
        phone: String,
        description: String,
        style: PosterStyle,
        layout: PosterLayout,
        languageMode: ContentLanguageMode,
        stampDetails: Boolean
    ) {
        val strings = StudioLocalization.get(languageState.value)
        if (businessName.isBlank() && description.isBlank()) {
            _posterState.value = UiState.Error(strings.validationRequiredError)
            return
        }
        checkQuotaOrBlocked()?.let { err ->
            _posterState.value = UiState.Error(err)
            return
        }
        viewModelScope.launch {
            _posterState.value = UiState.Loading
            val startMs = System.currentTimeMillis()
            try {
                val out = aiEngine.generatePoster(
                    businessName = businessName,
                    product = product,
                    offer = offer,
                    phone = phone,
                    description = description,
                    style = style,
                    layout = layout,
                    languageMode = languageMode
                )
                val finalBitmap = if (stampDetails) {
                    BrandOverlayRenderer.applyCrispBrandStamp(
                        source = out.bitmap,
                        businessName = businessName,
                        headline = out.suggestedHeadline,
                        offer = offer,
                        phone = phone
                    )
                } else {
                    out.bitmap
                }
                _posterState.value = UiState.Success(
                    GeneratedDesignArtifact(
                        bitmap = finalBitmap,
                        title = businessName.ifBlank { product }.ifBlank { "AI Poster" },
                        category = StudioCategory.POSTER,
                        businessName = businessName,
                        description = description,
                        promptUsed = out.expandedPrompt,
                        languageCode = languageMode.code,
                        aspectRatio = layout.aspectRatioCode,
                        suggestedHeadline = out.suggestedHeadline
                    )
                )
                logTelemetry(StudioCategory.POSTER, out.modelUsed, "SUCCESS", "", startMs)
            } catch (e: TimeoutCancellationException) {
                logTelemetry(StudioCategory.POSTER, "gemini-nano-banana-2.1", "ERROR", "Timed out", startMs)
                _posterState.value = UiState.Error("Poster generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Poster generation failed", e)
                val msg = e.localizedMessage ?: "Poster generation failed."
                logTelemetry(StudioCategory.POSTER, "gemini-nano-banana-2.1", "ERROR", msg, startMs)
                _posterState.value = UiState.Error(msg)
            }
        }
    }

    fun generateLogo(
        businessName: String,
        tagline: String,
        description: String,
        style: LogoStyle,
        colorPalette: String
    ) {
        val strings = StudioLocalization.get(languageState.value)
        if (businessName.isBlank() && description.isBlank()) {
            _logoState.value = UiState.Error(strings.validationRequiredError)
            return
        }
        checkQuotaOrBlocked()?.let { err ->
            _logoState.value = UiState.Error(err)
            return
        }
        viewModelScope.launch {
            _logoState.value = UiState.Loading
            val startMs = System.currentTimeMillis()
            try {
                val out = aiEngine.generateLogo(
                    businessName = businessName,
                    tagline = tagline,
                    description = description,
                    style = style,
                    colorPalette = colorPalette
                )
                _logoState.value = UiState.Success(
                    GeneratedDesignArtifact(
                        bitmap = out.bitmap,
                        title = businessName.ifBlank { "AI Logo" },
                        category = StudioCategory.LOGO,
                        businessName = businessName,
                        description = description,
                        promptUsed = out.expandedPrompt,
                        languageCode = languageState.value.code,
                        aspectRatio = "1:1",
                        suggestedHeadline = businessName
                    )
                )
                logTelemetry(StudioCategory.LOGO, out.modelUsed, "SUCCESS", "", startMs)
            } catch (e: TimeoutCancellationException) {
                logTelemetry(StudioCategory.LOGO, "gemini-nano-banana-2.1", "ERROR", "Timed out", startMs)
                _logoState.value = UiState.Error("Logo generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Logo generation failed", e)
                val msg = e.localizedMessage ?: "Logo generation failed."
                logTelemetry(StudioCategory.LOGO, "gemini-nano-banana-2.1", "ERROR", msg, startMs)
                _logoState.value = UiState.Error(msg)
            }
        }
    }

    fun generateBanner(
        businessName: String,
        headline: String,
        description: String,
        preset: BannerPreset,
        style: PosterStyle,
        languageMode: ContentLanguageMode,
        stampDetails: Boolean
    ) {
        val strings = StudioLocalization.get(languageState.value)
        if (businessName.isBlank() && description.isBlank()) {
            _bannerState.value = UiState.Error(strings.validationRequiredError)
            return
        }
        checkQuotaOrBlocked()?.let { err ->
            _bannerState.value = UiState.Error(err)
            return
        }
        viewModelScope.launch {
            _bannerState.value = UiState.Loading
            val startMs = System.currentTimeMillis()
            try {
                val out = aiEngine.generateBanner(
                    businessName = businessName,
                    headline = headline,
                    description = description,
                    preset = preset,
                    style = style,
                    languageMode = languageMode
                )
                val resized = BrandOverlayRenderer.resizeToExactPreset(
                    out.bitmap,
                    preset.exportWidth,
                    preset.exportHeight
                )
                val finalBitmap = if (stampDetails) {
                    BrandOverlayRenderer.applyCrispBrandStamp(
                        source = resized,
                        businessName = businessName,
                        headline = headline.ifBlank { out.suggestedHeadline },
                        offer = "",
                        phone = ""
                    )
                } else {
                    resized
                }
                _bannerState.value = UiState.Success(
                    GeneratedDesignArtifact(
                        bitmap = finalBitmap,
                        title = "${businessName.ifBlank { "Banner" }} (${preset.aspectRatioCode})",
                        category = StudioCategory.BANNER,
                        businessName = businessName,
                        description = description,
                        promptUsed = out.expandedPrompt,
                        languageCode = languageMode.code,
                        aspectRatio = preset.aspectRatioCode,
                        suggestedHeadline = out.suggestedHeadline
                    )
                )
                logTelemetry(StudioCategory.BANNER, out.modelUsed, "SUCCESS", "", startMs)
            } catch (e: TimeoutCancellationException) {
                logTelemetry(StudioCategory.BANNER, "gemini-nano-banana-2.1", "ERROR", "Timed out", startMs)
                _bannerState.value = UiState.Error("Banner generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Banner generation failed", e)
                val msg = e.localizedMessage ?: "Banner generation failed."
                logTelemetry(StudioCategory.BANNER, "gemini-nano-banana-2.1", "ERROR", msg, startMs)
                _bannerState.value = UiState.Error(msg)
            }
        }
    }

    fun generateSocialContent(
        businessName: String,
        product: String,
        offer: String,
        description: String,
        platform: SocialPlatform,
        tone: SocialTone,
        languageMode: ContentLanguageMode
    ) {
        val strings = StudioLocalization.get(languageState.value)
        if (businessName.isBlank() && description.isBlank()) {
            _socialState.value = UiState.Error(strings.validationRequiredError)
            return
        }
        checkQuotaOrBlocked()?.let { err ->
            _socialState.value = UiState.Error(err)
            return
        }
        viewModelScope.launch {
            _socialState.value = UiState.Loading
            val startMs = System.currentTimeMillis()
            try {
                val (result, usedModel) = aiEngine.generateSocialContent(
                    businessName = businessName,
                    product = product,
                    offer = offer,
                    description = description,
                    platform = platform,
                    tone = tone,
                    languageMode = languageMode
                ) { partial ->
                    if (partial.isNotBlank()) {
                        _socialState.value = UiState.Streaming(partial)
                    }
                }
                _socialState.value = UiState.Success(result)
                logTelemetry(StudioCategory.SOCIAL, usedModel, "SUCCESS", "", startMs)
            } catch (e: TimeoutCancellationException) {
                logTelemetry(StudioCategory.SOCIAL, "gemini-4-hydrogen", "ERROR", "Timed out", startMs)
                _socialState.value = UiState.Error("Copy generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Social copy generation failed", e)
                val msg = e.localizedMessage ?: "Failed to generate social media content."
                logTelemetry(StudioCategory.SOCIAL, "gemini-4-hydrogen", "ERROR", msg, startMs)
                _socialState.value = UiState.Error(msg)
            }
        }
    }

    fun generateVideoAd(
        context: Context,
        businessName: String,
        offer: String,
        description: String,
        voiceLanguageCode: String
    ) {
        val strings = StudioLocalization.get(languageState.value)
        if (businessName.isBlank() && description.isBlank()) {
            _videoState.value = UiState.Error(strings.validationRequiredError)
            return
        }
        checkQuotaOrBlocked()?.let { err ->
            _videoState.value = UiState.Error(err)
            return
        }
        viewModelScope.launch {
            _videoState.value = UiState.Loading
            _videoProgress.value = 0.05f
            val startMs = System.currentTimeMillis()
            try {
                val (plan, _) = aiEngine.generateVideoAdPlan(
                    businessName = businessName,
                    description = description,
                    offer = offer,
                    languageCode = voiceLanguageCode
                )
                _videoProgress.value = 0.20f

                val sceneBitmaps = mutableListOf<Bitmap>()
                val totalScenes = plan.scenes.size.coerceAtLeast(1)
                plan.scenes.forEachIndexed { idx, scene ->
                    val bmp = aiEngine.generateVideoSceneBitmap(scene.visualPrompt)
                    sceneBitmaps.add(bmp)
                    _videoProgress.value = 0.20f + ((idx + 1).toFloat() / totalScenes) * 0.40f
                }

                val outFile = File(context.cacheDir, "janu_ad_${System.currentTimeMillis()}.mp4")
                val composeResult = videoComposer.composeMp4(
                    plan = plan,
                    sceneBitmaps = sceneBitmaps,
                    outputFile = outFile
                ) { ratio ->
                    _videoProgress.value = 0.60f + ratio * 0.40f
                }

                val mp4 = composeResult.getOrThrow()
                _videoState.value = UiState.Success(
                    GeneratedVideoArtifact(
                        plan = plan,
                        mp4File = mp4,
                        sceneBitmaps = sceneBitmaps,
                        businessName = businessName,
                        description = description
                    )
                )
                logTelemetry(StudioCategory.VIDEO, "gemini-4-hydrogen+nano-banana-2.1", "SUCCESS", "", startMs)
            } catch (e: TimeoutCancellationException) {
                logTelemetry(StudioCategory.VIDEO, "gemini-nano-banana-2.1", "ERROR", "Timed out", startMs)
                _videoState.value = UiState.Error("Video ad generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video ad generation failed", e)
                val msg = e.localizedMessage ?: "Video ad generation failed."
                logTelemetry(StudioCategory.VIDEO, "gemini-nano-banana-2.1", "ERROR", msg, startMs)
                _videoState.value = UiState.Error(msg)
            }
        }
    }

    fun saveDesignToCreations(artifact: GeneratedDesignArtifact) {
        val strings = StudioLocalization.get(languageState.value)
        viewModelScope.launch {
            try {
                val fileName = localRepo.saveBitmapToLocalFile(
                    artifact.bitmap,
                    artifact.category.firestoreValue.lowercase()
                )
                val item = CreationItem(
                    userId = currentUserId ?: "guest",
                    title = artifact.title,
                    category = artifact.category.firestoreValue,
                    businessName = artifact.businessName,
                    description = artifact.description,
                    promptUsed = artifact.promptUsed,
                    language = artifact.languageCode,
                    aspectRatio = artifact.aspectRatio,
                    localFileName = fileName,
                    textContent = artifact.suggestedHeadline,
                    hasMedia = true
                )
                val result = if (firestoreRepo != null && currentUserId != null) {
                    firestoreRepo.saveCreation(item)
                } else {
                    localRepo.saveGuestCreation(item)
                }
                result.onSuccess {
                    _toastMessage.value = strings.savedSuccessToast
                }.onFailure { err ->
                    _toastMessage.value = err.localizedMessage ?: "Failed to save creation."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _toastMessage.value = e.localizedMessage ?: "Failed to save creation."
            }
        }
    }

    fun saveVideoToCreations(artifact: GeneratedVideoArtifact) {
        val strings = StudioLocalization.get(languageState.value)
        viewModelScope.launch {
            try {
                val fileName = localRepo.copyVideoToLocalFile(artifact.mp4File, "video_ad")
                val item = CreationItem(
                    userId = currentUserId ?: "guest",
                    title = artifact.plan.title.ifBlank { "${artifact.businessName} Video Ad" },
                    category = StudioCategory.VIDEO.firestoreValue,
                    businessName = artifact.businessName,
                    description = artifact.description,
                    promptUsed = artifact.plan.scenes.joinToString(" | ") { it.visualPrompt },
                    language = artifact.plan.languageCode,
                    aspectRatio = "9:16",
                    localFileName = fileName,
                    textContent = artifact.plan.toScriptSummary(),
                    hasMedia = true
                )
                val result = if (firestoreRepo != null && currentUserId != null) {
                    firestoreRepo.saveCreation(item)
                } else {
                    localRepo.saveGuestCreation(item)
                }
                result.onSuccess {
                    _toastMessage.value = strings.savedSuccessToast
                }.onFailure { err ->
                    _toastMessage.value = err.localizedMessage ?: "Failed to save video."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _toastMessage.value = e.localizedMessage ?: "Failed to save video."
            }
        }
    }

    fun saveSocialCopyToCreations(
        businessName: String,
        description: String,
        languageCode: String,
        resultData: SocialContentResult
    ) {
        val strings = StudioLocalization.get(languageState.value)
        viewModelScope.launch {
            val item = CreationItem(
                userId = currentUserId ?: "guest",
                title = resultData.headline.take(80).ifBlank { "$businessName Copy" },
                category = StudioCategory.SOCIAL.firestoreValue,
                businessName = businessName,
                description = description,
                promptUsed = "Social content for $businessName",
                language = languageCode,
                aspectRatio = "TEXT",
                localFileName = "",
                textContent = resultData.toFormattedText(),
                hasMedia = false
            )
            val saveRes = if (firestoreRepo != null && currentUserId != null) {
                firestoreRepo.saveCreation(item)
            } else {
                localRepo.saveGuestCreation(item)
            }
            saveRes.onSuccess {
                _toastMessage.value = strings.savedSuccessToast
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Failed to save copy."
            }
        }
    }

    fun exportImageToGallery(bitmap: Bitmap, title: String) {
        val strings = StudioLocalization.get(languageState.value)
        viewModelScope.launch {
            localRepo.exportImageToGallery(bitmap, title)
                .onSuccess { _toastMessage.value = strings.exportedGalleryToast }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Export failed." }
        }
    }

    fun exportVideoToGallery(videoFile: File, title: String) {
        val strings = StudioLocalization.get(languageState.value)
        viewModelScope.launch {
            localRepo.exportVideoToGallery(videoFile, title)
                .onSuccess { _toastMessage.value = strings.exportedGalleryToast }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Video export failed." }
        }
    }

    fun renameCreation(item: CreationItem, newTitle: String) {
        viewModelScope.launch {
            val res = if (firestoreRepo != null && currentUserId != null) {
                firestoreRepo.renameCreation(item.id, newTitle)
            } else {
                localRepo.renameGuestCreation(item.id, newTitle)
            }
            res.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Rename failed."
            }
        }
    }

    fun deleteCreation(item: CreationItem) {
        viewModelScope.launch {
            val res = if (firestoreRepo != null && currentUserId != null) {
                localRepo.deleteMediaFile(item.localFileName)
                firestoreRepo.deleteCreation(item.id)
            } else {
                localRepo.deleteGuestCreation(item.id, item.localFileName)
            }
            res.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Delete failed."
            }
        }
    }

    fun getMediaFile(fileName: String): File? = localRepo.getMediaFile(fileName)

    fun getShareUri(fileName: String): Uri? = localRepo.getShareUri(fileName)

    fun adminUpdateUser(targetUserId: String, dailyLimit: Long, blocked: Boolean) {
        if (firestoreRepo == null || !isAdminUser) return
        viewModelScope.launch {
            firestoreRepo.adminUpdateUser(targetUserId, dailyLimit, blocked)
                .onSuccess { _toastMessage.value = "Updated user quota & status" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Admin update failed." }
        }
    }
}
