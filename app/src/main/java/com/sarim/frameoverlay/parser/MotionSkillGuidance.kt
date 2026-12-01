package com.sarim.frameoverlay.parser

/**
 * Compact, runtime-ready adaptation of selected iart-ai motion-skills.
 * These are prompt-time craft instructions, not model fine-tuning or a plugin runtime.
 */
object MotionSkillGuidance {
    fun build(script: String): String = buildString {
        appendLine("MOTION SKILL GUIDANCE — apply only techniques that serve the scene:")
        appendLine("DIRECTION: establish one emotional intent and a consistent motion language for the whole piece. Choose one motion personality (playful, calm, energetic or precise), a small easing vocabulary and a repeatable transition family. Give each shot one hero action; supporting motion must not compete. Deliberately keep irrelevant scenery still.")
        appendLine("ANIMATION PRINCIPLES: stage each important action as anticipation → main action → follow-through → settle/recovery. Use curved paths for organic movement, believable weight and contact, overlapping secondary motion, readable spacing and purposeful holds. Avoid constant linear motion; use smooth acceleration/deceleration for starts and stops. Reserve linear timing for steady draw-on or continuous loops.")
        appendLine("TIMING: use clear key poses and meaningful in-betweens. Small accents may take 2–5 frames, ordinary gestures 8–18 frames, and major body/camera actions 18–36 frames at 24 fps; adjust to story and keep the requested duration. Stagger supporting reactions slightly after the hero action rather than moving everything together.")
        appendLine("MOTION HIERARCHY: HERO = the main character/action; SUPPORT = hair, clothing, props or reactions that respond to it; TEXTURE = subtle atmosphere. Keep only one dominant focal action at a time. Give viewers short holds to read important poses and information.")
        appendLine("SHOT COMPOSITION: stage foreground, midground and background deliberately. Keep the character silhouette readable, preserve safe margins, leave negative space for captions, and vary close/medium/full shots for emotional beats. Use one camera move per beat; choose pan, push/zoom or follow only when it adds meaning. For portrait framing, restack the composition instead of blindly cropping a landscape layout.")
        appendLine("CONTINUITY: reuse the same character model, object geometry, palette, layer order and scene layout across frames and shots. Animate only the intended body parts, facial expression, pose, position or camera. Lock stable landmarks and reject identity, proportion, color or background drift.")
        appendLine("STORYBOARD AND QUALITY LOOP: plan each scene as a sequence of visual beats tied to narration; every shot must communicate one idea. Render representative start, middle, action and end frames; inspect a contact sheet for pacing, dead frames, collisions, continuity and shot readability. Revise weak shots and inspect again.")
        val normalized = script.lowercase()
        if (listOf("diagram", "flowchart", "chart", "graph", "timeline", "steps", "process").any(normalized::contains)) {
            appendLine("DIAGRAM/INFOGRAPHIC MODE: reveal one meaningful node, connector or data group at a time in narration order. Establish the full layout first; keep labels legible and exact, highlight the active item, dim context, and never reveal every element simultaneously. Animate connector growth and number changes smoothly without moving unrelated elements.")
        }
        if (listOf("whiteboard", "draw on", "draw-on", "sketch", "handwriting", "write itself").any(normalized::contains)) {
            appendLine("DRAW-ON MODE: reveal open strokes in natural drawing order, one logical object at a time. Keep stroke progress steady, lift between disconnected strokes, reveal fills after their outlines, and time each drawing beat to the spoken explanation. Do not apply this style to scenes that need fully formed anime character acting.")
        }
        if (listOf("explainer", "explain", "how it works", "narration", "documentary").any(normalized::contains)) {
            appendLine("EXPLAINER MODE: map narration into visual beats; use a clear visual metaphor, then show evidence/details, then resolve the idea. Change shot scale or diagram state when the spoken idea changes, not at arbitrary intervals. Leave reading time after important labels and diagrams appear.")
        }
    }
}
