package com.sarim.flipaclipdiagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {
    private static final int CREATE_REPORT = 41;
    private LinearLayout eventList;
    private TextView status;
    private String promptedEventId = "";
    private String pendingUnknownId = "";
    private JSONObject pendingUnknownEvent;
    private boolean activityResumed = false;
    private final Runnable pendingPromptRunnable = this::showPendingUnknownPrompt;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        refresh();
        schedulePendingUnknownPrompt();
    }

    @Override protected void onPause() {
        activityResumed = false;
        if (eventList != null) eventList.removeCallbacks(pendingPromptRunnable);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) schedulePendingUnknownPrompt();
        else if (eventList != null) eventList.removeCallbacks(pendingPromptRunnable);
    }

    private void schedulePendingUnknownPrompt() {
        if (!DiagnosticPromptPolicy.canShowPrompt(
                activityResumed, hasWindowFocus(), isFinishing(), isDestroyed(),
                pendingUnknownId, promptedEventId, pendingUnknownEvent != null
            ) || eventList == null) return;
        eventList.removeCallbacks(pendingPromptRunnable);
        eventList.post(pendingPromptRunnable);
    }

    private void showPendingUnknownPrompt() {
        if (!DiagnosticPromptPolicy.canShowPrompt(
                activityResumed, hasWindowFocus(), isFinishing(), isDestroyed(),
                pendingUnknownId, promptedEventId, pendingUnknownEvent != null
            )) return;
        String id = pendingUnknownId;
        JSONObject event = pendingUnknownEvent;
        pendingUnknownId = "";
        pendingUnknownEvent = null;
        promptedEventId = id;
        annotate(id, event);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(18));
        root.setBackgroundColor(0xFFF7F7FA);

        TextView title = new TextView(this);
        title.setText("FlipaClip Diagnostic");
        title.setTextSize(24);
        title.setTextColor(0xFF171923);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setText("Open FlipaClip, enable observation, then tap the controls you want to catalogue. Return here to identify unknown controls and export a ZIP report. Nothing is tapped or changed by this companion.");
        intro.setTextSize(14);
        intro.setPadding(0, dp(8), 0, dp(12));
        root.addView(intro);

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(dp(12), dp(10), dp(12), dp(10));
        status.setBackgroundColor(0xFFE8ECF5);
        root.addView(status);

        root.addView(button("Enable accessibility observer", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        root.addView(button("Open FlipaClip", v -> openFlipaClip()));
        root.addView(button(DiagnosticStore.isObserving(this) ? "Pause observation" : "Resume observation", v -> {
            DiagnosticStore.setObserving(this, !DiagnosticStore.isObserving(this));
            refresh();
        }));
        root.addView(button("Refresh observed controls", v -> refresh()));
        root.addView(button("Export reviewed report ZIP", v -> confirmExport()));

        ScrollView scroll = new ScrollView(this);
        eventList = new LinearLayout(this);
        eventList.setOrientation(LinearLayout.VERTICAL);
        eventList.setPadding(0, dp(12), 0, dp(12));
        scroll.addView(eventList);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(listener);
        return b;
    }

    private void refresh() {
        if (status == null || eventList == null) return;
        boolean enabled = isObserverEnabled();
        JSONArray events = DiagnosticStore.events(this);
        status.setText((enabled ? "Observer enabled in Android settings" : "Observer not enabled yet") +
            "\nObservation: " + (DiagnosticStore.isObserving(this) ? "ON" : "PAUSED") +
            "\nCaptured accessibility events: " + events.length() +
            "\nTarget: " + DiagnosticAccessibilityService.TARGET_PACKAGE);
        eventList.removeAllViews();
        String firstUnknown = "";
        for (int i = events.length() - 1; i >= 0; i--) {
            JSONObject event = events.optJSONObject(i);
            if (event == null) continue;
            String id = event.optString("event_id");
            String classification = event.optString("classification", "UNKNOWN");
            JSONObject clicked = event.optJSONObject("clicked_control");
            String label = clicked == null ? event.optString("text") : clicked.optString("label");
            String eventType = event.optString("event_type");
            boolean unknown = "UNKNOWN".equals(classification) || label.trim().isEmpty();
            boolean identify = DiagnosticEventPolicy.shouldPromptForIdentification(eventType, label, classification);
            if (identify && firstUnknown.isEmpty() && !DiagnosticStore.annotations(this).has(id)) firstUnknown = id;
            String prefix = identify ? "IDENTIFY: " : (unknown ? "EVENT: " : classification + ": ");
            String displayLabel = label.isEmpty()
                ? event.optString("class_name", eventType.replace('_', ' ').toLowerCase()) : label;
            Button item = button(prefix + (displayLabel.isEmpty() ? "(unlabelled event)" : displayLabel) +
                "  •  " + eventType, v -> annotate(id, event));
            eventList.addView(item);
        }
        if (events.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("No FlipaClip events recorded yet. Enable the service, resume observation, open FlipaClip, and tap a control.");
            empty.setPadding(0, dp(10), 0, dp(10));
            eventList.addView(empty);
        }
        if (!firstUnknown.isEmpty() && !firstUnknown.equals(promptedEventId)) {
            JSONObject unknown = findEvent(events, firstUnknown);
            if (unknown != null) {
                pendingUnknownId = firstUnknown;
                pendingUnknownEvent = unknown;
            }
        } else {
            pendingUnknownId = "";
            pendingUnknownEvent = null;
        }
        schedulePendingUnknownPrompt();
    }

    private JSONObject findEvent(JSONArray events, String id) {
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e != null && id.equals(e.optString("event_id"))) return e;
        }
        return null;
    }

    private void annotate(String id, JSONObject event) {
        JSONObject clicked = event.optJSONObject("clicked_control");
        String existingName = clicked == null ? "" : clicked.optString("label");
        EditText name = field("What is this control called?", existingName);
        EditText purpose = field("What do you think it is for?", "");
        EditText behavior = field("What changed after you tapped it?", "");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(12), 0, dp(12), 0);
        form.addView(name); form.addView(purpose); form.addView(behavior);
        new AlertDialog.Builder(this)
            .setTitle("Identify this FlipaClip control")
            .setMessage("If the label is missing or unclear, describe the control. Your description is stored as a user annotation, not treated as verified behavior.")
            .setView(form)
            .setNegativeButton("Later", null)
            .setPositiveButton("Save description", (d, w) -> {
                DiagnosticStore.saveAnnotation(this, id, name.getText().toString(),
                    purpose.getText().toString(), behavior.getText().toString());
                refresh();
            }).show();
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine(false);
        e.setHint(hint);
        e.setText(value);
        return e;
    }

    private void openFlipaClip() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(DiagnosticAccessibilityService.TARGET_PACKAGE);
        if (launch == null) {
            new AlertDialog.Builder(this).setMessage("FlipaClip was not found. Install FlipaClip 5.0.3 or open it manually.")
                .setPositiveButton("OK", null).show();
        } else startActivity(launch);
    }

    private boolean isObserverEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.toLowerCase().contains(getPackageName().toLowerCase());
    }

    private void confirmExport() {
        int count = DiagnosticStore.events(this).length();
        new AlertDialog.Builder(this)
            .setTitle("Review report contents")
            .setMessage("The ZIP will contain " + count + " accessibility event records, visible-control metadata, and your manual descriptions. It contains no screenshots and is not uploaded automatically. Review it before sharing.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Choose ZIP location", (d, w) -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/zip");
                intent.putExtra(Intent.EXTRA_TITLE, "flipaclip-diagnostic-report.zip");
                startActivityForResult(intent, CREATE_REPORT);
            }).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != CREATE_REPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            writeReport(data.getData());
            new AlertDialog.Builder(this).setMessage("Report ZIP created. You can now attach it in this chat.")
                .setPositiveButton("OK", null).show();
        } catch (Exception e) {
            new AlertDialog.Builder(this).setMessage("Could not write the report: " + e.getMessage())
                .setPositiveButton("OK", null).show();
        }
    }

    private void writeReport(Uri uri) throws Exception {
        JSONObject report = DiagnosticStore.report(this);
        JSONArray events = report.optJSONArray("events");
        StringBuilder csv = new StringBuilder("event_id,timestamp_epoch_ms,event_type,classification,label,class_name,view_id,clickable,enabled,selected,bounds_screen_px\n");
        if (events != null) for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            JSONObject c = e == null ? null : e.optJSONObject("clicked_control");
            csv.append(csv(e == null ? "" : e.optString("event_id"))).append(',')
                .append(e == null ? "" : e.optLong("timestamp_epoch_ms")).append(',')
                .append(csv(e == null ? "" : e.optString("event_type"))).append(',')
                .append(csv(e == null ? "" : e.optString("classification"))).append(',')
                .append(csv(c == null ? "" : c.optString("label"))).append(',')
                .append(csv(c == null ? "" : c.optString("class_name"))).append(',')
                .append(csv(c == null ? "" : c.optString("view_id"))).append(',')
                .append(c != null && c.optBoolean("clickable")).append(',')
                .append(c != null && c.optBoolean("enabled")).append(',')
                .append(c != null && c.optBoolean("selected")).append(',')
                .append(csv(c == null ? "" : String.valueOf(c.optJSONArray("bounds_screen_px")))).append('\n');
        }
        try (OutputStream raw = getContentResolver().openOutputStream(uri);
             ZipOutputStream zip = new ZipOutputStream(raw)) {
            put(zip, "report.json", report.toString(2));
            put(zip, "events.csv", csv.toString());
            put(zip, "README.txt", "FlipaClip Diagnostic Companion report v1.0\n\nThis report contains locally captured Android accessibility events and visible-control metadata for com.vblast.flipaclip, plus user-entered annotations.\n\nA click event only proves the accessibility event was observed; it does not prove the requested operation succeeded. Custom-drawn controls may not appear in Android accessibility and may require manual screenshots/notes. No screenshots, screen recordings, network uploads, taps, or gestures are included.\n\nPlease inspect this archive before sharing it.\n");
        }
    }

    private static void put(ZipOutputStream zip, String name, String value) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(value.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
    private static String csv(String s) {
        if (s == null) s = "";
        return "\"" + s.replace("\"", "\"\"").replace("\n", " ").replace("\r", " ") + "\"";
    }
    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density + 0.5f); }
}
