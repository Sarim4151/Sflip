package com.sarim.flipaclipdiagnostic;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

public class DiagnosticAccessibilityService extends AccessibilityService {
    public static final String TARGET_PACKAGE = "com.vblast.flipaclip";
    private static final int MAX_NODES = 350;

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !DiagnosticStore.isObserving(this)) return;
        if (event.getPackageName() == null || !TARGET_PACKAGE.contentEquals(event.getPackageName())) return;
        try {
            JSONObject record = new JSONObject();
            long now = System.currentTimeMillis();
            String id = Long.toString(now) + "-" + Integer.toHexString(System.identityHashCode(event));
            record.put("event_id", id);
            record.put("timestamp_epoch_ms", now);
            record.put("event_type", eventType(event.getEventType()));
            record.put("package", String.valueOf(event.getPackageName()));
            record.put("class_name", event.getClassName() == null ? "" : event.getClassName().toString());
            record.put("text", join(event.getText()));
            AccessibilityNodeInfo source = event.getSource();
            record.put("clicked_control", source == null ? JSONObject.NULL : nodeRecord(source));
            record.put("visible_controls", scanVisibleControls());
            String label = source == null ? "" : labelOf(source);
            record.put("classification", ControlClassifier.classify(label));
            record.put("identification_status", label.trim().isEmpty() ? "NEEDS_USER_IDENTIFICATION" : "LABEL_OBSERVED");
            DiagnosticStore.appendEvent(this, record);
        } catch (Exception ignored) {
            // A malformed or detached accessibility node must not crash the observer.
        }
    }

    private JSONArray scanVisibleControls() throws Exception {
        JSONArray result = new JSONArray();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !TARGET_PACKAGE.contentEquals(root.getPackageName())) return result;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(root);
        int count = 0;
        while (!queue.isEmpty() && count < MAX_NODES) {
            AccessibilityNodeInfo node = queue.removeFirst();
            count++;
            String key = node.getWindowId() + ":" + node.getClassName() + ":" + node.getViewIdResourceName() + ":" + node.getText() + ":" + node.getContentDescription();
            if (seen.add(key) && (node.isClickable() || node.isLongClickable() || node.isScrollable() || !labelOf(node).isEmpty())) {
                result.put(nodeRecord(node));
            }
            for (int i = 0; i < node.getChildCount() && count + queue.size() < MAX_NODES; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.addLast(child);
            }
        }
        return result;
    }

    private JSONObject nodeRecord(AccessibilityNodeInfo node) throws Exception {
        JSONObject out = new JSONObject();
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        out.put("class_name", node.getClassName() == null ? "" : node.getClassName().toString());
        out.put("view_id", node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName());
        out.put("text", node.getText() == null ? "" : node.getText().toString());
        out.put("content_description", node.getContentDescription() == null ? "" : node.getContentDescription().toString());
        out.put("label", labelOf(node));
        out.put("bounds_screen_px", new JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom));
        out.put("clickable", node.isClickable());
        out.put("long_clickable", node.isLongClickable());
        out.put("enabled", node.isEnabled());
        out.put("selected", node.isSelected());
        out.put("checked", node.isCheckable() && node.isChecked());
        out.put("focusable", node.isFocusable());
        out.put("scrollable", node.isScrollable());
        JSONArray actions = new JSONArray();
        for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            JSONObject a = new JSONObject();
            a.put("id", action.getId());
            a.put("label", action.getLabel() == null ? "" : action.getLabel().toString());
            actions.put(a);
        }
        out.put("available_actions", actions);
        return out;
    }

    private static String labelOf(AccessibilityNodeInfo node) {
        if (node == null) return "";
        CharSequence text = node.getText();
        if (text != null && text.length() > 0) return text.toString();
        CharSequence desc = node.getContentDescription();
        return desc == null ? "" : desc.toString();
    }

    private static String join(java.util.List<CharSequence> values) {
        StringBuilder out = new StringBuilder();
        for (CharSequence value : values) {
            if (out.length() > 0) out.append(" | ");
            out.append(value);
            if (out.length() > 1000) break;
        }
        return out.toString();
    }

    private static String eventType(int type) {
        switch (type) {
            case AccessibilityEvent.TYPE_VIEW_CLICKED: return "VIEW_CLICKED";
            case AccessibilityEvent.TYPE_VIEW_SELECTED: return "VIEW_SELECTED";
            case AccessibilityEvent.TYPE_VIEW_FOCUSED: return "VIEW_FOCUSED";
            case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED: return "WINDOW_STATE_CHANGED";
            case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED: return "WINDOW_CONTENT_CHANGED";
            default: return "OTHER_" + type;
        }
    }

    @Override public void onInterrupt() {}
}
