package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.AppSettings
import com.example.model.LiveSessionState
import com.example.model.ServiceStatus
import com.example.overlay.SubtitleLineBuffer
import com.example.ui.PermissionStatus
import com.example.ui.components.StatusPill
import com.example.ui.components.SubtitlePreviewBox
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CoralError
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TealPrimary

private val DemoArabicPhrases = listOf(
    "مرحباً بكم في تجربة الترجمة الفورية.",
    "يُعرض النص هنا بأسلوب نتفليكس الواضح.",
    "تتراكم الكلمات أفقياً داخل سطرين ثابتين فقط.",
    "انقر مرتين للتبديل إلى الشفافية الكاملة فوراً.",
    "يبقى صوت الفيديو الأصلي بنفس مستواه الطبيعي.",
)

@Composable
fun HomeScreen(
    settings: AppSettings,
    sessionState: LiveSessionState,
    permissions: PermissionStatus,
    onStartOrStopClick: () -> Unit,
    onToggleSubtitle: (Boolean) -> Unit,
    onToggleDubbing: (Boolean) -> Unit,
    onToggleTransparency: () -> Unit,
    onRequestApiKeySetup: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onToggleDemoOverlay: (String) -> Unit,
    onPushDemoLine: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewBuffer = remember {
        SubtitleLineBuffer(staleResetMillis = 60_000L, maxStoredWords = 18).apply {
            appendPhrase(DemoArabicPhrases[0])
            appendPhrase(DemoArabicPhrases[1])
        }
    }
    var phraseIndex by remember { mutableIntStateOf(2) }
    var previewText by remember { mutableStateOf(previewBuffer.currentText()) }

    val statusColor = when {
        sessionState.status == ServiceStatus.ERROR -> CoralError
        sessionState.isRunning -> TealPrimary
        !settings.hasApiKey -> AmberAccent
        else -> TealPrimary.copy(alpha = 0.85f)
    }

    val statusLabel = when {
        sessionState.status == ServiceStatus.ERROR -> stringResource(R.string.status_error)
        sessionState.status == ServiceStatus.TRANSLATING -> stringResource(R.string.status_translating)
        sessionState.isRunning -> stringResource(R.string.status_running)
        !settings.hasApiKey -> stringResource(R.string.status_needs_key)
        else -> stringResource(R.string.status_ready)
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_studio)
    } else {
        null
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(
                modifier = Modifier.widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Hero Studio Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(StudioSurface),
                ) {
                    AsyncImage(
                        model = R.drawable.img_hero_studio,
                        contentDescription = stringResource(R.string.cd_hero_art),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .alpha(if (sessionState.isRunning) 0.92f else 0.72f),
                    )
                    // Deep vignette for crisp Arabic typography legibility
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        StudioBg.copy(alpha = 0.45f),
                                        StudioBg.copy(alpha = 0.78f),
                                        StudioBg.copy(alpha = 0.96f),
                                    ),
                                ),
                            ),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            LiveStatusBadge(
                                label = statusLabel,
                                color = statusColor,
                                pulsing = sessionState.isRunning,
                            )
                        }

                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (sessionState.status == ServiceStatus.ERROR && !sessionState.errorMessage.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(
                                    text = sessionState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        val buttonContainerColor by animateColorAsState(
                            targetValue = if (sessionState.isRunning) CoralError else TealPrimary,
                            animationSpec = spring(),
                            label = "main_action_color",
                        )

                        Button(
                            onClick = onStartOrStopClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = buttonContainerColor,
                                contentColor = StudioBg,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("primary_capture_button"),
                        ) {
                            Icon(
                                imageVector = if (sessionState.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (sessionState.isRunning) {
                                    stringResource(R.string.action_stop)
                                } else {
                                    stringResource(R.string.action_start)
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                }

                // Dual Mode Toggles (Subtitle Box + Dubbing Voice active together by default)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ModeToggleCard(
                        title = stringResource(R.string.mode_subtitle_title),
                        subtitle = stringResource(R.string.mode_subtitle_desc),
                        icon = Icons.Rounded.ClosedCaption,
                        checked = settings.subtitleEnabled,
                        onCheckedChange = onToggleSubtitle,
                        testTag = "toggle_subtitle_mode",
                        modifier = Modifier.weight(1f),
                    )
                    ModeToggleCard(
                        title = stringResource(R.string.mode_dubbing_title),
                        subtitle = stringResource(R.string.mode_dubbing_desc),
                        icon = Icons.Rounded.RecordVoiceOver,
                        checked = settings.dubbingEnabled,
                        onCheckedChange = onToggleDubbing,
                        testTag = "toggle_dubbing_mode",
                        modifier = Modifier.weight(1f),
                    )
                }

                // Quick Readiness Strip
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.setup_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SetupChipCard(
                            label = stringResource(R.string.setup_api_key),
                            ready = settings.hasApiKey,
                            icon = if (settings.hasApiKey) Icons.Rounded.Key else Icons.Outlined.Key,
                            onClick = onRequestApiKeySetup,
                            testTag = "setup_api_key_chip",
                            modifier = Modifier.weight(1f),
                        )
                        SetupChipCard(
                            label = stringResource(R.string.setup_overlay),
                            ready = permissions.hasOverlay,
                            icon = if (permissions.hasOverlay) Icons.Rounded.Layers else Icons.Outlined.Layers,
                            onClick = onRequestOverlayPermission,
                            testTag = "setup_overlay_chip",
                            modifier = Modifier.weight(1f),
                        )
                        SetupChipCard(
                            label = stringResource(R.string.setup_audio_capture),
                            ready = permissions.hasAudioCapturePermission,
                            icon = if (permissions.hasAudioCapturePermission) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq,
                            onClick = onRequestAudioPermission,
                            testTag = "setup_audio_chip",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = stringResource(R.string.mic_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Interactive Locked 2-Line Floating Subtitle Box Preview
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.preview_section_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        SubtitlePreviewBox(
                            text = if (sessionState.currentSubtitle.isNotBlank() && sessionState.isRunning) {
                                sessionState.currentSubtitle
                            } else {
                                previewText
                            },
                            isTransparent = settings.overlayTransparent,
                            fontSize = settings.subtitleFontSize,
                            onDoubleTapToggle = onToggleTransparency,
                            onCloseTap = {
                                if (sessionState.isDemoOverlayVisible) {
                                    onToggleDemoOverlay(previewText)
                                }
                            },
                        )

                        Text(
                            text = stringResource(R.string.preview_hint_double_tap),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val next = DemoArabicPhrases[phraseIndex % DemoArabicPhrases.size]
                                    phraseIndex++
                                    previewBuffer.appendPhrase(next)
                                    // Keep preview snappy inside 2 lines (~14 words max)
                                    val words = previewBuffer.currentText().split(" ")
                                    previewText = if (words.size > 14) {
                                        words.takeLast(14).joinToString(" ")
                                    } else {
                                        previewBuffer.currentText()
                                    }
                                    onPushDemoLine(next)
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("preview_add_line_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.preview_btn_next_line),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Button(
                                onClick = { onToggleDemoOverlay(previewText) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("toggle_demo_overlay_button"),
                            ) {
                                Icon(
                                    imageVector = if (sessionState.isDemoOverlayVisible) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (sessionState.isDemoOverlayVisible) {
                                        stringResource(R.string.preview_btn_hide_overlay)
                                    } else {
                                        stringResource(R.string.preview_btn_toggle_overlay)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Recent Translated Lines Feed
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.recent_lines_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (sessionState.recentLines.isEmpty()) {
                            Text(
                                text = stringResource(R.string.recent_lines_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            sessionState.recentLines.take(5).forEachIndexed { idx, line ->
                                Surface(
                                    color = if (idx == 0) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun LiveStatusBadge(
    label: String,
    color: Color,
    pulsing: Boolean,
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "status_pulse")
        transition.animateFloat(
            initialValue = 0.65f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse_alpha",
        ).value
    } else {
        1f
    }
    StatusPill(
        label = label,
        accentColor = color.copy(alpha = alpha),
        isPulsing = pulsing,
    )
}

@Composable
private fun ModeToggleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val borderColor by animateColorAsState(
        targetValue = if (checked) TealPrimary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = spring(),
        label = "mode_border",
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .clickable { onCheckedChange(!checked) }
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (checked) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (checked) TealPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = StudioBg,
                        checkedTrackColor = TealPrimary,
                    ),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SetupChipCard(
    label: String,
    ready: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (ready) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (ready) TealPrimary.copy(alpha = 0.45f) else AmberAccent.copy(alpha = 0.4f),
        ),
        modifier = modifier.testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (ready) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (ready) TealPrimary else AmberAccent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (ready) {
                    stringResource(R.string.setup_done)
                } else {
                    stringResource(R.string.setup_needed)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (ready) TealPrimary else AmberAccent,
            )
        }
    }
}
