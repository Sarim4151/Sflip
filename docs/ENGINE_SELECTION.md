# Editor and engine selection

Reviewed 1 December 2026. This is a practical integration decision, not a claim that any upstream project is bug-free.

## Selected: KinetiFrame

- Repository: https://github.com/DonnC/kinetiframe
- Pinned revision: 397376bbcb2431b4493fd7748c3f4f9cf65103eb
- License: Apache-2.0; its repository also carries a Nunito OFL-1.1 font notice and third-party dependency notices.
- Strengths: native Android/Kotlin modules; frame-by-frame drawing; layers and onion skin; rigged actors and recorded performances; camera movement; audio/video clips; project library; MP4 export; extensive test sources.
- Verification: upstream CI run #74 for this revision completed successfully, including verification, app build and artifact upload.
- Decision: best overall match for Sflip's core 2D animation workspace. Integrate the modular source, not only its math engine.

## Evaluated but not selected as the primary editor

| Project | License | Useful strengths | Why not primary |
| --- | --- | --- | --- |
| https://github.com/wishissue/WishyClip | Apache-2.0 | Pressure-sensitive brushes, stabilizer, layers, onion skin, timeline and careful saving | Early beta; duplicates the editor and frame model. Revisit for brush-format interoperability |
| https://github.com/zaitxcode/opencut | MIT | Multi-track compositor, keyframes, effects and MediaCodec/MediaMuxer export | Java 21 toolchain and overlapping timeline/compositor responsibilities |
| https://github.com/tharunbirla/LibreCuts | MIT source | Overlays, masks, keyframes, captions and audio | Declares a full-GPL FFmpeg Kit dependency; native footprint and distribution obligations need separate treatment |
| https://github.com/hazielcampos/trazo | GPL-3.0 | Phone-first frame animation, layers, in-betweens, rotoscoping, sound and hardware export | GPL-3.0 and Rust/NDK build add a second native engine and distribution obligations |
| https://github.com/BennyKok/PxerStudio | Apache-2.0 | Pixel drawing, layers, undo/redo and sprite export | Useful specialist editor, but latest source push is old relative to active animation candidates |

The goal is not to bundle every repository. Multiple full editors would create duplicate project formats, timelines, renderers and export paths, making Sflip less reliable. Add another engine only when a measured feature gap justifies its size and maintenance cost.
