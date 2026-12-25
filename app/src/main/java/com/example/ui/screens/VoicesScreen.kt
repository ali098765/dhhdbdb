package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Face3
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DubbingVoice
import com.example.model.VoiceCatalog
import com.example.model.VoiceGender
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.SapphireSecondary
import com.example.ui.theme.StudioBg
import com.example.ui.theme.TealPrimary

private enum class VoiceFilter {
    ALL,
    FEMALE,
    MALE,
}

@Composable
fun VoicesScreen(
    selectedVoiceId: String,
    previewingVoiceId: String?,
    loadingVoiceId: String?,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (DubbingVoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeFilter by remember { mutableStateOf(VoiceFilter.ALL) }

    val filteredVoices = remember(activeFilter) {
        when (activeFilter) {
            VoiceFilter.ALL -> VoiceCatalog.voices
            VoiceFilter.FEMALE -> VoiceCatalog.voices.filter { it.gender == VoiceGender.FEMALE }
            VoiceFilter.MALE -> VoiceCatalog.voices.filter { it.gender == VoiceGender.MALE }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                modifier = Modifier.widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.voices_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.voices_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Key dubbing specs badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpecInfoBadge(
                        icon = Icons.Rounded.Speed,
                        text = stringResource(R.string.badge_fixed_speed),
                        tint = TealPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    SpecInfoBadge(
                        icon = Icons.Rounded.VolumeUp,
                        text = stringResource(R.string.badge_original_volume),
                        tint = SapphireSecondary,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Gender filter chips
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceFilterChip(
                        label = stringResource(R.string.filter_all),
                        selected = activeFilter == VoiceFilter.ALL,
                        onClick = { activeFilter = VoiceFilter.ALL },
                        testTag = "filter_voices_all",
                    )
                    VoiceFilterChip(
                        label = stringResource(R.string.filter_female),
                        selected = activeFilter == VoiceFilter.FEMALE,
                        onClick = { activeFilter = VoiceFilter.FEMALE },
                        testTag = "filter_voices_female",
                    )
                    VoiceFilterChip(
                        label = stringResource(R.string.filter_male),
                        selected = activeFilter == VoiceFilter.MALE,
                        onClick = { activeFilter = VoiceFilter.MALE },
                        testTag = "filter_voices_male",
                    )
                }
            }
        }

        items(filteredVoices, key = { it.id }) { voice ->
            VoiceCard(
                voice = voice,
                selected = voice.id == selectedVoiceId,
                isPreviewing = voice.id == previewingVoiceId,
                isLoading = voice.id == loadingVoiceId,
                onSelect = { onSelectVoice(voice.id) },
                onPreviewClick = { onPreviewVoice(voice) },
                modifier = Modifier.widthIn(max = 680.dp),
            )
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun VoiceFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = TealPrimary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            selectedBorderColor = TealPrimary.copy(alpha = 0.5f),
            borderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .height(48.dp)
            .testTag(testTag),
    )
}

@Composable
private fun SpecInfoBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VoiceCard(
    voice: DubbingVoice,
    selected: Boolean,
    isPreviewing: Boolean,
    isLoading: Boolean,
    onSelect: () -> Unit,
    onPreviewClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) TealPrimary else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = spring(),
        label = "voice_border",
    )
    val accentTint = if (voice.gender == VoiceGender.FEMALE) TealPrimary else SapphireSecondary

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .testTag("voice_card_${voice.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(accentTint.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (voice.gender == VoiceGender.FEMALE) {
                                Icons.Rounded.Face3
                            } else {
                                Icons.Rounded.Face
                            },
                            contentDescription = null,
                            tint = accentTint,
                            modifier = Modifier.size(26.dp),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = voice.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (voice.isDefault) {
                                Surface(
                                    color = AmberAccent.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(50),
                                ) {
                                    Text(
                                        text = stringResource(R.string.badge_default),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AmberAccent,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = "${if (voice.gender == VoiceGender.FEMALE) "أنثوي" else "ذكوري"} • ${voice.toneLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = accentTint,
                        )
                    }
                }

                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.btn_selected),
                        tint = TealPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Text(
                text = voice.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onPreviewClick,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isPreviewing) {
                            TealPrimary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isPreviewing) {
                            StudioBg
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("preview_voice_${voice.id}"),
                ) {
                    when {
                        isLoading -> {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = TealPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        isPreviewing -> {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = stringResource(R.string.cd_stop_preview),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_preview_voice),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isPreviewing) {
                            stringResource(R.string.btn_stop_preview)
                        } else {
                            stringResource(R.string.btn_preview)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                if (!selected) {
                    Surface(
                        onClick = onSelect,
                        color = Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        ) {
                            Text(
                                text = "اختيار الصوت",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}
