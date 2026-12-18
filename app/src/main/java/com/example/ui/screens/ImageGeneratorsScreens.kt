package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localization.StudioStrings
import com.example.model.AppLanguage
import com.example.model.BannerPreset
import com.example.model.ContentLanguageMode
import com.example.model.LogoStyle
import com.example.model.PosterLayout
import com.example.model.PosterStyle
import com.example.model.UiState
import com.example.ui.components.AiErrorCard
import com.example.ui.components.AiGeneratingCard
import com.example.ui.components.ChipSelectorSection
import com.example.ui.components.GeneratedDesignResultCard
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.StudioTextField
import com.example.ui.components.StudioTopBar
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private suspend fun shareBitmapViaChooser(context: Context, bitmap: Bitmap, title: String) {
    val uri = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "share_design_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

@Composable
fun PosterGeneratorScreen(
    viewModel: StudioViewModel,
    strings: StudioStrings,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.posterState.collectAsStateWithLifecycle()

    var businessName by rememberSaveable { mutableStateOf("") }
    var product by rememberSaveable { mutableStateOf("") }
    var offer by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(PosterStyle.LUXURY_GOLD) }
    var layout by rememberSaveable { mutableStateOf(PosterLayout.PORTRAIT_POSTER) }
    var contentLang by rememberSaveable { mutableStateOf(ContentLanguageMode.BILINGUAL) }
    var stampDetails by rememberSaveable { mutableStateOf(true) }

    val triggerGenerate = {
        viewModel.generatePoster(
            businessName = businessName,
            product = product,
            offer = offer,
            phone = phone,
            description = description,
            style = style,
            layout = layout,
            languageMode = contentLang,
            stampDetails = stampDetails
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = strings.toolPosterTitle,
            language = language,
            onToggleLanguage = onToggleLanguage,
            onBack = onBack,
            backContentDescription = strings.backLabel
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StudioTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = strings.businessNameLabel,
                    testTag = "poster_business_input"
                )
                StudioTextField(
                    value = product,
                    onValueChange = { product = it },
                    label = strings.productLabel,
                    testTag = "poster_product_input"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioTextField(
                        value = offer,
                        onValueChange = { offer = it },
                        label = strings.offerLabel,
                        modifier = Modifier.weight(1f),
                        testTag = "poster_offer_input"
                    )
                    StudioTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = strings.phoneLabel,
                        modifier = Modifier.weight(1f),
                        testTag = "poster_phone_input"
                    )
                }
                StudioTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = strings.descriptionLabel,
                    minLines = 3,
                    maxLines = 5,
                    testTag = "poster_description_input"
                )

                ChipSelectorSection(
                    label = strings.styleLabel,
                    items = PosterStyle.entries,
                    selectedItem = style,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { style = it }
                )

                ChipSelectorSection(
                    label = strings.layoutLabel,
                    items = PosterLayout.entries,
                    selectedItem = layout,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { layout = it }
                )

                ChipSelectorSection(
                    label = strings.contentLanguageLabel,
                    items = ContentLanguageMode.entries,
                    selectedItem = contentLang,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { contentLang = it }
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = strings.stampDetailsLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.stampDetailsDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = stampDetails,
                            onCheckedChange = { stampDetails = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }

                GoldPrimaryButton(
                    text = strings.generatePosterBtn,
                    onClick = triggerGenerate,
                    isLoading = state is UiState.Loading,
                    testTag = "generate_poster_button"
                )

                when (val s = state) {
                    is UiState.Loading -> AiGeneratingCard(message = strings.generatingDesignMsg)
                    is UiState.Error -> AiErrorCard(
                        message = s.message,
                        retryLabel = strings.retryBtn,
                        onRetry = triggerGenerate
                    )
                    is UiState.Success -> {
                        val artifact = s.data
                        GeneratedDesignResultCard(
                            bitmap = artifact.bitmap,
                            strings = strings,
                            aspectRatioLabel = artifact.aspectRatio,
                            onSaveToCreations = { viewModel.saveDesignToCreations(artifact) },
                            onDownloadGallery = { viewModel.exportImageToGallery(artifact.bitmap, artifact.title) },
                            onShare = {
                                scope.launch { shareBitmapViaChooser(context, artifact.bitmap, artifact.title) }
                            }
                        )
                    }
                    else -> Unit
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun LogoGeneratorScreen(
    viewModel: StudioViewModel,
    strings: StudioStrings,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.logoState.collectAsStateWithLifecycle()

    var businessName by rememberSaveable { mutableStateOf("") }
    var tagline by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(LogoStyle.LUXURY_EMBLEM) }
    val palettes = remember {
        listOf(
            "Metallic Gold & Obsidian",
            "Emerald & Champagne",
            "Royal Navy & Silver",
            "Crimson & Charcoal",
            "Minimalist Monochrome"
        )
    }
    var selectedPalette by rememberSaveable { mutableStateOf(palettes.first()) }

    val triggerGenerate = {
        viewModel.generateLogo(
            businessName = businessName,
            tagline = tagline,
            description = description,
            style = style,
            colorPalette = selectedPalette
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = strings.toolLogoTitle,
            language = language,
            onToggleLanguage = onToggleLanguage,
            onBack = onBack,
            backContentDescription = strings.backLabel
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StudioTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = strings.businessNameLabel,
                    testTag = "logo_business_input"
                )
                StudioTextField(
                    value = tagline,
                    onValueChange = { tagline = it },
                    label = strings.taglineLabel,
                    testTag = "logo_tagline_input"
                )
                StudioTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = strings.descriptionLabel,
                    minLines = 3,
                    maxLines = 5,
                    testTag = "logo_description_input"
                )

                ChipSelectorSection(
                    label = strings.styleLabel,
                    items = LogoStyle.entries,
                    selectedItem = style,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { style = it }
                )

                ChipSelectorSection(
                    label = strings.layoutLabel,
                    items = palettes,
                    selectedItem = selectedPalette,
                    itemLabel = { it },
                    onSelect = { selectedPalette = it }
                )

                GoldPrimaryButton(
                    text = strings.generateLogoBtn,
                    onClick = triggerGenerate,
                    isLoading = state is UiState.Loading,
                    testTag = "generate_logo_button"
                )

                when (val s = state) {
                    is UiState.Loading -> AiGeneratingCard(message = strings.generatingDesignMsg)
                    is UiState.Error -> AiErrorCard(
                        message = s.message,
                        retryLabel = strings.retryBtn,
                        onRetry = triggerGenerate
                    )
                    is UiState.Success -> {
                        val artifact = s.data
                        GeneratedDesignResultCard(
                            bitmap = artifact.bitmap,
                            strings = strings,
                            aspectRatioLabel = "1:1",
                            onSaveToCreations = { viewModel.saveDesignToCreations(artifact) },
                            onDownloadGallery = { viewModel.exportImageToGallery(artifact.bitmap, artifact.title) },
                            onShare = {
                                scope.launch { shareBitmapViaChooser(context, artifact.bitmap, artifact.title) }
                            }
                        )
                    }
                    else -> Unit
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun BannerGeneratorScreen(
    viewModel: StudioViewModel,
    strings: StudioStrings,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.bannerState.collectAsStateWithLifecycle()

    var businessName by rememberSaveable { mutableStateOf("") }
    var headline by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var preset by rememberSaveable { mutableStateOf(BannerPreset.YOUTUBE_BANNER) }
    var style by rememberSaveable { mutableStateOf(PosterStyle.LUXURY_GOLD) }
    var contentLang by rememberSaveable { mutableStateOf(ContentLanguageMode.BILINGUAL) }
    var stampDetails by rememberSaveable { mutableStateOf(true) }

    val triggerGenerate = {
        viewModel.generateBanner(
            businessName = businessName,
            headline = headline,
            description = description,
            preset = preset,
            style = style,
            languageMode = contentLang,
            stampDetails = stampDetails
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = strings.toolBannerTitle,
            language = language,
            onToggleLanguage = onToggleLanguage,
            onBack = onBack,
            backContentDescription = strings.backLabel
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ChipSelectorSection(
                    label = strings.formatLabel,
                    items = BannerPreset.entries,
                    selectedItem = preset,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { preset = it }
                )

                StudioTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = strings.businessNameLabel,
                    testTag = "banner_business_input"
                )
                StudioTextField(
                    value = headline,
                    onValueChange = { headline = it },
                    label = strings.headlineLabel,
                    testTag = "banner_headline_input"
                )
                StudioTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = strings.descriptionLabel,
                    minLines = 3,
                    maxLines = 5,
                    testTag = "banner_description_input"
                )

                ChipSelectorSection(
                    label = strings.styleLabel,
                    items = PosterStyle.entries,
                    selectedItem = style,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { style = it }
                )

                ChipSelectorSection(
                    label = strings.contentLanguageLabel,
                    items = ContentLanguageMode.entries,
                    selectedItem = contentLang,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { contentLang = it }
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = strings.stampDetailsLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.stampDetailsDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = stampDetails,
                            onCheckedChange = { stampDetails = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }

                GoldPrimaryButton(
                    text = strings.generateBannerBtn,
                    onClick = triggerGenerate,
                    isLoading = state is UiState.Loading,
                    testTag = "generate_banner_button"
                )

                when (val s = state) {
                    is UiState.Loading -> AiGeneratingCard(message = strings.generatingDesignMsg)
                    is UiState.Error -> AiErrorCard(
                        message = s.message,
                        retryLabel = strings.retryBtn,
                        onRetry = triggerGenerate
                    )
                    is UiState.Success -> {
                        val artifact = s.data
                        GeneratedDesignResultCard(
                            bitmap = artifact.bitmap,
                            strings = strings,
                            aspectRatioLabel = artifact.aspectRatio,
                            onSaveToCreations = { viewModel.saveDesignToCreations(artifact) },
                            onDownloadGallery = { viewModel.exportImageToGallery(artifact.bitmap, artifact.title) },
                            onShare = {
                                scope.launch { shareBitmapViaChooser(context, artifact.bitmap, artifact.title) }
                            }
                        )
                    }
                    else -> Unit
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
