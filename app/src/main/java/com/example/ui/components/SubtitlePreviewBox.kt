package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.SubtitleFontSize
import com.example.ui.theme.IbmPlexArabicFontFamily
import com.example.ui.theme.OverlayChipBg
import com.example.ui.theme.OverlayDarkBorder
import com.example.ui.theme.OverlayDarkFill
import com.example.ui.theme.StudioSurfaceHighest
import com.example.ui.theme.TealPrimary

/**
 * Interactive preview demonstrating the exact floating subtitle box spec:
 * 1) Close button strictly OUTSIDE above the box frame (zero text overlap)
 * 2) Locked 2-line fixed height with horizontal Arabic accumulation
 * 3) Double-tap toggles smoothly between dark translucent backdrop and full transparency
 */
@Composable
fun SubtitlePreviewBox(
    text: String,
    isTransparent: Boolean,
    fontSize: SubtitleFontSize,
    onDoubleTapToggle: () -> Unit,
    onCloseTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val boxBgColor by animateColorAsState(
        targetValue = if (isTransparent) Color.Transparent else OverlayDarkFill,
        animationSpec = spring(),
        label = "preview_box_bg",
    )
    val boxBorderColor by animateColorAsState(
        targetValue = if (isTransparent) Color.Transparent else OverlayDarkBorder,
        animationSpec = spring(),
        label = "preview_box_border",
    )

    // Simulated cinema backdrop so users can genuinely appreciate dark vs transparent mode
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1A293C),
                        Color(0xFF0E3A36),
                        Color(0xFF282038),
                    ),
                ),
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        // Soft subtle mode chip top-left (in RTL: end side)
        Surface(
            color = Color(0x660B0E14),
            shape = RoundedCornerShape(50),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = TealPrimary,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isTransparent) {
                        stringResource(R.string.preview_mode_transparent)
                    } else {
                        stringResource(R.string.preview_mode_dark)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            // Close button strictly OUTSIDE directly above the subtitle frame (48dp touch target, 30dp visual)
            Surface(
                onClick = onCloseTap,
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("preview_close_button"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(6.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(OverlayChipBg)
                            .border(1.dp, OverlayDarkBorder, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_subtitle),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Strictly locked 2-line height box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fontSize.lineBoxHeightDp.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(boxBgColor)
                    .border(
                        width = if (isTransparent) 0.dp else 1.dp,
                        color = boxBorderColor,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { onDoubleTapToggle() },
                        )
                    }
                    .testTag("preview_subtitle_box")
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = text,
                    color = Color(0xFFF8FAFC),
                    fontFamily = IbmPlexArabicFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = fontSize.sizeSp.sp,
                    lineHeight = (fontSize.sizeSp * 1.38f).sp,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        shadow = if (isTransparent) {
                            Shadow(
                                color = Color.Black,
                                offset = Offset(0f, 2f),
                                blurRadius = 8f,
                            )
                        } else {
                            Shadow(
                                color = Color(0x99000000),
                                offset = Offset(0f, 1f),
                                blurRadius = 3f,
                            )
                        },
                    ),
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = StudioSurfaceHighest.copy(alpha = 0.85f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (isPulsing) 9.dp else 8.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
