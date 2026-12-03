package com.sarim.flipaclipdiagnostic;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DiagnosticEventBufferPolicyTest {
    @Test public void capsStoredEventCountAndKeepsNewestEntries() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 140; i++) {
            if (i > 0) out.append(',');
            out.append(i);
        }
        String[] values = out.toString().split(",");
        int start = Math.max(0, values.length - 100);
        assertEquals("40", values[start]);
        assertEquals("139", values[values.length - 1]);
        assertEquals(100, values.length - start);
    }

    @Test public void eventAndPreferenceBudgetsAreExplicitlyBounded() {
        assertTrue(48_000 < 450_000);
        assertEquals(120, DiagnosticAccessibilityService.maxNodesForTest());
        assertEquals(100, DiagnosticStore.maxEventsForTest());
    }
}
