package com.sarim.flipaclipdiagnostic;

/** Pure lifecycle gate for automatic identification dialogs. */
final class DiagnosticPromptPolicy {
    private DiagnosticPromptPolicy() {}

    static boolean canShowPrompt(
        boolean activityResumed,
        boolean windowFocused,
        boolean finishing,
        boolean destroyed,
        String pendingEventId,
        String promptedEventId,
        boolean eventAvailable
    ) {
        return activityResumed && windowFocused && !finishing && !destroyed && eventAvailable &&
            pendingEventId != null && !pendingEventId.trim().isEmpty() &&
            !pendingEventId.equals(promptedEventId);
    }
}
