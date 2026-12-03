package com.sarim.flipaclipdiagnostic;

import android.view.accessibility.AccessibilityEvent;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DiagnosticEventPolicyTest {
    @Test public void recordsActionAndNavigationEvents() {
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_CLICKED));
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_SELECTED));
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED));
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_SCROLLED));
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_FOCUSED));
        assertTrue(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED));
    }

    @Test public void excludesNoisyContentAndTextChanges() {
        assertFalse(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED));
        assertFalse(DiagnosticAccessibilityService.isObservedEventType(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED));
    }

    @Test public void mapsObservedEventsToStableReportNames() {
        assertEquals("VIEW_LONG_CLICKED", DiagnosticAccessibilityService.eventType(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED));
        assertEquals("VIEW_SCROLLED", DiagnosticAccessibilityService.eventType(AccessibilityEvent.TYPE_VIEW_SCROLLED));
        assertEquals("WINDOW_STATE_CHANGED", DiagnosticAccessibilityService.eventType(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED));
    }
}
