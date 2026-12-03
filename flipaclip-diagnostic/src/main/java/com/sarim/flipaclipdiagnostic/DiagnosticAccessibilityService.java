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
    private static final int MAX_NODES = 120;
    private static final int MAX_EVENT_JSON_CHARS = 48_000;

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !DiagnosticStore.isObserving(this)) return;
        if (event.getPackageName() == null || !TARGET_PACKAGE.contentEquals(event.getPackageName())) return;
        int type = event.getEventType();
        if (!isObservedEventType(type)) return;

        try {
            JSONObject record = new JSONObject();
            long now = System.currentTimeMillis();
            String id = Long.toString(now) + "-" + Integer.toHexString(System.identityHashCode(event));
            record.put("event_id", id);
            record.put("timestamp_epoch_ms", now);
            record.put("event_type", eventType(type));
            record.put("package", TARGET_PACKAGE);
            record.put("class_name", event.getClassName() == null ? "" : event.getClassName().toString());

            AccessibilityNodeInfo source = event.getSource();
            String label;
            try {
                record.put("clicked_control", source == null ? JSONObject.NULL : nodeRecord(source));
                label = labelOf(source);
            } finally {
                if (source != null) source.recycle();
            }

            JSONArray visibleControls = scanVisibleControls();
            record.put("visible_controls", visibleControls);
            boolean visibleControlsTruncated = false;
            // Keep each synchronous accessibility event bounded so a busy timeline
            // cannot inflate app-private preferences until the companion becomes unusable.
            while (record.toString().length() > MAX_EVENT_JSON_CHARS && visibleControls.length() > 0) {
                visibleControls.remove(visibleControls.length() - 1);
                visibleControlsTruncated = true;
            }
            record.put("visible_controls_truncated", visibleControlsTruncated);
            record.put("classification", ControlClassifier.classify(label));
            record.put("identification_status", label.trim().isEmpty()
                ? "NEEDS_USER_IDENTIFICATION" : "LABEL_OBSERVED");
            DiagnosticStore.appendEvent(this, record);
        } catch (Exception ignored) {
            // A malformed or detached accessibility node must not crash the observer.
        }
    }

    private JSONArray scanVisibleControls() throws Exception {
        JSONArray result = new JSONArray();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return result;
        if (root.getPackageName() == null || !TARGET_PACKAGE.contentEquals(root.getPackageName())) {
            root.recycle();
            return result;
        }

        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(root);
        int count = 0;
        try {
            while (!queue.isEmpty() && count < MAX_NODES) {
                AccessibilityNodeInfo node = queue.removeFirst();
                try {
                    count++;
                    Rect bounds = new Rect();
                    node.getBoundsInScreen(bounds);
                    String key = node.getWindowId() + ":" + node.getClassName() + ":" +
                        node.getViewIdResourceName() + ":" + bounds.toShortString();
                    boolean interactive = node.isClickable() || node.isLongClickable() ||
                        node.isScrollable() || node.isCheckable() || node.isFocusable() || node.isSelected();
                    if (seen.add(key) && interactive) result.put(nodeRecord(node));

                    for (int i = 0; i < node.getChildCount() && count + queue.size() < MAX_NODES; i++) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) queue.addLast(child);
                    }
                } finally {
                    node.recycle();
                }
            }
        } finally {
            while (!queue.isEmpty()) queue.removeFirst().recycle();
        }
        return result;
    }

    private JSONObject nodeRecord(AccessibilityNodeInfo node) throws Exception {
        JSONObject out = new JSONObject();
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        boolean editable = node.isEditable();
        out.put("class_name", node.getClassName() == null ? "" : node.getClassName().toString());
        out.put("view_id", node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName());
        out.put("text", editable || node.getText() == null ? "" : limit(node.getText().toString()));
        out.put("content_description", editable || node.getContentDescription() == null
            ? "" : limit(node.getContentDescription().toString()));
        out.put("label", labelOf(node));
        out.put("editable", editable);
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
            a.put("label", action.getLabel() == null ? "" : limit(action.getLabel().toString()));
            actions.put(a);
        }
        out.put("available_actions", actions);
        return out;
    }

    private static String labelOf(AccessibilityNodeInfo node) {
        if (node == null || node.isEditable()) return "";
        CharSequence text = node.getText();
        if (text != null && text.length() > 0) return limit(text.toString());
        CharSequence desc = node.getContentDescription();
        return desc == null ? "" : limit(desc.toString());
    }

    private static String limit(String value) {
        return value.length() > 120 ? value.substring(0, 120) : value;
    }

    static boolean isObservedEventType(int type) {
        switch (type) {
            case AccessibilityEvent.TYPE_VIEW_CLICKED:
            case AccessibilityEvent.TYPE_VIEW_SELECTED:
            case AccessibilityEvent.TYPE_VIEW_LONG_CLICKED:
            case AccessibilityEvent.TYPE_VIEW_SCROLLED:
            case AccessibilityEvent.TYPE_VIEW_FOCUSED:
            case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
                return true;
            default:
                // Window-content and text-change events are intentionally excluded:
                // they are high-volume and can expose transient/editor text.
                return false;
        }
    }

    static String eventType(int type) {
        switch (type) {
            case AccessibilityEvent.TYPE_VIEW_CLICKED: return "VIEW_CLICKED";
            case AccessibilityEvent.TYPE_VIEW_SELECTED: return "VIEW_SELECTED";
            case AccessibilityEvent.TYPE_VIEW_LONG_CLICKED: return "VIEW_LONG_CLICKED";
            case AccessibilityEvent.TYPE_VIEW_SCROLLED: return "VIEW_SCROLLED";
            case AccessibilityEvent.TYPE_VIEW_FOCUSED: return "VIEW_FOCUSED";
            case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED: return "WINDOW_STATE_CHANGED";
            default: return "OTHER_" + type;
        }
    }

    @Override public void onInterrupt() {}
}
