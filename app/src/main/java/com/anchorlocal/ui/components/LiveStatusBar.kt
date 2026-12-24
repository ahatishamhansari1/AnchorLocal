package com.anchorlocal.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anchorlocal.data.DeviceMemorySnapshot
import com.anchorlocal.llm.LoadedModelSlot
import com.anchorlocal.llm.ModelManagerState
import com.anchorlocal.ui.theme.AnchorAmber
import com.anchorlocal.ui.theme.AnchorGreen
import com.anchorlocal.ui.theme.AnchorRed
import java.util.Locale

/**
 * Always-visible radical transparency HUD displaying active model, free RAM, TTFT, tok/s,
 * and the Strict Offline Mode toggle pill.
 */
@Composable
fun LiveStatusBar(
    modelState: ModelManagerState,
    memory: DeviceMemorySnapshot,
    strictOfflineEnabled: Boolean,
    blockedRequests: Int,
    onToggleStrictOffline: () -> Unit,
    onModelChipClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusDotColor = when {
        modelState.isTransitioning -> AnchorAmber
        modelState.loadedSlot is LoadedModelSlot.Chat -> AnchorGreen
        modelState.loadedSlot is LoadedModelSlot.Embedding -> AnchorAmber
        else -> MaterialTheme.colorScheme.outline
    }
    val ramColor = when {
        memory.isLowMemory || memory.availableRamMb < 700L -> AnchorRed
        memory.availableRamMb < 1400L -> AnchorAmber
        else -> AnchorGreen
    }

    val offlineBg by animateColorAsState(
        targetValue = if (strictOfflineEnabled) {
            AnchorGreen.copy(alpha = 0.16f)
        } else {
            AnchorAmber.copy(alpha = 0.14f)
        },
        label = "offlineBg",
    )
    val offlineFg = if (strictOfflineEnabled) AnchorGreen else AnchorAmber

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: App title + Active Model pill + Strict Offline Mode toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onModelChipClick)
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (modelState.isTransitioning) "Switching…" else modelState.activeModelName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(offlineBg)
                        .border(1.dp, offlineFg.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        .clickable(role = Role.Switch, onClick = onToggleStrictOffline)
                        .semantics {
                            contentDescription = if (strictOfflineEnabled) {
                                "Strict Offline Mode enabled. Tap to allow model downloads."
                            } else {
                                "Online downloads allowed. Tap to enable Strict Offline Mode."
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (strictOfflineEnabled) Icons.Rounded.Shield else Icons.Rounded.Public,
                        contentDescription = null,
                        tint = offlineFg,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (strictOfflineEnabled) "OFFLINE LOCK" else "DL ALLOWED",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = offlineFg,
                    )
                }
            }

            // Row 2: Telemetry strip (Free RAM, TTFT, tok/s, Blocked net count)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricItem(
                    label = "FREE RAM",
                    value = formatRam(memory.availableRamMb),
                    valueColor = ramColor,
                )
                MetricItem(
                    label = "TTFT",
                    value = modelState.lastMetrics?.let { "${it.ttftMs} ms" } ?: "—",
                )
                MetricItem(
                    label = "SPEED",
                    value = modelState.lastMetrics?.let {
                        String.format(Locale.US, "%.1f tok/s", it.tokensPerSecond)
                    } ?: "—",
                )
                if (blockedRequests > 0) {
                    MetricItem(
                        label = "BLOCKED",
                        value = "$blockedRequests req",
                        valueColor = AnchorGreen,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }
    }
}

@Composable
private fun MetricItem(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
        )
    }
}

fun formatRam(mb: Long): String =
    if (mb >= 1024L) {
        String.format(Locale.US, "%.1f GB", mb / 1024.0)
    } else {
        "$mb MB"
    }

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
