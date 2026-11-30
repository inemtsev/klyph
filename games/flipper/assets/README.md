# Flipper assets

Generated with xAI Grok Imagine on 2026-11-29 through the grok-image skill. Every design is
original: no franchise, species, character, logo or tune was named or imitated.

The nine sprites ran in sprite mode on `grok-imagine-image-2.0` ($0.04 an image): the skill
appends "Single object only, centered, full view, no cropping, no cast shadow, no text, no
watermark, flat solid pure magenta background (#FF00FF) filling the entire frame." to each
prompt, keys out the magenta, trims and scales the longest side to the size given. Each sprite
prompt also ended with the same style line: "Glossy neon sci-fi arcade game art, clean readable
shape, crisp edges, bright cyan and amber glows." Magenta was left out of the sprites' colours
so the keying could not eat into them. The two illustrations ran in normal mode on
`grok-imagine-image-quality` ($0.05 an image) with the aspect ratio given.

Every prompt ran once with `--n 2`, and the better of the pair was kept: 18 sprite images at
$0.04 and 4 illustrations at $0.05, 22 images for $0.92 in all. After keying, every kept sprite
was cropped to its opaque bounding box; the cantina was scaled down to 560 by 840. The
playfield was brightened (brightness 1.8, colour 1.3, with Pillow), scaled to 730 by 1406, two
texels per world unit over the table's rectangle from (455, 17) to (820, 720), the corners
outside the table's rounded top were filled with the cabinet's colour (#0B0716, the window's
clear colour), and it was saved as a JPEG at quality 90, a quarter the size of the PNG. Nothing
else was edited.

| File | Size | Use | Prompt |
|---|---|---|---|
| bumper.png | 127x128 | The three pop bumpers' caps | Top-down view of a round pinball pop bumper seen straight from above, a polished chrome outer ring, a glowing translucent cyan dome cap with a bright amber star in its centre. |
| flipper.png | 256x74 | The three flipper bats; the pivot bolt's centre is 37 texels from the left, the tip's 207 texels further on | Top-down view of one pinball flipper bat lying flat and horizontal, a long tapered shape: a wide rounded end on the left with a chrome pivot bolt, narrowing evenly to a small rounded tip on the right, glossy white plastic body with a glowing cyan rubber edge all around. |
| slingshot.png | 137x256 | The left slingshot, and the right one mirrored | Top-down view of a pinball slingshot kicker shaped as a tall right triangle: a straight vertical left edge, a short bottom edge, and a long diagonal edge from the top point down to the bottom right corner, with a glowing amber rubber band stretched along the long diagonal edge, dark gunmetal plastic body with thin cyan neon trim. |
| target_up.png | 49x96 | A standing drop target | A small upright rectangular pinball drop target seen straight from the front, taller than wide, glossy amber plastic face with a glowing white chevron arrow pointing up, thin chrome edges. |
| target_down.png | 96x51 | The slot of a dropped target, turned a quarter | A small rectangular empty slot in a dark brushed metal plate seen straight from above, longer than wide, a dark recessed opening with a faint dim blue rim, unlit. |
| saucer.png | 127x128 | The Last Call saucer | Top-down view of a round pinball saucer kickout hole, a shallow polished chrome cup with a dark round hole in its middle, a ring of small glowing amber lights around its rim. |
| lamp.png | 63x64 | Playfield and panel lamps, tinted when lit and dimmed when not | Top-down view of a small round pinball playfield insert lamp, a translucent white glass disc glowing softly from inside, a thin chrome ring around it. |
| ball.png | 64x64 | The ball | A shiny polished chrome steel pinball ball, a perfect sphere, mirror reflections of cyan and amber neon lights on its surface. |
| plunger.png | 52x256 | The plunger in the shooter lane | A pinball ball shooter plunger seen from above, pointing straight up, a vertical polished chrome rod with a coiled steel spring around it and a round black rubber tip at the top end, a chrome knob at the bottom end. |
| cantina.png | 560x840 | The right panel; aspect 2:3 | Painted illustration, portrait, the interior of a neon intergalactic cantina at night. Behind a curved glowing bar stands an original friendly three-eyed alien barkeep with smooth teal skin and a short vest, polishing a glass. Shelves of glowing bottles in strange shapes behind the barkeep. Above the bar a large neon tube sign reading THE LAST ORBIT in bright magenta and cyan neon letters. Round porthole windows show a ringed planet and stars. Dark moody background with cyan, magenta and amber glows, glossy sci-fi arcade cabinet art, original design. |
| playfield.jpg | 730x1406 | The artwork under the table; aspect 9:16 | Flat top-down pinball playfield background artwork, portrait, seen straight from above, a deep space scene: dark navy and black background with soft nebula clouds in cyan, magenta and amber, a large ringed planet in the upper middle, faint glowing elliptical orbit lines, small stars. Dark and low contrast so game pieces drawn on top stay readable. No text, no letters, no pinball parts, no flippers, no balls. |

The neon tubes along the walls, the glows around lamps and bumpers and the dots of the score
display are drawn in code: two textures painted into `Image`s at startup (`Game.kt`), a round
glow and a soft band, and the engine's `Assets.disc` and `Assets.whitePixel`, tinted.

## Sounds

Every sound and the music are synthesised by `tools/synth.py` (Python 3, standard library only;
the music's conversion to OGG needs SoX with Vorbis on the `PATH`). The script is deterministic,
so running it again rewrites byte-identical WAV files. From the repository root:

```
python3 games/flipper/tools/synth.py              # writes into games/flipper/assets/
python3 games/flipper/tools/synth.py --out <dir>  # writes somewhere else
```

| File | Length | Use |
|---|---|---|
| flipper.wav | 90 ms | A flipper swings up; a low thump falling from 140 Hz to 60 Hz under a click of noise |
| bumper.wav | 180 ms | A pop bumper kicks; two squares falling an octave over a thump |
| sling.wav | 150 ms | A slingshot kicks; a triangle bending from 520 Hz to 260 Hz under a snap of noise |
| target.wav | 200 ms | A drop target falls; a dull knock and a rattle |
| lane.wav | 260 ms | A top lane lights; A5 then E6, soft sines |
| orbit.wav | 450 ms | An orbit lap; a whoosh and a rising sweep, then a G6 chime |
| saucer_catch.wav | 300 ms | The saucer catches the ball; a clunk and a falling chirp |
| saucer_kick.wav | 220 ms | The saucer kicks the ball out; a pop and a rising zip |
| plunger_pull.wav | 400 ms | The plunger is pulled; a creaking, wobbling square sliding down |
| launch.wav | 350 ms | The ball is launched; a spring's twang rising to 700 Hz and a whoosh |
| saved.wav | 500 ms | The ball saver returns a ball; C6, G5, C6, E6 |
| drain.wav | 800 ms | A ball drains; a triangle sliding from 400 Hz to 70 Hz |
| tick.wav | 40 ms | One step of the bonus count; a short A6 blip |
| multiball.wav | 1200 ms | Multiball; a rising C major arpeggio over a held chord |
| gameover.wav | 1500 ms | Game over; G4, F#4, F4, then E4 sinking |
| button.wav | 70 ms | A menu press; a soft blip and click |
| music.ogg | 30 s | The music, looped: a laid-back synth lounge at 96 beats a minute, twelve bars of Dm9, G13, Cmaj9 and A7(b9) with an electric piano, a walking bass, brushes and a soft lead; it is written as `lounge.wav` and converted with `sox lounge.wav -C 4 music.ogg`, and its notes ring over the loop's end into its start, so it loops without a seam |

The effects are mono, 16-bit, 44.1 kHz, normalised to a 0.9 peak with a 5 ms fade at both ends;
the music is the same without the fades.
