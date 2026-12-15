package com.sarim.frameoverlay.parser

/**
 * Declarative semantic contract describing the kinematic invariants of a [MotionKind].
 *
 * Shared by both [AnimationSceneCardScriptNormalizer] (pre-compilation reconciliation)
 * and [GeneratedAnimationVerifier] (pre-import quality gating) so every action family
 * follows one unified source of truth rather than ad-hoc special cases.
 */
data class ActionSemanticsContract(
    val kind: MotionKind,
    val allowsImplicitHorizontalTravel: Boolean,
    val forbidHorizontalWhenUnqualified: Boolean,
    val requiresVerticalOscillation: Boolean = false,
    val requiresRotation: Boolean = false,
    val requiresScaleChange: Boolean = false,
    val requiresSecondaryArticulation: Boolean = false,
    val requiresGroundedContact: Boolean = false,
    val defaultPhases: List<String> = emptyList(),
)

/**
 * Negation-aware motion constraints extracted from a natural-language animation script.
 *
 * Clauses such as "do not move left to right" or "without sliding horizontally" are stripped
 * before direction detection so forbidden travel never masquerades as requested travel.
 */
data class ScriptMotionConstraints(
    val strippedOfNegations: String,
    val explicitHorizontalDirection: Int,
    val forbidHorizontalMovement: Boolean,
    val wantsStopHold: Boolean,
    val isPureStationary: Boolean,
    val hasExplicitHorizontalBounceCue: Boolean,
)

/**
 * Central registry of universal 2D animation action semantics and negation-aware
 * natural-language constraint extraction.
 */
