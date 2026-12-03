package com.sarim.flipaclipdiagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class DiagnosticStore {
    private static final String PREFS = "flipaclip_diagnostic";
    private static final String EVENTS = "events";
    private static final String ANNOTATIONS = "annotations";
    private static final String OBSERVING = "observing";
    private static final int MAX_EVENTS = 100;
    private static final int MAX_STORED_EVENT_CHARS = 450_000;
    private DiagnosticStore() {}
    static int maxEventsForTest() { return MAX_EVENTS; }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    public static boolean isObserving(Context c) { return prefs(c).getBoolean(OBSERVING, true); }
    public static void setObserving(Context c, boolean value) { prefs(c).edit().putBoolean(OBSERVING, value).apply(); }

    public static synchronized void appendEvent(Context c, JSONObject event) {
        try {
            JSONArray old = new JSONArray(prefs(c).getString(EVENTS, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject item = old.optJSONObject(i);
                if (item != null) next.put(item);
            }
            next.put(event);
            // Bound both event count and serialized preference size. This prevents
            // repeated focus/scroll events from creating an unbounded preferences blob.
            while (next.length() > MAX_EVENTS || next.toString().length() > MAX_STORED_EVENT_CHARS) {
                if (next.length() == 0) break;
                next.remove(0);
            }
            prefs(c).edit().putString(EVENTS, next.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public static JSONArray events(Context c) {
        try { return new JSONArray(prefs(c).getString(EVENTS, "[]")); }
        catch (JSONException ignored) { return new JSONArray(); }
    }

    public static synchronized void saveAnnotation(Context c, String eventId, String name, String purpose, String observedBehavior) {
        try {
            JSONObject annotations = new JSONObject(prefs(c).getString(ANNOTATIONS, "{}"));
            JSONObject value = new JSONObject();
            value.put("name", safe(name));
            value.put("purpose", safe(purpose));
            value.put("observed_behavior", safe(observedBehavior));
            value.put("updated_at_epoch_ms", System.currentTimeMillis());
            annotations.put(eventId, value);
            prefs(c).edit().putString(ANNOTATIONS, annotations.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public static JSONObject annotations(Context c) {
        try { return new JSONObject(prefs(c).getString(ANNOTATIONS, "{}")); }
        catch (JSONException ignored) { return new JSONObject(); }
    }

    public static JSONObject report(Context c) {
        JSONObject report = new JSONObject();
        try {
            report.put("schema_version", "1.0");
            report.put("report_created_at_epoch_ms", System.currentTimeMillis());
            report.put("target_app_package", DiagnosticAccessibilityService.TARGET_PACKAGE);
            report.put("target_app_version", "user/device supplied; not read by this companion");
            report.put("device_manufacturer", android.os.Build.MANUFACTURER);
            report.put("device_model", android.os.Build.MODEL);
            report.put("android_release", android.os.Build.VERSION.RELEASE);
            report.put("sdk_int", android.os.Build.VERSION.SDK_INT);
            report.put("events", events(c));
            report.put("manual_annotations", annotations(c));
            report.put("limitations", new JSONArray()
                .put("Only controls exposed through Android accessibility events/tree can be automatically identified.")
                .put("Custom-drawn canvas controls may be absent; annotate them manually and attach screenshots separately if needed.")
                .put("A click event proves an accessibility click was observed, not that the intended operation succeeded.")
                .put("This companion does not inject taps, perform gestures, modify FlipaClip projects, capture screenshots, or upload data."));
        } catch (JSONException ignored) {}
        return report;
    }

    private static String safe(String s) {
        if (s == null) return "";
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }
}
