package com.sarim.flipaclipdiagnostic;

import java.util.Locale;
import java.util.regex.Pattern;

public final class ControlClassifier {
    private ControlClassifier() {}

    public static String classify(String label) {
        if (label == null || label.trim().isEmpty()) return "UNKNOWN";
        String value = label.trim().toLowerCase(Locale.ROOT);
        String[][] known = {
            {"BRUSH", "brush"}, {"ERASER", "eraser"}, {"BUCKET", "bucket"},
            {"SMUDGE", "smudge"}, {"BLUR", "blur"}, {"COLOR", "colou?r|palette|swatch"},
            {"LASSO", "lasso|freeform selection"}, {"TRANSFORM", "transform"},
            {"LAYER", "layers?|layer track"}, {"FRAME", "frames?|cel"}
        };
        for (String[] item : known) {
            if (Pattern.compile("(^|[^a-z])(" + item[1] + ")([^a-z]|$)").matcher(value).find()) return item[0];
        }
        return "UNKNOWN";
    }
}
