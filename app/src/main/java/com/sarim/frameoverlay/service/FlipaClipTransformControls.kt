package com.sarim.frameoverlay.service

import android.graphics.RectF
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** User controls for guarded lasso move, resize and rotation gestures. */
@Composable
internal fun FlipaClipTransformControls(
    canvasRect: RectF,
    enabled: Boolean
) {
    var moveX by remember { mutableStateOf("60") }
    var moveY by remember { mutableStateOf("0") }
    var scaleX by remember { mutableStateOf("1.2") }
    var scaleY by remember { mutableStateOf("1.2") }
    var rotation by remember { mutableStateOf("15") }
    var handleIndex by remember { mutableIntStateOf(7) }
    var pending by remember { mutableStateOf(false) }
    var requestToken by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Calibrate the canvas, select Transform, then lasso artwork in Studio.") }

    LaunchedEffect(pending, requestToken) {
        if (pending) {
            val token = requestToken
            delay(12_000L)
            if (pending && requestToken == token) {
                requestToken += 1
                pending = false
                status = "No confirmation within 12 seconds. Inspect the selection before retrying."
            }
        }
    }

    fun submit(request: FlipaClipTransformGestureRequest, label: String) {
        if (!enabled || pending) return
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            status = "Blocked: enable Sflip's accessibility service."
            return
        }
        requestToken += 1
        val token = requestToken
        pending = true
        status = "Checking the live Transform tool, lasso and calibrated canvas…"
        val accepted = service.transformSelectionWithGesture(request, RectF(canvasRect)) { verified ->
            if (requestToken == token) {
                pending = false
                status = if (verified) "Verified: $label completed and the selection changed as expected."
                    else "Not verified: $label did not pass the visual and selection checks. Inspect FlipaClip."
            }
        }
        if (!accepted && requestToken == token) {
            pending = false
            status = "Blocked: calibrate the canvas, select Transform, make one lasso selection and retry."
        }
    }

    val dx = moveX.toFloatOrNull()
    val dy = moveY.toFloatOrNull()
    val sx = scaleX.toFloatOrNull()
    val sy = scaleY.toFloatOrNull()
    val angle = rotation.toFloatOrNull()
    val handleLabels = listOf("TL", "T", "TR", "L", "R", "BL", "B", "BR")

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Lasso transform gestures", color = androidx.compose.ui.graphics.Color.White,
            style = MaterialTheme.typography.titleSmall)
        Text(
            "Select Transform and lasso artwork first. Gestures use the calibrated canvas and are accepted only after visual verification. Move values are display pixels.",
            color = androidx.compose.ui.graphics.Color(0xFFD1D5DB),
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = moveX, onValueChange = { moveX = it.take(8) },
                modifier = Modifier.weight(1f), label = { Text("Move X px") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = enabled && !pending
            )
            OutlinedTextField(
                value = moveY, onValueChange = { moveY = it.take(8) },
                modifier = Modifier.weight(1f), label = { Text("Move Y px") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = enabled && !pending
            )
        }
        Button(
            onClick = { if (dx != null && dy != null) submit(
                FlipaClipTransformGestureRequest(FlipaClipTransformGestureType.MOVE, dx, dy), "Move"
            ) },
            enabled = enabled && !pending && dx != null && dy != null && (dx != 0f || dy != 0f),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Move selection") }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = scaleX, onValueChange = { scaleX = it.take(8) },
                modifier = Modifier.weight(1f), label = { Text("Scale X") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = enabled && !pending
            )
            OutlinedTextField(
                value = scaleY, onValueChange = { scaleY = it.take(8) },
                modifier = Modifier.weight(1f), label = { Text("Scale Y") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = enabled && !pending
            )
        }
        Text("Resize handle", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            handleLabels.take(4).forEachIndexed { index, label ->
                FilterChip(
                    selected = handleIndex == index,
                    onClick = { handleIndex = index },
                    label = { Text(label) },
                    enabled = enabled && !pending
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            handleLabels.drop(4).forEachIndexed { index, label ->
                val actualIndex = index + 4
                FilterChip(
                    selected = handleIndex == actualIndex,
                    onClick = { handleIndex = actualIndex },
                    label = { Text(label) },
                    enabled = enabled && !pending
                )
            }
        }
        Button(
            onClick = { if (sx != null && sy != null) submit(
                FlipaClipTransformGestureRequest(
                    FlipaClipTransformGestureType.RESIZE, scaleX = sx, scaleY = sy,
                    resizeHandleIndex = handleIndex
                ), "Resize"
            ) },
            enabled = enabled && !pending && sx != null && sy != null &&
                sx.isFinite() && sy.isFinite() && sx in 0.2f..5f && sy in 0.2f..5f &&
                (sx != 1f || sy != 1f),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Resize selection") }

        OutlinedTextField(
            value = rotation, onValueChange = { rotation = it.take(8) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Rotation degrees (−180 to 180)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            enabled = enabled && !pending
        )
        Button(
            onClick = { if (angle != null) submit(
                FlipaClipTransformGestureRequest(
                    FlipaClipTransformGestureType.ROTATE, rotationDegrees = angle
                ), "Rotate"
            ) },
            enabled = enabled && !pending && angle != null && angle.isFinite() &&
                angle in -180f..180f && angle != 0f,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Rotate selection") }
        Text(status, color = androidx.compose.ui.graphics.Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
    }
}
