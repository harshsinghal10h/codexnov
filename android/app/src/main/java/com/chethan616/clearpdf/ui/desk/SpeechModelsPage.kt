package com.chethan616.clearpdf.ui.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.speech.SpeechModelId
import com.chethan616.clearpdf.speech.SpeechModelPhase
import com.chethan616.clearpdf.speech.SpeechModelProgress
import com.chethan616.clearpdf.speech.SpeechModelStore
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.glass.GlassPill
import com.chethan616.clearpdf.ui.theme.Candy
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear
import java.util.Locale

@Composable
internal fun SpeechModelsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = clear
    val transfers by SpeechModelStore.progress.collectAsState()
    var selected by remember(context) { mutableStateOf(SpeechModelStore.selectedTts(context)) }
    var voiceFollowEnabled by remember(context) { mutableStateOf(SpeechModelStore.voiceFollowEnabled(context)) }
    val tinyInstalled = SpeechModelStore.isInstalled(context, SpeechModelId.TINY_VOCA)
    val kokoroInstalled = SpeechModelStore.isInstalled(context, SpeechModelId.KOKORO_82M)
    val followInstalled = SpeechModelStore.isInstalled(context, SpeechModelId.VOICE_FOLLOW)
    val tinyProgress = transfers[SpeechModelId.TINY_VOCA]
    val kokoroProgress = transfers[SpeechModelId.KOKORO_82M]
    val followProgress = transfers[SpeechModelId.VOICE_FOLLOW]

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item {
            Spacer(Modifier.height(14.dp))
            ScreenHeader(null, stringResource(R.string.settings_speech_models), onBack = onBack)
            Text(
                stringResource(R.string.settings_speech_models_body),
                style = ClearType.Body,
                color = c.inkSoft,
                modifier = Modifier.padding(horizontal = 30.dp, vertical = 10.dp),
            )
        }

        item { Section(stringResource(R.string.common_tool_read_aloud)) }
        item {
            Panel {
                SettingRow(
                    LucideIcons.AudioLines, Candy.Sky, stringResource(R.string.speech_model_system),
                    onClick = { SpeechModelStore.selectTts(context, "system"); selected = "system" },
                    value = if (selected == "system") stringResource(R.string.read_aloud_language_selected) else null,
                    first = true,
                )
            }
        }
        item {
            SpeechModelCard(
                title = stringResource(R.string.speech_model_tiny_title),
                body = stringResource(R.string.speech_model_tiny_body),
                installed = tinyInstalled,
                selected = selected == "tiny-voca",
                progress = tinyProgress,
                onSelect = { SpeechModelStore.selectTts(context, "tiny-voca"); selected = "tiny-voca" },
                onDownload = { SpeechModelStore.startDownload(context, SpeechModelId.TINY_VOCA) },
                onCancel = { SpeechModelStore.cancel(SpeechModelId.TINY_VOCA) },
                onDelete = { SpeechModelStore.delete(context, SpeechModelId.TINY_VOCA); if (selected == "tiny-voca") selected = "system" },
            )
        }
        item {
            SpeechModelCard(
                title = stringResource(R.string.speech_model_kokoro_title),
                body = stringResource(R.string.speech_model_kokoro_body),
                installed = kokoroInstalled,
                selected = selected == "kokoro",
                progress = kokoroProgress,
                onSelect = { SpeechModelStore.selectTts(context, "kokoro"); selected = "kokoro" },
                onDownload = { SpeechModelStore.startDownload(context, SpeechModelId.KOKORO_82M) },
                onCancel = { SpeechModelStore.cancel(SpeechModelId.KOKORO_82M) },
                onDelete = { SpeechModelStore.delete(context, SpeechModelId.KOKORO_82M); if (selected == "kokoro") selected = "system" },
            )
        }
        item {
            Panel {
                SettingRow(
                    LucideIcons.FileLock2, Candy.Tangerine, stringResource(R.string.speech_model_breeze_title),
                    onClick = {}, value = stringResource(R.string.speech_model_breeze_unavailable), first = true,
                )
                Text(
                    stringResource(R.string.speech_model_breeze_body),
                    style = ClearType.Caption,
                    color = c.inkSoft,
                    modifier = Modifier.padding(start = 60.dp, end = 18.dp, bottom = 14.dp),
                )
            }
        }

        item { Section(stringResource(R.string.speech_model_voice_follow_section)) }
        item {
            Panel {
                SettingRow(
                    LucideIcons.AudioLines,
                    Candy.Grape,
                    stringResource(R.string.speech_model_voice_follow_title),
                    onClick = {},
                    value = if (followInstalled) stringResource(R.string.speech_model_installed) else stringResource(R.string.speech_model_optional_download),
                    first = true,
                )
                Text(
                    stringResource(R.string.speech_model_voice_follow_body),
                    style = ClearType.Caption,
                    color = c.inkSoft,
                    modifier = Modifier.padding(start = 60.dp, end = 18.dp, bottom = 10.dp),
                )
                ModelTransferControls(
                    installed = followInstalled,
                    progress = followProgress,
                    onDownload = { SpeechModelStore.startDownload(context, SpeechModelId.VOICE_FOLLOW) },
                    onCancel = { SpeechModelStore.cancel(SpeechModelId.VOICE_FOLLOW) },
                    onDelete = { SpeechModelStore.delete(context, SpeechModelId.VOICE_FOLLOW); voiceFollowEnabled = false },
                    selectLabel = null,
                    onSelect = null,
                )
                if (followInstalled) {
                    ToggleRow(
                        LucideIcons.AudioLines, Candy.Grape,
                        stringResource(R.string.speech_model_voice_follow_enable),
                        stringResource(R.string.speech_model_voice_follow_enable_body),
                        checked = voiceFollowEnabled,
                        first = false,
                    ) {
                        voiceFollowEnabled = it
                        SpeechModelStore.setVoiceFollowEnabled(context, it)
                    }
                }
            }
        }
        item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
    }
}

