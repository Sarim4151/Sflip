package com.sarim.frameoverlay.parser

/** A named entity mention extracted from a natural-language script in order of appearance. */
data class ScriptEntityMention(
    val canonicalId: String,
    val noun: String,
    val category: String,
    val startIndex: Int,
)

/** A pronoun or repeated-reference link resolved back to a previously introduced entity. */
data class ResolvedCoreference(
    val token: String,
    val charOffset: Int,
    val targetEntityId: String,
    val targetNoun: String,
)

/** Result of deterministic coreference and ambiguity analysis prior to plan assembly. */
data class CoreferenceAnalysis(
    val entities: List<ScriptEntityMention>,
    val resolvedReferences: List<ResolvedCoreference>,
    val ambiguityWarnings: List<String>,
)

/**
 * Deterministic coreference and ambiguity analyzer for natural-language animation scripts.
 *
 * Resolves unambiguous pronouns (`he`, `she`, `it`, `the same <noun>`) back to stable entity IDs
 * and explicitly reports ambiguous references instead of silently guessing or merging entities.
 */
object ScriptCoreferenceResolver {
    private val entityPatterns: List<Pair<String, Regex>> = listOf(
        "human_male" to Regex("""\b(boy|man|father|king|prince|brother|son)\b""", RegexOption.IGNORE_CASE),
        "human_female" to Regex("""\b(girl|woman|mother|queen|princess|sister|daughter)\b""", RegexOption.IGNORE_CASE),
        "human_neutral" to Regex("""\b(person|character|child|figure|human|traveler|hero)\b""", RegexOption.IGNORE_CASE),
        "animal" to Regex("""\b(cat|kitten|dog|puppy|bird|butterfly|fish|rabbit|bunny|horse|fox)\b""", RegexOption.IGNORE_CASE),
        "object" to Regex("""\b(ball|box|crate|car|truck|rocket|flower|leaf|stone|rock|chair|table|sofa|door|cloud|sun|moon)\b""", RegexOption.IGNORE_CASE),
    )

    private val pronounPattern = Regex(
        """\b(he|him|his|she|her|it|its|they|them|the\s+same\s+[a-z]+)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun analyze(script: String): CoreferenceAnalysis {
        val text = script.trim()
        if (text.isBlank()) return CoreferenceAnalysis(emptyList(), emptyList(), emptyList())

        val rawMatches = mutableListOf<Triple<Int, String, String>>()
        entityPatterns.forEach { (category, regex) ->
            regex.findAll(text).forEach { m ->
                rawMatches += Triple(m.range.first, m.value.lowercase(), category)
            }
        }
        rawMatches.sortBy { it.first }

        // Deduplicate repeated mentions of the same noun into one stable entity unless distinct indices are needed.
        val entities = mutableListOf<ScriptEntityMention>()
        val seenNouns = LinkedHashMap<String, ScriptEntityMention>()
        rawMatches.forEach { (pos, noun, category) ->
            if (noun !in seenNouns) {
                val id = "${noun}_${seenNouns.size + 1}"
                val mention = ScriptEntityMention(id, noun, category, pos)
                seenNouns[noun] = mention
                entities += mention
            }
        }

        val resolved = mutableListOf<ResolvedCoreference>()
        val warnings = mutableListOf<String>()

        pronounPattern.findAll(text).forEach { match ->
            val token = match.value.lowercase()
            val pos = match.range.first
            val prior = entities.filter { it.startIndex < pos }
            if (prior.isEmpty()) return@forEach

            if (token.startsWith("the same ")) {
                val noun = token.removePrefix("the same ").trim()
                val direct = prior.lastOrNull { it.noun == noun }
                if (direct != null) {
                    resolved += ResolvedCoreference(match.value, pos, direct.canonicalId, direct.noun)
                } else {
                    warnings += "Reference '${match.value}' does not match an earlier '$noun' entity."
                }
                return@forEach
            }

            val candidates = when (token) {
                "he", "him", "his" -> prior.filter { it.category == "human_male" || it.category == "human_neutral" }
                "she", "her" -> prior.filter { it.category == "human_female" || it.category == "human_neutral" }
                "it", "its" -> prior.filter { it.category == "object" || it.category == "animal" }
                "they", "them" -> prior
                else -> emptyList()
            }

            when {
                candidates.size == 1 -> {
                    val target = candidates.single()
                    resolved += ResolvedCoreference(match.value, pos, target.canonicalId, target.noun)
                }
                candidates.size > 1 && token != "they" && token != "them" -> {
                    val nearest = candidates.last()
                    resolved += ResolvedCoreference(match.value, pos, nearest.canonicalId, nearest.noun)
                    warnings += "Pronoun '${match.value}' could refer to ${candidates.joinToString(" or ") { it.noun }}; defaulted to most recent ('${nearest.noun}')."
                }
                candidates.size > 1 && (token == "they" || token == "them") -> {
                    // Plural pronoun referring to multiple prior entities is valid.
                    val latest = candidates.last()
                    resolved += ResolvedCoreference(match.value, pos, latest.canonicalId, latest.noun)
                }
            }
        }

        return CoreferenceAnalysis(
            entities = entities,
            resolvedReferences = resolved,
            ambiguityWarnings = warnings.distinct(),
        )
    }
}
