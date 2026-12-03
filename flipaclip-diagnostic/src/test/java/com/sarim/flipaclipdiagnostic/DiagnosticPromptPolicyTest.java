package com.sarim.flipaclipdiagnostic;

import org.junit.Test;
import static org.junit.Assert.*;

public class DiagnosticPromptPolicyTest {
    private boolean allowed(boolean resumed, boolean focused, boolean finishing, boolean destroyed,
                            String pendingId, String promptedId, boolean eventAvailable) {
        return DiagnosticPromptPolicy.canShowPrompt(
            resumed, focused, finishing, destroyed, pendingId, promptedId, eventAvailable
        );
    }

    @Test public void allowsPromptOnlyForAResumedFocusedLiveActivityWithPendingEvent() {
        assertTrue(allowed(true, true, false, false, "event-1", "", true));
    }

    @Test public void blocksPromptWhenActivityIsPausedOrWindowLosesFocus() {
        assertFalse(allowed(false, true, false, false, "event-1", "", true));
        assertFalse(allowed(true, false, false, false, "event-1", "", true));
    }

    @Test public void blocksPromptForFinishingOrDestroyedActivity() {
        assertFalse(allowed(true, true, true, false, "event-1", "", true));
        assertFalse(allowed(true, true, false, true, "event-1", "", true));
    }

    @Test public void blocksMissingEmptyOrAlreadyPromptedEvents() {
        assertFalse(allowed(true, true, false, false, "", "", true));
        assertFalse(allowed(true, true, false, false, null, "", true));
        assertFalse(allowed(true, true, false, false, "event-1", "", false));
        assertFalse(allowed(true, true, false, false, "event-1", "event-1", true));
    }
}
