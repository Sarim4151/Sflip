package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import kotlin.math.abs
import kotlin.math.max

/**
 * Reusable deterministic scene-card builder for unambiguous single-scene scripts built from
 * shapes, species, props, colors, spatial relations and motion kinds backed by
 * [SubjectConstructorRegistry], [MotionGeneratorRegistry] and [SpatialLayoutSolver].
 *
 * Supports both single-subject briefs (e.g. sliding blue box, rolling ball, growing flower,
 * launching rocket) and clean multi-subject clause scenes (actor + environment props,
 * simultaneous `while` clauses, sequential `then` beats, `from`/`to`/`on`/`beside` relations).
 *
 * Returns `null` immediately for complex multi-scene scripts, unsupported camera moves, or
 * unrecognized subjects so Sflip never substitutes unrelated placeholder artwork.
 */
object DeterministicSceneCardFallback {
    private val emotionWords = listOf(
        "happy" to Regex("""\b(happy|happily|laughs?|laughing|smiles?|smiling|joy\w*|excited|cheers?|cheerful|delighted|giggles?)\b""", RegexOption.IGNORE_CASE),
        "sad" to Regex("""\b(sad|sadly|cries|crying|cry|weeps?|weeping|sobs?|unhappy|lonely|gloomy|heartbroken)\b""", RegexOption.IGNORE_CASE),
        "angry" to Regex("""\b(angry|angrily|furious|mad|annoyed|grumpy|yells?|growls?|rage|enraged)\b""", RegexOption.IGNORE_CASE),
        "scared" to Regex("""\b(scared|afraid|frightened|terrified|fear\w*|panics?|trembles?)\b""", RegexOption.IGNORE_CASE),
        "surprised" to Regex("""\b(surprised|shocked|startled|gasps?|amazed|astonished)\b""", RegexOption.IGNORE_CASE),
    )

    /**
     * Each emotion word colours the nearest being named before it (else the first being), e.g. "The girl walks.
     * She cries." (the multi-scene planner has already turned "She" into the girl) or "The boy is angry."
     */
    private fun withEmotions(text: String, ordered: List<MentionedEntity>, subjects: List<AnimationSceneCardSubject>): List<AnimationSceneCardSubject> {
        val beings = ordered.filter { it.template.shape == AnimationSceneCardShape.HUMAN || it.template.shape == AnimationSceneCardShape.ANIMAL }
        if (beings.isEmpty()) return subjects
        val chosen = HashMap<String, String>()
        emotionWords.forEach { (emotion, regex) ->
            regex.findAll(text).forEach { m ->
                val owner = beings.filter { it.startIndex < m.range.first }.maxByOrNull { it.startIndex } ?: beings.first()
                chosen[owner.template.key] = emotion
            }
        }
        return subjects.map { s -> chosen[s.id]?.let { s.copy(expression = it) } ?: s }
    }

