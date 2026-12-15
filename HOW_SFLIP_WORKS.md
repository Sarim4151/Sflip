# How Sflip works (read this first)

This file is the single guide for people and AI agents. **Every change or fix must update it in the same commit**
(what changed, where the code is, how to use it). Facts here are checked against the code; when a feature is
only tested in CI/Robolectric and not on the phone, it says **UNVERIFIED**.

Rules from the owner live in `CLAUDE.md` (branch, no FlipaClip, no cloud art, audio policy, reply style).

**New here? Follow `docs/SETUP_STEP_BY_STEP.md` first** (install, first animation, laptop painter, optional models, troubleshooting, all links).

---

## 1. What happens when you press Start

```
Story text
  -> plan  (built-in parser for short single-scene stories, else the on-phone Qwen model)
  -> style (Cinematic Gouache or Whimsical Storybook Cartoon, chosen on the start screen)
  -> compile frames (NativeScriptDrawingCompiler: bodies, joints, poses per frame)
  -> verify (GeneratedAnimationVerifier: things that should move do move)
  -> paint (optional painter: laptop over Wi-Fi, or the phone model) backdrop + characters
  -> import into the native editor as editable layers and raster cels (KinetiFrameProjectImporter)
  -> NativeEditorActivity: edit, play, save
```

| Step | Code |
|---|---|
| Start button, whole pipeline | `app/src/main/java/com/sarim/frameoverlay/MainActivity.kt` |
| Built-in story parser (words -> characters, actions, timing) | `parser/DeterministicSceneCardFallback.kt` |
| Several scenes in one story | `parser/MultiSceneStoryPlanner.kt` |
| Bodies (human, animal, robot, dragon, atom, cell...) | `parser/SubjectConstructorRegistry.kt` |
| Motions (walk, run, jump, fly, wave, talk...) | `parser/MotionGeneratorRegistry.kt`, `parser/ArticulatedPoseLibrary.kt` |
| Style rules (eyes, palette, line) | `generation/SflipStyle.kt`, `parser/StyleProfiles.kt` |
| Painting look of every fill | `parser/GouachePaint.kt` |
| Painter (laptop / phone) | `generation/StoryBackdropPainter.kt`, `generation/LaptopPainter.kt`, `tools/sflip_painter_server.py` |
| Learning unknown words | `parser/WordLessons.kt` |
| Import to editable cels | `parser/KinetiFrameProjectImporter.kt` |

All paths above are under `app/src/main/java/com/sarim/frameoverlay/` unless they start with `tools/`.

---

## 2. How to write a story (script format)

