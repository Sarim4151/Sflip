# Sflip Liquid Glass UI System

## Direction

Sflip uses an iOS-inspired Liquid Glass language adapted for a precision 2D animation tool. The interface should feel luminous, tactile and layered, while the drawing canvas and timeline remain the clearest, most legible surfaces.

The design is for animation only: frame-by-frame drawing, character/object/environment animation, layers, timeline, rigged 2D actors, asset continuity and narration. It is not a motion-graphics or 3D studio.

## Core palette

| Token | Value | Role |
|---|---|---|
| Background | `#090C16` | Deep ink base |
| Surface | `#171D2B` | Smoked glass panel |
| Surface variant | `#252E40` | Elevated panel / selection |
| Foreground | `#F7F8FF` | Primary text |
| Muted foreground | `#C0C9DA` | Secondary text |
| Primary | `#B8B5FF` | Periwinkle creative action |
| On primary | `#17152D` | Text on primary action |
| Secondary | `#8CE7D8` | Teal secondary action |
| On secondary | `#092721` | Text on secondary action |
| Accent | `#FFB5A1` | Coral expressive accent |
| Outline | `#8290AA` | Glass edge and control boundary |

## Liquid Glass rules

- Use translucent smoked-glass surfaces with a fine, low-contrast luminous edge and restrained elevation.
- Use soft ambient gradients behind panels to create depth; avoid heavy animated blur and large shader effects.
- Keep the canvas crisp and opaque. Never blur artwork, onion-skin references, timeline thumbnails or drawing feedback.
- Toolbars and inspectors may float above the canvas, but must not cover the active drawing area or critical timeline targets.
- Prefer compact, predictable panels and 48dp-class touch targets where practical.
- Reserve coral for expressive emphasis, warnings or selected accents; do not use it as a general-purpose action color.
- Use periwinkle for primary actions and teal for secondary or supportive actions.
- Support reduced transparency / high-contrast fallback by rendering surfaces more opaque without changing layout.

## Performance policy

The initial Android implementation uses alpha-layered surfaces, gradient highlights and standard elevation rather than continuous backdrop blur. This preserves responsiveness and battery on mid-range devices (including 6GB RAM phones) and avoids introducing GPU work that competes with drawing and playback. A future blur enhancement must be optional, measured, and disabled on the canvas/editor hot path.

## Current implementation scope

- Applied to the Sflip shell via a shared Compose Material 3 dark color scheme, rounded shape system, dark system bars, gradient backdrop and translucent glass navigation container.
- Existing Material 3 components inherit the palette, including narration controls and cards.
- KinetiFrame's separately maintained editor activity is not yet restyled by this shell theme; it requires a dedicated editor UI pass so canvas, tool dock, layer inspector and timeline can be redesigned without changing animation behavior.
- This is a first implementation pass, not a claim that every screen has been visually polished or device-tested.
