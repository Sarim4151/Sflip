package com.sarim.frameoverlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import com.sarim.frameoverlay.service.FlipaClipUiSnapshot
import com.sarim.frameoverlay.service.FlipaClipVisualTextDetection
import com.sarim.frameoverlay.service.FlipaClipVisualUiProfile

/** Read-only diagnostics for accessibility nodes and OCR evidence from FlipaClip. */
@Composable
fun FlipaClipInventoryCard(
    snapshot: FlipaClipUiSnapshot?,
    accessibilityEnabled: Boolean,
    screenshot: Bitmap?,
    screenshotCapturedAtEpochMs: Long?,
    visualTextDetections: List<FlipaClipVisualTextDetection>,
    visualUiProfile: FlipaClipVisualUiProfile?,
    onRefresh: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("3. Live FlipaClip Control Inventory", style = MaterialTheme.typography.titleMedium)
            Text(
                "Accessibility inventory plus on-device OCR of visible screenshot text. OCR entries are evidence only; they are not clickable controls.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (accessibilityEnabled) "Accessibility connected" else "Accessibility service is off")
                Button(onClick = onRefresh, enabled = accessibilityEnabled) { Text("Refresh") }
            }
            if (screenshot != null && !screenshot.isRecycled) {
                Text("Visual fallback capture · ${screenshotCapturedAtEpochMs ?: "time unavailable"}",
                    style = MaterialTheme.typography.labelSmall)
                Image(
                    bitmap = screenshot.asImageBitmap(),
                    contentDescription = "Temporary FlipaClip screen capture for visual control inspection",
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text("Visual fallback capture: waiting for a FlipaClip UI event (Android 11+).")
            }
            if (visualUiProfile != null) {
                Text("4. Reference-based visual control recognition", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Editor layout: ${visualUiProfile.editorMode} · ${visualUiProfile.canvasAspectLabel}" +
                        (visualUiProfile.canvasAspectRatio?.let { " · ratio ${"%.2f".format(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    if (visualUiProfile.toolbarDetected) "Toolbar recognised · ${visualUiProfile.controls.size} icon templates matched"
                    else "Toolbar not confidently recognised in this capture",
                    style = MaterialTheme.typography.bodySmall
                )
                visualUiProfile.controls.forEach { control ->
                    Text(
                        "${control.label}${if (control.selected) " · selected" else ""} · visual heuristic ${(control.confidence * 100).toInt()}% · " +
                            "bounds ${control.bounds.left},${control.bounds.top}–${control.bounds.right},${control.bounds.bottom}",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Text(
                    "Recognised icons are reference matches only; they do not authorise taps. OCR and the live accessibility tree remain separate evidence sources.",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text("OCR text detections: ${visualTextDetections.size}", style = MaterialTheme.typography.titleSmall)
            if (visualTextDetections.isEmpty()) {
                Text("No readable UI text detected yet. Icon-only canvas controls are not recognized by OCR.", style = MaterialTheme.typography.bodySmall)
            } else {
                visualTextDetections.take(40).forEachIndexed { index, detection ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${index + 1}. ${detection.text} · ${detection.category}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Screenshot px ${detection.bounds.left},${detection.bounds.top}–${detection.bounds.right},${detection.bounds.bottom} · text quality heuristic ${(detection.qualityScore * 100).toInt()}% · read-only",
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (detection.accessibilityMatchLabel != null) {
                            Text(
                                "Accessibility label match: ${detection.accessibilityMatchLabel} · heuristic ${((detection.accessibilityMatchScore ?: 0f) * 100).toInt()}% · not an action authorization",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                if (visualTextDetections.size > 40) {
                    Text("Showing first 40 of ${visualTextDetections.size} OCR detections.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (snapshot == null) {
                Text("No scan captured yet. Enable the service, return here, then refresh.")
            } else {
                Text(
                    "Nodes visited: ${snapshot.visitedNodeCount} · Entries: ${snapshot.controls.size} · " +
                        "Interactive: ${snapshot.interactiveControlCount} · Unknown: ${snapshot.unknownControlCount}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Window package: ${snapshot.packageName ?: "unknown"} · Captured: ${snapshot.capturedAtEpochMs}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (snapshot.truncated) {
                    Text("Inventory reached its safety limit; some nodes may be missing.", color = MaterialTheme.colorScheme.error)
                }
                snapshot.controls.take(80).forEachIndexed { index, control ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${index + 1}. ${control.label} · ${control.kind}", style = MaterialTheme.typography.bodyMedium)
                        Text("${control.className ?: "no class"} · ${control.resourceId ?: "no resource id"}", style = MaterialTheme.typography.labelSmall)
                        Text(
                            "Bounds ${control.bounds.left},${control.bounds.top}–${control.bounds.right},${control.bounds.bottom} · " +
                                "enabled=${control.enabled}, visible, click=${control.clickable}, selected=${control.selected}, focused=${control.focused}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (control.actionLabels.isNotEmpty()) {
                            Text("Actions: ${control.actionLabels.joinToString()}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (snapshot.controls.size > 80) {
                    Text("Showing first 80 of ${snapshot.controls.size} entries.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
