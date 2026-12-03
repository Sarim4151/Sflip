package com.sarim.frameoverlay.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Read-only inventory of the live FlipaClip accessibility tree.
 *
 * Unlike FlipaClipUiTargets, this catalog deliberately retains controls that Sflip
 * does not understand yet. Unknown controls are still inventoried so later adapters
 * can add verified actions without silently omitting parts of the interface.
 */
enum class FlipaClipControlKind {
    TOOL, FRAME_NAVIGATION, TIMELINE, LAYER, AUDIO_TRACK, COLOR, BRUSH_PROPERTY, BUCKET_PROPERTY,
    MENU, DIALOG, TOGGLE, SLIDER, TEXT_INPUT, SCROLL_CONTAINER, BUTTON, UNKNOWN
}

data class FlipaClipControlDescriptor(
    val key: String,
    val label: String,
    val resourceId: String?,
    val className: String?,
    val packageName: String?,
    val hierarchyPath: String,
    val kind: FlipaClipControlKind,
    val bounds: IntRect,
    val clickable: Boolean,
    val longClickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean,
    val focusable: Boolean,
    val focused: Boolean,
    val selected: Boolean,
    val editable: Boolean,
    val contextClickable: Boolean,
    val dismissable: Boolean,
    val password: Boolean,
    val multiline: Boolean,
    val actionIds: List<Int>,
    val actionLabels: List<String>,
    /** Live Android RangeInfo for sliders; null when the node exposes no numeric range. */
    val rangeInfo: FlipaClipRangeInfo? = null
)

data class FlipaClipRangeInfo(
    val type: Int,
    val min: Float,
    val max: Float,
    val current: Float
)

data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class FlipaClipUiSnapshot(
    val capturedAtEpochMs: Long,
    val packageName: String?,
    val controls: List<FlipaClipControlDescriptor>,
    val visitedNodeCount: Int,
    val truncated: Boolean
) {
    val interactiveControlCount: Int get() = controls.count {
        it.clickable || it.longClickable || it.checkable || it.scrollable || it.focusable || it.editable
    }
    val unknownControlCount: Int get() = controls.count { it.kind == FlipaClipControlKind.UNKNOWN }
}

/**
 * Validates the age and origin of a FlipaClip accessibility observation.
 * UI descriptors are short-lived observations; never reuse them after the screen may have changed.
 */
object FlipaClipUiSnapshotGuard {
    const val MAX_AGE_MS = 2_000L
    const val FLIPACLIP_PACKAGE = "com.vblast.flipaclip"

    fun isFreshFlipaClip(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean {
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) return false
        if (nowEpochMs <= 0L || maxAgeMs < 0L) return false
        val capturedAt = snapshot.capturedAtEpochMs
        return capturedAt > 0L && capturedAt <= nowEpochMs &&
            nowEpochMs - capturedAt <= maxAgeMs
    }
}

/** Traverses visible controls, menus and nested option panels without executing actions. */
object FlipaClipUiCatalog {
    private const val MAX_NODES = 12_000
    private const val MAX_CONTROLS = 4_000
    private const val MAX_DEPTH = 64

    fun scan(root: AccessibilityNodeInfo?): FlipaClipUiSnapshot = scanRoots(listOfNotNull(root))