@Composable
private fun SpeechModelCard(
    title: String,
    body: String,
    installed: Boolean,
    selected: Boolean,
    progress: SpeechModelProgress?,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Panel {
            SettingRow(
                if (selected) LucideIcons.Check else LucideIcons.AudioLines,
                if (selected) Candy.Sky else Candy.Grape,
                title,
                onClick = if (installed) onSelect else onDownload,
                value = if (selected) stringResource(R.string.speech_model_selected)
                    else if (installed) stringResource(R.string.speech_model_installed)
                    else stringResource(R.string.speech_model_optional_download),
                first = true,
            )
            Text(body, style = ClearType.Caption, color = clear.inkSoft, modifier = Modifier.padding(start = 60.dp, end = 18.dp, bottom = 10.dp))
            ModelTransferControls(
                installed, progress, onDownload, onCancel, onDelete,
                selectLabel = if (selected) stringResource(R.string.speech_model_selected) else stringResource(R.string.speech_model_use),
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun ModelTransferControls(
    installed: Boolean,
    progress: SpeechModelProgress?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    selectLabel: String?,
    onSelect: (() -> Unit)?,
) {
    val active = progress?.phase == SpeechModelPhase.DOWNLOADING || progress?.phase == SpeechModelPhase.EXTRACTING
    Column(Modifier.fillMaxWidth().padding(start = 60.dp, end = 16.dp, bottom = 14.dp)) {
        if (active && progress != null) {
            if (progress.phase == SpeechModelPhase.DOWNLOADING && progress.totalBytes > 0) {
                val value = (progress.bytesRead.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(
                        R.string.speech_model_transfer_progress,
                        progress.fileName,
                        formatBytes(progress.bytesRead),
                        formatBytes(progress.totalBytes),
                    ),
                    style = ClearType.Caption,
                    color = clear.inkSoft,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    if (progress.phase == SpeechModelPhase.EXTRACTING) stringResource(R.string.speech_model_extracting)
                    else stringResource(R.string.speech_model_transfer_started, progress.fileName),
                    style = ClearType.Caption,
                    color = clear.inkSoft,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                GlassPill(onClick = onCancel, height = 36.dp, tint = Candy.Tomato) {
                    Text(stringResource(R.string.common_cancel), style = ClearType.Label, color = clear.ink)
                }
            }
        } else {
            progress?.error?.let {
                Text(stringResource(R.string.speech_model_transfer_failed), style = ClearType.Caption, color = Candy.Tomato, modifier = Modifier.padding(bottom = 6.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (installed && onSelect != null && selectLabel != null && selectLabel != stringResource(R.string.speech_model_selected)) {
                    GlassPill(onClick = onSelect, height = 36.dp, tint = Candy.Sky) {
                        Text(selectLabel, style = ClearType.Label, color = clear.ink)
                    }
                }
                if (installed) {
                    GlassPill(onClick = onDelete, height = 36.dp, tint = Candy.Tomato) {
                        Text(stringResource(R.string.speech_model_remove), style = ClearType.Label, color = clear.ink)
                    }
                } else {
                    GlassPill(onClick = onDownload, height = 36.dp, tint = Candy.Mint) {
                        Text(
                            if (progress?.phase == SpeechModelPhase.FAILED) stringResource(R.string.speech_model_retry) else stringResource(R.string.speech_model_download),
                            style = ClearType.Label, color = clear.ink,
                        )
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    val mib = bytes / (1024f * 1024f)
    return if (mib < 10) String.format(Locale.US, "%.1f MB", mib) else String.format(Locale.US, "%.0f MB", mib)
}