Plain English. Several scenes are fine: start each with "Scene 1:", "Scene 2:", "Cut to:", "Meanwhile",
"Later", "Next scene", "Fade to", "The next day/morning" or "That night", or leave a blank line between scenes.
A marker works at the start of a line or right after a sentence ends ("A dog walks to the park. Cut to: The dog
plays."); the same word inside a sentence ("he comes back later") is not a marker. Each scene is built on its own and
the scenes play back to back. A scene that starts with he/she/it/they means the first being of the scene
before it. A character that comes back keeps the colours it had when first seen.

```
[Who] [does what] [where / to what] [for how long].
[Who] says "[words]" to [whom].
```

Examples that work with the built-in parser (no model needed):

```
A girl walks to a tree and waves.
A superhero runs to the right for 3 seconds.
A scientist says "What if the Sun vanished?" to a boy.
An atom spins in the dark.
A virus moves to the right.
Saturn moves to the right.
A rocket and a spaceship fly up.
A bear picks up a ball.

Scene 1: A red fox walks to a tree.
Scene 2: It jumps over a rock.
Cut to: A girl says "Hello fox!" to a fox.
```

Rules the parser follows:
- **Characters** get a stable ID and are named by your word ("Bear", "Superhero", "Scientist").
- **Colours** bind to their own noun: "a red cape and a blue ball".
- **Time**: "for 3 seconds" or "for 48 frames" sets the length. Without it, quoted speech sets it
  (2.5 words per second + 0.5 s); otherwise the default length is used.
- **Talking**: says / asks / shouts / replies / whispers / tells / talks / speaks. The speaker is the nearest
  person or animal named before the verb ("says the fox": the first one after it), told apart by their own
  word, so a boy and a girl (one body type) can each be the speaker; only that one's mouth moves; the
  listener stands still. "to the boy", "tells its mother", "asks the girl" = the one spoken to.
  A pronoun before the verb ("Then it tells its mother.", "The bear is friendly, she says.",
  "\"Run!\" he shouts.") means the pronoun's person talks (the being of the sentence before); anyone named
  in that line is only talked to or about.
- **Every being** (people, animals, creatures, robots) has round eyes, blinks about every 3 s, and is named by
- **Feelings on faces** (people and animals): words like cries/sad, angry, scared, happy/smiles colour the nearest being named before them (else the first). Sad = brows slant up inside + frown; angry = brows slant down inside; scared = wide eyes + open mouth; happy = smile. Other beings keep a neutral face. Two people of the same word family (boy + girl) share one drawing, so name them differently (boy + teacher).
- **Groups**: "two/three/four/five/six/several/many birds" or "a flock/herd/group/crowd/pack of cows" draws that many copies of the being ("Bird", "Bird 2"…), spread side to side and a little up and down, all doing the same action. Beings only; several/many/flock = 4.
- **Camera shake**: "The camera shakes" gives a small quick jitter (about 25 sideways and 18 up-down wobbles per shot). **Clouds** named in a story drift slowly across the sky by default.
- **Hand-drawn wobble**: every long outline of a character or prop gets a slow, tiny waver (`handDrawn` in `NativeScriptDrawingCompiler`), so no edge is a perfect curve or ruler line. It depends only on the part name, so held cels stay identical. Still shapes, not paint: the painted look needs the laptop painter.
- **Scene fades**: a "Fade to" line between scenes makes the scene before it go to black over its last 8 frames and the next scene come back over its first 8. Drawn as an editable top layer "Fade to black" (one black cel per fade frame, see-through by amount). Shape path only: with laptop frame-by-frame painting the fade is not drawn yet.
- **Character look lock (laptop)**: start the painter with `--ip-adapter <folder of h94/IP-Adapter>`. Every painted frame of one story carries the same look key; the laptop keeps the story's first painted frame as the character sheet and steers every later frame toward it (IP-Adapter weight 0.6), so faces and clothes stay the same. Without the flag it is reported as off on "Save and test laptop". A resumed Start uses the first newly painted frame as the look. Self-tested here with the dry-run painter over HTTP; the real IP-Adapter run is UNVERIFIED (no GPU here).
- **Quality checks before import** (`GeneratedAnimationVerifier`, run on every Start): `continuity_colours_steady` (no part of any character or prop changes colour between frames — stops Start), `background_steady` (each scene's own backdrop stays one drawing, no flicker — stops Start; drifting clouds and swaying props live on other layers and are allowed to move), `continuity_parts_kept` (no character loses a body part mid-shot — reported as a warning). Shown in the Start diagnostics with the frame and part named.
- **Tail follow-through**: when a walking/running being stops, its tail swings past rest and settles like a spring (`TAIL_STIFFNESS`, `TAIL_DAMPING` in `MotionGeneratorRegistry`), instead of snapping still. Snake tails and octopus tentacles use the same joint.
- **Own bodies**: elephant (pillar legs, big ear, curling trunk, tusk), snake/serpent/cobra/python/worm/eel (S-curved tube, tongue; back half wiggles on the tail joint), octopus/squid (round head, four wavy tentacles). Before, these borrowed the horse and fish bodies.
- **"Across" with no side** ("A fish moves across the grass."): travels left to right instead of standing still (fix in `AnimationSceneCardScriptNormalizer`).
- **Time of day** (built-in parser): night/midnight/moonlit/starry = dark sky, moon, stars, no clouds; sunset/sunrise/dawn/dusk/evening = orange sky and a low sun sinking behind the far hills. Checked by rendering frames here (shape path).
- **Beach, desert, snow** (built-in parser): beach/desert/sand/dunes/shore = sand ground; snowy/arctic/tundra/winter/icy = white ground; no green hedge or grass tufts there; beaches get a strip of sea on the horizon. Checked by rendering here.
- **Tail wag**: a happy animal, or one that "wags its tail", wags about 3 beats a second whenever its tail is held (standing, sitting); a stride-swung tail is left alone (`MotionGeneratorRegistry.withTailWag`).
- **Eye contact**: people have a `gaze` joint (child of `eyes`) carrying the pupils; in a shot with another person or animal, the pupils turn toward the nearest one (`MotionGeneratorRegistry.withGaze`).
- **Own looks per person** (`SubjectConstructorRegistry.lookText`): hair and clothes read only the person's own words (name plus the phrase around it, e.g. "old wizard", "girl in a red cape"), so in "A boy talks to a girl" the boy no longer gets long hair; people split from one sentence get different clothes colours (red, green, orange); animals keep their natural colour.
- **Mouth shapes from the words** (`MotionGeneratorRegistry.mouthShapes`): when a speaker has quoted words, the mouth follows the letters (no audio): shut on m/b/p and pauses, nearly shut on f/v, wide on a/e/i/y, round and narrower on o/u/w, half open on other sounds; eased between shapes and shut after the line. No quotes = the old steady flap.
- **Laptop speed and style** (`tools/sflip_painter_server.py --lcm-lora`, `--style-lora file:weight`): LCM-LoRA paints in 4-8 steps; a SD 1.5 style LoRA sets the painted look; shown on "Save and test laptop" as `speed:` and `style:`. See `docs/painting-model-setup.md`. UNVERIFIED on the GPU.
- **Hair and ear follow-through**: long hair (`hair` joint), dog flop ears (`flop_ear`) and rabbit/cat/fox ears (`ears`) lag behind the body on starts, overshoot on stops and bounce on jumps (spring, like the cape and tail).
- **Opening shot**: with no camera words and no feeling, the first shot starts 10% close and eases out to the full scene in the first quarter, then holds (never wider than the picture). "Fixed camera" turns it off. Jumps already crouch (anticipation), stretch in the air and squash on landing.
- **Richer backdrops**: "mountain/valley/peaks" add a far range with snow caps; "meadow/garden/park/field/flowers" add 7 small flowers in the grass; kitchen (counter), bedroom (bed), classroom (blackboard) and library (bookshelf) get a furniture piece.
- **Story-world backdrops** (built-in parser, far scenery on the hills): "rainbow"/"Bifrost" = six painted bands behind the hills; "Olympus" = mountains with snow caps and a white temple on the hills (also Greece, Greek, Athens, Acropolis, Parthenon, Sparta, agora); "Asgard"/"Valhalla" = a golden hall; Egypt, pharaoh, Nile, sphinx, pyramid, Sahara = two far pyramids and sand ground; "kingdom" = a far castle (not when the story has its own castle or palace); village/town/hamlet = three far houses; "labyrinth" = stone walls with a dark way in, "maze" = hedge walls; "ruins" = broken column stumps; underworld/Tartarus/Styx/Duat/Helheim = dark sky, jagged rock spires instead of green hills, stone ground, glowing embers, no clouds or grass.
- **Landmarks** (story props named castle, palace, fortress, fort, citadel, temple, museum, Parthenon, pyramid(s), tower, city, skyscraper, bridge): each has its own shape instead of a house: castle = two towers with red cone roofs, battlements, gate and flag (a palace gets gold roofs); temple = white marble steps, columns and pediment; pyramid = sunlit and shaded sandstone faces (two for "pyramids"); tower = a tall body with a red cone roof, a window and a door; city = five-block skyline with lit windows; bridge = arched deck with a railing. Matched on the prop's name only ("a house near the bridge" stays a house).
- **True sizes** (built-in parser, `DeterministicSceneCardFallback.trueSizes`): every being and thing in a shot is drawn from its real height in metres (`realHeights`, matched on the story's word: mouse 0.07, cat 0.33, dog 0.65, child 1.3, adult 1.75, horse 2.3, elephant 3.2, giraffe 5.2, giant 5, dragon 4, house 7, castle 25...). The tallest being keeps a readable size (never smaller than its usual drawing, at most half the picture height); everything else follows at the same scale, so a man is half an elephant, a fairy is a speck beside a girl and a giant towers over a boy. Tiny things stay visible (4.5% of the picture); buildings, trees and big vehicles are capped at 62% of the height and 72% of the width. Size words scale the real height: "giant/huge/enormous" x3 (at least person-sized), "big/large" x1.3, "small" x0.75, "tiny" x0.35, "baby elephant" x0.4 ("giant panda/tortoise/squid" are kinds, not sizes); "fairy godmother" is person-sized. A being alone keeps its usual size. Feet stay on the ground line; every being starts inside the frame and steps right past anyone already standing there, so a small one never starts hidden in a big one. A being that others walk, run or fly to and that does nothing itself, or only sits, sleeps, stands or watches, waits on the right, and the mover stops just beside it ("A man walks to an elephant", "A lion sleeps under a tree. A mouse runs to the lion.").
- **Brush direction**: gouache streaks run along tall shapes, across wide ones and diagonally on the rest (per shape, so held frames stay identical).
- **Painted-frame flicker check**: while importing painted frames, a jump in the whole picture between neighbouring frames of one scene is counted and logged (`painted_flicker_check` in diagnostics). Logged only, not repaired.
- **Dragon wings**: a dragon's two wings hang on one `wings` joint and beat together while it travels (flies); other animals are unchanged.
- **Fliers**: "flies / soars / swoops / flutters" makes any being that is not a plain bird (eagle, owl, phoenix, pegasus, griffin, fairy, dragon, superhero) take off in an arc, beat whatever wings it has (`wings`, `left_wing`/`right_wing`) and land (`fly` action). Before, they glided with still wings.
- **Water shimmer**: pond, lake, river and puddle ripples sit on a `ripples` joint that drifts and stretches slowly every frame.
- **Gallop**: four-legged animals that run or chase gallop (both front legs reach together, both hind legs push together); walking keeps the diagonal gait.
- **Rain and storms**: rain/storm/thunder/cloudy/overcast words give a grey sky and three banks of dark low clouds.
- **Rooms**: kitchen, bedroom, classroom, office, library and hall stories are indoors (wall and floor), using one shared room-word list (`AnimationSceneCardPlanAssembler.indoorWords`).
- **Whose verb is it** (built-in parser): each being reads only its own sentences (`ownSentences`). A sentence opening with he/she/it/they belongs to the last being that did something; a being named only as the object ("sees a bird", "to the dog") does not own that sentence. A being with no sentence of its own stands still. "Chases" keeps both beings moving. A thing that is not a being or a vehicle (apple, book, wand, stick) acts only as the sentence's subject: "she reads a book", "a girl reaches up for an apple" and "a wizard waves his wand" leave the thing where it is (it stays a pick-up target); "a ball rolls off the table" still rolls.
- **Dance** (`MotionKind.DANCE`): "dances/dancing/twirls" makes people and animals dance on the spot at 120 bpm: a bounce on every beat with a squash on landing, hips and a small side step swinging every two beats, arms up and pumping in turn, knees lifting, tails swishing. "Dances to the tree" walks there first. Checked by tests and plan values; not watched on a phone (UNVERIFIED).
- **Who travels** (built-in parser): walk/run/gallop/trot/jog/slide/roll/swim/jump/chase verbs, a destination prop, a side (left/right) or travel words (goes, comes, flies, sails, drives, rides, across, toward…) move a being across the scene. Any other verb (dance, cook, write, read, look at, scare) keeps it where it stands; a wave with no walking words waves on the spot. A single character with a travel verb and no side ("A dog walks to the park.", "A girl walks home.") goes left to right instead of walking on the spot. "Gallops", "trots" and "jogs" are runs. "The sun rises" climbs from the land (orange sky); "the sun sets" / "the moon sinks" goes down.
- **Steps in order** (built-in parser): when a being has two or more sentences with motion verbs ("A fox runs to the tree. Then it jumps over the rock."), each sentence becomes one step in story order, splitting the shot evenly; each step starts where the last one ended. "Then it stops." becomes a hold. Talking stories keep the single talk action.
- **Auto camera** (built-in parser): a shot with a feeling word (sad, angry, scared, happy, surprised) and no camera words gets a slow push-in (`zoom in`); camera words in the story always win.
- **Auto-repair** (`GeneratedAnimationVerifier.repair`, runs before the checks on every Start): a part that changes colour gets its most-used colour in every frame; a scene backdrop that changes inside its scene is held to the scene's first backdrop drawing. Each repair is logged (`auto_repaired`) and shown in the Start status, never silent. Anything it cannot fix still stops Start. Scene backdrops never move with the camera (parallax 0), in multi-scene stories too (their backdrops are renamed `s2_scene_bg_1`…; before the fix they rode the opening zoom and every scene needed this repair, which froze the backdrop out of line with the characters).
- **Painted faces follow the script (laptop)**: the compiler writes, for every frame, what each being's face does (`AnimationProject.faceNotes`, from the pose: `jaw` open = "talking, mouth open", else "mouth closed"; `eyes` squeezed = "eyes closed, blinking"; the story's feeling = e.g. "sad face, brows raised in the middle, downturned mouth"). The frame prompt starts with these notes ("faces painted as: Girl: talking, mouth open, eyes open, sad face…"), so the laptop paints the eyes and mouth itself, matching the sketch underneath. Painted frames also get the scene fade. UNVERIFIED on the real painter (laptop away for service).
- **Two beings of one body**: "a boy and a girl", "a cat and a fox", "a boy ... a wizard" now give separate characters (each named by its word); the same word twice stays one character; generic words (person, child, creature…) never add a second one.
- **More words (~150)**: people roles (baby, dancer, firefighter, detective, pilot, giant, angel…), ghosts/zombies/vampires/goblins (monster body), elephants/rhinos/hippos (heavy four-legged body), apes/koalas/sloths, lizards/turtles/snails/crabs, snakes/octopus/jellyfish/crocodiles (sea-life body), ants/spiders/wasps, more birds, buildings (library, lighthouse, igloo, tent, windmill, pyramid, bridge…), volcano/cliff/cave/iceberg (hill body), cactus/mushrooms, bed/throne, pumpkins/eggs/coins/pizza, gifts/baskets/barrels/treasure chests, carts/sleds/tanks, submarines/rafts, drones/blimps, axes/shields/wands, maps/letters/scrolls, drums/piano/flute, clocks/radios, candles/lanterns, storms, blizzards. These use the closest existing body (an elephant is a heavy four-legged animal, a snake uses the sea-life body), so they read as stand-ins, not exact anatomy. Houses, hills and flowers are now named by the story word ("Lighthouse", "Volcano").
- **Model picker**: a mixed 4/8-bit and an INT8 `.litertlm` can both stay installed (separate slots by file name). Start picks the biggest one that fits free memory (model x1.5 + 400 MiB); if none fits it tries the smallest and reports the memory shortfall. UNVERIFIED on a phone.
- **Forest/woods/jungle/orchard/grove** draw a tree; outdoor scenes with no floor word get green grass ground (grey only for indoor, roads or "floor/ground" words).
  your word ("Fox", "Girl"). Animals can speak too (they gesture and nod; only people have a moving mouth).
- **Camera words** work on the built-in parser: one sentence per scene such as "The camera zooms in.",
  "Pan left.", "Camera follows the fox.", "Close-up on the girl.", "Wide shot of the valley." becomes the
  shot's camera move (zoom in/out, pan left/right, follow, close up, wide shot) and is not drawn. Only the camera
  words are taken out, so "Zoom in on the sleeping baby in the bedroom." still draws the baby and "The camera pans
  across a forest as a deer walks." still draws the deer; the move is read from the camera words only (a box that
  "slides left to right as the camera pans right" gives a right pan). The
  painted backdrop does not move with the camera; characters and props do. "Camera shakes" = steady (not built).
- **Goes to the Qwen model instead** (built-in parser steps aside): a scene over 800 characters, or any
  scene the built-in parser cannot build.
- **Refused words** (built-in parser stops, the word is noted as a miss): waterfall.
- **Vehicles and objects**: boat/ship/canoe/yacht (hull, sail or funnel), train/locomotive (boiler, cab, spinning
  wheels), bicycle/bike/motorcycle/scooter (spinning wheels), airplane/jet (wing, tail), helicopter (rotor that
  blurs), sword/dagger/blade/knife, axe, hammer, spear, wand (glowing tip), shield (heater shape with a boss),
  book/notebook/diary, guitar/violin/banjo, phone, computer/laptop/TV, bench (back planks, seat, legs). Each
  loose weapon is drawn as itself and named by its story word ("Axe", not "Sword"); bench/desk/counter/altar are
  named and walked to by their own word. Verbs sail, ride, cruise, steam, speed, drive and fly move them.

Longer or multi-scene stories: see `docs/SCRIPT_WRITING_GUIDE.md` (scene template for the model path).

---

## 3. What Sflip can draw (built-in word list)

Each word is drawn with the closest real body and named by the story's word. Full list: the `entityTemplates`
in `parser/DeterministicSceneCardFallback.kt`.

- **People** (full rig, knees, elbows, face, talking jaw, blinking eyes every ~3 s): boy, girl, man, woman, child, king, queen, wizard,
  witch, knight, doctor, nurse, teacher, astronaut, pirate, ninja, hero, **superhero, villain, scientist,
  professor, chemist, physicist, biologist, astronomer, inventor, engineer, researcher, sidekick, alien**...
  Heroes, kings, knights, wizards get a cape; wizards a hat and beard.
- **Robots**: robot, android, droid, cyborg (metal body, antenna).
- **Animals**: dogs, cats, big cats, bears, wolves, horses, cattle, deer, rabbits, rodents, birds, fowl, fish,
  sea life, insects, dragons, **monster, creature, beast, demon, yeti, bigfoot, dinosaur** (four-legged beast body).
- **Myth and legend** (the body of their kind plus what marks them out; same rigs, so every motion works):
  - pegasus / winged horse (feathered wings on a `wings` joint that beat in flight, mane), unicorn (gold horn,
    mane), centaur (horse body, person's upper body that turns at the waist, own mouth).
  - griffin / gryphon / hippogriff (lion body, white eagle head, gold beak, feathered wings), sphinx (lion body,
    person's face, gold headdress with a blue band), Cerberus / three-headed dog (two more dog heads).
  - phoenix / firebird (bird with a fire tail that flickers on a `flame` joint, flame crest), hydra (snake with
    two more necks and heads), kraken / leviathan / giant squid (octopus body), werewolf (wolf).
  - ghost, phantom, spectre, wraith, poltergeist: a floating sheet whose wavy hem ripples, stub arms that wave
    and dance, blinking eyes, talking mouth.
  - On the person rig: minotaur (horns, muzzle, brown skin), cyclops (one eye), Medusa / gorgon (seven snakes
    for hair that sway), genie / djinn (blue, smoke tail on a `flame` joint instead of legs), mermaid / merman
    (fish tail; the fin rides a `tail` joint), fairy / pixie / sprite (wings that beat in flight, pointed ears),
    elf, goblin, gremlin, imp (pointed ears; goblins green), dwarf, gnome, leprechaun (beard; gnomes a hat),
    zombie, ogre, troll (green), golem (stone grey), vampire, Dracula (pale, cape), witch, sorceress,
    enchantress (hat, cape), nymph, giant, titan (giants and titans are drawn bigger), the mummy (cream
    bandages, no hair). Kings, queens, princes, princesses, emperors, pharaohs get a gold crown.
  - Named figures (person rig): Zeus (white beard, crown, lightning that flickers on a `flame` joint),
    Poseidon (trident), Hades (dark robe, staff), Athena, Ares, Achilles (crested helmet, spear, shield), Apollo,
    Orpheus (lyre), Artemis (bow), Hermes (winged helmet, staff), Hephaestus and Thor (hammer; Thor a winged
    helmet and cape), Hercules (club), Perseus (sword, shield), Odysseus, Theseus, Jason, Tyr, Heimdall (sword),
    Prometheus (torch), Icarus and Daedalus (wings), Odin (eye patch, spear), Loki (gold horned helmet),
    valkyries (winged helmet, spear, shield), vikings (horned helmet, axe, shield, dark beard), Freya, Frigg,
    Pandora, Persephone, Hera, Aphrodite, Demeter, Dionysus, Atlas, goddess, demigod; Egyptian: Anubis (black
    jackal head), Horus and Ra (falcon head; Ra a red sun disc), Osiris (green skin, crown), Bastet and Sekhmet
    (cat ears), Thoth, pharaoh (gold and blue headdress), Cleopatra (crown). Gods wear long robes; a god's robe
    takes its colour (Zeus white, Poseidon sea blue, Hades dark, Loki green) unless the story names one.
  - Respect rule: bare "god"/"God", prophets, angels' wings and deities of living faiths are not drawn as
    special characters; Roman names that are planets (Mars, Venus, Jupiter...) stay planets; "Apollo 11" is a
    mission.
- **Things in hands**: "holds / carries / swings / raises / wields / waves / grips / brandishes / with a sword,
  dagger, axe, spear, lance, trident, sceptre, wand, hammer, shield, lyre, harp, torch, thunderbolt" puts it in
  the hand of the nearest person named before it in that sentence ("He raises his sword" = the last person
  named), drawn on the forearm so it swings with the arm (a shield on the other arm). It is then not drawn as a
  loose prop. With no person ("A sword lies on the ground") it stays a prop.
  - Words that only look mythical: "giant" before a thing is a size ("a giant tree" is a big tree, no giant);
    "fairy tale", "fairy lights", "fairy dust" are no fairy; "Mummy" with no "a/the" in front is a mother.
- **Science** (round painted body + accurate detail):
  - atom, hydrogen, oxygen, carbon, helium, nitrogen -> nucleus + three tilted electron orbits that spin
    (a `spin` joint, one turn every 2 s).
  - fire, flame, campfire, bonfire, torch -> logs + two flame tongues on a `flame` joint that flickers.
  - flask, beaker, test tube, potion, vial, bottle -> glass with coloured liquid.
  - DNA, gene, chromosome, double helix -> two strands with rungs on a `helix` joint that turns.
  - electron, proton, neutron, photon, quark, particle, ion, nucleus, neutrino -> small glowing particle.
  - molecule, crystal -> joined atoms.
  - cell, bacteria, microbe, amoeba, neuron, blood cell -> membrane + nucleus.
  - virus, germ, pathogen -> body with spikes.
  - planet, earth, mars, venus, jupiter, neptune, mercury, pluto, asteroid, comet, meteor -> planet.
  - saturn, uranus, ringed planet -> planet with ring. black hole, wormhole -> dark disc with glowing ring.
  - bubble, droplet, raindrop.
- **Vehicles**: car, truck, bus, rocket, **spaceship, spacecraft, UFO, satellite, space shuttle, probe**.
- **Places and props**: house, school, **castle, palace, tower, city, skyscraper, lab, museum, temple,
  hospital**, tree, flower, rock, cloud, sun, moon, hill/mountain, water (river, lake, sea), table, chair,
  sofa, door, window, ball, box.

  - explosion, blast, supernova, fireworks -> two-layer starburst that flickers; lightning, thunderbolt ->
    a sky bolt that flickers; microscope, telescope -> base, arm, stage, tube, eyepiece.

Not drawn yet: the
refused words above. With the laptop painter on, the painting can still show them in backdrops.

---

## 4. Styles

Start screen -> "Animation style":
- **Cinematic Gouache** (default): full gouache pigment texture, line = deep shade of each fill.
- **Whimsical Storybook Cartoon**: pastel colours, warm brown line, smoother surface, big shiny eyes.
Same story, cast and motion in both; only the look changes.

---

## 5. The painter (laptop or phone) and the laptop story reader

Setup steps: `docs/painting-model-setup.md`.

1. On the laptop: `python tools/sflip_painter_server.py` (Stable Diffusion 1.5 via diffusers, img2img).
   It prints the address and a pairing code. Optional story reader: install Ollama, `ollama pull gemma3:4b`.
2. In Sflip: enter the laptop address and code in the painter card. Phone-only painting needs the owner's
   converted model .zip (never in git).
3. On Start, Sflip asks the laptop to **read the story** (`/describe`, with the phone's list of drawable bodies):
   it returns the place and each character's look, closest body and usual real height (section 6: new words). The reader's instructions are in **`tools/sflip_story_reader_prompt.txt`**: edit that
   file to teach the laptop AI (science accuracy, superhero costumes, "What if" stories, myths painted as in
   old myths and classical art, never a film or comic version). No code change needed.
   **Myth looks without the reader** (`MythLexicon`): when the reader is off, each myth being in the cast
   is sent with its classic look, e.g. "Cerberus (huge three-headed black dog)", "Ra (man with a falcon head
   crowned with a sun disc)", and those frames get the negative prompt "comic book style, superhero movie
   costume, 3d game character"; myth places in the story come first in the backdrop prompt ("the underworld:
   dark misty cavern, black river, dim red glow", Olympus, Asgard, Egypt, labyrinth, Atlantis, kingdom).
   Living-religion figures are not in the list (same respect rule as the drawings).
4. Sflip paints **one backdrop per scene** (one per background layer, in story order; each scene's own
   text from the same split the multi-scene planner uses), then repaints only the pixels near the
   characters in each drawn frame, using that frame's scene words and the story's one seed.
5. Secondary motion: a cape hangs on its own `cape` joint and trails behind the body when it moves
   (eases out, settles back when still). "X stands / sleeps / lies in Y" now keeps X still (it used to walk). "X sits ..." puts a person
   or four-legged animal in a real sitting pose. "X reaches up / reaches for the apple" raises the front
   arm (up for sky, tree, fruit, shelf words; forward otherwise) over the first 40% of the shot.
   Weather: rain, "it is snowing" / snowflakes, "falling leaves" / "autumn leaves" make one effect layer
   that keeps falling for the whole shot.
   Timing: 24 frames per second by default. Moving characters get a new drawing every frame; still
   characters, props and backgrounds are drawn once and reused (held) on every frame. Painted frames:
   only moving characters take the laptop's new paint (`repaintMovingOnly`); still characters keep their
   first painting, and the spot a moving character left goes back to the backdrop.
   Repeated frames are painted once and held. Every painted picture is cached on the phone by sketch,
   prompt, seed and style (`ArtworkGenerationRouter`), so a Start that was cut off (laptop off, Wi-Fi lost)
   can be run again and asks the laptop only for the frames it has not painted. The story reader runs
   at temperature 0 with a fixed seed so the same story reads the same way and the cache still matches.
6. "Save and test laptop" shows the laptop's readiness from `/health`: painter, pose lock
   (`img2img only`, or `controlnet <name>` when started with `--controlnet <folder>`), and whether the
   Ollama story reader is on with its model pulled.
7. If the painter or reader fails, Start says so (no silent fallback). Laptop off during frame painting
   stops Start with "Painting a frame failed ... keep the laptop painter on".

Painting on the CMF Phone 1 and on the laptop GPU: **UNVERIFIED** (no device run yet).

---

## 6. Learning from mistakes (System 1, first slice)

`parser/WordLessons.kt`, saved atomically in the app's private `sflip_word_lessons.json`.
On the start screen: **"Teach Sflip new words"** card.
- A refused word is noted as a **miss** and listed on the card. A miss never changes any drawing.
- Teach: type the word and what it looks like ("helicopter" -> "rocket"), press **Teach**. The lesson is
  **experimental**; the word is now drawn with that body and named by the story's word.
- **Local AI word teacher** (laptop paired, built-in parser path): before planning, Start asks the laptop's
  story reader (Ollama) about the story; it answers, per character, the closest body from the phone's list
  (`DeterministicSceneCardFallback.bodyWords`, ~120 drawable words) and its usual real height. A plain story noun
  the parser cannot draw ("a manticore", "the Chimera"; not names like "Bob") becomes a lesson "manticore -> lion,
  2.1 m", so it is drawn with that body (the body builder sees the borrowed word: "mammoth like elephant" gets the
  trunk) at its true size, named by the story's word. Start shows "Laptop AI taught new words: ...". An AI lesson is
  written to the lessons file only after a story with it passes both checks (then it is verified and works without
  the laptop); a failed or cut-off story leaves no trace. A word the parser already knows, or a lesson already
  taught, is never changed by the AI. Phone model (Qwen) as teacher: not done.
- A lesson becomes **verified** only when a story that uses it passes both quality checks (geometry + pixels)
  on Start. Failed stories never promote anything.
- Every change is a numbered **version** with its source. **Undo last** rolls back; `rollback(v)` returns to any
  version (the rollback itself is logged).
- Not built yet: learning poses, timing or construction rules; shared knowledge base beyond words.

Reference asset sources and their licenses: `docs/REFERENCE_SOURCES.md` (nothing imported yet).

## 6b. Local AI models on the phone

- Script model: Qwen3.5-0.8B `.litertlm` (mixed 4/8-bit ~487 MB or INT8 ~965 MB), runtime LiteRT-LM 0.20.1
  (`app/build.gradle.kts`). File checks, load stages and failure types: `parser/LocalScriptBrain.kt`.
  It is text-only: it cannot look at images. One model slot; no automatic choice between several models yet.
- Memory rule: before loading, Sflip unloads the phone painting model and checks free RAM. It needs the
  model file 1.5 times over plus 400 MiB free (`LocalScriptBrain.memoryShortfall`); otherwise Start stops
  with "Not enough free memory ..." (failure type NOT_ENOUGH_MEMORY) and suggests the smaller model.
  Before phone painting, the warm script model is released. Only one big model is in RAM at a time.
- Painting model: SD 1.5 converted for MediaPipe (`generation/LocalPainterModel.kt`), or the laptop painter.
- Real inference on the CMF Phone 1: **UNVERIFIED**.

## 7. How to build, test and ship a change (for agents)

Run builds, tests and CI waits in the background and keep working while they run (owner rule).

1. Read `CLAUDE.md` and this file. Work on branch `feature/in-app-diagnostics` only. Never touch main,
   never force-push, never change workflows, signing or `gradle/sflip-audio-policy.gradle.kts`.
2. Make the smallest change. Add a test next to similar ones (e.g. `app/src/test/.../parser/ArticulatedRigLibraryTest.kt`).
3. Run `./gradlew verify` (or the Gradle 9.9.1 binary) and record the exact test count.
   Robolectric downloads Android jars at test time; the root `build.gradle.kts` points every module's
   tests (KinetiFrame's too) at Google's Maven Central mirror, because Maven Central rate-limits CI.
4. **Update this file and the progress list in `CLAUDE.md`** in the same commit.
5. Push, wait for GitHub Actions, report exact counts. Label claims VERIFIED / UNVERIFIED.

---

## 8. Known gaps (be honest)

- Painted characters and multi-scene painting: partial; the laptop repaints each drawn frame's sketch, but with no laptop only the backdrop is painted and characters are shapes.
- Camera: moves come from camera words, shake, and an automatic slow push-in on feelings. Sflip does not plan shots (wide opening, close-ups) by itself yet.
- Lip-sync: mouth shapes follow the letters of quoted speech (no audio, not real phonemes). Without quotes it is a steady flap. Every eyed being has a `jaw`, so animals talk too.
- Not done yet: painted look with no laptop, flicker repair (the check only logs), phone-side painter swap, character cut-out.
- Pose lock without `--controlnet` relies on img2img strength 0.55: limbs can drift. ControlNet, IP-Adapter, LCM-LoRA, style LoRA and the Ollama reader are untested on real hardware (UNVERIFIED).
- Phone run of the whole Start -> canvas -> playback: **UNVERIFIED**.