    /** Inventories every accessibility window, including popups and open tool panels. */
    fun scanRoots(roots: List<AccessibilityNodeInfo>): FlipaClipUiSnapshot {
        if (roots.isEmpty()) return FlipaClipUiSnapshot(
            System.currentTimeMillis(), null, emptyList(), 0, false
        )

        val controls = LinkedHashMap<String, FlipaClipControlDescriptor>()
        var visited = 0
        var truncated = false
        val rootPackage = roots.firstOrNull()?.packageName?.toString()

        // Every root/child supplied to visit() is a freshly obtained Android node.
        // This scanner takes ownership and recycles it on every return path.
        fun visit(node: AccessibilityNodeInfo?, path: String, depth: Int) {
            if (node == null) return
            try {
                if (truncated) return
                if (depth > MAX_DEPTH || visited >= MAX_NODES || controls.size >= MAX_CONTROLS) {
                    truncated = true
                    return
                }
                visited++

                if (node.isVisibleToUser) {
                val label = listOfNotNull(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                    node.hintText?.toString(),
                    node.paneTitle?.toString()
                ).map(String::trim).filter(String::isNotEmpty).distinct().joinToString(" · ")
                val interactive = node.isClickable || node.isLongClickable ||
                    node.isCheckable || node.isScrollable || node.isFocusable ||
                    node.isEditable || node.isContextClickable || node.isDismissable
                val hasUsefulLabel = label.isNotBlank() || !node.viewIdResourceName.isNullOrBlank()
                // Keep every visible hierarchy node, including unlabeled custom-view containers.
                // This exposes unlabeled icon surfaces and their parent/child structure.
                if (interactive || hasUsefulLabel || (node.isVisibleToUser && node.childCount >= 0)) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    val resourceId = node.viewIdResourceName
                    val className = node.className?.toString()
                    val key = listOf(
                        resourceId.orEmpty(), className.orEmpty(), label.lowercase(Locale.ROOT),
                        path, "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    ).joinToString("|")
                    val actionLabels = node.actionList.map { action ->
                        action.label?.toString()?.takeIf(String::isNotBlank)
                            ?: actionName(action.id)
                    }.distinct()
                    controls[key] = FlipaClipControlDescriptor(
                        key = key,
                        label = label.ifBlank { resourceId ?: className ?: "Unlabelled control" },
                        resourceId = resourceId,
                        className = className,
                        packageName = node.packageName?.toString(),
                        hierarchyPath = path,
                        kind = classify(label, resourceId, className, node.isCheckable, node.isScrollable),
                        bounds = IntRect(rect.left, rect.top, rect.right, rect.bottom),
                        clickable = node.isClickable,
                        longClickable = node.isLongClickable,
                        checkable = node.isCheckable,
                        checked = node.isChecked,
                        scrollable = node.isScrollable,
                        enabled = node.isEnabled,
                        focusable = node.isFocusable,
                        focused = node.isFocused,
                        selected = node.isSelected,
                        editable = node.isEditable,
                        contextClickable = node.isContextClickable,
                        dismissable = node.isDismissable,
                        password = node.isPassword,
                        multiline = node.isMultiLine,
                        actionIds = node.actionList.map { it.id }.distinct(),
                        actionLabels = actionLabels,
                        rangeInfo = node.rangeInfo?.let { range ->
                            FlipaClipRangeInfo(range.type, range.min, range.max, range.current)
                        }
                    )
                }
            }

                for (index in 0 until node.childCount) {
                    if (truncated || visited >= MAX_NODES || controls.size >= MAX_CONTROLS) {
                        truncated = true
                        break
                    }
                    visit(node.getChild(index), "$path/$index", depth + 1)
                }
            } finally {
                node.recycle()
            }
        }

        roots.forEachIndexed { windowIndex, root ->
            if (!truncated) {
                try {
                    visit(root, "window[$windowIndex]", 0)
                } catch (_: RuntimeException) {
                    // A detached node should not prevent the remaining windows being scanned.
                    // visit() still recycles the node whose traversal failed.
                }
            } else {
                root.recycle()
            }
        }
        return FlipaClipUiSnapshot(
            capturedAtEpochMs = System.currentTimeMillis(),
            packageName = rootPackage,
            controls = controls.values.toList(),
            visitedNodeCount = visited,
            truncated = truncated
        )
    }