object ActionSemanticsRegistry {
    private val negatedClausePatterns: List<Regex> = listOf(
        Regex(
            """\b(?:do\s+not|don't|does\s+not|doesn't|never|avoid|forbid|must\s+not|should\s+not|cannot|can't|no)\s+(?:ever\s+)?(?:move|moves|moving|slide|slides|sliding|drift|drifts|drifting|shift|shifts|shifting|travel|travels|traveling|travelling|roll|rolls|rolling|walk|walks|walking|run|runs|running|glide|glides|gliding|go|going)(?:\s+(?:horizontally|sideways|laterally|across|along|away|from|to|towards?|the|left|right|or|and)){0,8}""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """\bwithout\s+(?:any\s+)?(?:moving|sliding|drifting|shifting|traveling|travelling|rolling|horizontal|sideways|lateral)(?:\s+(?:horizontally|sideways|laterally|movement|motion|travel|displacement|drift|from|to|the|left|right|or|and|across)){0,8}""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """\bno\s+(?:horizontal|sideways|lateral)\s+(?:movement|motion|travel|displacement|drift|sliding)\b""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """\bnot\s+(?:horizontally|sideways|laterally|left\s+to\s+right|right\s+to\s+left|from\s+(?:the\s+)?left\s+to\s+(?:the\s+)?right|from\s+(?:the\s+)?right\s+to\s+(?:the\s+)?left)\b""",
            RegexOption.IGNORE_CASE,
        ),
    )

    private val forbidHorizontalPattern = Regex(
        """\b(?:in\s+place|on\s+the\s+spot|same\s+horizontal\s+(?:position|spot|x)|fixed\s+x|straight\s+(?:down|up)|purely\s+vertical(?:ly)?|strictly\s+vertical(?:ly)?|only\s+vertical(?:ly)?|vertically\s+in\s+place|no\s+(?:horizontal|sideways|lateral)\s+(?:movement|motion|travel|displacement|drift|sliding)|without\s+(?:any\s+)?(?:horizontal|sideways|lateral)\s+(?:movement|motion|travel|displacement|drift)|(?:do\s+not|don't|does\s+not|doesn't|never|must\s+not|should\s+not)\s+(?:move|slide|drift|shift|travel|roll|go)\s+(?:horizontally|sideways|laterally|across|(?:from\s+(?:the\s+)?)?(?:left|right)))\b""",
        RegexOption.IGNORE_CASE,
    )

    private val leftToRightPattern = Regex(
        """\bleft\b[\s\S]{0,40}\bright\b|\bfrom\s+(?:the\s+)?left\b|\btowards?\s+(?:the\s+)?right\b|\brightward\b|\bto\s+(?:the\s+)?right\b""",
        RegexOption.IGNORE_CASE,
    )

    private val rightToLeftPattern = Regex(
        """\bright\b[\s\S]{0,40}\bleft\b|\bfrom\s+(?:the\s+)?right\b|\btowards?\s+(?:the\s+)?left\b|\bleftward\b|\bto\s+(?:the\s+)?left\b""",
        RegexOption.IGNORE_CASE,
    )

    private val explicitHorizontalBounceCuePattern = Regex(
        """\b(?:from\s+(?:a\s+|an\s+|the\s+)?(?:table|desk|shelf|ledge|counter|cliff|roof|bench|box|hill|stairs|ramp|left|right)|off\s+(?:a\s+|an\s+|the\s+)?(?:table|desk|shelf|ledge|counter|edge|cliff|roof)|down\s+(?:a\s+|an\s+|the\s+)?(?:hill|slope|ramp|stairs|hallway|road|street)|across\s+(?:a\s+|an\s+|the\s+)?(?:floor|ground|room|screen|stage|road|field|surface)|along\s+(?:a\s+|an\s+|the\s+)?(?:floor|ground|road|path|surface)|roll|rolls|rolling|forward|sideways|horizontally|left\s+to\s+right|right\s+to\s+left|to\s+(?:the\s+)?(?:left|right)|towards?\s+(?:a\s+|an\s+|the\s+)?(?:left|right|wall|box|tree|edge))\b""",
        RegexOption.IGNORE_CASE,
    )

    private val stopHoldPattern = Regex(
        """\b(then\s+stops?|and\s+stops?|comes?\s+to\s+a\s+(?:stop|halt|rest)|halts?|settles?|holds?\s+(?:at|its|the\s+final)|stops?\s+(?:at|on)\s+the|rests?\s+(?:at|on)\s+the|freezes?)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val pureStationaryPattern = Regex(
        """\b(stays?\s+still|remains?\s+(?:still|stationary|motionless)|is\s+stationary|does\s+not\s+move|doesn't\s+move|never\s+moves|completely\s+still|static\s+hold)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val activeMotionVerbPattern = Regex(
        """\b(slide|slides|sliding|glide|glides|gliding|roll|rolls|rolling|walk|walks|walking|run|runs|running|chase|chases|chasing|drive|drives|driving|cross|crosses|crossing|travel|travels|shift|shifts|skid|skids|push|pushes|drag|drags|fly|flies|flying|swim|swims|swimming|drift|drifts|fall|falls|falling|drop|drops|dropping|rise|rises|rising|ascend|ascends|launch|launches|bounce|bounces|bouncing|rebound|jump|jumps|jumping|hop|hops|leap|leaps|rotate|rotates|spin|spins|turn|turns|scale|grow|grows|bloom|shrink|shrinks|wave|waves|sway|sways|open|opens|close|closes|talk|talks|converse|chat|pick\s+up|picks\s+up|lift|lifts|place|places|react|reacts|startle|morph|morphs|transform|transforms|rain|raining)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val contracts: Map<MotionKind, ActionSemanticsContract> = mapOf(
        MotionKind.MOVE to ActionSemanticsContract(
            kind = MotionKind.MOVE,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            defaultPhases = listOf("start", "travel", "arrive"),
        ),
        MotionKind.SLIDE to ActionSemanticsContract(
            kind = MotionKind.SLIDE,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresGroundedContact = true,
            defaultPhases = listOf("push", "glide", "decelerate", "hold"),
        ),
        MotionKind.WALK to ActionSemanticsContract(
            kind = MotionKind.WALK,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresSecondaryArticulation = true,
            requiresGroundedContact = true,
            defaultPhases = listOf("contact", "down", "passing", "up"),
        ),
        MotionKind.RUN to ActionSemanticsContract(
            kind = MotionKind.RUN,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresSecondaryArticulation = true,
            requiresGroundedContact = true,
            defaultPhases = listOf("drive", "flight", "contact", "recover"),
        ),
        MotionKind.CHASE to ActionSemanticsContract(
            kind = MotionKind.CHASE,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresSecondaryArticulation = true,
            requiresGroundedContact = true,
            defaultPhases = listOf("accelerate", "pursue", "settle"),
        ),
        MotionKind.FALL to ActionSemanticsContract(
            kind = MotionKind.FALL,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresVerticalOscillation = false,
            defaultPhases = listOf("release", "accelerate_down", "impact_squash", "settle"),
        ),
        MotionKind.BOUNCE to ActionSemanticsContract(
            kind = MotionKind.BOUNCE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresVerticalOscillation = true,
            defaultPhases = listOf("drop_or_launch", "impact_squash", "rebound_arc", "land_settle"),
        ),
        MotionKind.ROLL to ActionSemanticsContract(
            kind = MotionKind.ROLL,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresRotation = true,
            requiresGroundedContact = true,
            defaultPhases = listOf("start_roll", "coupled_spin", "decelerate"),
        ),
        MotionKind.FLY to ActionSemanticsContract(
            kind = MotionKind.FLY,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("takeoff", "flap_arc", "glide", "perch"),
        ),
        MotionKind.SWIM to ActionSemanticsContract(
            kind = MotionKind.SWIM,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("undulate", "glide"),
        ),
        MotionKind.ROTATE to ActionSemanticsContract(
            kind = MotionKind.ROTATE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresRotation = true,
            defaultPhases = listOf("start_angle", "spin", "end_angle"),
        ),
        MotionKind.TURN to ActionSemanticsContract(
            kind = MotionKind.TURN,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            requiresScaleChange = true,
            defaultPhases = listOf("approach", "pivot_foreshorten", "exit_or_hold"),
        ),
        MotionKind.SCALE to ActionSemanticsContract(
            kind = MotionKind.SCALE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresScaleChange = true,
            defaultPhases = listOf("start_scale", "interpolate", "end_scale"),
        ),
        MotionKind.GROW to ActionSemanticsContract(
            kind = MotionKind.GROW,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresScaleChange = true,
            requiresGroundedContact = true,
            defaultPhases = listOf("sprout", "expand_upward", "bloom_hold"),
        ),
        MotionKind.JUMP to ActionSemanticsContract(
            kind = MotionKind.JUMP,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresVerticalOscillation = true,
            defaultPhases = listOf("anticipation_crouch", "airborne_arc", "landing_squash", "recover"),
        ),
        MotionKind.WAVE to ActionSemanticsContract(
            kind = MotionKind.WAVE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("raise_arm", "oscillate", "settle"),
        ),
        MotionKind.DANCE to ActionSemanticsContract(
            kind = MotionKind.DANCE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("bounce_on_beat", "hip_swing", "arm_pump"),
        ),
        MotionKind.SWAY to ActionSemanticsContract(
            kind = MotionKind.SWAY,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("lean_right", "return", "lean_left"),
        ),
        MotionKind.OPEN_CLOSE to ActionSemanticsContract(
            kind = MotionKind.OPEN_CLOSE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("hinge_start", "swing", "latch"),
        ),
        MotionKind.PICK_UP to ActionSemanticsContract(
            kind = MotionKind.PICK_UP,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("reach_down", "grasp", "lift_hold"),
        ),
        MotionKind.PLACE to ActionSemanticsContract(
            kind = MotionKind.PLACE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("lower_arm", "release", "recover"),
        ),
        MotionKind.CONVERSE to ActionSemanticsContract(
            kind = MotionKind.CONVERSE,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresSecondaryArticulation = true,
            defaultPhases = listOf("gesticulate", "nod", "listen"),
        ),
        MotionKind.REACT to ActionSemanticsContract(
            kind = MotionKind.REACT,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresScaleChange = true,
            defaultPhases = listOf("anticipation", "startle_pop", "settle"),
        ),
        MotionKind.FALL_RAIN to ActionSemanticsContract(
            kind = MotionKind.FALL_RAIN,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = false,
            defaultPhases = listOf("streak_fall", "loop"),
        ),
        MotionKind.MORPH to ActionSemanticsContract(
            kind = MotionKind.MORPH,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            defaultPhases = listOf("source_shape", "intermediate_blend", "target_shape"),
        ),
        MotionKind.FOLLOW_PATH to ActionSemanticsContract(
            kind = MotionKind.FOLLOW_PATH,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            defaultPhases = listOf("start", "waypoints", "end"),
        ),
        MotionKind.STOP_AND_HOLD to ActionSemanticsContract(
            kind = MotionKind.STOP_AND_HOLD,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            defaultPhases = listOf("hold"),
        ),
        MotionKind.SQUASH_AND_STRETCH to ActionSemanticsContract(
            kind = MotionKind.SQUASH_AND_STRETCH,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = true,
            requiresScaleChange = true,
            defaultPhases = listOf("squash", "stretch", "settle"),
        ),
        MotionKind.ANTICIPATION_FOLLOW_THROUGH to ActionSemanticsContract(
            kind = MotionKind.ANTICIPATION_FOLLOW_THROUGH,
            allowsImplicitHorizontalTravel = true,
            forbidHorizontalWhenUnqualified = false,
            defaultPhases = listOf("pullback", "primary_travel", "overshoot", "settle"),
        ),
    )

    fun contractFor(kind: MotionKind): ActionSemanticsContract =
        contracts[kind] ?: ActionSemanticsContract(
            kind = kind,
            allowsImplicitHorizontalTravel = false,
            forbidHorizontalWhenUnqualified = false,
        )

    /** Removes negated motion clauses so downstream regexes do not misread forbidden directions. */
    fun stripNegatedMotionClauses(text: String): String {
        var cleaned = text
        negatedClausePatterns.forEach { pattern ->
            cleaned = pattern.replace(cleaned, " ")
        }
        return cleaned
    }

    /** Detects explicit horizontal direction after stripping negated clauses (`1` = L->R, `-1` = R->L, `0` = none). */
    fun detectHorizontalDirection(text: String): Int {
        val cleaned = stripNegatedMotionClauses(text)
        val hasLR = leftToRightPattern.containsMatchIn(cleaned)
        val hasRL = rightToLeftPattern.containsMatchIn(cleaned)
        return when {
            hasLR && !hasRL -> 1
            hasRL && !hasLR -> -1
            hasLR && hasRL -> {
                val lrIdx = leftToRightPattern.find(cleaned)?.range?.first ?: Int.MAX_VALUE
                val rlIdx = rightToLeftPattern.find(cleaned)?.range?.first ?: Int.MAX_VALUE
                if (lrIdx <= rlIdx) 1 else -1
            }
            else -> 0
        }
    }

    /**
     * Returns `true` only when a bounce script/intent explicitly asks for horizontal travel
     * (e.g. "from a table", "down a hill", "across the floor", "left to right") and does NOT
     * forbid horizontal movement.
     */
    fun allowsHorizontalTravelForBounce(text: String): Boolean {
        if (forbidHorizontalPattern.containsMatchIn(text)) return false
        val cleaned = stripNegatedMotionClauses(text)
        return explicitHorizontalBounceCuePattern.containsMatchIn(cleaned) ||
            detectHorizontalDirection(cleaned) != 0
    }

    fun extractScriptMotionConstraints(script: String): ScriptMotionConstraints {
        val trimmed = script.trim()
        val forbidHoriz = forbidHorizontalPattern.containsMatchIn(trimmed)
        val cleaned = stripNegatedMotionClauses(trimmed)
        val dir = if (forbidHoriz) 0 else detectHorizontalDirection(cleaned)
        val wantsHold = stopHoldPattern.containsMatchIn(cleaned)
        val isPureStatic = pureStationaryPattern.containsMatchIn(trimmed) &&
            !activeMotionVerbPattern.containsMatchIn(cleaned)
        val horizBounce = !forbidHoriz &&
            (dir != 0 || explicitHorizontalBounceCuePattern.containsMatchIn(cleaned))
        return ScriptMotionConstraints(
            strippedOfNegations = cleaned,
            explicitHorizontalDirection = dir,
            forbidHorizontalMovement = forbidHoriz,
            wantsStopHold = wantsHold,
            isPureStationary = isPureStatic,
            hasExplicitHorizontalBounceCue = horizBounce,
        )
    }
}
