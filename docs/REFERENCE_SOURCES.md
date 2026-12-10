# Reference Library: candidate asset sources (license audit)

Checked 2026-12-08 by reading each page. **Nothing below is imported yet.** A source becomes usable only after
the license of the exact pack is confirmed and recorded (source URL, author, license, checksum).
Sflip uses references to learn construction and motion rules; it does not paste reference characters into stories.

| Source | License found | Ship in the app? | Attribution | Status |
|---|---|---|---|---|
| Kenney (kenney.nl) | CC0 ("all game assets on the asset pages are public domain licensed (CC0)") | Yes | Not required | Candidate; confirm each pack's License.txt on import |
| OpenGameArt (opengameart.org) | Not checked (site refused the automated read, HTTP 403); licenses differ per asset | Unknown | Per asset | Blocked until checked by hand per asset |
| SpriteCanvas free sprite sheets | CC0 1.0 (all 17 packs) | Yes | Not required | Candidate |
| AutoSprite free sprite sheets | CC0 ("Everything here is CC0") | Yes | Not required | Candidate; read /free/license before import |
| Tiddybub/2d-assets (GitHub) | README claims CC0; packs come from OGA and Kenney | Only per pack after checking each SOURCE.md | Per README none | Candidate per pack |
| rizwanaabbas/sprite-stage (GitHub) | MIT, per repo description only (no LICENSE file read) | Code only, after LICENSE is confirmed | Keep MIT notice | Candidate (tool, not art) |
| toonittmedia/fanimate (GitHub) | Apache-2.0 OR MIT (code); Inter font OFL 1.1; Lucide icons ISC; name/logo trademarked | Code yes with notices; not the brand | Keep notices | Reference for ideas only |
| opentoonz/opentoonz_sample (GitHub) | CC BY-NC 4.0 | **No** (non-commercial only) | Required | Rejected for shipping; study only |

Owner note (2026-12-08): emoji/icon-style flat symbols were tried and rejected. Sprite sheets of finished
characters also conflict with "create original characters". The useful part of these sources is motion study
(walk/run/jump frame timing, pose spacing), turned into rules in `ArticulatedPoseLibrary`, not their pixels.

## Tools and models researched 2026-12-09 (web search summaries only; no licence file was read)

Full list with links, what each could add and why it is not added: `docs/SETUP_STEP_BY_STEP.md` Part 10.
Licences seen in search summaries: ToonCrafter Apache-2.0; Meta Animated Drawings MIT (third-party listings);
Stable Diffusion 1.5 CreativeML OpenRAIL-M (model page). All others **not checked**. Nothing here is imported or shipped.
Rule: read the exact LICENSE and record it in this file before any use.