    internal fun classify(
        label: String,
        resourceId: String?,
        className: String?,
        checkable: Boolean,
        scrollable: Boolean
    ): FlipaClipControlKind {
        val value = "${label.lowercase(Locale.ROOT)} ${resourceId.orEmpty().lowercase(Locale.ROOT)} ${className.orEmpty().lowercase(Locale.ROOT)}"
        val celToken = Regex("(^|[^a-z0-9])cel([^a-z0-9]|$)")
        return when {
            value.contains("dialog") || value.contains("alert") -> FlipaClipControlKind.DIALOG
            value.contains("menu") || value.contains("popup") -> FlipaClipControlKind.MENU
            value.contains("frame") || value.contains("playhead") || value.contains("onion") ||
                value.contains("fps") || celToken.containsMatchIn(value) -> FlipaClipControlKind.FRAME_NAVIGATION
            value.contains("timeline") || value.contains("track") -> FlipaClipControlKind.TIMELINE
            value.contains("layer") -> FlipaClipControlKind.LAYER
            label.trim().equals("Audio", ignoreCase = true) ||
                label.trim().equals("Audio Track", ignoreCase = true) -> FlipaClipControlKind.AUDIO_TRACK
            value.contains("color") || value.contains("palette") || value.contains("swatch") -> FlipaClipControlKind.COLOR
            value.contains("threshold") || value.contains("percentage") -> FlipaClipControlKind.BUCKET_PROPERTY
            value.contains("brush") || value.contains("stroke") || value.contains("size") ||
                value.contains("opacity") -> FlipaClipControlKind.BRUSH_PROPERTY
            value.contains("eraser") || value.contains("bucket") || value.contains("fill") ||
                value.contains("lasso") || value.contains("smudge") || value.contains("blur") ||
                value.contains("pen") || value.contains("pencil") -> FlipaClipControlKind.TOOL
            scrollable -> FlipaClipControlKind.SCROLL_CONTAINER
            checkable -> FlipaClipControlKind.TOGGLE
            value.contains("edittext") || value.contains("textfield") -> FlipaClipControlKind.TEXT_INPUT
            value.contains("seekbar") || value.contains("slider") -> FlipaClipControlKind.SLIDER
            value.contains("button") || value.contains("imagebutton") -> FlipaClipControlKind.BUTTON
            else -> FlipaClipControlKind.UNKNOWN
        }
    }

    private fun actionName(id: Int): String = when (id) {
        AccessibilityNodeInfo.ACTION_CLICK -> "click"
        AccessibilityNodeInfo.ACTION_LONG_CLICK -> "long-click"
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> "scroll-forward"
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> "scroll-backward"
        AccessibilityNodeInfo.ACTION_SET_TEXT -> "set-text"
        AccessibilityNodeInfo.ACTION_COPY -> "copy"
        AccessibilityNodeInfo.ACTION_PASTE -> "paste"
        AccessibilityNodeInfo.ACTION_FOCUS -> "focus"
        else -> "action-$id"
    }
}


/**
 * Positive-only evidence that FlipaClip's color picker is open.
 *
 * The official picker exposes a wheel plus secondary controls such as presets or
 * the eyedropper. Require two distinct accessibility controls so a lone toolbar
 * color button or a generic "Presets" label cannot be mistaken for the picker.
 * Absence of these labels is NOT proof that the picker is closed.
 */
object FlipaClipColorPickerStateMatcher {
    fun hasOpenPickerEvidence(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return false
        val labeled = snapshot.controls.mapNotNull { control ->
            if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE) return@mapNotNull null
            control.key to normalize("${control.label} ${control.resourceId.orEmpty()}")
        }
        val primary = labeled.filter { (_, value) ->
            value.contains("colorpicker") || value.contains("colorwheel") || value.contains("eyedropper")
        }
        val secondary = labeled.filter { (_, value) ->
            value.contains("presets") || value.contains("eyedropper") || value.contains("colorwheel")
        }
        return primary.any { first ->
            secondary.any { second -> first.first != second.first }
        }
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
}

/**
 * Confirms the color picker has returned to the same actionable editor controls
 * observed before opening it. Missing picker labels alone are never treated as
 * proof of closure.
 */
