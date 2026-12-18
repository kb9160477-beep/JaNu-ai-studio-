package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localization.StudioStrings
import com.example.model.AppLanguage
import com.example.model.ContentLanguageMode
import com.example.model.SocialContentResult
import com.example.model.SocialPlatform
import com.example.model.SocialTone
import com.example.model.UiState
import com.example.ui.components.AiErrorCard
import com.example.ui.components.AiGeneratingCard
import com.example.ui.components.ChipSelectorSection
import com.example.ui.components.GoldPrimaryButton
import com.example.ui.components.StudioTextField
import com.example.ui.components.StudioTopBar
import com.example.ui.components.VideoPlayerBox
import com.example.viewmodel.StudioViewModel

@Composable
fun VideoAdGeneratorScreen(
    viewModel: StudioViewModel,
    strings: StudioStrings,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.videoState.collectAsStateWithLifecycle()
    val progress by viewModel.videoProgress.collectAsStateWithLifecycle()

    var businessName by rememberSaveable { mutableStateOf("") }
    var offer by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var voiceLanguage by rememberSaveable { mutableStateOf(language) }

    val triggerGenerate = {
        viewModel.generateVideoAd(
            context = context,
            businessName = businessName,
            offer = offer,
            description = description,
            voiceLanguageCode = voiceLanguage.code
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = strings.toolVideoTitle,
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
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.videoApiNoticeTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = strings.videoApiNoticeBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                StudioTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = strings.businessNameLabel,
                    testTag = "video_business_input"
                )
                StudioTextField(
                    value = offer,
                    onValueChange = { offer = it },
                    label = strings.offerLabel,
                    testTag = "video_offer_input"
                )
                StudioTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = strings.descriptionLabel,
                    minLines = 3,
                    maxLines = 5,
                    testTag = "video_description_input"
                )

                ChipSelectorSection(
                    label = strings.contentLanguageLabel,
                    items = AppLanguage.entries,
                    selectedItem = voiceLanguage,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { voiceLanguage = it }
                )

                GoldPrimaryButton(
                    text = strings.generateVideoBtn,
                    onClick = triggerGenerate,
                    isLoading = state is UiState.Loading,
                    testTag = "generate_video_button"
                )

                when (val s = state) {
                    is UiState.Loading -> AiGeneratingCard(
                        message = strings.generatingVideoMsg,
                        progress = progress
                    )
                    is UiState.Error -> AiErrorCard(
                        message = s.message,
                        retryLabel = strings.retryBtn,
                        onRetry = triggerGenerate
                    )
                    is UiState.Success -> {
                        val artifact = s.data
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = artifact.plan.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                VideoPlayerBox(videoFile = artifact.mp4File)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { viewModel.saveVideoToCreations(artifact) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(strings.saveCreationBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.exportVideoToGallery(artifact.mp4File, artifact.plan.title) },
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(strings.downloadGalleryBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                artifact.mp4File
                                            )
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/mp4"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, artifact.plan.title))
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = strings.shareBtn,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                artifact.plan.scenes.forEach { scene ->
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Scene ${scene.sceneNumber} (${scene.durationSeconds}s)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = scene.headline,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = scene.voiceoverLine,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun SocialMediaContentScreen(
    viewModel: StudioViewModel,
    strings: StudioStrings,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by viewModel.socialState.collectAsStateWithLifecycle()

    var businessName by rememberSaveable { mutableStateOf("") }
    var product by rememberSaveable { mutableStateOf("") }
    var offer by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf(SocialPlatform.INSTAGRAM) }
    var tone by rememberSaveable { mutableStateOf(SocialTone.LUXURY) }
    var contentLang by rememberSaveable { mutableStateOf(ContentLanguageMode.BILINGUAL) }

    val triggerGenerate = {
        viewModel.generateSocialContent(
            businessName = businessName,
            product = product,
            offer = offer,
            description = description,
            platform = platform,
            tone = tone,
            languageMode = contentLang
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = strings.toolSocialTitle,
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
                    testTag = "social_business_input"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioTextField(
                        value = product,
                        onValueChange = { product = it },
                        label = strings.productLabel,
                        modifier = Modifier.weight(1f),
                        testTag = "social_product_input"
                    )
                    StudioTextField(
                        value = offer,
                        onValueChange = { offer = it },
                        label = strings.offerLabel,
                        modifier = Modifier.weight(1f),
                        testTag = "social_offer_input"
                    )
                }
                StudioTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = strings.descriptionLabel,
                    minLines = 3,
                    maxLines = 5,
                    testTag = "social_description_input"
                )

                ChipSelectorSection(
                    label = strings.platformLabel,
                    items = SocialPlatform.entries,
                    selectedItem = platform,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { platform = it }
                )

                ChipSelectorSection(
                    label = strings.toneLabel,
                    items = SocialTone.entries,
                    selectedItem = tone,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { tone = it }
                )

                ChipSelectorSection(
                    label = strings.contentLanguageLabel,
                    items = ContentLanguageMode.entries,
                    selectedItem = contentLang,
                    itemLabel = { if (language == AppLanguage.URDU) it.labelUr else it.labelEn },
                    onSelect = { contentLang = it }
                )

                GoldPrimaryButton(
                    text = strings.generateSocialBtn,
                    onClick = triggerGenerate,
                    isLoading = state is UiState.Loading || state is UiState.Streaming,
                    testTag = "generate_social_button"
                )

                when (val s = state) {
                    is UiState.Loading -> AiGeneratingCard(message = strings.generatingCopyMsg)
                    is UiState.Streaming -> AiGeneratingCard(message = "${strings.generatingCopyMsg}\n\n${s.partialText.takeLast(140)}")
                    is UiState.Error -> AiErrorCard(
                        message = s.message,
                        retryLabel = strings.retryBtn,
                        onRetry = triggerGenerate
                    )
                    is UiState.Success -> {
                        val copyResult: SocialContentResult = s.data
                        val formatted = copyResult.toFormattedText()
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = copyResult.headline,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = copyResult.caption,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Text(
                                        text = copyResult.shortPromo,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                Text(
                                    text = copyResult.productDescription,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = copyResult.callToAction,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = copyResult.hashtags.joinToString(" "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.saveSocialCopyToCreations(
                                                businessName = businessName,
                                                description = description,
                                                languageCode = contentLang.code,
                                                resultData = copyResult
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(strings.saveCreationBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = { clipboard.setText(AnnotatedString(formatted)) },
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(strings.copyAllBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = {
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, formatted)
                                            }
                                            context.startActivity(Intent.createChooser(intent, copyResult.headline))
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = strings.shareBtn,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