    private val groupPattern = Regex(
        """\b(two|three|four|five|six|several|many|(?:a\s+)?(?:flock|herd|group|crowd|pack)\s+of)\s+((?:[a-z]+\s+)??)([a-z]{3,}?)(?:s|es)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "three birds" -> "a bird" plus (key, 3): the one drawn being is cloned later. Only beings, only the first group. */
    private fun singularizeGroup(text: String): Pair<String, Pair<String, Int>?> {
        for (m in groupPattern.findAll(text)) {
            val word = m.groupValues[3]
            val tmpl = entityTemplates.firstOrNull { (it.shape == AnimationSceneCardShape.ANIMAL || it.shape == AnimationSceneCardShape.HUMAN) && it.regex.matches(word) } ?: continue
            val n = when (m.groupValues[1].lowercase()) { "two" -> 2; "three" -> 3; "four" -> 4; "five" -> 5; "six" -> 6; else -> 4 }
            return text.replaceRange(m.range, "a ${m.groupValues[2]}$word") to (tmpl.key to n)
        }
        return text to null
    }

    /** Copies of the grouped being, spread side to side and a little up and down, moving the same way. */
    private fun withGroup(group: Pair<String, Int>?, subjects: List<AnimationSceneCardSubject>): List<AnimationSceneCardSubject> {
        val (key, n) = group ?: return subjects
        val base = subjects.firstOrNull { it.id == key } ?: return subjects
        val copies = (1 until n).map { k ->
            val dx = k * 0.07f
            val dy = if (k % 2 == 0) -0.03f else 0.03f
            base.copy(
                id = "${key}_${k + 1}",
                name = "${base.name} ${k + 1}",
                x = base.x + dx, y = base.y + dy,
                keyframes = base.keyframes.map { it.copy(x = it.x + dx, y = it.y + dy) },
                actions = base.actions.map { a -> a.copy(fromX = a.fromX?.plus(dx), toX = a.toX?.plus(dx), fromY = a.fromY?.plus(dy), toY = a.toY?.plus(dy)) },
            )
        }
        return subjects + copies
    }

    /** Words that name a being already mentioned rather than a new one ("the girl ... the child"). */
    private val GENERIC_BEING_WORDS = setOf("person", "human", "character", "figure", "child", "kid", "creature", "beast", "animal")
    private fun singular(w: String) = w.removeSuffix("es").removeSuffix("s")

    /**
     * Real heights in metres (top of the head, roof or crown), matched on the story's own word. One scene uses one
     * scale, so an elephant towers over a man, a mouse is a speck beside a cat, a giant dwarfs a boy and a castle rises
     * behind a knight. Seed knowledge for the built-in parser: unlisted words keep their drawing size (people: adult).
     */
    private val realHeights: List<Pair<Regex, Float>> = listOf(
        "bab(?:y|ies)|infants?|newborns?" to 0.6f,
        "toddlers?" to 0.9f,
        "boys?|girls?|kids?|child|children|sons?|daughters?|students?|pupils?|grand(?:son|daughter)s?|aliens?|martians?" to 1.3f,
        "brothers?|sisters?" to 1.45f,
        "grand(?:pa|ma|father|mother)s?" to 1.65f,
        "fair(?:y|ies)|pix(?:ie|ies)|sprites?" to 0.15f,
        "gremlins?|imps?" to 0.45f,
        "gnomes?|leprechauns?" to 0.6f,
        "goblins?|elf|elves|droids?" to 1.1f,
        "dwarfs?|dwarves" to 1.3f,
        "genies?|djinni?|minotaurs?|werewol(?:f|ves)" to 2.3f,
        "golems?|ogres?|trolls?" to 2.8f,
        "cyclops|cyclopes|hydras?|dragons?" to 4f,
        "giants?|dinosaurs?|dinos?|t-rex" to 5f,
        "titans?|krakens?|giant\\s+squids?|leviathans?" to 8f,
        // Animals, head height when standing.
        "butterfl(?:y|ies)|moths?|monarchs?|bees?|bumblebees?|ladybugs?|ladybirds?|dragonfl(?:y|ies)|beetles?|firefl(?:y|ies)|caterpillars?|ants?|spiders?|mosquito(?:e?s)?|grasshoppers?|wasps?|hornets?|scorpions?|crickets?|worms?|shrimps?|starfish|snails?" to 0.04f,
        "mouse|mice|hamsters?|moles?|frogs?|toads?|geckos?|lizards?|goldfish|seahorses?|hummingbirds?" to 0.07f,
        "rats?|chipmunks?|hedgehogs?|crabs?|lobsters?|chameleons?|chicks?|ducklings?|turtles?|eels?" to 0.14f,
        "birds?|sparrows?|robins?|finch(?:es)?|canar(?:y|ies)|bluebirds?|swallows?|kingfishers?|bats?|quails?" to 0.17f,
        "squirrels?|iguanas?|ferrets?|kittens?|tortoises?|woodpeckers?|puffins?" to 0.25f,
        "cats?|crows?|pigeons?|doves?|magpies?|raccoons?|otters?|beavers?|skunks?|badgers?|meerkats?|o?possums?|armadillos?|rabbits?|bunn(?:y|ies)|hares?|puppies|puppy|fish(?:es)?|trout|tuna|carp|koi|salmon|stingrays?|jellyfish" to 0.33f,
        "parrots?|owls?|ducks?|hens?|chickens?|seagulls?|gulls?|falcons?|hawks?|pheasants?|toucans?|fox(?:es)?|jackals?|piglets?|lambs?" to 0.48f,
        "dogs?|ravens?|roosters?|monkeys?|lemurs?|sloths?|koalas?|lynx(?:es)?|coyotes?|squids?|snakes?|serpents?|cobras?|pythons?|crocodiles?|alligators?|dolphins?|seals?" to 0.65f,
        "hounds?|geese|goose|penguins?|dodos?|eagles?|vultures?|albatross(?:es)?|turkeys?|pigs?|goats?|pandas?|wolf|wolves|leopards?|cheetahs?|panthers?|jaguars?|phoenix(?:es)?|firebirds?" to 0.85f,
        "sheep|swans?|peacocks?|storks?|herons?|chimps?|chimpanzees?|orangutans?|lions?|lionesses|tigers?|walrus(?:es)?|sea\\s+lions?|octopus(?:es)?|octopi|sharks?|manatees?|antelopes?|gazelles?" to 1.15f,
        "bears?|flamingos?|pelicans?|cranes?|deer|reindeer|pon(?:y|ies)|donkeys?|mules?" to 1.4f,
        "gorillas?|apes?|kangaroos?|emus?|cows?|bulls?|ox(?:en)?|zebras?|hippos?|hippopotamus(?:es)?|ghosts?|phantoms?|spectres?|specters?|wraiths?|poltergeists?" to 1.65f,
        "buffalo(?:e?s)?|bison|yaks?|rhinos?|rhinoceros(?:es)?|llamas?|cerberus|three[\\s-]headed\\s+dogs?|orcas?" to 1.9f,
        "horses?|elks?|moose|camels?|pegasus|winged\\s+horses?|flying\\s+horses?|unicorns?|centaurs?|griffins?|gryphons?|griffons?|hippogriffs?|monsters?|creatures?|beasts?|demons?|yetis?|bigfoot" to 2.3f,
        "ostrich(?:es)?|sphinx(?:es)?" to 2.5f,
        "elephants?" to 3.2f,
        "whales?" to 4f,
        "giraffes?" to 5.2f,
        // Vehicles on land or water (planes, helicopters and rockets keep their size: they are seen far off).
        "bicycles?|bikes?|scooters?|motorcycles?|motorbikes?|sleds?|canoes?|kayaks?|rafts?" to 1.1f,
        "cars?|taxis?|limos?|carts?|sleighs?" to 1.5f,
        "jeeps?|vans?|vehicles?|wagons?|boats?" to 2f,
        "carriages?|tanks?|ambulances?|tractors?" to 2.7f,
        "bus(?:es)?|trucks?|firetrucks?|bulldozers?|diggers?" to 3.3f,
        "trains?|locomotives?" to 4.2f,
        "ships?|ferr(?:y|ies)|yachts?|submarines?|sailboats?" to 10f,
        // Buildings, plants, furniture and things.
        "igloos?|tents?" to 2.2f,
        "huts?|garages?|cabins?" to 3.5f,
        "cottages?|shops?|stores?|caf[eé]s?|restaurants?|baker(?:y|ies)|markets?|houses?|farmhouses?|roofs?|rooftops?|bridges?" to 7f,
        "barns?|schools?|stations?|librar(?:y|ies)|mansions?|labs?|laborator(?:y|ies)|forts?|buildings?|factor(?:y|ies)|windmills?|museums?|temples?|hospitals?|offices?|church(?:es)?|apartments?|hotels?|lighthouses?|towers?|palaces?|fortress(?:es)?|stadiums?|castles?|cathedrals?|pyramids?|cit(?:y|ies)|skyscrapers?" to 25f,
        "trees?|forests?|woods|jungles?|groves?|pines?|oaks?|palms?|birch(?:es)?|willows?|maples?|bamboo|orchards?" to 9f,
        "bush(?:es)?|shrubs?|hedges?|saplings?|cact(?:us|i|uses)|sunflowers?|boulders?" to 1.5f,
        "flowers?|plants?|roses?|tulips?|lil(?:y|ies)|blossoms?|orchids?|ferns?|lotus(?:es)?|weeds?|vines?|dais(?:y|ies)" to 0.4f,
        "mushrooms?|pebbles?|apples?|eggs?|cookies?|coins?|donuts?|doughnuts?|phones?|smartphones?|mobiles?|tablets?" to 0.1f,
        "stones?|books?|notebooks?|diar(?:y|ies)|journals?|maps?|letters?|scrolls?|newspapers?|magazines?|cards?|envelopes?|balls?|candles?|flasks?|beakers?|test\\s+tubes?|potions?|vials?|bottles?|radios?|clocks?|daggers?|knives|knife|wands?|hammers?" to 0.28f,
        "rocks?|balloons?|melons?|watermelons?|globes?|pumpkins?|pizzas?|computers?|monitors?|laptops?|microscopes?|magnifying\\s+glass|crates?|cardboard\\s+box|packages?|parcels?|gifts?|baskets?|buckets?|suitcases?|backpacks?|treasure\\s+chests?|chests?|drums?|torch(?:es)?|lanterns?" to 0.5f,
        "beds?|tvs?|televisions?|violins?|ukuleles?|flutes?|trumpets?|saxophones?|stools?|shields?" to 0.65f,
        "tables?|desks?|bench(?:es)?|altars?|workbench(?:es)?|counters?|sofas?|couch(?:es)?|hammocks?|chairs?|seats?|swords?|sabres?|sabers?|blades?|axes?|barrels?|fires?|flames?|campfires?|guitars?|banjos?|harps?" to 0.9f,
        "pianos?|telescopes?|windows?" to 1.25f,
        "thrones?|spears?|bonfires?" to 1.8f,
        "doors?" to 2.1f,
    ).map { (words, metres) -> Regex("""(?:$words)""", RegexOption.IGNORE_CASE) to metres }

    /** Size words right before the noun ("a huge dog", "a tiny dragon", "a baby elephant") scale its real height. */
    private val sizeWords = listOf(
        Regex("""\b(?:giant|huge|enormous|gigantic|colossal|massive|towering)\s+(?:[a-z]+\s+)?$""", RegexOption.IGNORE_CASE) to 3f,
        Regex("""\b(?:big|large)\s+(?:[a-z]+\s+)?$""", RegexOption.IGNORE_CASE) to 1.3f,
        Regex("""\bsmall\s+(?:[a-z]+\s+)?$""", RegexOption.IGNORE_CASE) to 0.75f,
        Regex("""\b(?:tiny|teeny|miniature|wee)\s+(?:[a-z]+\s+)?$""", RegexOption.IGNORE_CASE) to 0.35f,
        Regex("""\bbaby\s+$""", RegexOption.IGNORE_CASE) to 0.4f,
    )

    private fun heightOfWord(word: String) = realHeights.firstOrNull { it.first.matches(word) }?.second

    private fun realHeightOf(ent: MentionedEntity, text: String): Float? {
        val word = ent.matchedWord
        if (Regex("""fair(?:y|ies)\s+god(?:mother|father)s?""", RegexOption.IGNORE_CASE).containsMatchIn(text.substring(ent.startIndex).take(30))) return 1.65f
        // A taught word: its own height when the lesson has one, else the height of the body it borrows.
        val lesson = WordLessons.lessons[word] ?: WordLessons.lessons[word.removeSuffix("s")]
        val metres = lesson?.heightM ?: heightOfWord(word) ?: lesson?.let { heightOfWord(it.like) }
            ?: 1.75f.takeIf { ent.template.shape == AnimationSceneCardShape.HUMAN } ?: return null
        val before = text.substring(max(0, ent.startIndex - 24), ent.startIndex)
        val factor = sizeWords.firstOrNull { it.first.containsMatchIn(before) }?.second ?: 1f
        // "giant panda" and "giant tortoise" are kinds of animal, not size words; a giant spider is at least person-sized.
        return when {
            factor == 3f && Regex("""pandas?|tortoises?|squids?""", RegexOption.IGNORE_CASE).matches(word) -> metres
            factor == 3f -> max(metres * 3f, 1.5f)
            else -> metres * factor
        }
    }

    /**
     * Gives every mention its true size at one scale for the scene. The tallest being keeps a readable size (never
     * smaller than its usual drawing, never taller than [MAX_BEING_H]); everything else follows its real height, tiny
     * things stay visible ([MIN_H]), and buildings, trees and big vehicles are capped to the frame.
     */
    private fun trueSizes(ents: List<MentionedEntity>, text: String): List<MentionedEntity> {
        fun isBeing(e: MentionedEntity) = e.template.shape == AnimationSceneCardShape.HUMAN || e.template.shape == AnimationSceneCardShape.ANIMAL
        val metres = ents.associateWith { realHeightOf(it, text) }
        val tallest = ents.filter { isBeing(it) && metres[it] != null }.maxByOrNull { metres[it]!! } ?: return ents
        val tallM = metres[tallest]!!
        val perMetre = max(tallest.template.defaultHeight, tallM * PERSON_H / PERSON_M).coerceAtMost(MAX_BEING_H) / tallM
        return ents.map { e ->
            val m = metres[e] ?: return@map e
            val h = (m * perMetre).coerceIn(MIN_H, if (isBeing(e)) MAX_BEING_H else MAX_PIECE_H)
            val w = e.template.defaultWidth * h / e.template.defaultHeight
            // Too wide for the stage: shrink both, keeping the drawing's proportions.
            val fit = (MAX_W / w).coerceAtMost(1f)
            e.copy(template = e.template.copy(defaultWidth = w * fit, defaultHeight = h * fit))
        }
    }

    /** Keeps a subject of width [w] inside the frame. */
    private fun inFrame(x: Float, w: Float) = x.coerceIn(w * 0.5f + 0.02f, 0.98f - w * 0.5f)

    private const val PERSON_H = 0.34f
    private const val PERSON_M = 1.75f
    private const val MIN_H = 0.045f
    private const val MAX_BEING_H = 0.5f
    private const val MAX_PIECE_H = 0.62f
    private const val MAX_W = 0.72f

    /** Weather layers: drawn as one effect layer that keeps falling for the whole shot. */
    private val WEATHER = setOf("rain", "snow", "leaves")
    private val cameraMovePattern = Regex(
        """\b(camera\s+(?:pans?|zooms?|tracks?|tilts?|follows?|dollies?|moves?|shakes?|pushes|pulls)|pan\s+(?:left|right)|zoom\s+(?:in|out)|tracking\s+shot|close[\s-]?up|wide\s+shot|establishing\s+shot)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val cameraSentencePattern = Regex("""[^.!?\n]*${cameraMovePattern.pattern}[^.!?\n]*[.!?]?""", RegexOption.IGNORE_CASE)
    /** The camera words with their article and direction words: "The camera pans across", "Zoom in on", "Close-up of". */
    private val cameraPhrasePattern = Regex(
        """(?:\b(?:the|a)\s+)?${cameraMovePattern.pattern}(?:\s+(?:in|out|left|right|up|down|across|over|on|onto|to|toward|towards|around|along|of|past|back|slowly|quickly|gently))*""",
        RegexOption.IGNORE_CASE,
    )

    /** The camera words in plain terms the compiler's [CameraIntentKind] understands. */
    internal fun cameraIntentFor(sentence: String): String {
        val l = sentence.lowercase()
        return when {
            Regex("""zoom\w*\s+out|pulls?\s+(?:out|back)|wide\s+shot|establishing""").containsMatchIn(l) -> if ("wide" in l || "establishing" in l) "wide shot" else "zoom out"
            Regex("""shake""").containsMatchIn(l) -> "shake"
            Regex("""zoom|push""").containsMatchIn(l) -> "zoom in"
            Regex("""close[\s-]?up""").containsMatchIn(l) -> "close up"
            Regex("""follow|track""").containsMatchIn(l) -> "follow"
            "left" in l -> "pan left"
            Regex("""pan|dolly|dollies|moves?|tilt""").containsMatchIn(l) -> "pan right"
            else -> "fixed camera"
        }
    }
    private val multiScenePattern = Regex(
        """\b(scene\s*2|cut\s+to|next\s+scene|meanwhile|later\s+that|fade\s+to)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val unsupportedNounPattern = Regex(
        """\b(waterfall)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val durationSecPattern = Regex("""\b(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s)\b""", RegexOption.IGNORE_CASE)
    private val durationFramePattern = Regex("""\b(\d+)\s*frames?\b""", RegexOption.IGNORE_CASE)
    private val bounceCountPattern = Regex(
        """\bbounces?\s+(once|twice|one|two|three|four|\d+)(?:\s+times?)?\b""",
        RegexOption.IGNORE_CASE,
    )

    private val colorRules: List<Pair<Regex, ColorRole>> = listOf(
        Regex("""\b(sky[\s-]?blue|light[\s-]?blue|cyan)\b""", RegexOption.IGNORE_CASE) to ColorRole.SKY_BG,
        Regex("""\b(dark[\s-]?blue|navy|indigo)\b""", RegexOption.IGNORE_CASE) to ColorRole.FABRIC,
        Regex("""\b(blue|cobalt|azure)\b""", RegexOption.IGNORE_CASE) to ColorRole.WATER,
        Regex("""\b(red|crimson|scarlet|maroon)\b""", RegexOption.IGNORE_CASE) to ColorRole.RED,
        Regex("""\b(grass[\s-]?green|light[\s-]?green|olive)\b""", RegexOption.IGNORE_CASE) to ColorRole.GROUND_PROP,
        Regex("""\b(green|emerald|lime)\b""", RegexOption.IGNORE_CASE) to ColorRole.FOLIAGE,
        Regex("""\b(silver|metallic|steel)\b""", RegexOption.IGNORE_CASE) to ColorRole.METAL,
        Regex("""\b(gray|grey|slate|concrete)\b""", RegexOption.IGNORE_CASE) to ColorRole.STONE,
        Regex("""\b(brown|wooden|wood|tan|cardboard)\b""", RegexOption.IGNORE_CASE) to ColorRole.WOOD,
        Regex("""\b(yellow|orange|gold|golden|amber)\b""", RegexOption.IGNORE_CASE) to ColorRole.ACCENT,
        Regex("""\b(white|cream|ivory)\b""", RegexOption.IGNORE_CASE) to ColorRole.HIGHLIGHT,
        Regex("""\b(black|charcoal)\b""", RegexOption.IGNORE_CASE) to ColorRole.SHADOW,
    )

    private data class EntityTemplate(
        val key: String,
        val regex: Regex,
        val shape: AnimationSceneCardShape,
        val label: String,
        val styleHint: String? = null,
        val defaultWidth: Float,
        val defaultHeight: Float,
        val defaultColor: ColorRole,
        val isSupportProp: Boolean = false,
        val isSkyProp: Boolean = false,
        /** Name the subject by the story's own word ("Bear"), drawn with the body named by [styleHint]. */
        val nameFromWord: Boolean = false,
    )

    /** Beings are always named by the story's own word ("Fox", "Girl"), never by the body they borrow ("Cat"). */
    private fun displayName(tmpl: EntityTemplate, word: String): String {
        val beings = tmpl.shape == AnimationSceneCardShape.HUMAN || tmpl.shape == AnimationSceneCardShape.ANIMAL
        return (if (tmpl.nameFromWord || beings) word else tmpl.label).replaceFirstChar { it.uppercase() }
    }

    /**
     * Lessons act as extra templates: the new word is drawn with the body of the word it looks like. The label is that
     * word, so the body builder sees it ("a mammoth" like "elephant" gets the elephant's trunk, not the herd body).
     */
    private fun templatesWithLessons(): List<EntityTemplate> {
        val lessons = WordLessons.aliases
        if (lessons.isEmpty()) return entityTemplates
        return entityTemplates + lessons.mapNotNull { (word, like) ->
            val base = entityTemplates.firstOrNull { it.regex.containsMatchIn("a $like") } ?: return@mapNotNull null
            base.copy(key = "learned_$word", regex = Regex("""\b${Regex.escape(word)}s?\b""", RegexOption.IGNORE_CASE), label = like, nameFromWord = true)
        }
    }

    /** True when the built-in parser can draw [word]: a template or a lesson knows it. */
    fun knows(word: String): Boolean = templatesWithLessons().any { it.regex.containsMatchIn("a $word") }

    /**
     * The plain story noun a reader's character [name] stands for, when the parser cannot draw it yet: the name's last
     * word, used in [script] in lower case or after an article ("a manticore", "the Chimera"). Names ("Bob", "Leo the
     * lion") are left out: a lesson is kept for later stories, and a name is not a kind of being.
     */
    fun unknownStoryNoun(name: String, script: String): String? {
        val word = Regex("[a-z]+").findAll(name.lowercase()).lastOrNull()?.value?.takeIf { it.length >= 3 } ?: return null
        val esc = Regex.escape(word)
        val plainNoun = Regex("""\b${esc}s?\b""").containsMatchIn(script) ||
            Regex("""\b(?:a|an|the)\s+${esc}s?\b""", RegexOption.IGNORE_CASE).containsMatchIn(script)
        return word.takeIf { plainNoun && !knows(it) }
    }

    /**
     * Bodies the local AI may pick from when it teaches a new word (sent to the laptop's story reader as "like" choices).
     * Every one is a word this parser draws with its own body.
     */
    val bodyWords = listOf(
        "person", "man", "woman", "boy", "girl", "baby", "knight", "king", "queen", "wizard", "witch", "pirate", "astronaut",
        "superhero", "robot", "alien", "ghost", "mummy", "zombie", "mermaid", "fairy", "goblin", "giant",
        "dog", "cat", "fox", "lion", "tiger", "bear", "wolf", "horse", "unicorn", "pegasus", "centaur", "griffin", "sphinx",
        "cerberus", "phoenix", "hydra", "kraken", "dragon", "monster", "dinosaur", "elephant", "giraffe", "camel", "cow",
        "pig", "sheep", "monkey", "gorilla", "mouse", "rabbit", "squirrel", "frog", "turtle", "crab", "snail", "bird",
        "eagle", "owl", "duck", "penguin", "bat", "fish", "shark", "whale", "dolphin", "octopus", "snake", "crocodile",
        "bee", "butterfly", "spider", "ant",
        "tree", "bush", "flower", "mushroom", "rock", "house", "castle", "tower", "temple", "pyramid", "bridge",
        "car", "bus", "truck", "train", "boat", "ship", "bicycle", "airplane", "helicopter", "rocket",
        "ball", "box", "book", "sword", "shield", "axe", "hammer", "spear", "wand", "guitar", "phone", "computer",
        "table", "chair", "bed", "bench", "door", "fire", "flask", "atom", "planet", "cloud", "sun", "moon", "star",
    )

    private val entityTemplates: List<EntityTemplate> = listOf(
        EntityTemplate("rounded_box", Regex("""\brounded[\s-]?(?:rectangle|rect|box|square)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ROUNDED_RECTANGLE, "rounded box", null, 0.24f, 0.15f, ColorRole.WATER),
        EntityTemplate("rect_box", Regex("""\b(?:rectangular\s+box|rectangle|rectangular\s+block)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.RECTANGLE, "rectangular box", null, 0.24f, 0.15f, ColorRole.WATER),
        EntityTemplate("square_box", Regex("""\b(?:square\s+box|square)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.RECTANGLE, "square box", "square", 0.18f, 0.18f, ColorRole.WATER),
        EntityTemplate("crate", Regex("""\b(?:crate|cardboard\s+box|package|parcel|gift|suitcase|backpack|basket|bucket|barrel|treasure\s+chest|chest)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BOX, "crate", "crate", 0.22f, 0.16f, ColorRole.WOOD),
        EntityTemplate("box", Regex("""\b(?:box|block|cube)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.RECTANGLE, "box", null, 0.24f, 0.15f, ColorRole.WATER),
        EntityTemplate("ball", Regex("""\b(?:ball|sphere|orb)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "ball", null, 0.11f, 0.11f, ColorRole.RED),
        EntityTemplate("circle", Regex("""\b(?:circle|disc|dot)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.CIRCLE, "circle", null, 0.16f, 0.16f, ColorRole.WATER),
        EntityTemplate("triangle", Regex("""\b(?:triangle|wedge)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.TRIANGLE, "triangle", null, 0.18f, 0.18f, ColorRole.ACCENT),
        EntityTemplate("ellipse", Regex("""\b(?:ellipse|oval)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ELLIPSE, "ellipse", null, 0.24f, 0.14f, ColorRole.ACCENT),
        EntityTemplate("polygon", Regex("""\b(?:pentagon|hexagon|octagon|diamond|star|polygon)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.POLYGON, "polygon", null, 0.18f, 0.18f, ColorRole.ACCENT),
        EntityTemplate("rocket", Regex("""\brocket\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "rocket", "rocket", 0.14f, 0.30f, ColorRole.HIGHLIGHT),
        EntityTemplate("boat", Regex("""\b(?:boat|boats|ship|ships|sailboat|canoe|yacht|ferry|submarine|raft|kayak)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "boat", "boat", 0.26f, 0.2f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("train", Regex("""\b(?:train|trains|locomotive)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "train", "train", 0.34f, 0.18f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("bicycle", Regex("""\b(?:bicycle|bicycles|bike|motorcycle|motorbike|scooter)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "bicycle", "bicycle", 0.18f, 0.16f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("airplane", Regex("""\b(?:airplane|airplanes|aeroplane|plane|jet|aircraft|glider|drone|blimp|airship)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "airplane", "airplane", 0.26f, 0.14f, ColorRole.HIGHLIGHT, nameFromWord = true),
        EntityTemplate("helicopter", Regex("""\b(?:helicopter|helicopters|chopper)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "helicopter", "helicopter", 0.24f, 0.16f, ColorRole.RED, nameFromWord = true),
        // No fixed style hint: the word itself picks the drawing (an axe is not a sword).
        EntityTemplate("sword", Regex("""\b(?:sword|swords|blade|dagger|saber|sabre|axe|spear|hammer|wand|knife)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "sword", null, 0.04f, 0.2f, ColorRole.METAL, nameFromWord = true),
        EntityTemplate("shield", Regex("""\bshields?\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "shield", "shield", 0.07f, 0.12f, ColorRole.METAL, nameFromWord = true),
        EntityTemplate("book", Regex("""\b(?:book|books|notebook|diary|journal|map|letter|scroll|newspaper|magazine|card|envelope)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "book", "book", 0.08f, 0.1f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("guitar", Regex("""\b(?:guitar|guitars|violin|violins|banjo|ukulele|drum|drums|piano|flute|trumpet|harp|saxophone)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "guitar", "guitar", 0.08f, 0.2f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("phone", Regex("""\b(?:phone|phones|smartphone|mobile|tablet|radio|clock)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "phone", "phone", 0.04f, 0.1f, ColorRole.OUTLINE, nameFromWord = true),
        EntityTemplate("computer", Regex("""\b(?:computer|computers|laptop|monitor|tv|television)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "computer", "computer", 0.14f, 0.14f, ColorRole.STONE, nameFromWord = true),
        EntityTemplate("car", Regex("""\b(?:car|truck|bus|van|vehicle|taxi|jeep|tractor|ambulance|firetruck|wagon|cart|carriage|tank|limo|sled|sleigh|bulldozer|digger)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "car", "car", 0.24f, 0.15f, ColorRole.RED),
        // Myth and legend: each drawn with the body of its kind plus what marks it out (see SubjectConstructorRegistry).
        // Before the plain animals, so "winged horse" is one pegasus, not a horse.
        // "giant" before a thing is a size ("a giant tree"); "fairy tale" is no fairy; a bare "Mummy" is a mother.
        EntityTemplate("pegasus", Regex("""\b(?:pegasus|winged\s+horses?|flying\s+horses?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "winged horse", "pegasus", 0.28f, 0.30f, ColorRole.CLOUD, nameFromWord = true),
        EntityTemplate("unicorn", Regex("""\bunicorns?\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "unicorn", "unicorn", 0.26f, 0.30f, ColorRole.CLOUD, nameFromWord = true),
        EntityTemplate("centaur", Regex("""\bcentaurs?\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "centaur", "centaur", 0.26f, 0.38f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("griffin", Regex("""\b(?:griffins?|gryphons?|griffons?|hippogriffs?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "griffin", "griffin", 0.28f, 0.26f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("sphinx", Regex("""\bsphinx(?:es)?\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "sphinx", "sphinx", 0.30f, 0.26f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("cerberus", Regex("""\b(?:cerberus|three[\s-]headed\s+dogs?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "three-headed dog", "cerberus", 0.26f, 0.22f, ColorRole.SHADOW, nameFromWord = true),
        EntityTemplate("phoenix", Regex("""\b(?:phoenix|phoenixes|firebirds?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "phoenix", "phoenix", 0.16f, 0.14f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("hydra", Regex("""\bhydras?\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "hydra", "hydra", 0.32f, 0.28f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("kraken", Regex("""\b(?:krakens?|giant\s+squids?|leviathans?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "kraken", "octopus", 0.36f, 0.32f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("ghost", Regex("""\b(?:ghosts?|phantoms?|spectres?|specters?|wraiths?|poltergeists?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "ghost", "ghost", 0.14f, 0.22f, ColorRole.CLOUD, nameFromWord = true),
        // Named figures of Greek, Norse and Egyptian myth. Not "god"/"God", prophets or deities of living faiths
        // (respect); not Roman names that are planets (Mars, Venus, Jupiter...). "Apollo 11" stays a mission.
        EntityTemplate("myth_figure", Regex("""\b(?:zeus|poseidon|hades|athena|athene|apollo(?!\s+(?:\d+|rockets?|missions?|program(?:me)?|spacecraft|capsule|moon))|artemis|hermes|ares|aphrodite|hera|demeter|dionysus|hephaestus|persephone|hercules|heracles|perseus|achilles|odysseus|ulysses|theseus|jason|icarus|daedalus|pandora|prometheus|atlas|orpheus|odin|thor|loki|freyja?|frigg|baldur|balder|tyr|heimdall|valkyries?|vikings?|anubis|horus|osiris|thoth|bastet|sekhmet|ra|pharaohs?|cleopatra|goddess(?:es)?|demigods?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "figure", "human", 0.14f, 0.34f, ColorRole.FABRIC, nameFromWord = true),
        EntityTemplate("myth_big", Regex("""\b(?:minotaurs?|cyclops|cyclopes|giants?(?!\s+(?:tree|squid|wave|rock|stone|ball|flower|mushroom|wheel|panda|tortoise|turtle|spider|snake|whale|egg|leaf|leave|cake|pumpkin|castle|tower|door|gate|hole|cloud|bubble|robot|monster|mountain|statue|sword|hammer|apple|peach|footprint|shadow|bird|eagle|bear|beanstalk|sequoia|redwood|oak|sunflower|octopus|ship|boat|star|planet|crab|dragon|bee|ant|worm|bug|frog|fish|cat|dog|lion|insect|beetle|creature|beast|wall|step|hand|foot|feet|book)(?:e?s)?\b)|titans?|ogres?|trolls?|golems?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "giant being", "human", 0.18f, 0.46f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("myth_small", Regex("""\b(?:fair(?:y|ies)(?!\s+(?:tales?|lights?|dust|rings?|floss))|pix(?:ie|ies)|sprites?|elf|elves|dwarfs?|dwarves|gnomes?|goblins?|gremlins?|leprechauns?|imps?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "small being", "human", 0.10f, 0.25f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("myth_person", Regex("""\b(?:medusa|gorgons?|genies?|djinn|djinni|mermaids?|mermen|merman|vampires?|dracula|zombies?|nymphs?|witch(?:es)?|sorceress|enchantress)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "being", "human", 0.14f, 0.34f, ColorRole.FABRIC, nameFromWord = true),
        EntityTemplate("mummy", Regex("""(?<=\b(?:a|an|the|ancient|egyptian|old)\s{1,3})mumm(?:y|ies)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "mummy", "mummy", 0.14f, 0.34f, ColorRole.HIGHLIGHT, nameFromWord = true),
        EntityTemplate("butterfly", Regex("""\b(?:butterfly|moth|monarch)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "butterfly", "butterfly", 0.09f, 0.08f, ColorRole.ACCENT),
        EntityTemplate("bird", Regex("""\b(?:bird|sparrow|robin|crow|eagle|owl|pigeon|dove|parrot)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "bird", "bird", 0.12f, 0.11f, ColorRole.WATER),
        EntityTemplate("fish", Regex("""\b(?:fish|goldfish|shark|salmon)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "fish", "fish", 0.16f, 0.11f, ColorRole.ACCENT),
        EntityTemplate("rabbit", Regex("""\b(?:rabbit|bunny|hare)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "rabbit", "rabbit", 0.14f, 0.16f, ColorRole.HIGHLIGHT),
        EntityTemplate("horse", Regex("""\b(?:horse|pony|deer)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "horse", "horse", 0.26f, 0.28f, ColorRole.WOOD),
        EntityTemplate("dog", Regex("""\b(?:dog|puppy|hound)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "dog", "dog", 0.20f, 0.18f, ColorRole.WOOD),
        EntityTemplate("cat", Regex("""\b(?:cat|kitten|fox)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "cat", "cat", 0.16f, 0.15f, ColorRole.ACCENT),
        EntityTemplate("human", Regex("""\b(?:boy|girl|person|human|man|woman|child|character|figure|wizard|witch|knight|prince|princess|king|queen|grandpa|grandma|grandfather|grandmother|kid|lady)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "character", "human", 0.14f, 0.34f, ColorRole.FABRIC),
        EntityTemplate("robot", Regex("""\b(?:robot|robots|android|droid|cyborg)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "robot", "robot", 0.14f, 0.34f, ColorRole.STONE, nameFromWord = true),
        EntityTemplate("people", Regex("""\b(?:mother|father|mom|mum|mummy|dad|teacher|farmer|doctor|nurse|soldier|pirate|sailor|chef|toddler|student|astronaut|cowboy|cowgirl|ninja|baker|hunter|fisherman|brother|sister|aunt|uncle|friend|stranger|villager|traveler|traveller|explorer|shepherd|guard|thief|hero|heroine|baby|athlete|player|dancer|singer|artist|painter|policeman|policewoman|police\s+officer|officer|firefighter|fireman|detective|spy|priest|monk|maid|servant|worker|builder|miner|driver|pilot|captain|caveman|angel|grandson|granddaughter|neighbor|neighbour|shopkeeper|king|queen)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "person", "human", 0.14f, 0.34f, ColorRole.FABRIC, nameFromWord = true),
        EntityTemplate("science_person", Regex("""\b(?:superhero|superheroes|supervillain|villain|scientist|scientists|professor|chemist|physicist|biologist|astronomer|inventor|engineer|researcher|sidekick|alien|aliens|martian)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.HUMAN, "person", "human", 0.14f, 0.34f, ColorRole.FABRIC, nameFromWord = true),
        EntityTemplate("monster", Regex("""\b(?:monster|monsters|creature|beast|yeti|bigfoot|dinosaur|dino|t-rex|demon|demons)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "monster", "bear", 0.3f, 0.28f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("spaceship", Regex("""\b(?:spaceship|spacecraft|ufo|satellite|space\s+shuttle|probe)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.VEHICLE, "spaceship", "rocket", 0.14f, 0.30f, ColorRole.STONE, nameFromWord = true),
        EntityTemplate("atom", Regex("""\b(?:atom|atoms|hydrogen|helium|oxygen|carbon|nitrogen)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "atom", "atom", 0.2f, 0.2f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("particle", Regex("""\b(?:electron|electrons|proton|protons|neutron|neutrons|photon|photons|quark|quarks|particle|particles|ion|ions|nucleus|neutrino)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "particle", "particle", 0.06f, 0.06f, ColorRole.HIGHLIGHT, nameFromWord = true),
        EntityTemplate("molecule", Regex("""\b(?:molecule|molecules|crystal)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "molecule", "molecule", 0.18f, 0.18f, ColorRole.WATER, nameFromWord = true),
        EntityTemplate("cell", Regex("""\b(?:cell|cells|bacteria|bacterium|microbe|amoeba|neuron|blood\s+cell)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "cell", "cell", 0.2f, 0.2f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("virus", Regex("""\b(?:virus|viruses|germ|germs|pathogen)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "virus", "virus", 0.14f, 0.14f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("ringed_planet", Regex("""\b(?:saturn|uranus|ringed\s+planet)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "planet", "ringed_planet", 0.22f, 0.22f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("planet", Regex("""\b(?:planet|planets|earth|mars|venus|jupiter|neptune|mercury|pluto|exoplanet|asteroid|asteroids|comet|meteor|meteorite)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "planet", "planet", 0.2f, 0.2f, ColorRole.WATER, nameFromWord = true),
        EntityTemplate("black_hole", Regex("""\b(?:black\s+hole|wormhole|singularity)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "black hole", "black_hole", 0.22f, 0.22f, ColorRole.OUTLINE, nameFromWord = true),
        EntityTemplate("bubble", Regex("""\b(?:bubble|bubbles|droplet|drop|raindrop)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "bubble", "bubble", 0.08f, 0.08f, ColorRole.HIGHLIGHT, nameFromWord = true),
        EntityTemplate("fire", Regex("""\b(?:fire|fires|flame|flames|campfire|bonfire|torch|candle|candles|lantern)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "fire", "fire", 0.12f, 0.16f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("flask", Regex("""\b(?:flask|flasks|beaker|beakers|test\s+tubes?|potion|potions|vial|vials|bottle)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "flask", "flask", 0.09f, 0.14f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("dna", Regex("""\b(?:dna|gene|genes|chromosome|chromosomes|double\s+helix)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "dna", "dna", 0.1f, 0.3f, ColorRole.WATER, nameFromWord = true),
        EntityTemplate("explosion", Regex("""\b(?:explosion|explosions|explodes|blast|big\s+bang|supernova|fireworks?)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "explosion", "explosion", 0.2f, 0.2f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("lightning", Regex("""\b(?:lightning|thunderbolt)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "lightning", "lightning", 0.08f, 0.3f, ColorRole.ACCENT, isSkyProp = true, nameFromWord = true),
        EntityTemplate("microscope", Regex("""\b(?:microscope|microscopes|telescope|magnifying\s+glass)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "microscope", "microscope", 0.1f, 0.16f, ColorRole.METAL, nameFromWord = true),
        EntityTemplate("castle", Regex("""\b(?:castle|palace|tower|city|skyscraper|laboratory|lab|museum|temple|hospital|pyramid|pyramids|cathedral|fortress|fort|stadium|bridge)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "building", "house", 0.32f, 0.36f, ColorRole.STONE, isSupportProp = true, nameFromWord = true),
        EntityTemplate("dragon", Regex("""\b(?:dragon|dragons)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "dragon", "dragon", 0.3f, 0.26f, ColorRole.FOLIAGE, nameFromWord = true),
        EntityTemplate("big_cat", Regex("""\b(?:lion|lioness|tiger|leopard|cheetah|panther|jaguar|lynx)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "big cat", "cat", 0.24f, 0.2f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("bear", Regex("""\b(?:bear|bears|panda)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "bear", "cat", 0.26f, 0.22f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("wolf", Regex("""\b(?:wolf|wolves|werewolf|werewolves|coyote|jackal)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "wolf", "cat", 0.22f, 0.19f, ColorRole.STONE, nameFromWord = true),
        EntityTemplate("small_beast", Regex("""\b(?:pig|piglet|sheep|lamb|goat|raccoon|otter|badger|beaver|skunk|ferret|monkey|koala|sloth|lemur|gorilla|chimp|chimpanzee|orangutan|ape|meerkat|possum|opossum|armadillo)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "animal", "dog", 0.18f, 0.16f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("cattle", Regex("""\b(?:cow|cows|bull|ox|buffalo|bison|donkey|mule|zebra|elephant|elephants|rhino|rhinoceros|hippo|hippopotamus|yak|horse)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "cattle", "horse", 0.28f, 0.28f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("tall_beast", Regex("""\b(?:camel|llama|reindeer|moose|elk|giraffe|antelope|gazelle)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "beast", "horse", 0.26f, 0.3f, ColorRole.WOOD, nameFromWord = true),
        EntityTemplate("rodent", Regex("""\b(?:mouse|mice|rat|squirrel|hamster|hedgehog|mole|chipmunk|kangaroo|frog|toad|lizard|gecko|chameleon|iguana|turtle|tortoise|snail|crab|crabs|lobster)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "small animal", "rabbit", 0.12f, 0.13f, ColorRole.STONE, nameFromWord = true),
        EntityTemplate("fowl", Regex("""\b(?:duck|duckling|goose|swan|hen|chicken|chick|rooster|turkey|penguin|seagull|gull|flamingo|peacock|ostrich|emu|dodo|pheasant|quail|puffin)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "bird", "bird", 0.13f, 0.12f, ColorRole.HIGHLIGHT, nameFromWord = true),
        EntityTemplate("flier", Regex("""\b(?:hawk|falcon|hummingbird|swallow|bat|kingfisher|woodpecker|bluebird|canary|finch|raven|magpie|stork|heron|vulture|albatross|pelican|toucan|eagle|owl|crane)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "bird", "bird", 0.12f, 0.11f, ColorRole.WATER, nameFromWord = true),
        EntityTemplate("sea_life", Regex("""\b(?:whale|dolphin|trout|tuna|carp|koi|eel|seahorse|stingray|octopus|squid|jellyfish|shrimp|starfish|snake|snakes|serpent|cobra|python|worm|worms|crocodile|alligator|walrus|seal|sea\s+lion|orca|manatee)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "sea creature", "fish", 0.2f, 0.12f, ColorRole.WATER, nameFromWord = true),
        EntityTemplate("insect", Regex("""\b(?:bee|bees|bumblebee|ladybug|ladybird|dragonfly|beetle|firefly|caterpillar|ant|ants|spider|spiders|mosquito|grasshopper|wasp|hornet|scorpion|cricket)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ANIMAL, "insect", "butterfly", 0.08f, 0.07f, ColorRole.ACCENT, nameFromWord = true),
        EntityTemplate("round_thing", Regex("""\b(?:apple|balloon|pumpkin|egg|eggs|coin|coins|cookie|pizza|donut|doughnut|watermelon|melon|globe)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.BALL, "ball", "ball", 0.1f, 0.1f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("table", Regex("""\b(?:table|desk|bench|counter|workbench|altar)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.FURNITURE, "table", null, 0.24f, 0.24f, ColorRole.WOOD, isSupportProp = true, nameFromWord = true),
        EntityTemplate("sofa", Regex("""\b(?:sofa|couch|bed|hammock)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.FURNITURE, "sofa", "sofa", 0.30f, 0.22f, ColorRole.FABRIC, isSupportProp = true),
        EntityTemplate("chair", Regex("""\b(?:chair|stool|seat|throne)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.FURNITURE, "chair", "chair", 0.16f, 0.22f, ColorRole.WOOD, isSupportProp = true),
        EntityTemplate("door", Regex("""\bdoor\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "door", "door", 0.16f, 0.42f, ColorRole.WOOD, isSupportProp = true),
        EntityTemplate("window", Regex("""\bwindow\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "window", "window", 0.16f, 0.18f, ColorRole.SKY_BG, isSupportProp = true),
        EntityTemplate("tree", Regex("""\b(?:tree|trees|forest|woods|jungle|orchard|grove|pine|oak|palm|birch|willow|maple|bush|shrub|sapling|bamboo|hedge)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.TREE, "tree", "tree", 0.22f, 0.44f, ColorRole.FOLIAGE, isSupportProp = true),
        EntityTemplate("house", Regex("""\b(?:house|cabin|cottage|building|roof|rooftop|hut|barn|shop|store|school|farmhouse|church|library|cafe|café|restaurant|bakery|factory|station|igloo|tent|lighthouse|windmill|garage|mansion|apartment|hotel|office|market)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "house", "house", 0.28f, 0.42f, ColorRole.HIGHLIGHT, isSupportProp = true, nameFromWord = true),
        EntityTemplate("flower", Regex("""\b(?:flower|flowers|plant|rose|tulip|daisy|sunflower|lily|blossom|cactus|mushroom|mushrooms|vine|fern|lotus|orchid|weed)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "flower", "flower", 0.12f, 0.22f, ColorRole.RED, nameFromWord = true),
        EntityTemplate("leaves", Regex("""\b(?:falling\s+leaves|leaves\s+fall(?:ing|s)?|autumn\s+leaves)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "falling leaves", "falling_leaves", 0.78f, 0.56f, ColorRole.ACCENT),
        EntityTemplate("leaf", Regex("""\b(?:leaves|leaf)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "leaf", "leaf", 0.06f, 0.04f, ColorRole.ACCENT),
        EntityTemplate("cloud", Regex("""\b(?:clouds|cloud)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "cloud", "cloud", 0.20f, 0.12f, ColorRole.HIGHLIGHT, isSkyProp = true),
        EntityTemplate("sun", Regex("""\bsun\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "sun", "sun", 0.14f, 0.14f, ColorRole.ACCENT, isSkyProp = true),
        EntityTemplate("moon", Regex("""\bmoon\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "moon", "moon", 0.12f, 0.12f, ColorRole.HIGHLIGHT, isSkyProp = true),
        EntityTemplate("branch", Regex("""\b(?:branch|bough|twig|limb)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "branch", "branch", 0.28f, 0.12f, ColorRole.WOOD, isSupportProp = true),
        EntityTemplate("snow", Regex("""\b(?:snowing|snows|snowfall|snowflakes?|snow\s+falls|falling\s+snow|blizzard|snowstorm)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "snow", "snowfall", 0.78f, 0.56f, ColorRole.CLOUD),
        EntityTemplate("rain", Regex("""\b(?:rain|raindrops?|drizzle|downpour|storm|thunderstorm|rainstorm)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "rain", "rain", 0.78f, 0.56f, ColorRole.WATER),
        EntityTemplate("water", Regex("""\b(?:pond|lake|river|puddle|stream|creek|brook|sea|ocean|pool|lagoon)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "water", "water", 0.40f, 0.16f, ColorRole.WATER, isSupportProp = true),
        EntityTemplate("rock", Regex("""\b(?:rock|boulder|stone|pebble)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "rock", "rock", 0.14f, 0.11f, ColorRole.STONE, isSupportProp = true),
        EntityTemplate("hill", Regex("""\b(?:mountain|mountains|hill|hills|peak|volcano|cliff|cave|dune|dunes|glacier|iceberg)\b""", RegexOption.IGNORE_CASE), AnimationSceneCardShape.ENVIRONMENT_OBJECT, "hill", "hill", 0.42f, 0.30f, ColorRole.GROUND_PROP, isSupportProp = true, nameFromWord = true),
    )

    /**
     * The words describing one mention ("old wizard", "girl in a red cape"), bounded by "and",
     * commas and sentence ends so a neighbouring entity's words never leak into this one.
     */
    private fun mentionPhrase(text: String, ent: MentionedEntity): String {
        // Animal constructors pick species from description words; keep them to the noun itself.
        if (ent.template.shape != AnimationSceneCardShape.HUMAN) return ent.matchedWord.lowercase()
        val stop = Regex("""[.,;!?]|\band\b|\bwith\s+(?:a|an|the)\s+(?:dog|cat|bird|fox)""", RegexOption.IGNORE_CASE)
        val before = text.substring(0, ent.startIndex).let { b -> b.substring((stop.findAll(b).lastOrNull()?.range?.last ?: -1) + 1) }.takeLast(40)
        val after = text.substring((ent.startIndex + ent.matchedWord.length).coerceAtMost(text.length)).let { a -> a.substring(0, stop.find(a)?.range?.first ?: a.length) }.take(40)
        return "${before.trim()} ${ent.matchedWord} ${after.trim()}".trim().lowercase()
    }

    private const val HELD_THINGS = """swords?|blades?|daggers?|sabers?|sabres?|knife|knives|axes?|spears?|lances?|javelins?|tridents?|scepters?|sceptres?|wands?|hammers?|mallets?|shields?|lyres?|harps?|torch(?:es)?|thunderbolts?"""
    private val heldPattern = Regex(
        """\b(?:holds?|holding|carries|carrying|swings?|swinging|raises?|raising|wields?|wielding|waves?|waving|grips?|gripping|brandish(?:es|ing)?|with)\s+(?:a|an|the|his|her|its|their)\s+(?:[a-z]+\s+)?($HELD_THINGS)\b(?:\s+and\s+(?:a|an|the|his|her|its|their)\s+(?:[a-z]+\s+)?($HELD_THINGS)\b)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Person word -> things in their hands: each "holds/swings/raises/waves/with a sword" belongs to the nearest
     * person named before it in the same sentence ("He raises his sword" = the last person named before).
     */
    private fun heldThings(text: String, found: List<MentionedEntity>): Map<String, List<String>> {
        val mentions = found.filter { it.template.shape == AnimationSceneCardShape.HUMAN }
            .flatMap { p -> Regex("""\b${Regex.escape(p.matchedWord)}\b""", RegexOption.IGNORE_CASE).findAll(text).map { it.range.first to p.matchedWord }.toList() }
            .sortedBy { it.first }
        if (mentions.isEmpty()) return emptyMap()
        val held = LinkedHashMap<String, MutableList<String>>()
        heldPattern.findAll(text).forEach { m ->
            val start = text.lastIndexOfAny(charArrayOf('.', '!', '?'), m.range.first) + 1
            val owner = mentions.lastOrNull { it.first in start until m.range.first }?.second
                ?: mentions.lastOrNull { it.first < start }?.second?.takeIf { Regex("""^\s*(?:he|she|they)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text.substring(start)) }
                ?: return@forEach
            held.getOrPut(owner) { mutableListOf() } += m.groupValues.drop(1).filter { it.isNotBlank() }.map { it.lowercase() }
        }
        return held
    }

    private data class MentionedEntity(
        val template: EntityTemplate,
        val matchedWord: String,
        val startIndex: Int,
        val color: ColorRole,
        val isPluralClouds: Boolean = false,
    )

    fun supports(script: String, fps: Int = 24, defaultDurationSec: Float = 2f): Boolean =
        tryBuildCard(script, fps, defaultDurationSec) != null

    fun tryBuildPlan(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan? {
        val card = tryBuildCard(script, fps, defaultDurationSec) ?: return null
        return runCatching {
            AnimationSceneCardPlanAssembler.assemble(card, fps, stage)
        }.getOrNull()
    }

    fun tryBuildCard(
        script: String,
        fps: Int = 24,
        defaultDurationSec: Float = 2f,
    ): AnimationSceneCard? {
        val raw = script.trim()
        if (raw.isBlank() || raw.length > 800 || fps !in 1..60) return null
        // A camera sentence becomes the shot's camera move and is taken out of the story text.
        val cameraSentence = cameraSentencePattern.find(raw)?.value
        // No camera words: a feeling gets a slow push-in (auto camera); else a short opening settle. "Fixed/static camera" holds.
        // Read the move from the camera words only: "the box slides left to right as the camera pans right" pans right.
        val cameraIntent = cameraSentence?.let { cameraIntentFor(cameraPhrasePattern.find(it)?.value ?: it) }
            ?: "zoom in".takeIf { emotionWords.any { (_, r) -> r.containsMatchIn(raw) } }
            ?: "fixed camera".takeIf { Regex("""\b(fixed|static|still|locked)\s+camera\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw) }
            ?: "opening shot"
        // Only the camera words go; the rest of that sentence stays ("Zoom in on the sleeping baby" keeps the baby).
        val cameraLeft = cameraSentence?.let { cameraPhrasePattern.replace(it, " ") }?.takeIf { Regex("""[a-z]{3,}""", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: " "
        val cleaned = (if (cameraSentence != null) raw.replace(cameraSentence, cameraLeft) else raw).replace(Regex("""\s+"""), " ").trim()
        val (text, group) = singularizeGroup(cleaned)
        if (text.isBlank()) return null
        if (multiScenePattern.containsMatchIn(text)) return null
        val unsupported = unsupportedNounPattern.findAll(text).map { it.value.lowercase() }.filter { it !in WordLessons.aliases }.toList()
        if (unsupported.isNotEmpty()) {
            unsupported.forEach(WordLessons::recordMiss)
            return null
        }

        val durationSec = extractDuration(text, fps, defaultDurationSec) ?: return null

        // Strip floor/ground/sky adjectives while scanning so "stone floor" does not spawn a rock prop.
        var scanText = Regex(
            """\b(?:across|along|on|over|upon|above)\s+(?:a\s+|an\s+|the\s+)?(?:flat\s+|level\s+|plain\s+)?(?:[a-z]+\s+){0,2}(?:floor|ground|surface|pavement|platform|field|grass|lawn|sand|snow)\b""",
            RegexOption.IGNORE_CASE,
        ).replace(text, " ")
        scanText = Regex(
            """\b(?:in|against|under|across)\s+(?:a\s+|an\s+|the\s+)?(?:[a-z]+\s+){0,2}(?:sky|background|backdrop)\b""",
            RegexOption.IGNORE_CASE,
        ).replace(scanText, " ")

        val foundEntities = mutableListOf<MentionedEntity>()
        val usedKeys = HashSet<String>()
        val explicitlyAdditionalBox = Regex(
            """\b(?:and|plus|alongside)\s+(?:a|an|another|second|different|separate)\s+(?:(?:blue|red|green|brown|white|black|yellow|orange|rectangular|square|rounded)\s+){0,3}(?:box|rectangle|block|cube)\b""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(text)
        for (tmpl in templatesWithLessons()) {
            // A later generic "box" mention normally refers back to the already detected
            // rectangular/square/rounded box. Do not turn that coreference into a second actor.
            // Keep the generic template available when the script explicitly introduces another box.
            if (tmpl.key == "box" && !explicitlyAdditionalBox && foundEntities.any {
                    it.template.key in setOf("rounded_box", "rect_box", "square_box", "crate")
                }
            ) continue
            val match = tmpl.regex.find(scanText) ?: continue
            val word = match.value.lowercase()
            if (tmpl.key in usedKeys) continue
            usedKeys += tmpl.key
            val origMatch = tmpl.regex.find(text)
            val pos = origMatch?.range?.first ?: match.range.first
            val prefixStart = max(0, pos - 32)
            val prefix = text.substring(prefixStart, pos)
            // Colour words bind only inside this noun's own phrase: "a red cape walks to a tree" keeps the tree's colour.
            val phrase = Regex("""\b(?:a|an|the|his|her|its|their)\s""", RegexOption.IGNORE_CASE).findAll(prefix).lastOrNull()
                ?.let { prefix.substring(it.range.first) } ?: prefix
            val color = matchColorNearEnd(phrase) ?: tmpl.defaultColor
            foundEntities += MentionedEntity(
                template = tmpl,
                matchedWord = word,
                startIndex = pos,
                color = color,
                isPluralClouds = tmpl.key == "cloud" && word == "clouds",
            )
            // Different beings that share one body ("a boy and a girl", "a cat and a fox") each get their own subject.
            if (tmpl.shape == AnimationSceneCardShape.HUMAN || tmpl.shape == AnimationSceneCardShape.ANIMAL) {
                tmpl.regex.findAll(scanText).map { it.value.lowercase() }.distinct()
                    .filter { it != word && it !in GENERIC_BEING_WORDS && singular(it) != singular(word) }.take(3)
                    .forEachIndexed { n, other ->
                        val at = Regex("""\b${Regex.escape(other)}\b""", RegexOption.IGNORE_CASE).find(text)?.range?.first ?: return@forEachIndexed
                        val pre = text.substring(max(0, at - 32), at)
                        val ph = Regex("""\b(?:a|an|the|his|her|its|their)\s""", RegexOption.IGNORE_CASE).findAll(pre).lastOrNull()?.let { pre.substring(it.range.first) } ?: pre
                        // People told apart by clothes colour; animals keep their own natural colour.
                        val own = if (tmpl.shape == AnimationSceneCardShape.HUMAN) listOf(ColorRole.RED, ColorRole.FOLIAGE, ColorRole.ACCENT)[n] else tmpl.defaultColor
                        foundEntities += MentionedEntity(tmpl.copy(key = "${tmpl.key}_$other"), other, at, matchColorNearEnd(ph) ?: own)
                    }
            }
            // Consume span so "rounded box" does not also trigger "box".
            scanText = tmpl.regex.replace(scanText, " ")
        }
        if (foundEntities.isEmpty()) return null

        // Reject scripts mentioning explicit unknown/duplicate count words when not describing clouds/leaves/bounces.
        if (Regex("""\b(three|four|five|several|multiple|crowd|flock)\s+(?!times\b|bounces?\b|seconds?\b)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text) && !foundEntities.any { it.isPluralClouds || it.template.key == "leaf" }
        ) {
            return null
        }

        // A person's sword, wand, torch... is drawn in their hand (SubjectConstructorRegistry), not as a loose prop.
        val heldBy = heldThings(text, foundEntities)
        val heldWords = heldBy.values.flatten().map { singular(it) }.toSet()
        fun held(ent: MentionedEntity) = heldBy[ent.matchedWord]?.let { items -> " holding " + items.joinToString(" and ") { "a $it" } }.orEmpty()
        val ordered = trueSizes(foundEntities.filter { it.template.shape == AnimationSceneCardShape.HUMAN || singular(it.matchedWord) !in heldWords }.sortedBy { it.startIndex }, text)
        // Same room words as the backdrop builder, so a kitchen gets a wall and a floor, not sky and grass.
        val isIndoor = AnimationSceneCardPlanAssembler.indoorWords.containsMatchIn(text)
        val hasRoad = Regex("""\b(road|street|highway)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val hasGreenField = Regex("""\b(green\s+field|field|meadow|grass|lawn|park|forest|woods|jungle|garden|orchard|grove|farm)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val sandy = !isIndoor && AnimationSceneCardPlanAssembler.sandWords.containsMatchIn(text)
        val underworld = !isIndoor && AnimationSceneCardPlanAssembler.underworldWords.containsMatchIn(text)
        val snowy = !sandy && Regex("""\b(snowy|snowfield|arctic|antarctic|tundra|winter|icy)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val hasFloor = isIndoor || hasRoad || hasGreenField || sandy || snowy ||
            Regex("""\b(floor|ground|surface|pavement|platform|sand|snow)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
            ordered.any { it.template.isSupportProp || it.template.shape in setOf(AnimationSceneCardShape.HUMAN, AnimationSceneCardShape.ANIMAL, AnimationSceneCardShape.VEHICLE) }

        val groundY = if (hasRoad) 0.72f else 0.78f
        val skyColor = when {
            isIndoor -> ColorRole.HIGHLIGHT
            underworld -> ColorRole.SHADOW
            Regex("""\b(?:night|midnight|moonlight|moonlit|starry)\b|\bdark\s+sky\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> ColorRole.SHADOW
            Regex("""\b(sunset|sunrise|dawn|dusk|evening)\b|\bsun\s+(?:rises|sets|is\s+rising|is\s+setting)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> ColorRole.ACCENT
            AnimationSceneCardPlanAssembler.stormWords.containsMatchIn(text) -> ColorRole.STONE
            else -> ColorRole.SKY_BG
        }
        val groundColor = when {
            !hasFloor -> null
            underworld -> ColorRole.STONE
            sandy -> ColorRole.HIGHLIGHT
            snowy -> ColorRole.CLOUD
            hasGreenField -> ColorRole.GROUND_PROP
            hasRoad -> ColorRole.STONE
            else -> {
                val gm = Regex("""\b([a-z]+)\s+(?:floor|ground|surface)\b""", RegexOption.IGNORE_CASE).find(text)
                gm?.groupValues?.getOrNull(1)?.let { matchColorNearEnd(it) } ?: if (isIndoor || gm != null) ColorRole.STONE else ColorRole.GROUND_PROP
            }
        }

        // Single-subject fast path uses full normalizer pipeline directly.
        if (ordered.size == 1 && !ordered.single().isPluralClouds && !hasRoad) {
            val ent = ordered.single()
            val tmpl = ent.template
            val baseY = if (groundColor != null && !tmpl.isSkyProp) {
                restYFor(tmpl.shape, tmpl.defaultHeight, groundY)
            } else if (tmpl.isSkyProp) 0.24f else 0.50f
            val kind = MotionKind.infer(text)
            val startY = if (kind in setOf(MotionKind.FALL, MotionKind.BOUNCE)) 0.20f else baseY
            val subjectId = tmpl.key
            val bounces = extractBounceCount(text)
            val actions = buildSingleSubjectActions(text, tmpl, 0.20f, baseY, groundY, bounces)
            val rawCard = AnimationSceneCard(
                schemaVersion = 1,
                title = "${ent.matchedWord.replaceFirstChar { it.uppercase() }} animation".take(100),
                scenes = listOf(
                    AnimationSceneCardScene(
                        title = "Scene 1",
                        description = text.take(400),
                        durationSeconds = durationSec,
                        cameraIntent = cameraIntent,
                        background = AnimationSceneCardBackground(skyColor, groundColor, groundY),
                        subjects = listOf(
                            AnimationSceneCardSubject(
                                id = subjectId,
                                name = displayName(tmpl, ent.matchedWord),
                                description = "A deterministically constructed ${tmpl.label} (${mentionPhrase(text, ent)}) with a dark outline${held(ent)}.",
                                shape = tmpl.shape,
                                color = ent.color,
                                x = 0.50f,
                                y = startY,
                                width = tmpl.defaultWidth,
                                height = tmpl.defaultHeight,
                                motionName = kind.name.lowercase(),
                                motionIntent = text.take(300),
                                keyframes = emptyList(),
                                styleHint = tmpl.styleHint ?: ent.matchedWord,
                                bounceCount = bounces,
                                actions = actions,
                            ),
                        ),
                    ),
                ),
            )
            return AnimationSceneCardScriptNormalizer.reconcile(rawCard, text, fps).card
        }

        // Multi-subject composable scene graph path (supports Tests A, C, D, E, F, G, H and general combinations).
        val builtSubjects = mutableListOf<AnimationSceneCardSubject>()
        val propsByKey = LinkedHashMap<String, AnimationSceneCardSubject>()
        val lower = text.lowercase()

        // Optional road overlay strip for driving scenes.
        if (hasRoad) {
            builtSubjects += AnimationSceneCardSubject(
                id = "road_strip",
                name = "Road",
                description = "A flat grey road with dashed center lane markings.",
                shape = AnimationSceneCardShape.ENVIRONMENT_OBJECT,
                color = ColorRole.STONE,
                x = 0.50f,
                y = (groundY + 1f) * 0.5f,
                width = 0.85f,
                height = (1f - groundY).coerceIn(0.14f, 0.35f),
                motionName = "stop_and_hold",
                motionIntent = "Static road surface.",
                keyframes = emptyList(),
                styleHint = "road",
                depthPlane = DepthPlane.ENVIRONMENT.name,
            )
        }

        // Place support props first (table, tree, house/roof, door, chair, hill, rock).
        val supportProps = ordered.filter { it.template.isSupportProp }
        val nonSupport = ordered.filter { !it.template.isSupportProp }

        supportProps.forEachIndexed { idx, ent ->
            val tmpl = ent.template
            val fromThisProp = Regex("""\bfrom\s+(?:a\s+|an\s+|the\s+)?${Regex.escape(ent.matchedWord)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val toThisProp = Regex("""\b(?:to|toward|towards|beside|near|on|onto)\s+(?:a\s+|an\s+|the\s+)?${Regex.escape(ent.matchedWord)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val propX = when {
                tmpl.key == "door" -> 0.56f
                fromThisProp && !toThisProp -> 0.24f
                toThisProp && !fromThisProp -> 0.78f
                supportProps.size == 1 -> if (tmpl.key == "table") 0.26f else 0.76f
                else -> (0.22f + idx * (0.56f / max(1, supportProps.size - 1))).coerceIn(0.18f, 0.82f)
            }
            val propY = if (tmpl.key == "branch") 0.36f else restYFor(tmpl.shape, tmpl.defaultHeight, groundY)
            val isSwayingTree = tmpl.key == "tree" && Regex("""\b(sway|sways|swaying|wind)\b""").containsMatchIn(lower)
            val isInteractiveDoor = tmpl.key == "door" && Regex("""\b(open|opens|close|closes)\b""").containsMatchIn(lower)

            val doorActions = if (isInteractiveDoor) {
                val hasOpen = Regex("""\b(open|opens|opening)\b""").containsMatchIn(lower)
                val hasClose = Regex("""\b(close|closes|closing|shut|shuts)\b""").containsMatchIn(lower)
                when {
                    hasOpen && hasClose -> listOf(
                        AnimationSceneCardAction("open", 0.0f, 0.28f),
                        AnimationSceneCardAction("stop_and_hold", 0.28f, 0.72f),
                        AnimationSceneCardAction("close", 0.72f, 1.0f),
                    )
                    hasOpen -> listOf(
                        AnimationSceneCardAction("open", 0.0f, 0.45f),
                        AnimationSceneCardAction("stop_and_hold", 0.45f, 1.0f),
                    )
                    else -> listOf(
                        AnimationSceneCardAction("close", 0.0f, 0.45f),
                        AnimationSceneCardAction("stop_and_hold", 0.45f, 1.0f),
                    )
                }
            } else emptyList()

            val sub = AnimationSceneCardSubject(
                id = tmpl.key,
                name = displayName(tmpl, ent.matchedWord),
                description = "A stylized 2D ${tmpl.label} (${mentionPhrase(text, ent)}).",
                shape = tmpl.shape,
                color = ent.color,
                x = propX,
                y = propY,
                width = tmpl.defaultWidth,
                height = tmpl.defaultHeight,
                motionName = when {
                    isSwayingTree -> "sway"
                    isInteractiveDoor -> "open_close"
                    else -> "stop_and_hold"
                },
                motionIntent = when {
                    isSwayingTree -> "Sways gently in the wind."
                    isInteractiveDoor -> "Opens and closes on its hinge."
                    else -> "Remains stationary in the scene."
                },
                keyframes = emptyList(),
                styleHint = tmpl.styleHint ?: ent.matchedWord,
                depthPlane = DepthPlane.MIDGROUND.name,
                actions = doorActions,
            )
            propsByKey[tmpl.key] = sub
            builtSubjects += sub
        }

        // Each actor reads only its own sentences (he/she/it/they = the last actor), so one being's verb never moves another.
        val actorWords = nonSupport.filter { !it.template.isSkyProp }.map { it.matchedWord }
        val beingWords = nonSupport.filter { it.template.shape in setOf(AnimationSceneCardShape.HUMAN, AnimationSceneCardShape.ANIMAL, AnimationSceneCardShape.VEHICLE) }.map { it.matchedWord }
        // A being that only gets acted on, or watches, sits, sleeps..., stays where it is.
        fun staysPut(word: String, own: String) = (own.isBlank() && word in beingWords) || Regex("""\b${Regex.escape(word)}\s+(?:watches|watching|sits|sitting|rests|resting|waits|waiting|stays\s+still|stands(?!\s+up)|standing|sleeps|sleeping|lies|lying|reaches|reaching)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
        // A being others walk, run or fly to, and that stays put itself, waits on the right; the mover stops beside it.
        val goals = nonSupport.filter { e ->
            e.matchedWord in beingWords && goesTo(e.matchedWord, text) && staysPut(e.matchedWord, ownSentences(text, e.matchedWord, actorWords, beingWords))
        }.associate { it.matchedWord to (inFrame(0.74f, it.template.defaultWidth) to it.template.defaultWidth) }
        // Start spots: a being steps right past anyone already standing there, so a small one never starts inside a big one.
        val placed = mutableListOf<Pair<Float, Float>>()
        fun spot(x: Float, w: Float): Float {
            var at = inFrame(x, w)
            repeat(placed.size) {
                placed.firstOrNull { (px, half) -> abs(at - px) < half + w / 2 + 0.02f }?.let { (px, half) -> at = px + half + w / 2 + 0.03f }
            }
            return inFrame(at, w).also { placed += it to w / 2 }
        }
        // Place sky props (clouds, sun, moon) and active actors.
        nonSupport.forEachIndexed { idx, ent ->
            val tmpl = ent.template
            if (tmpl.isSkyProp) {
                val slow = Regex("""\bslowly|drift|drifts|gentle\b""").containsMatchIn(lower)
                val moves = tmpl.key == "cloud" || Regex("""\b(move|moves|moving|drift|drifts|float|floats|pass|passes|across)\b""").containsMatchIn(lower)
                if (ent.isPluralClouds) {
                    val cloudConfigs = listOf(
                        Triple("cloud_1", 0.22f, 0.20f),
                        Triple("cloud_2", 0.56f, 0.14f),
                    )
                    cloudConfigs.forEach { (cid, sx, sy) ->
                        val ex = (sx + if (slow) 0.24f else 0.34f).coerceAtMost(0.90f)
                        builtSubjects += AnimationSceneCardSubject(
                            id = cid,
                            name = "Cloud ${cid.takeLast(1)}",
                            description = "A soft white cloud in the sky.",
                            shape = AnimationSceneCardShape.ENVIRONMENT_OBJECT,
                            color = ent.color,
                            x = sx,
                            y = sy,
                            width = tmpl.defaultWidth,
                            height = tmpl.defaultHeight,
                            motionName = if (moves) "move" else "stop_and_hold",
                            motionIntent = if (moves) "Drifts slowly across the sky." else "Rests in the sky.",
                            easing = "LINEAR",
                            keyframes = if (moves) listOf(
                                AnimationSceneCardKeyframe(0f, sx, sy, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, ex, sy, 0f, 1f, 1f),
                            ) else emptyList(),
                            styleHint = "cloud",
                            depthPlane = DepthPlane.FAR_BACKGROUND.name,
                        )
                    }
                } else {
                    // "The sun rises" climbs up from the land; "the sun sets" / "the moon sinks" goes down to it.
                    val sunOrMoon = tmpl.key == "sun" || tmpl.key == "moon"
                    val rises = sunOrMoon && Regex("""\b(rises|rising|comes\s+up)\b""").containsMatchIn(lower)
                    val sets = sunOrMoon && !rises && Regex("""\b(sets|setting|sinks|sinking|goes\s+down)\b""").containsMatchIn(lower)
                    val sx = if (rises || sets) 0.62f else 0.25f
                    val ex = if (moves) 0.72f else sx
                    val sy = if (rises) 0.60f else 0.20f
                    val ey = if (sets) 0.62f else 0.20f
                    val goes = moves || rises || sets
                    builtSubjects += AnimationSceneCardSubject(
                        id = tmpl.key,
                        name = displayName(tmpl, ent.matchedWord),
                        description = "A stylized ${tmpl.label} in the sky.",
                        shape = tmpl.shape,
                        color = ent.color,
                        x = sx,
                        y = sy,
                        width = tmpl.defaultWidth,
                        height = tmpl.defaultHeight,
                        motionName = if (goes) "move" else "stop_and_hold",
                        motionIntent = when { rises -> "Rises into the sky."; sets -> "Sets toward the land."; moves -> "Moves across the sky."; else -> "Static in the sky." },
                        easing = if (rises || sets) "EASE_IN_OUT" else null,
                        keyframes = if (goes) listOf(
                            AnimationSceneCardKeyframe(0f, sx, sy, 0f, 1f, 1f),
                            AnimationSceneCardKeyframe(1f, ex, ey, 0f, 1f, 1f),
                        ) else emptyList(),
                        styleHint = tmpl.styleHint ?: ent.matchedWord,
                        depthPlane = DepthPlane.FAR_BACKGROUND.name,
                    )
                }
                return@forEachIndexed
            }

            // Active actor or watching bystander.
            val restY = restYFor(tmpl.shape, tmpl.defaultHeight, groundY)
            val ownText = ownSentences(text, ent.matchedWord, actorWords, beingWords)
            // A being that only gets acted on watches; a thing (ball, book) just stays where it is (still a pick-up target).
            val isWatcher = staysPut(ent.matchedWord, ownText)

            if (isWatcher) {
                val wx = spot(goals[ent.matchedWord]?.first ?: if (propsByKey.values.any { it.x < 0.35f }) 0.48f else 0.30f, tmpl.defaultWidth)
                builtSubjects += AnimationSceneCardSubject(
                    id = tmpl.key,
                    name = displayName(tmpl, ent.matchedWord),
                    description = "A stylized 2D ${tmpl.label} (${mentionPhrase(text, ent)}) watching quietly from the ground${held(ent)}.",
                    shape = tmpl.shape,
                    color = ent.color,
                    x = wx,
                    y = restY,
                    width = tmpl.defaultWidth,
                    height = tmpl.defaultHeight,
                    motionName = "stop_and_hold",
                    motionIntent = when {
                        Regex("""\b${Regex.escape(ent.matchedWord)}\s+(?:sits|sitting)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Sits on the ground."
                        Regex("""\b${Regex.escape(ent.matchedWord)}\s+reach(?:es|ing)\s+(?:up|(?:for|toward|towards)\s+(?:a\s+|an\s+|the\s+)?(?:sky|stars?|moon|sun|branch|apple|fruit|shelf|cloud|bird|kite|balloon))""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Reaches up."
                        Regex("""\b${Regex.escape(ent.matchedWord)}\s+reach(?:es|ing)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Reaches forward."
                        else -> "Watches quietly from the ground."
                    },
                    keyframes = emptyList(),
                    styleHint = tmpl.styleHint ?: ent.matchedWord,
                    depthPlane = DepthPlane.SUBJECT.name,
                )
                return@forEachIndexed
            }

            val fromProp = propsByKey.values.firstOrNull { prop ->
                val hint = prop.styleHint ?: prop.id
                Regex("""\bfrom\s+(?:a\s+|an\s+|the\s+)?(?:${Regex.escape(prop.id)}|${Regex.escape(hint)}|roof|rooftop)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(ownText) && (prop.id != "house" || Regex("""\bfrom\s+(?:a\s+|an\s+|the\s+)?(?:house|roof|rooftop)\b""", RegexOption.IGNORE_CASE).containsMatchIn(ownText))
            }
            fun toPropIn(t: String) = propsByKey.values.firstOrNull { prop ->
                val hint = prop.styleHint ?: prop.id
                val pattern = if (prop.id == "house") "(?:house|roof|rooftop|building)" else "(?:${Regex.escape(prop.id)}|${Regex.escape(hint)})"
                Regex("""\b(?:to|toward|towards|beside|near|onto|on|over)\s+(?:a\s+|an\s+|the\s+)?$pattern\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(t) && prop.id != fromProp?.id
            }
            val toProp = toPropIn(ownText)

            val startPos = if (fromProp != null) {
                SpatialLayoutSolver.resolve(tmpl.shape, tmpl.defaultWidth, tmpl.defaultHeight, fromProp, SpatialRelation.ON, groundY)
            } else {
                val sx = if (Regex("""\bfrom\s+(?:the\s+)?right\b""").containsMatchIn(lower)) 0.82f
                else (0.18f + idx * 0.14f).coerceAtMost(0.45f)
                SpatialLayoutSolver.ResolvedPlacement(spot(sx, tmpl.defaultWidth), restY)
            }

            // Where this being stops when it goes to a waiting being: just to its left.
            fun besideGoal(t: String) = goals.entries.firstOrNull { (w, _) -> w != ent.matchedWord && goesTo(w, t) }
                ?.let { (_, goal) -> goal.first - (goal.second + tmpl.defaultWidth) / 2 - 0.02f }
            val bounces = extractBounceCount(ownText)
            val ownSteps = sentencePattern.findAll(ownText).map { it.value.trim() }.filter { motionVerb.containsMatchIn(it) }.toList()
            val onlyActedOn = ownText.isBlank() && tmpl.key !in WEATHER
            val actorActions = if (onlyActedOn) {
                // Only acted on ("she reads a book"): it stays where it is, still a pick-up target.
                listOf(AnimationSceneCardAction("stop_and_hold", 0f, 1f, fromX = startPos.x, fromY = startPos.y, toX = startPos.x, toY = startPos.y))
            } else if (ownSteps.size >= 2 && !speechVerb.containsMatchIn(ownText)) {
                // One step per sentence, in story order: each step starts where the last one ended.
                var sx = startPos.x
                val n = ownSteps.size.toFloat()
                ownSteps.flatMapIndexed { k, step ->
                    val onlyStops = Regex("""\b(stops?|halts?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(step) &&
                        motionVerb.findAll(step).all { Regex("""stops?""", RegexOption.IGNORE_CASE).matches(it.value) }
                    val acts = if (onlyStops) listOf(AnimationSceneCardAction("stop_and_hold", 0f, 1f, fromX = sx, fromY = restY, toX = sx, toY = restY)) else buildMultiSubjectActorActions(
                        text = step, lower = step.lowercase(), tmpl = tmpl, startX = sx, startY = restY, restY = restY, groundY = groundY,
                        fromProp = if (k == 0) fromProp else null, toProp = toPropIn(step), doorProp = propsByKey["door"], bounces = extractBounceCount(step),
                        word = ent.matchedWord, goalX = besideGoal(step),
                    )
                    acts.lastOrNull { it.toX != null }?.toX?.let { sx = it }
                    acts.map { a -> a.copy(startProgress = (k + a.startProgress) / n, endProgress = (k + a.endProgress) / n) }
                }
            } else buildMultiSubjectActorActions(
                text = ownText,
                lower = ownText.lowercase(),
                tmpl = tmpl,
                startX = startPos.x,
                startY = startPos.y,
                restY = restY,
                groundY = groundY,
                fromProp = fromProp,
                toProp = toProp,
                doorProp = propsByKey["door"],
                bounces = bounces,
                word = ent.matchedWord,
                goalX = besideGoal(ownText),
            )
            val kind = if (onlyActedOn) MotionKind.STOP_AND_HOLD else MotionKind.infer(ownText)
            builtSubjects += AnimationSceneCardSubject(
                id = tmpl.key,
                name = displayName(tmpl, ent.matchedWord),
                description = "A stylized 2D ${tmpl.label} (${mentionPhrase(text, ent)})${held(ent)}.",
                shape = tmpl.shape,
                color = ent.color,
                x = startPos.x,
                y = startPos.y,
                width = tmpl.defaultWidth,
                height = tmpl.defaultHeight,
                motionName = kind.name.lowercase(),
                motionIntent = text.take(300),
                keyframes = emptyList(),
                styleHint = tmpl.styleHint ?: ent.matchedWord,
                depthPlane = if (tmpl.key in WEATHER) DepthPlane.EFFECT.name else DepthPlane.SUBJECT.name,
                bounceCount = bounces,
                actions = actorActions,
            )
        }

        applyPickUpInteraction(text, builtSubjects)
        if (builtSubjects.isEmpty()) return null
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = text.take(60).trimEnd('.', ' '),
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Scene 1",
                    description = text.take(400),
                    durationSeconds = durationSec,
                    cameraIntent = cameraIntent,
                    background = AnimationSceneCardBackground(skyColor, groundColor, groundY),
                    subjects = withGroup(group, withEmotions(text, ordered, builtSubjects)),
                ),
            ),
        )
        return card
    }

    private val pickUpVerb = Regex("""\b(?:picks?|picked|picking)\s+(?:(it|him|her|them)\s+)?up\b|\b(?:lifts?|lifted|lifting|grabs?|grabbed|grabbing)\b""", RegexOption.IGNORE_CASE)

    /**
     * "A boy picks up a red ball" / "...sees a cat, and picks it up": the human walks to the object,
     * bends to grasp it, and stands up carrying it at the chest; the object stays put until grasped and
     * then rises with the hands. Rewrites only the two subjects involved; everything else is untouched.
     */
    private fun applyPickUpInteraction(text: String, subjects: MutableList<AnimationSceneCardSubject>) {
        val match = pickUpVerb.find(text) ?: return
        val lower = text.lowercase()
        val humanIdx = subjects.indexOfFirst { it.shape == AnimationSceneCardShape.HUMAN && it.actions.isNotEmpty() }
        if (humanIdx < 0) return
        fun mentionIndex(subject: AnimationSceneCardSubject, from: Int, before: Boolean): Int {
            val words = listOfNotNull(subject.id, subject.styleHint, subject.name).map { it.lowercase() }.distinct()
            return words.mapNotNull { w ->
                val hits = Regex("""\b${Regex.escape(w)}\b""").findAll(lower).map { it.range.first }
                (if (before) hits.filter { it < from }.lastOrNull() else hits.firstOrNull { it > from })
            }.let { if (before) it.maxOrNull() else it.minOrNull() } ?: -1
        }
        val candidates = subjects.withIndex().filter { (i, s) ->
            i != humanIdx && s.shape != AnimationSceneCardShape.HUMAN && s.actions.isNotEmpty()
        }
        val pronoun = match.groupValues.getOrNull(1).orEmpty().isNotEmpty()
        val objectIdx = if (pronoun) {
            candidates.maxByOrNull { mentionIndex(it.value, match.range.first, before = true) }
                ?.takeIf { mentionIndex(it.value, match.range.first, before = true) >= 0 }?.index
        } else {
            candidates.filter { mentionIndex(it.value, match.range.last, before = false) >= 0 }
                .minByOrNull { mentionIndex(it.value, match.range.last, before = false) }?.index
        } ?: return
        val human = subjects[humanIdx]
        val obj = subjects[objectIdx]
        val objX = obj.actions.first().fromX ?: obj.x
        val objY = obj.actions.first().fromY ?: obj.y
        val humanStartX = human.actions.first().fromX ?: human.x
        val restY = human.actions.first().fromY ?: human.y
        val facing = if (objX >= humanStartX) 1f else -1f
        val gap = human.width * 0.32f + obj.width * 0.30f
        val stopX = (objX - facing * gap).coerceIn(0.08f, 0.92f)
        val grasp = 0.52f + 0.48f * 0.5f
        val carryX = stopX + facing * human.width * 0.26f
        val carryY = restY - human.height * 0.04f
        subjects[humanIdx] = human.copy(
            motionName = "pick_up",
            facingLeft = facing < 0f,
            actions = listOf(
                AnimationSceneCardAction("walk", 0.0f, 0.46f, fromX = humanStartX, fromY = restY, toX = stopX, toY = restY),
                AnimationSceneCardAction("stop_and_hold", 0.46f, 0.52f),
                AnimationSceneCardAction("pick up", 0.52f, 1.0f, fromX = stopX, fromY = restY, toX = stopX, toY = restY),
            ),
        )
        subjects[objectIdx] = obj.copy(
            motionName = "move",
            actions = listOf(
                AnimationSceneCardAction("stop_and_hold", 0.0f, grasp, fromX = objX, fromY = objY, toX = objX, toY = objY),
                AnimationSceneCardAction("move", grasp, 1.0f, fromX = objX, fromY = objY, toX = carryX, toY = carryY, easing = "EASE_OUT"),
            ),
        )
    }

    private fun buildSingleSubjectActions(
        text: String,
        tmpl: EntityTemplate,
        startX: Float,
        restY: Float,
        groundY: Float,
        bounces: Int?,
    ): List<AnimationSceneCardAction> {
        val lower = text.lowercase()
        return when {
            tmpl.key == "rocket" && Regex("""\b(launch|launches|rise|rises|fly|flies|up|sky)\b""").containsMatchIn(lower) -> listOf(
                AnimationSceneCardAction("squash_and_stretch", 0.0f, 0.16f, fromX = 0.50f, fromY = restY, toX = 0.50f, toY = restY),
                AnimationSceneCardAction("move", 0.16f, 1.0f, fromX = 0.50f, fromY = restY, toX = 0.50f, toY = 0.16f, easing = "EASE_IN_CUBIC"),
            )
            tmpl.key == "flower" && Regex("""\b(grow|grows|bloom|sprout)\b""").containsMatchIn(lower) -> listOf(
                AnimationSceneCardAction("grow", 0.0f, 0.82f, fromX = 0.50f, fromY = restY, toX = 0.50f, toY = restY),
                AnimationSceneCardAction("stop_and_hold", 0.82f, 1.0f),
            )
            else -> emptyList()
        }
    }

    private fun buildMultiSubjectActorActions(
        text: String,
        lower: String,
        tmpl: EntityTemplate,
        startX: Float,
        startY: Float,
        restY: Float,
        groundY: Float,
        fromProp: AnimationSceneCardSubject?,
        toProp: AnimationSceneCardSubject?,
        doorProp: AnimationSceneCardSubject?,
        bounces: Int?,
        word: String,
        goalX: Float? = null,
    ): List<AnimationSceneCardAction> {
        // Test A pattern: ball falls from table and bounces N times on floor, then stops.
        if (Regex("""\b(bounce|bounces|bouncing|rebound)\b""").containsMatchIn(lower) &&
            tmpl.shape in setOf(AnimationSceneCardShape.BALL, AnimationSceneCardShape.CIRCLE)
        ) {
            val edgeX = if (fromProp != null) (fromProp.x + fromProp.width * 0.50f).coerceAtMost(0.60f) else startX
            val endX = (edgeX + 0.30f).coerceAtMost(0.84f)
            return listOf(
                AnimationSceneCardAction("roll", 0.0f, 0.18f, fromX = startX, fromY = startY, toX = edgeX, toY = startY),
                AnimationSceneCardAction("bounce", 0.18f, 0.88f, fromX = edgeX, fromY = startY, toX = endX, toY = restY, bounceCount = bounces ?: 1),
                AnimationSceneCardAction("stop_and_hold", 0.88f, 1.0f),
            )
        }
        // Rain streaks fall diagonally across the mid-sky above the floor.
        if (tmpl.key in WEATHER) {
            return listOf(
                AnimationSceneCardAction("fall_rain", 0.0f, 1.0f, fromX = 0.50f, fromY = 0.48f, toX = 0.48f, toY = 0.56f),
            )
        }
        // Butterfly flutters across the upper garden path.
        if (tmpl.key == "butterfly") {
            return listOf(
                AnimationSceneCardAction("fly", 0.0f, 1.0f, fromX = 0.36f, fromY = 0.44f, toX = 0.84f, toY = 0.24f, holdAtEnd = false),
            )
        }
        // Test F pattern: bird flies from tree and lands on roof or branch.
        if (tmpl.key == "bird" && Regex("""\b(fly|flies|flying|lands?|perch|perches)\b""").containsMatchIn(lower)) {
            val landPos = if (toProp != null) {
                SpatialLayoutSolver.resolve(tmpl.shape, tmpl.defaultWidth, tmpl.defaultHeight, toProp, SpatialRelation.ON, groundY)
            } else {
                SpatialLayoutSolver.ResolvedPlacement(0.78f, 0.36f)
            }
            return listOf(
                AnimationSceneCardAction("fly", 0.0f, 0.80f, fromX = startX, fromY = startY, toX = landPos.x, toY = landPos.y, holdAtEnd = false),
                AnimationSceneCardAction("stop_and_hold", 0.80f, 1.0f),
            )
        }
        // Test G pattern: person opens door, walks into room, closes door.
        if (doorProp != null && tmpl.shape == AnimationSceneCardShape.HUMAN &&
            Regex("""\b(open|opens|enter|enters|into)\b""").containsMatchIn(lower)
        ) {
            val approachX = (doorProp.x - 0.16f).coerceIn(0.14f, 0.48f)
            val insideX = (doorProp.x + 0.18f).coerceIn(0.58f, 0.86f)
            return listOf(
                AnimationSceneCardAction("walk", 0.0f, 0.25f, fromX = 0.20f, fromY = restY, toX = approachX, toY = restY),
                AnimationSceneCardAction("walk", 0.25f, 0.72f, fromX = approachX, fromY = restY, toX = insideX, toY = restY),
                AnimationSceneCardAction("stop_and_hold", 0.72f, 1.0f),
            )
        }
        // Test E pattern: vehicle drives left to right and turns (toward background or left/right).
        if (tmpl.shape == AnimationSceneCardShape.VEHICLE &&
            Regex("""\b(turn|turns|turning)\b""").containsMatchIn(lower)
        ) {
            val turnIntent = if (Regex("""\b(background|away|distance)\b""").containsMatchIn(lower)) "turn toward background" else "turn"
            return listOf(
                AnimationSceneCardAction("move", 0.0f, 0.65f, fromX = 0.18f, fromY = restY, toX = 0.68f, toY = restY, easing = "EASE_IN_OUT"),
                AnimationSceneCardAction(turnIntent, 0.65f, 0.94f, fromX = 0.68f, fromY = restY, toX = 0.74f, toY = (restY - 0.10f).coerceAtLeast(0.40f)),
                AnimationSceneCardAction("stop_and_hold", 0.94f, 1.0f),
            )
        }
        // The speaker stands and talks (jaw flaps, hands gesture); the listener stands still.
        val talkers = setOf(AnimationSceneCardShape.HUMAN, AnimationSceneCardShape.ANIMAL)
        if (tmpl.shape in talkers) {
            val verb = Regex("""\b(says?|said|asks?|asked|shouts?|shouted|replies|replied|whispers?|whispered|tells?|told|talks?|talking|speaks?|speaking)\b""").find(lower)
            if (verb != null) {
                val start = lower.lastIndexOfAny(charArrayOf('.', '!', '?'), verb.range.first) + 1
                val end = lower.indexOfAny(charArrayOf('.', '!', '?'), verb.range.last).let { if (it < 0) lower.length else it }
                val talks = if (Regex("""\b(?:he|she|it|they)\s+${verb.value}\b""").containsMatchIn(lower.substring(start, end))) {
                    // "it tells its mother", "The bear is friendly, she says": ownSentences gave this line to the
                    // pronoun's person; anyone named in it is only talked to or about.
                    !Regex("""\b${Regex.escape(word)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower.substring(start, end))
                } else {
                    // The speaker is the being named nearest before the verb ("says the fox": first after it), by word,
                    // so a boy and a girl on one body template are told apart; "to the boy" is a listener.
                    val named = templatesWithLessons().filter { it.shape in talkers }
                        .flatMap { t -> t.regex.findAll(text).map { it.value to it.range.first }.toList() }
                        .filter { (_, at) -> !objectBefore.containsMatchIn(text.substring(0, at)) }
                    val speaker = named.filter { it.second < verb.range.first }.maxByOrNull { it.second } ?: named.minByOrNull { it.second }
                    speaker != null && singular(speaker.first.lowercase()) == singular(word.lowercase())
                }
                return if (talks) {
                    val words = Regex("\"([^\"]+)\"|\u201c([^\u201d]+)\u201d").findAll(text).joinToString(" ") { (it.groupValues[1] + " " + it.groupValues[2]).trim() }
                    listOf(AnimationSceneCardAction("converse", 0.0f, 1.0f, fromX = startX, fromY = restY, toX = startX, toY = restY, speech = words.ifBlank { null }))
                } else {
                    listOf(AnimationSceneCardAction("stop_and_hold", 0.0f, 1.0f, fromX = startX, fromY = restY, toX = startX, toY = restY))
                }
            }
        }
        // Dancers dance where they stand; "dances to the tree" walks there first.
        if (tmpl.shape in talkers && Regex("""\b(dance|dances|dancing|twirls?|twirling)\b""").containsMatchIn(lower)) {
            if (toProp == null) return listOf(AnimationSceneCardAction("dance", 0.0f, 1.0f, fromX = startX, fromY = restY, toX = startX, toY = restY))
            val stopX = SpatialLayoutSolver.resolve(tmpl.shape, tmpl.defaultWidth, tmpl.defaultHeight, toProp, SpatialRelation.BESIDE, groundY).x
            return listOf(
                AnimationSceneCardAction("walk", 0.0f, 0.40f, fromX = startX, fromY = restY, toX = stopX, toY = restY),
                AnimationSceneCardAction("dance", 0.40f, 1.0f, fromX = stopX, fromY = restY, toX = stopX, toY = restY),
            )
        }
        // Test C pattern: human walks toward target, stops, and waves. With no walking words it waves where it stands.
        if (tmpl.shape == AnimationSceneCardShape.HUMAN &&
            Regex("""\b(wave|waves|waving)\b""").containsMatchIn(lower)
        ) {
            if (toProp == null && !travelWords.containsMatchIn(lower)) {
                return listOf(AnimationSceneCardAction("wave", 0.0f, 1.0f, fromX = startX, fromY = restY, toX = startX, toY = restY))
            }
            val stopX = if (toProp != null) {
                SpatialLayoutSolver.resolve(tmpl.shape, tmpl.defaultWidth, tmpl.defaultHeight, toProp, SpatialRelation.BESIDE, groundY).x
            } else 0.65f
            return listOf(
                AnimationSceneCardAction("walk", 0.0f, 0.58f, fromX = startX, fromY = restY, toX = stopX, toY = restY),
                AnimationSceneCardAction("stop_and_hold", 0.58f, 0.66f),
                AnimationSceneCardAction("wave", 0.66f, 1.0f, fromX = stopX, fromY = restY, toX = stopX, toY = restY),
            )
        }
        // Test D / general travel to prop and stop beside it.
        val motionConstraints = ActionSemanticsRegistry.extractScriptMotionConstraints(text)
        val known = Regex("""\b(chase|chases|chasing|pursue|follows?|run|runs|running|sprint|sprints|gallops?|galloping|trots?|trotting|jogs?|jogging|walk|walks|walking|stroll|slide|slides|sliding|glide|roll|rolls|rolling|swim|swims|swimming|jump|jumps|hop|hops)\b""").containsMatchIn(lower)
        val destX = if (motionConstraints.forbidHorizontalMovement) {
            startX
        } else if (toProp == null && !known && motionConstraints.explicitHorizontalDirection == 0 && !travelWords.containsMatchIn(lower)) {
            // "The chef cooks", "they dance", "she looks at the atom": no travel words, so no sliding across the scene.
            startX
        } else if (toProp != null) {
            SpatialLayoutSolver.resolve(tmpl.shape, tmpl.defaultWidth, tmpl.defaultHeight, toProp, SpatialRelation.BESIDE, groundY).x
        } else if (goalX != null) {
            goalX
        } else inFrame(if (motionConstraints.explicitHorizontalDirection < 0) 0.20f else 0.78f, tmpl.defaultWidth)
        val verb = when {
            Regex("""\b(chase|chases|chasing|pursue|follows?)\b""").containsMatchIn(lower) -> "chase"
            // Fliers that are not plain birds (eagle, phoenix, pegasus, fairy, dragon, superhero) take off, beat their wings and land.
            Regex("""\b(fly|flies|flying|flew|soars?|soaring|swoops?|flutters?|fluttering)\b""").containsMatchIn(lower) -> "fly"
            Regex("""\b(run|runs|running|sprint|sprints|gallops?|galloping|trots?|trotting|jogs?|jogging)\b""").containsMatchIn(lower) -> "run"
            Regex("""\b(walk|walks|walking|stroll)\b""").containsMatchIn(lower) -> "walk"
            Regex("""\b(slide|slides|sliding|glide)\b""").containsMatchIn(lower) -> "slide"
            Regex("""\b(roll|rolls|rolling)\b""").containsMatchIn(lower) -> "roll"
            Regex("""\b(swim|swims|swimming)\b""").containsMatchIn(lower) -> "swim"
            Regex("""\b(jump|jumps|hop|hops)\b""").containsMatchIn(lower) -> "jump"
            else -> "move"
        }
        val stops = Regex("""\b(stops?|halts?|rests?|settles?)\b""").containsMatchIn(lower)
        return if (stops) {
            listOf(
                AnimationSceneCardAction(verb, 0.0f, 0.78f, fromX = startX, fromY = restY, toX = destX, toY = restY),
                AnimationSceneCardAction("stop_and_hold", 0.78f, 1.0f),
            )
        } else {
            listOf(AnimationSceneCardAction(verb, 0.0f, 1.0f, fromX = startX, fromY = restY, toX = destX, toY = restY))
        }
    }

    private val goVerb = Regex("""\b(walks?|walked|runs?|ran|flies|fly|flew|goes|go|went|comes?|came|hurries|rushes|races|hops?|jumps?|leaps?|swims?|crawls?|gallops?|trots?|moves?|wanders?|marches|dashes|sprints?|skips?|returns?|rides?|drives?|sails?)\b""", RegexOption.IGNORE_CASE)

    /** True when a sentence of [t] travels to [word] ("runs to his mother", "flies toward the girl"). */
    private fun goesTo(word: String, t: String) = sentencePattern.findAll(t).any { s ->
        goVerb.containsMatchIn(s.value) &&
            Regex("""\b(?:to|toward|towards)\s+(?:a\s+|an\s+|the\s+|his\s+|her\s+|its\s+|their\s+)?${Regex.escape(word)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(s.value)
    }

    /** Words that say something goes somewhere, for verbs the parser has no motion for ("the boat sails", "flies home"). */
    private val travelWords = Regex("""\b(move|moves|moving|go|goes|going|went|come|comes|coming|came|travels?|crosses|across|toward|towards|drives?|driving|sails?|sailing|rides?|riding|races|racing|speeds|hurries|rushes|wanders?|crawls?|climbs?|flutters?|floats?|drifts?|fly|flies|flying|flew|soars?|swoops?|glides?|marches|enters?|returns?)\b""", RegexOption.IGNORE_CASE)
    private val motionVerb = Regex("""\b(walk|walks|walked|run|runs|ran|chase|chases|jump|jumps|jumped|hop|hops|leap|leaps|swim|swims|fly|flies|flew|slide|slides|roll|rolls|move|moves|goes|go|enters?|climbs?|crawls?|dances?|waves?|stops?)\b""", RegexOption.IGNORE_CASE)
    private val speechVerb = Regex("""\b(says?|said|asks?|asked|shouts?|shouted|replies|replied|whispers?|whispered|tells?|told|talks?|speaks?)\b""", RegexOption.IGNORE_CASE)
    private val sentencePattern = Regex("""[^.!?\n]+[.!?]?""")
    /** "The bear is friendly, she says." / "\"Run!\" he shouts.": the words before belong to the pronoun's person. */
    private val speechAttribution = Regex("""[,"\u201d]\s*(?:he|she|they)\s+(?:says?|said|asks?|asked|replies|replied|whispers?|whispered|shouts?|shouted)\b""", RegexOption.IGNORE_CASE)
    private val pronounStart = Regex("""^\s*(?:(?:then|and|later|next|so|now|suddenly|soon)\s*,?\s*)?(?:he|she|it|they)\b""", RegexOption.IGNORE_CASE)
    /** Words right before a mention that make it the object of someone else's action ("sees a blue bird", "to the dog"). */
    private val objectBefore = Regex("""\b(?:to|at|toward|towards|with|over|near|behind|beside|into|onto|from|sees?|saw|spots?|watch(?:es)?|finds?|found|meets?|greets?|hugs?|pets?|feeds?|helps?|calls?|hears?|throws?|gives?|tells?|told|asks?|asked|answers?|answered|thanks?|thanked)\s+(?:(?:a|an|the|his|her|its|their|some)\s+)?(?:[a-z]+\s+)?$""", RegexOption.IGNORE_CASE)

    /**
     * The sentences [word] does something in: it is named outside an object phrase, or the sentence opens with a
     * pronoun and [word] was the last actor. Empty when [word] is only ever the object (it then stands still).
     * A thing that is not one of [beings] (apple, book, wand) acts only as the sentence's subject: "she reads a book"
     * never moves the book.
     */
    internal fun ownSentences(text: String, word: String, actorWords: List<String>, beings: Collection<String> = actorWords): String {
        var last: String? = null
        val out = mutableListOf<String>()
        sentencePattern.findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.forEach { sentence ->
            val doers = actorWords.filter { w ->
                Regex("""\b${Regex.escape(w)}\b""", RegexOption.IGNORE_CASE).findAll(sentence).any { m ->
                    val before = sentence.substring(0, m.range.first)
                    !objectBefore.containsMatchIn(before) && (w in beings || !Regex(
                        """\b(?:he|she|it|they|we|i|you|${actorWords.filter { it != w }.joinToString("|") { Regex.escape(it) }.ifEmpty { "\u0000" }})\b""",
                        RegexOption.IGNORE_CASE,
                    ).containsMatchIn(before))
                }
            }.sortedBy { w -> Regex("""\b${Regex.escape(w)}\b""", RegexOption.IGNORE_CASE).find(sentence)!!.range.first }
            val attributed = speechAttribution.containsMatchIn(sentence)
            val owners = if (attributed || doers.isEmpty() && pronounStart.containsMatchIn(sentence)) listOfNotNull(last) else doers
            if (owners.any { it.equals(word, ignoreCase = true) }) out += sentence
            if (!attributed) doers.firstOrNull()?.let { last = it }
        }
        return out.joinToString(" ")
    }

    private fun restYFor(shape: AnimationSceneCardShape, height: Float, groundY: Float): Float {
        val bottom = SubjectConstructorRegistry.bottomLocalYFor(shape)
        return (groundY - (bottom - 0.5f) * height).coerceIn(0.14f, 0.90f)
    }

    private fun matchColorNearEnd(text: String): ColorRole? {
        var bestIdx = -1
        var bestRole: ColorRole? = null
        colorRules.forEach { (regex, role) ->
            regex.findAll(text).forEach { m ->
                if (m.range.first > bestIdx) {
                    bestIdx = m.range.first
                    bestRole = role
                }
            }
        }
        return bestRole
    }

    private fun extractBounceCount(text: String): Int? {
        val token = bounceCountPattern.find(text)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        return when (token) {
            "once", "one" -> 1
            "twice", "two" -> 2
            "three" -> 3
            "four" -> 4
            else -> token.toIntOrNull()?.coerceIn(1, 4)
        }
    }

    /** Quoted speech takes about 2.5 words a second, plus half a second of breathing room. */
    private fun spokenSeconds(script: String): Float {
        val words = Regex("\"([^\"]+)\"|\u201c([^\u201d]+)\u201d").findAll(script)
            .sumOf { (it.groupValues[1] + " " + it.groupValues[2]).trim().split(Regex("\\s+")).size }
        return if (words == 0) 0f else words / 2.5f + 0.5f
    }

    private fun extractDuration(script: String, fps: Int, defaultDurationSec: Float): Float? {
        val explicitSec = durationSecPattern.find(script)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val explicitFrames = durationFramePattern.find(script)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val candidate = when {
            explicitSec != null -> explicitSec
            explicitFrames != null -> explicitFrames.toFloat() / fps.toFloat()
            else -> maxOf(defaultDurationSec, spokenSeconds(script))
        }
        return candidate.takeIf { it.isFinite() && it in 0.5f..30f }
    }
}
