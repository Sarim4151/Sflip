package com.sarim.frameoverlay.generation

/**
 * Classic looks for myth beings and places, put into painter prompts when the laptop story reader is off,
 * so "Cerberus" is painted as a three-headed dog and not a plain one. Looks follow old myths and classical
 * art, never a film or comic version. No living-religion figures (same respect rule as the drawings).
 */
object MythLexicon {
    private val looks = listOf(
        "pegasus" to "white horse with large feathered wings",
        "unicorns?" to "white horse with one spiral golden horn",
        "centaurs?" to "man's upper body on a brown horse's body",
        "griffins?|gryphons?" to "eagle head and wings on a golden lion body",
        "sphinx" to "lion body with a human head in an Egyptian headdress",
        "cerberus" to "huge three-headed black dog",
        "phoenix|firebirds?" to "fiery red-gold bird with flame tail feathers",
        "hydras?" to "many-headed green serpent",
        "krakens?" to "giant dark red sea octopus",
        "ghosts?" to "pale floating white spirit with dark eyes",
        "minotaurs?" to "bull-headed giant man",
        "cyclops|cyclopes" to "giant with one big eye in the middle of his forehead",
        "medusa|gorgons?" to "woman with live green snakes for hair",
        "genies?|djinn" to "blue genie with a smoky tail instead of legs",
        "mermaids?|mermen|merman" to "person with a green fish tail instead of legs",
        "fair(?:y|ies)|pixies?|sprites?" to "tiny person with shimmering insect wings",
        "elf|elves" to "slim person with pointed ears in green clothes",
        "goblins?|gremlins?|imps?" to "small green creature with pointed ears",
        "dwarfs?|dwarves" to "short stocky bearded miner with a helmet",
        "gnomes?" to "tiny bearded man in a tall red pointed hat",
        "trolls?" to "huge lumpy grey-green troll with a big nose",
        "ogres?" to "huge green ogre in rough clothes",
        "golems?" to "giant man made of cracked stone",
        "giants?|titans?" to "enormous giant person",
        "vampires?|dracula" to "pale person in a black high-collared cape",
        "zombies?" to "shambling person with green skin and torn clothes",
        "witch(?:es)?" to "witch in a pointed black hat and dark robes",
        "wizards?" to "old wizard with a long white beard, pointed hat and robe",
        "dragons?" to "large scaly dragon with bat wings and a long tail",
        "werewol(?:f|ves)" to "wolf-headed man covered in grey fur",
        "valkyries?" to "warrior woman in a winged helmet with spear and shield",
        "vikings?" to "Viking warrior with a horned helmet, round shield and axe",
        "zeus" to "grey-bearded king of the gods in white robes holding a lightning bolt",
        "poseidon" to "bearded sea king in blue-green robes with a trident",
        "hades" to "pale dark-bearded king of the underworld in black robes",
        "athena|athene" to "woman in a crested bronze helmet with a spear and round shield",
        "apollo" to "young golden-haired man in white robes with a lyre",
        "artemis" to "young huntress in a short tunic with a bow",
        "hermes" to "young messenger in a winged helmet and winged sandals",
        "ares" to "warrior in a crested bronze helmet and red cloak",
        "aphrodite" to "woman in pale pink robes with flowers in her hair",
        "hera" to "queen of the gods in white robes and a golden crown",
        "hephaestus" to "strong bearded blacksmith with a hammer",
        "persephone" to "young woman in a flowered spring dress",
        "dionysus" to "young man with a grape-vine wreath and a cup",
        "demeter" to "motherly woman holding sheaves of wheat",
        "hercules|heracles" to "muscular bearded hero in a lion skin with a wooden club",
        "perseus" to "young Greek hero with a sword and a bronze shield",
        "achilles" to "Greek warrior in a crested bronze helmet with a spear",
        "odysseus|ulysses" to "bearded Greek sailor-king with a sword",
        "theseus" to "young Greek hero with a sword",
        "icarus|daedalus" to "man with wings of feathers and wax",
        "prometheus" to "titan carrying a flaming torch",
        "pandora" to "young woman in a Greek dress holding a closed jar",
        "orpheus" to "young musician in a Greek tunic playing a lyre",
        "odin" to "one-eyed grey-bearded old king with a spear and a wide hat",
        "thor" to "red-bearded Viking warrior with a short-handled hammer",
        "loki" to "sly thin man in green with a horned gold helmet",
        "freyja?|frigg" to "Norse queen with braided golden hair",
        "anubis" to "man with a black jackal head in an Egyptian kilt",
        "horus" to "man with a falcon head in an Egyptian kilt",
        "ra" to "man with a falcon head crowned with a sun disc",
        "osiris" to "green-skinned Egyptian king wrapped in white, with a crook",
        "thoth" to "man with an ibis head holding a scroll",
        "bastet" to "woman with a black cat head",
        "sekhmet" to "woman with a lioness head",
        "pharaohs?" to "Egyptian king in a striped blue and gold headdress",
        "cleopatra" to "Egyptian queen with a black bob and gold jewellery",
    ).map { (words, look) -> Regex("""\b($words)\b""", RegexOption.IGNORE_CASE) to look }

    private val places = listOf(
        "olympus" to "Mount Olympus: white marble temples on snowy peaks above golden clouds",
        "underworld|tartarus|styx|netherworld|duat|helheim" to "the underworld: dark misty cavern, black river, dim red glow",
        "asgard|valhalla" to "Asgard: golden Norse hall on a high cliff",
        "egypt|egyptian|pharaohs?|pyramids?|nile|sphinx" to "ancient Egypt: sand desert, pyramids, palm trees",
        "labyrinth" to "torch-lit stone labyrinth corridors",
        "atlantis" to "sunken city of marble columns under blue water",
        "kingdoms?" to "fairy-tale kingdom with a stone castle on a green hill",
    ).map { (words, place) -> Regex("""\b($words)\b""", RegexOption.IGNORE_CASE) to place }

    /** Keeps the painter off film and comic versions; used only when a myth look is in the prompt. */
    const val NEGATIVE = "comic book style, superhero movie costume, 3d game character"

    /** The classic look for a cast name ("Zeus", "Pegasus"), or null for ordinary beings. */
    fun look(name: String): String? = looks.firstOrNull { it.first.containsMatchIn(name) }?.second

    /** Cast names with their myth look in brackets: "Pegasus (white horse with large feathered wings)". */
    fun withLooks(cast: List<String>): List<String> = cast.map { name -> look(name)?.let { "$name ($it)" } ?: name }

    /** Myth places the story names, painted the classic way; empty when there are none. */
    fun setting(text: String): String = places.filter { it.first.containsMatchIn(text) }.take(2).joinToString("; ") { it.second }
}
