package com.sarim.frameoverlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sarim.frameoverlay.service.AutoDrawAccessibilityService
import kotlinx.coroutines.delay

/**
 * User-facing entry point for the existing verified frame-range gesture.
 * The service re-reads the live FlipaClip timeline before acting; this card
 * never uses stale screen coordinates or treats dispatch acceptance as success.
 */
@Composable
fun FlipaClipFrameRangeCard(accessibilityEnabled: Boolean) {
    var startFrameText by remember { mutableStateOf("") }
    var endFrameText by remember { mutableStateOf("") }
    var isSelecting by remember { mutableStateOf(false) }
    var requestToken by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Open FlipaClip Studio and keep its timeline visible.") }

    LaunchedEffect(isSelecting, requestToken) {
        if (isSelecting) {
            val activeToken = requestToken
            delay(8_000L)
            if (isSelecting && requestToken == activeToken) {
                requestToken += 1 // Ignore any late callback from this attempt.
                isSelecting = false
                status = "No confirmation within 8 seconds. Inspect the timeline before retrying; the gesture may have completed without a callback."
            }
        }
    }

    val startFrame = startFrameText.toIntOrNull()
    val endFrame = endFrameText.toIntOrNull()
    val validRange = startFrame != null && endFrame != null &&
        startFrame > 0 && endFrame > startFrame
    val serviceAvailable = accessibilityEnabled && AutoDrawAccessibilityService.instance != null

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Timeline frame-range selection", style = MaterialTheme.typography.titleMedium)
            Text(
                "Select either the first or last frame in FlipaClip first. Enter the inclusive frame labels below. Sflip will long-press the selected boundary and swipe across the range.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startFrameText,
                    onValueChange = { value ->
                        if (value.isEmpty() || value.all(Char::isDigit)) startFrameText = value
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("Start frame") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = endFrameText,
                    onValueChange = { value ->
                        if (value.isEmpty() || value.all(Char::isDigit)) endFrameText = value
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("End frame") },
                    singleLine = true
                )
            }
            Button(
                onClick = {
                    val start = startFrame ?: return@Button
                    val end = endFrame ?: return@Button
                    val service = AutoDrawAccessibilityService.instance
                    if (service == null) {
                        status = "Accessibility service is unavailable. Enable it and retry."
                        return@Button
                    }
                    requestToken += 1
                    val activeToken = requestToken
                    isSelecting = true
                    status = "Checking the live Studio timeline and selecting frames…"
                    val accepted = service.selectFrameRange(start, end) { selected ->
                        if (requestToken == activeToken) {
                            isSelecting = false
                            status = if (selected) {
                                "Verified: frames $start–$end are selected."
                            } else {
                                "Selection was not verified. Check the timeline and try again."
                            }
                        }
                    }
                    if (!accepted && requestToken == activeToken) {
                        isSelecting = false
                        status = "Could not start: confirm FlipaClip is in Studio, refresh its timeline, select a boundary frame, and retry."
                    }
                },
                enabled = serviceAvailable && validRange && !isSelecting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isSelecting) {
                    CircularProgressIndicator()
                } else {
                    Text("Select frame range")
                }
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (status.startsWith("Verified:")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!accessibilityEnabled) {
                Text(
                    "Enable Sflip's accessibility service before using timeline automation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
