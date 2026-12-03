package com.sarim.flipaclipdiagnostic;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class DiagnosticEventBufferPolicyTest {
    @Test public void appendsAndKeepsOnlyNewestEventsWhenCountLimitIsReached() {
        List<String> result = DiagnosticEventBuffer.append(
            Arrays.asList("one", "two", "three"), "four", 3, 100
        );
        assertEquals(Arrays.asList("two", "three", "four"), result);
    }

    @Test public void removesOldestEventsUntilSerializedSizeFits() {
        List<String> result = DiagnosticEventBuffer.append(
            Arrays.asList("12345", "6789"), "abcde", 10, 10
        );
        assertEquals(Arrays.asList("6789", "abcde"), result);
    }

    @Test public void rejectsAnOversizedSingleEvent() {
        assertEquals(Collections.emptyList(), DiagnosticEventBuffer.append(
            Collections.emptyList(), "12345678901", 10, 10
        ));
    }

    @Test public void promptsOnlyForUnlabelledActionEvents() {
        assertTrue(DiagnosticEventPolicy.shouldPromptForIdentification("VIEW_LONG_CLICKED", "", "UNKNOWN"));
        assertTrue(DiagnosticEventPolicy.shouldPromptForIdentification("VIEW_CLICKED", "unknown glyph", "UNKNOWN"));
        assertFalse(DiagnosticEventPolicy.shouldPromptForIdentification("VIEW_FOCUSED", "", "UNKNOWN"));
        assertFalse(DiagnosticEventPolicy.shouldPromptForIdentification("WINDOW_STATE_CHANGED", "", "UNKNOWN"));
        assertFalse(DiagnosticEventPolicy.shouldPromptForIdentification("VIEW_CLICKED", "Brush", "BRUSH"));
    }
}
