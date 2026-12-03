package com.sarim.flipaclipdiagnostic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Small pure-Java ring buffer for serialized diagnostic event records. */
final class DiagnosticEventBuffer {
    private DiagnosticEventBuffer() {}

    static List<String> append(List<String> previous, String nextEvent, int maxEvents, int maxChars) {
        if (maxEvents < 1 || maxChars < 1) throw new IllegalArgumentException("Buffer limits must be positive.");
        ArrayList<String> values = new ArrayList<>();
        if (previous != null) {
            for (String item : previous) if (item != null && !item.isEmpty()) values.add(item);
        }
        if (nextEvent != null && !nextEvent.isEmpty()) values.add(nextEvent);
        long chars = serializedLength(values);
        while (!values.isEmpty() && (values.size() > maxEvents || chars > maxChars)) {
            String removed = values.remove(0);
            chars -= removed.length();
            if (!values.isEmpty()) chars -= 1; // comma between JSON records
        }
        if (chars > maxChars) return Collections.emptyList();
        return Collections.unmodifiableList(values);
    }

    private static long serializedLength(List<String> values) {
        long chars = Math.max(0, values.size() - 1);
        for (String value : values) chars += value.length();
        return chars;
    }
}
