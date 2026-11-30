# Topple assets

Generated with xAI Grok Imagine (`grok-imagine-image`) on 2026-11-29 through the grok-image
skill in sprite mode: the skill appends "Single object only, centered, full view, no cropping, no
cast shadow, no text, no watermark, flat solid pure magenta background (#FF00FF) filling the
entire frame." to each prompt, keys out the magenta and trims to the opaque box. Sixteen prompts
ran once each with `--n 2`, and two edits (`--edit`, of the kept knight and goblin downloads) ran
with `--n 2`: 36 images in all at $0.02 each ($0.72). The better of each pair was kept, and both
clouds were kept.

Every kept sprite was then shrunk to the exact size the game draws it at, one texel per world
unit: averaged down with a box filter on premultiplied alpha, with its alpha snapped to fully
opaque or fully clear so the edges stay hard. The blocks, planks, bolt, stone and star were
squeezed to their exact size, so each picture covers its physics body; the rest kept their shape.
The two frames of the knight and of the goblin were keyed untrimmed and shrunk by the same scale,
so the second frame of each stands on the same spot as the first. Nothing else was edited. The
game loads them all with `assets.region(path, filter = SamplerFilter.NEAREST)`, so they share an
atlas page and stay blocky at the camera's zoom.

| File | Size | Use | Prompt |
|---|---|---|---|
| knight.png | 21x36 | The knight beside the sling; faces right | 16-bit pixel art video game sprite, side view facing right, a small brave knight in shining silver plate armour with a round helmet, a blue tunic over the armour and a short red plume, holding a leather sling, standing ready, chibi proportions, bold dark outline, bright colors. |
| knight_cheer.png | 23x36 | The knight once a level is cleared, an edit of the first's download | The same knight in the same pixel art style, same size, same facing and same position, but cheering in triumph: one arm raised high holding a short silver sword straight up above his helmet. |
| slingshot.png | 29x40 | The sling, a forked post the bands are drawn from | 16-bit pixel art video game sprite, side view, a large wooden Y-shaped slingshot frame planted upright in the ground, thick forked wooden post bound with iron bands at the fork, no rubber bands, bold dark outline, bright colors. |
| stone.png | 12x12 | The thrown stone, the stone in the pouch and the HUD's stones | 16-bit pixel art video game sprite, a single round grey river stone, smooth and slightly lumpy, light highlight at the top left, bold dark outline. |
| goblin.png | 18x24 | A goblin guard, and the HUD's goblins; faces left | 16-bit pixel art video game enemy sprite, side view facing left, a small green goblin guard with big pointy ears, a dented iron helmet, a brown leather vest and a small wooden spear, standing, chibi proportions, bold dark outline, bright colors. |
| goblin_ko.png | 19x27 | A goblin knocked out, an edit of the first's download | The same goblin in the same pixel art style, same size, same facing and same position, but knocked out and dizzy: eyes are crossed-out X marks, tongue sticking out, helmet tilted over one eye, spear dropped, three little yellow stars circling above the head. |
| block_stone.png | 16x16 | A stone block; also repeated, darker, for the castle's walls and floors | 16-bit pixel art video game tile, a single square grey castle stone block seen straight from the front, chiselled edges, small cracks, light top edge and dark bottom edge, bold dark outline. |
| block_stone_wide.png | 32x16 | A stone slab | 16-bit pixel art video game tile, a single wide rectangular grey castle stone block, exactly twice as wide as it is tall, seen straight from the front, chiselled edges, small cracks, light top edge and dark bottom edge, bold dark outline. |
| plank_long.png | 64x8 | A long plank, lying flat or stood on end | 16-bit pixel art video game sprite, a single long straight wooden plank lying horizontally, seen from the side, eight times as long as it is thick, light brown wood grain, a small nail head near each end, bold dark outline, bright colors. |
| plank_short.png | 32x8 | A short plank | 16-bit pixel art video game sprite, a single short straight wooden plank lying horizontally, seen from the side, four times as long as it is thick, light brown wood grain, a small nail head near each end, bold dark outline, bright colors. |
| bolt.png | 6x6 | The marker of an iron bolt, a weld | 16-bit pixel art video game icon, a single round iron bolt head seen straight on, dark grey metal with a shiny highlight, bold dark outline. |
| star.png | 24x23 | The stars on the level cleared and final screens | 16-bit pixel art video game icon, a single shiny gold five-pointed star, bright yellow with orange shading and a white shine, bold dark outline. |
| mountains.png | 480x62 | The far mountains, two copies side by side | 16-bit pixel art video game background element, a wide range of distant blue-purple mountains with snowy peaks, a long low horizontal strip, flat colors, soft dark outline. |
| castle_far.png | 136x110 | The castle on its hill, far behind the level | 16-bit pixel art video game background element, a distant grey stone castle with round towers, pointed red roofs and small flags, standing on a green hill, side view, bold dark outline, muted colors. |
| cloud1.png, cloud2.png | 64x42, 56x36 | Clouds; both candidates of one prompt | 16-bit pixel art video game sprite, a single fluffy white cloud, puffy rounded shape, light blue shading underneath, bold dark outline. |
| bush.png | 24x21 | Bushes along the ground | 16-bit pixel art video game decoration, side view, a small round leafy green bush with a few red berries, bold dark outline, bright colors. |
| tree.png | 50x56 | Trees along the ground | 16-bit pixel art video game decoration, side view, a small round-topped green oak tree with a brown trunk, bold dark outline, bright colors. |
| banner.png | 21x40 | The goblins' banners, decoration | 16-bit pixel art video game decoration, side view, a tattered goblin war banner hanging from a wooden pole planted in the ground, dark green cloth with a crude white skull, bold dark outline, bright colors. |

The mountains were keyed again from their download at a larger size before shrinking, as the
sprite mode's 256-texel output was narrower than the strip the game draws.

Two pictures are painted in code at startup (`Painting.kt`) rather than loaded: the strip of grass
and earth that the ground repeats, and the sky's gradient. The arc's dots and the sling's bands
are the engine's `Assets.whitePixel`, tinted, and the sparks and dust are `Assets.disc`.

## Sounds

Every sound is synthesised by `tools/synth.py` (Python 3, standard library only, and SoX for the
music). The script is deterministic, so running it again rewrites byte-identical WAV files. From
the repository root:

```
python3 games/topple/tools/synth.py              # writes into games/topple/assets/
python3 games/topple/tools/synth.py --out <dir>  # writes somewhere else
```

| File | Length | Use |
|---|---|---|
| stretch.wav | 400 ms | The sling is taken hold of; a low buzz rising from 110 Hz to 240 Hz, flickering like rope fibres |
| launch.wav | 350 ms | A stone is thrown; a twang at 190 Hz under a whoosh of noise |
| hit_stone.wav | 160 ms | The stone hits stone or the ground, and stone pieces land hard; a click over a thump at 85 Hz |
| hit_wood.wav | 200 ms | The stone hits wood, and planks land hard; a hollow knock of 410 Hz and 630 Hz |
| bolt_snap.wav | 350 ms | A bolt snaps; a crack of high noise and a ring of three high partials |
| goblin_down.wav | 500 ms | A goblin is knocked out; a squeaky fall from 900 Hz to 180 Hz, then a pop |
| level_clear.wav | 1700 ms | A level is cleared, and the campaign finished; G4 G4 G4 C5, then a held C5 E5 G5 chord |
| level_failed.wav | 1500 ms | The stones ran out; G4, F#4, F4, then a wavering E4 |
| button.wav | 70 ms | A press that starts the game; a blip at A5 |

All are mono, 16-bit, 44.1 kHz, normalised to a 0.9 peak with a 5 ms fade at both ends.

`music.ogg` (24.0 s, OGG Vorbis, mono, 44.1 kHz) is a march written for the game in the same
script: twelve bars of 4/4 at 120 beats a minute in C major, a square-wave tune over a triangle
bass that plays root and fifth on every beat, a kick on beats 1 and 3 and a noise snare on 2 and 4,
with a snare roll in the last bar that leads back to the first. Its ends are not faded, so it loops
without a gap. The script writes it as a WAV into a temporary folder and converts it with
`sox music.wav -C 4 music.ogg`, because the engine streams music from OGG only.