object FlipaClipColorPickerTransitionMatcher {
    fun hasReturnedToBaseline(
        baseline: FlipaClipUiSnapshot,
        current: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline, nowEpochMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(current, nowEpochMs) ||
            FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(current, nowEpochMs) ||
            FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(baseline, nowEpochMs)
        ) return false

        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val baselineColor = profile.resolve(FlipaClipControlRole.COLOR, baseline, nowEpochMs)?.descriptor
            ?: return false
        val currentColor = profile.resolve(FlipaClipControlRole.COLOR, current, nowEpochMs)?.descriptor
            ?: return false
        val baselineBrush = profile.resolve(FlipaClipControlRole.BRUSH, baseline, nowEpochMs)?.descriptor
            ?: return false
        val currentBrush = profile.resolve(FlipaClipControlRole.BRUSH, current, nowEpochMs)?.descriptor
            ?: return false

        fun sameControl(before: FlipaClipControlDescriptor, after: FlipaClipControlDescriptor): Boolean =
            before.key == after.key && before.bounds == after.bounds &&
                before.actionIds == after.actionIds && before.enabled && after.enabled

        return sameControl(baselineColor, currentColor) &&
            sameControl(baselineBrush, currentBrush)
    }
}

/**
 * Confirms a tool-options panel has returned to the same actionable parent control.
 * Callers must separately verify that the requested option is no longer visible.
 * The parent must be unique in both fresh, complete FlipaClip snapshots.
 */
object FlipaClipToolOptionTransitionMatcher {
    fun hasReturnedToParent(
        baseline: FlipaClipUiSnapshot,
        current: FlipaClipUiSnapshot,
        parentRole: FlipaClipControlRole,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline, nowEpochMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(current, nowEpochMs)
        ) return false
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val before = profile.resolve(parentRole, baseline, nowEpochMs)?.descriptor ?: return false
        val after = profile.resolve(parentRole, current, nowEpochMs)?.descriptor ?: return false
        fun normalize(value: String) = value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        return before.enabled && after.enabled &&
            before.bounds == after.bounds &&
            before.actionIds == after.actionIds &&
            normalize(before.label) == normalize(after.label)
    }
}

/**
 * Resolves palette swatches by explicit semantic names only.
 *
 * Screenshot color similarity and OCR may help an operator inspect candidates, but
 * they never authorize a swatch action. A swatch must be a unique, fresh, enabled
 * FlipaClip accessibility node advertising ACTION_CLICK.
 */
object FlipaClipPaletteColorMatcher {
    private val aliases = mapOf(
        com.sarim.frameoverlay.model.ColorRole.OUTLINE to setOf("black", "nearblack", "outline", "dark"),
        com.sarim.frameoverlay.model.ColorRole.SKY_BG to setOf("skyblue", "sky", "blue"),
        com.sarim.frameoverlay.model.ColorRole.GROUND_PROP to setOf("mint", "mintgreen", "green", "grass"),
        com.sarim.frameoverlay.model.ColorRole.CHARACTER to setOf("cream", "skin", "beige", "character"),
        com.sarim.frameoverlay.model.ColorRole.ACCENT to setOf("orange", "accent"),
        // Material-specific roles intentionally resolve only explicit semantic labels.
        // A missing/unnamed swatch is a safe miss; no guessed RGB or screen-coordinate fallback.
        com.sarim.frameoverlay.model.ColorRole.SKIN to setOf("skin", "peach", "flesh", "skintone"),
        com.sarim.frameoverlay.model.ColorRole.HAIR to setOf("hair", "haircolor", "blackhair", "brownhair"),
        com.sarim.frameoverlay.model.ColorRole.FABRIC to setOf("fabric", "cloth", "textile", "clothing"),
        com.sarim.frameoverlay.model.ColorRole.SHADOW to setOf("shadow", "shade", "shading"),
        com.sarim.frameoverlay.model.ColorRole.HIGHLIGHT to setOf("highlight", "light", "highlightcolor"),
        com.sarim.frameoverlay.model.ColorRole.WOOD to setOf("wood", "timber", "woodgrain"),
        com.sarim.frameoverlay.model.ColorRole.METAL to setOf("metal", "steel", "silver", "iron"),
        com.sarim.frameoverlay.model.ColorRole.WATER to setOf("water", "ocean", "sea", "aqua"),
        com.sarim.frameoverlay.model.ColorRole.FOLIAGE to setOf("foliage", "leaf", "leaves", "plant"),
        com.sarim.frameoverlay.model.ColorRole.STONE to setOf("stone", "rock", "granite", "slate")
    )

