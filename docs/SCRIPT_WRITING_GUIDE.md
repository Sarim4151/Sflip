# Writing Animation Scripts for Sflip

Write in ordinary language. **Do not write JSON or Kotlin field names.** Sflip's planner is responsible for converting the script into its internal scene, subject, drawing and motion structures.

## Include these details

1. **Scene and setting:** where the action happens, floor/ground or support surfaces, background elements, lighting and whether the camera moves.
2. **Every subject:** exact object/character/animal type, visible silhouette, colour, proportions, material, distinctive marks and starting position. Avoid relying on "it", "he", "she" or "they" when more than one subject is present.
3. **Action in chronological beats:** what moves, direction, speed, contact point, what it touches, reaction, anticipation, impact, follow-through, overlap and final pose.
4. **Timing:** scene duration in seconds or frames. If timing is flexible, use the app's default scene duration.
5. **Continuity:** repeat important identity details if the subject appears in later scenes. State what must not change.
6. **Camera:** fixed, pan, tilt, zoom, close-up, medium or wide shot.

## Copyable script template

```text
Scene 1 — [short title] ([duration])
Setting: [place, ground/support, background, lighting].
Camera: [shot size and movement, or fixed].
Subjects:
- [Name]: [type/species/object], [silhouette and proportions], [colour/material/details], starts [position].
- [Name]: [type/species/object], [appearance], starts [position].
Action beats:
1. [Starting pose and anticipation].
2. [Main movement: who moves, where, and how].
3. [Contact or interaction and visible reaction].
4. [Follow-through, secondary motion or recovery].
5. [Final pose / hold].
Continuity: [identity details that must stay the same].
```

## Example: one red ball bounce

```text
Scene 1 — Red ball bounce (2 seconds)
Setting: A simple neutral studio with a flat grey floor across the bottom of the frame. Keep the floor still and clearly visible.
Camera: Fixed wide shot; no pan or zoom.
Subjects:
- Ball: one small, round red rubber ball with a smooth surface, dark thin outline and a subtle highlight. It starts high above the floor near the horizontal centre.
- Floor: a flat, level grey ground surface extending across the whole scene.
Action beats:
1. The ball begins at rest high above the floor.
2. It falls vertically and accelerates toward the floor.
3. On first contact, it briefly squashes vertically and widens.
4. It springs upward once, stretching slightly as it leaves the floor, but reaches a lower height than its starting point.
5. It falls back down, makes a small final contact, then settles into a round shape and stays still.
Continuity: The ball remains the same red ball throughout. There is exactly one visible rebound.
```

## What makes a script hard to draw

- "A character does something interesting" does not identify the subject, action or ending.
- "A ball bounces" does not specify the number of bounces, ground contact or final rest.
- "They run and pick it up" is ambiguous if multiple subjects are present.
- Long scenes with many characters, camera cuts and interactions are difficult for a small on-device text model. Split them into short, clearly titled scenes.
- A description is not proof that the planner understood it. Review Sflip's generated plan and preview; if the subject type, action beats or frame timing are wrong, do not proceed to native import.

## Important current limitation

The local planner and native drawing compiler are still being integrated and validated. The compiler can render a valid drawing blueprint into editable raster cels, but it does not yet infer every possible object's geometry directly from arbitrary prose. If Sflip cannot construct a valid subject or motion plan, it should stop and explain the missing information rather than draw a placeholder or silently change the subject.
