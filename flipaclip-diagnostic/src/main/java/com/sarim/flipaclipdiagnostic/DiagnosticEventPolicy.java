package com.sarim.flipaclipdiagnostic;

/** Keeps automatic annotation prompts focused on user actions, not lifecycle noise. */
final class DiagnosticEventPolicy {
    private DiagnosticEventPolicy() {}

    static boolean shouldPromptForIdentification(String eventType, String label, String classification) {
        if (eventType == null || label == null || classification == null) return false;
        boolean unknown = label.trim().isEmpty() || "UNKNOWN".equals(classification);
        if (!unknown) return false;
        switch (eventType) {
            case "VIEW_CLICKED":
            case "VIEW_SELECTED":
            case "VIEW_LONG_CLICKED":
            case "VIEW_SCROLLED":
                return true;
            default:
                return false;
        }
    }
}