    fun findSwatch(
        snapshot: FlipaClipUiSnapshot,
        role: com.sarim.frameoverlay.model.ColorRole,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val accepted = aliases[role].orEmpty()
        if (accepted.isEmpty()) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence().filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.kind == FlipaClipControlKind.COLOR &&
                control.enabled && click in control.actionIds &&
                normalize(control.label) in accepted
        }.singleOrNull()
    }

    /** Selection is proven only by selected/checked state, never by focus or color proximity. */
    fun isSelected(
        snapshot: FlipaClipUiSnapshot,
        role: com.sarim.frameoverlay.model.ColorRole,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean = findSwatch(snapshot, role, nowEpochMs)?.let { it.selected || it.checked } == true

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
}

/**
 * Resolves More Tools actions only from the live accessibility snapshot.
 * Ambiguous matches are rejected instead of guessing a screen coordinate.
 */
enum class FlipaClipMoreToolsMenuState { OPEN, CLOSED, UNKNOWN }

/**
 * Reports menu visibility only when the More Tools toggle exposes explicit state.
 * A visible Smudge/Blur label alone is insufficient because it may also be a
 * persistent toolbar control. Uncheckable toggles yield UNKNOWN, never CLOSED.
 */
object FlipaClipMoreToolsMatcher {
    fun menuState(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipMoreToolsMenuState {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return FlipaClipMoreToolsMenuState.UNKNOWN
        }
        val toggle = findToggle(snapshot, nowEpochMs, maxSnapshotAgeMs)
            ?: return FlipaClipMoreToolsMenuState.UNKNOWN
        return when {
            toggle.selected || (toggle.checkable && toggle.checked) -> FlipaClipMoreToolsMenuState.OPEN
            toggle.checkable -> FlipaClipMoreToolsMenuState.CLOSED
            else -> FlipaClipMoreToolsMenuState.UNKNOWN
        }
    }

    fun findToolItem(
        snapshot: FlipaClipUiSnapshot,
        expectedLabel: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val requested = normalize(expectedLabel)
        val acceptedLabels = when (requested) {
            "smudge" -> setOf("smudge", "smudgetool")
            "blur" -> setOf("blur", "blurtool")
            else -> return null
        }
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.enabled && click in control.actionIds &&
                    normalize(control.label) in acceptedLabels
            }
            .singleOrNull()
    }

    fun findToggle(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.enabled && click in control.actionIds &&
                    (normalize(control.label) == "moretools" ||
                        normalize(control.resourceId.orEmpty()).endsWith("moretools"))
            }
            .singleOrNull()
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
}

/**
 * Finds an explicitly requested option only when it is currently visible, enabled,
 * and actionable in FlipaClip's live accessibility hierarchy.
 */
object FlipaClipToolOptionMatcher {
    fun findEnabledOption(
        snapshot: FlipaClipUiSnapshot,
        requestedLabel: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val requested = normalize(requestedLabel)
        if (requested.length < 3) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence().filter { control ->
            val actual = normalize(control.label)
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && click in control.actionIds &&
                actual.isNotEmpty() && actual == requested
        }.singleOrNull()
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
}
