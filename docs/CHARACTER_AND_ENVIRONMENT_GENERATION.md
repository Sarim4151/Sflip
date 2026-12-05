# Sflip — Original Character & Layered Environment Generation (Phase B)

**Last updated:** 2026-12-05  
**Modules:**
- `app/src/main/java/com/sarim/frameoverlay/generation/CharacterIdentityLibrary.kt`
- `app/src/main/java/com/sarim/frameoverlay/generation/EnvironmentAndPropLibrary.kt`

---

## 1. Original Character Creation & Consistency Architecture

Sflip does **not** rely on text-only re-prompting to keep a character recognizable across shots and frames.

1. **Structured `CharacterDesignSpec`:** Captures species (open string, never human-only), age range, art style, body proportions, hair, facial features, clothing, personality, target expressions, intended actions, signature accessories, and `continuityLocks`.
2. **Canonical Front Reference Sheet First (`CharacterSheetKind.FRONT_VIEW`):** Generated first, stored atomically inside `filesDir/animation-assets/characters/<charId>/`, and analyzed by `CharacterPaletteExtractor` to measure real dominant color swatches (`CharacterPaletteSwatch`).
3. **Reference-Conditioned Subsequent Sheets:** `THREE_QUARTER_VIEW`, `SIDE_VIEW`, optional `BACK_VIEW`, `EXPRESSION_SHEET`, `MOUTH_SHAPE_SHEET`, and `POSE_REFERENCE` all receive the verified `FRONT_VIEW` raster bytes as an `ArtworkReferenceImage` alongside the measured palette swatches.
4. **Per-Sheet Checkpoints & Targeted Regeneration:** `CharacterIdentityStore` writes atomic `identity.json` checkpoints after every generated sheet. `CharacterCreationPipeline.regenerateSheet(...)` replaces only the selected sheet while preserving all other sheets and SHA-256 provenance.
5. **Production Plan Bridge:** `CharacterIdentityRecord.toAnimationSubjectPlan()` and `toAnimationAssetPlans()` convert stored character kits directly into `AnimationSubjectPlan` (`approvedModelSheetAssetIds`, `continuityLocks`) and `AnimationAssetPlan` (`referenceOnly = true`, `sha256`, `aiDisclosure`).
6. **Human Review Separation:** Every generated asset defaults to `approvedByHuman = false`.

---

## 2. Layered Environment & Prop Architecture

Sflip separates environments into depth and animation layers rather than treating a background as one static image to pan/zoom:

- **`EnvironmentLayerRole`:** `SKY`, `DISTANT_SCENERY`, `MOUNTAINS`, `BUILDINGS`, `TREES_FOLIAGE`, `GROUND`, `PROPS`, `FOREGROUND_ELEMENTS`, `LIGHTING_ATMOSPHERE`.
- **`EnvironmentMotionType`:** `STATIC`, `WIND_SWAY`, `WATER_FLOW`, `SMOKE_DRIFT`, `FIRE_FLICKER`, `CLOUD_DRIFT`, `LIGHT_PULSE`, `PARTICLE_FLOAT`.
- **Style-Anchor Conditioning:** `EnvironmentCreationPipeline` generates the establishing base layer (`order` minimum, typically `SKY`) first and passes it as an `ArtworkReferenceImage` to all subsequent layers and `PropSpec` assets so lighting mood, time of day, and color direction remain coherent.
- **Persistent Reusable Library:** `EnvironmentLibraryStore` persists `environment.json` + raster layers/props under `filesDir/animation-assets/environments/<envId>/` and converts kits into `AnimationLayerPlan` and `AnimationAssetPlan` entries.

---

## 3. Verification Boundary
- **CI Robolectric tests (`CharacterAndEnvironmentPhaseBTest`):** Verify reference-image attachment on all post-front sheets, dominant palette extraction from real pixels, atomic save/reload, SHA-256 verification, single-sheet regeneration, and style-anchored layered environment/prop generation.
- **Not yet verified:** Live cloud visual consistency across real generative models (requires user API key + human visual review) and physical CMF Phone 1 validation.
