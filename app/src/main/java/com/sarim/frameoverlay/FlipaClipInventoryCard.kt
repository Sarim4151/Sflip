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

/** Read-only diagnostics for the live accessibility hierarchy exposed by FlipaClip. */
@Composable
fun FlipaClipInventoryCard(
    snapshot: FlipaClipUiSnapshot?,
    accessibilityEnabled: Boolean,
    screenshot: Bitmap?,
    screenshotCapturedAtEpochMs: Long?,
    onRefresh: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("3. Live FlipaClip Control Inventory", style = MaterialTheme.typography.titleMedium)
            Text(
                "Lists controls and visible containers FlipaClip exposes to Android accessibility. " +
                    "Unlabelled entries are retained; custom-drawn canvas icons may still be absent.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (accessibilityEnabled) "Accessibility connected" else "Accessibility service is off")
                Button(onClick = onRefresh, enabled = accessibilityEnabled) { Text("Refresh") }
            }
            if (screenshot != null && !screenshot.isRecycled) {
                Text("Visual fallback capture · \${screenshotCapturedAtEpochMs ?: "time unavailable"}",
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
            if (snapshot == null) {
                Text("No scan captured yet. Enable the service, return here, then refresh.")
            } else {
                Text(
                    "Nodes visited: ${snapshot.visitedNodeCount} · Entries: ${snapshot.controls.size} · " +
                        "Interactive: ${snapshot.interactiveControlCount} · Unknown: ${snapshot.unknownControlCount}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Window package: ${snapshot.packageName ?: "unknown"} · " +
                        "Captured: ${snapshot.capturedAtEpochMs}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (snapshot.truncated) {
                    Text("Inventory reached its safety limit; some nodes may be missing.", color = MaterialTheme.colorScheme.error)
                }
                snapshot.controls.take(80).forEachIndexed { index, control ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${index + 1}. ${control.label} · ${control.kind}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "${control.className ?: "no class"} · ${control.resourceId ?: "no resource id"}",
                            style = MaterialTheme.typography.labelSmall
                        )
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
