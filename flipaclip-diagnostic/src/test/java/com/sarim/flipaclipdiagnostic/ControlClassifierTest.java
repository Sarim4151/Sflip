package com.sarim.flipaclipdiagnostic;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ControlClassifierTest {
    @Test public void identifiesKnownVisibleLabelsWithoutInferringUnknownIcons() {
        assertEquals("BRUSH", ControlClassifier.classify("Brush"));
        assertEquals("ERASER", ControlClassifier.classify("Eraser tool"));
        assertEquals("BUCKET", ControlClassifier.classify("Bucket"));
        assertEquals("SMUDGE", ControlClassifier.classify("Smudge"));
        assertEquals("BLUR", ControlClassifier.classify("Blur"));
        assertEquals("COLOR", ControlClassifier.classify("Color wheel"));
        assertEquals("LASSO", ControlClassifier.classify("Lasso selection"));
        assertEquals("TRANSFORM", ControlClassifier.classify("Transform"));
        assertEquals("LAYER", ControlClassifier.classify("Select layer"));
    }

    @Test public void genericLabelsStayUnknownInsteadOfBeingGuessed() {
        assertEquals("UNKNOWN", ControlClassifier.classify(""));
        assertEquals("UNKNOWN", ControlClassifier.classify(null));
        assertEquals("UNKNOWN", ControlClassifier.classify("button_42"));
        assertEquals("UNKNOWN", ControlClassifier.classify("Select"));
        assertEquals("UNKNOWN", ControlClassifier.classify("Fill"));
    }
}
