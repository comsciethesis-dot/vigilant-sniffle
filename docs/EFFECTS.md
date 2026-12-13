# Video effects (Milestone 5 Part A)

VEDIT Studio has 103 video effects: 83 in 10 groups in the Effects library (the owner's 52, then 11 more in the second set, listed last in their groups, then the 20 Style effects), and 20 Body effects that are only in a video clip's Style tab, because they need the person found first (12 from the person matte, 8 from the tracked arms and legs). 103 in all. Every effect is drawn inside `Compositor.renderFrame`, the one function
that draws both the preview and the export, so an effect always looks the same in both.

## Using effects in the editor

- **Main toolbar › Effects** opens the Effects panel in place of the timeline: search (magnifier), bookmarks (bookmark
  icon), the group tabs, and four moving tiles per row. Tapping a tile adds an effect clip at the playhead and plays
  it once. The clip is 3 seconds long, or shorter if the clip under the playhead ends sooner. While that effect clip is
  selected, tapping another tile replaces its effect (settings with the same name, such as Strength, are kept). Press
  and hold a tile to bookmark it. The check mark closes the panel.
- Effect clips are purple bars with the effect's name, on their own **Effects** tracks. They trim, move, split,
  duplicate, delete, copy and drag like other clips. Splitting keeps the settings and keyframes on both parts, and the
  right part carries on the effect's movement where the left part stopped.
- **Selected effect clip:** Replace (the tiles again), Adjust, Apply to, Split, Duplicate, Delete.
  - **Adjust:** a tick ruler for each number and angle (tap the value to type it), colour swatches, option chips,
    and X and Y rulers for a place on the picture. Reset puts every setting back to its default. The keyframe diamond
    in the control row animates every setting: with keyframes, a change goes into the keyframe at the playhead, or a
    new one is added there.
  - **Apply to:** All layers below (the default: everything under the Effects track is composited, then changed),
    Main track only, or One layer (chosen from the layers below the Effects track). Layers above the Effects track are
    never changed.
- **Selected video or photo clip › Effects** adds an effect clip that spans that clip, applied to that clip's layer
  only (Main track only when it is on the main track).
- **Selected video or photo clip › Style** (FX-14) opens the Style panel in place of the timeline: the **Video
  effects** tab with **None** and the 20 Style effects as moving tiles. A tile puts that effect on the clip (an effect
  clip spanning exactly that clip, on its layer only) and plays it; another tile replaces it; None removes it. While
  the clip has a Style effect, a slider for each of its numbers (Strength and so on) sits above the tiles; each
  slider is one undo step. Opening Style again on the clip finds its effect. The Style effects are also the **Style**
  group of the Effects panel and Effects Studio.
- **Selected video clip › Style › Body effects** (FX-15): 12 effects around the person (Neon Outline, Glow Aura,
  Shadow Clone, Colour Pop, Background Blur, Spotlight, Fire Edge, Sparkle Edge, Electric Edge, Hologram, Rainbow
  Body, Background Colour). The first one finds the person in the clip with the image segmentation model imported in
  AI Studio (a progress card while it runs); the clip keeps its whole picture, and the original file is not changed.
  A clip has at most one body effect and one video effect; None on each tab removes that one. Undo takes the effect
  and the person matte off together. Photos and freeze frames have no Body tab.
- **Arm and leg effects** (FX-16), the last eight tiles of **Body effects**: Lightning Hands, Fire Hands, Neon
  Skeleton, Light Trails, Energy Orb, Power Fists, Sparkle Steps and Laser Eyes. The first one on a clip tracks the
  person's 33 body points in every frame of the clip (up to 30 a second) with the MediaPipe Pose Landmarker imported
  in AI Studio (Heavy is the most accurate); a progress card shows while it runs, and the points are kept in a small
  file beside the project, so later arm and leg effects on that clip start at once. Frames where nobody is found get
  no effect. The tracking runs once: a clip made longer later has no effect where it wasn't tracked.
- **Settings › Preview › Show preview speed** shows the preview's frames per second in its top-right corner while
  playing ("Paused" otherwise). It is off by default and is never drawn into an export.

## Effects Studio

The **Effects** section in the bottom navigation lists every effect by group, with larger moving tiles, its
description and its settings; search and bookmarks are shared with the editor's panel. Tap an effect to open it:

- **Try on my video:** pick a video or a photo with the system photo picker. The effect plays on it, drawn by the
  editor's own renderer (picture only, no sound). The file is not imported, not added to any project, and no
  permission to it is kept.
- **Add to project:** opens the editor on the last opened project and adds the effect at the playhead where you left
  it (the start if the editor was closed since the app started).

## Rules every effect keeps

- 1 to 3 settings, each with a range and a default (below). Every setting can be keyframed.
- All randomness (grain, glitches, shake, particles) depends only on the effect clip's seed and the timeline time,
  never on the clock or the frame rate, so every playback and the export match.
- **Flash, Strobe, Glitch, Signal Lost and Disco Lights** never make more than 3 large brightness flashes per
  second, at any setting (photosensitive seizure safety; `EffectSafetyTest`).
- **Sparkle, Dust, Confetti, Snow and Rain** use one shared particle system with a capped particle count.
- Lengths are measured in parts of the picture's height, so the smaller preview and the export look the same.
- Effects that move the picture (Motion, Distort) mirror the picture at the canvas edges instead of showing black;
  on a single layer the edges become transparent, so the layers below show through.

## The effects

Generated from the app's registry; `EffectsDocFileTest` fails if this table and the app disagree.

### Basic

| Effect | What it does | Settings |
|---|---|---|
| Blur | Softens the whole picture with a smooth Gaussian blur. | Strength: 0 to 100% (default 50%) |
| Sharpen | Crisps up edges and fine detail (unsharp mask). | Strength: 0 to 100% (default 50%) · Radius: 0 to 100% (default 30%) |
| Vignette | Darkens (or tints) the corners to draw the eye to the middle. | Strength: 0 to 100% (default 60%) · Size: 0 to 100% (default 50%) · Colour: any colour (default #000000) |
| Grain | Adds moving film grain, in grey or in colour. | Strength: 0 to 100% (default 40%) · Size: 0 to 100% (default 30%) · Type: Mono, Colour (default Mono) |
| Soft Glow | A dreamy haze: a blurred copy screened over the picture. | Strength: 0 to 100% (default 50%) · Size: 0 to 100% (default 50%) |
| Bloom | Bright areas bleed light into their surroundings. | Strength: 0 to 100% (default 60%) · Threshold: 0 to 100% (default 60%) · Tint: any colour (default #FFFFFF) |
| Duotone | The picture in two colours: one for the shadows, one for the highlights. | Shadows: any colour (default #1B1464) · Highlights: any colour (default #FFB347) · Strength: 0 to 100% (default 100%) |
| Sketch | The picture as a pencil drawing: dark outlines on white paper. | Strength: 0 to 100% (default 85%) · Detail: 0 to 100% (default 50%) |
| Emboss | The picture pressed into grey metal, lit from one side. | Strength: 0 to 100% (default 80%) · Light angle: 0 to 360° (default 135°) |
| Letterbox | Bars across the top and bottom, for a wide cinema look. | Bar height: 0 to 100% (default 40%) · Colour: any colour (default #000000) |

### Lens

| Effect | What it does | Settings |
|---|---|---|
| Lens Blur | Shallow depth of field: sharp around the focus point, round bokeh blur elsewhere. | Strength: 0 to 100% (default 50%) · Focus: a place on the picture (default the centre) · Focus size: 0 to 100% (default 30%) |
| Zoom Blur | Streaks rush out from a centre point, as when zooming during the exposure. | Strength: 0 to 100% (default 50%) · Centre: a place on the picture (default the centre) |
| Motion Blur | Smears the picture along one direction, as if it moved fast during the exposure. | Strength: 0 to 100% (default 50%) · Direction: 0 to 360° (default 0°) |
| Tilt Shift | Blurs above and below a sharp band, so the scene looks like a miniature. | Strength: 0 to 100% (default 60%) · Position: 0 to 100% (default 50%) · Band: 0 to 100% (default 30%) |
| Fisheye | A wide-angle barrel lens that bends straight lines round a circle. | Strength: 0 to 100% (default 60%) |
| Lens Flare | A sun-like light with a streak, halo and ghosts across the frame. | Brightness: 0 to 100% (default 60%) · Light position: a place on the picture (default 25% across, 22% down) · Colour: any colour (default #FFB65C) |
| Chromatic Aberration | Red and blue fringes split apart towards the edges, like a cheap lens. | Strength: 0 to 100% (default 40%) · Mode: Radial, Horizontal (default Radial) |
| Double Vision | Two faint copies of the picture drift apart and back, as if seeing double. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 30%) |

### Retro

| Effect | What it does | Settings |
|---|---|---|
| VHS | A worn videotape: bleeding colour, wobbling lines, a rolling tracking band and tape noise. | Strength: 0 to 100% (default 70%) · Noise: 0 to 100% (default 40%) |
| Old Film | Sepia film with gentle flicker, gate weave, grain and a dark edge. | Strength: 0 to 100% (default 70%) · Flicker: 0 to 100% (default 50%) |
| Film Scratches | Thin vertical scratches that jump about, as on a damaged print. | Amount: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Light Leaks | Warm glowing patches drift in from the edges, as from light leaking into a camera. | Strength: 0 to 100% (default 60%) · Colour: any colour (default #FF6A2B) · Speed: 0 to 100% (default 40%) |
| Dust | Specks of dust and lint flicker over the film. (particles) | Amount: 0 to 100% (default 50%) · Size: 0 to 100% (default 40%) |
| Scan Lines | Dark horizontal lines and a phosphor mask, like an old CRT screen. | Strength: 0 to 100% (default 50%) · Line size: 0 to 100% (default 30%) |
| 8-bit | Big pixels and a few dithered colours, like an old game console. | Pixel size: 0 to 100% (default 40%) · Colours: 0 to 100% (default 30%) |
| Posterize | Fewer colours, in flat bands like a screen print. | Levels: 2 to 12 (default 4) |
| Halftone | The picture printed in round dots, like an old newspaper or comic. | Dot size: 0 to 100% (default 35%) · Ink: Colour, Black (default Colour) |
| Night Vision | Bright green night-vision scope with grain and dark edges. | Strength: 0 to 100% (default 100%) · Grain: 0 to 100% (default 40%) |

### Glitch

| Effect | What it does | Settings |
|---|---|---|
| Glitch | Short digital breakdowns: torn slices, colour splits and shifted bands, a few times a second. (flashes at most 3 times a second) | Strength: 0 to 100% (default 60%) · Speed: 0 to 100% (default 50%) |
| RGB Split | The red, green and blue layers slide apart along one direction. | Amount: 0 to 100% (default 40%) · Direction: 0 to 360° (default 0°) |
| Pixelate | Turns the picture into a mosaic of square blocks. | Size: 0 to 100% (default 40%) |
| Block Glitch | Square blocks of the picture jump out of place and change colour. | Strength: 0 to 100% (default 60%) · Block size: 0 to 100% (default 50%) |
| Digital Noise | Coloured blocky noise, noise lines and broken compression blocks. | Amount: 0 to 100% (default 50%) · Block size: 0 to 100% (default 30%) |
| Signal Lost | A failing broadcast: the picture rolls and fades, broken by bursts of TV static. (flashes at most 3 times a second) | Strength: 0 to 100% (default 70%) · Speed: 0 to 100% (default 50%) |

### Motion

| Effect | What it does | Settings |
|---|---|---|
| Camera Shake | A handheld camera shaking: the picture jolts and twists, zoomed in to hide the edges. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Zoom Pulse | The picture punches in on a beat and eases back out. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Swing | The picture swings like a pendulum hanging from above. | Angle: 0 to 45° (default 15°) · Speed: 0 to 100% (default 40%) |
| Wobble | The picture wobbles like jelly, squashing and stretching in waves. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Heartbeat | A double thump, lub-dub, with a red pulse at the edges. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Slow Zoom | A slow, smooth zoom in or out over the whole effect clip (Ken Burns). | Amount: 0 to 100% (default 40%) · Direction: Zoom in, Zoom out (default Zoom in) · Centre: a place on the picture (default the centre) |

### Distort

| Effect | What it does | Settings |
|---|---|---|
| Wave | Rows of the picture sway sideways in a travelling wave. | Strength: 0 to 100% (default 50%) · Size: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Ripple | Rings spread outwards from a point, as on water. | Strength: 0 to 100% (default 50%) · Size: 0 to 100% (default 50%) · Centre: a place on the picture (default the centre) |
| Swirl | Twists the picture round a point, strongest in the middle. | Strength: -100 to 100% (default 60%) · Size: 0 to 100% (default 50%) · Centre: a place on the picture (default the centre) |
| Bulge | Swells the picture outwards round a point, like a magnifying bubble. | Strength: 0 to 100% (default 60%) · Size: 0 to 100% (default 50%) · Centre: a place on the picture (default the centre) |
| Pinch | Squeezes the picture inwards towards a point. | Strength: 0 to 100% (default 60%) · Size: 0 to 100% (default 50%) · Centre: a place on the picture (default the centre) |
| Kaleidoscope | Mirrored wedges repeat round the centre, slowly turning. | Segments: 2 to 12 (default 6) · Angle: 0 to 360° (default 0°) · Spin: 0 to 100% (default 20%) |
| Mirror | One half of the picture is reflected onto the other. | Direction: Left to right, Right to left, Top to bottom, Bottom to top (default Left to right) · Position: 0 to 100% (default 50%) |
| Glass Tiles | The picture seen through a wall of square glass blocks. | Tile size: 0 to 100% (default 40%) · Strength: 0 to 100% (default 50%) |

### Split

| Effect | What it does | Settings |
|---|---|---|
| Split 2 | The picture twice, side by side or one above the other. | Layout: Side by side, Top and bottom (default Side by side) · Gap: 0 to 100% (default 0%) |
| Split 4 | The picture four times in a 2 × 2 grid. | Gap: 0 to 100% (default 0%) |
| Split 9 | The picture nine times in a 3 × 3 grid. | Gap: 0 to 100% (default 0%) |

### Light

| Effect | What it does | Settings |
|---|---|---|
| Neon Edges | Outlines glow in neon colour over a darkened picture. | Strength: 0 to 100% (default 70%) · Colour: any colour (default #00E5FF) · Darkness: 0 to 100% (default 70%) |
| Light Sweep | A band of light glides across the picture again and again. | Strength: 0 to 100% (default 60%) · Angle: 0 to 360° (default 30°) · Speed: 0 to 100% (default 50%) |
| Flash | The picture flashes to a colour and fades back, on a steady beat. (flashes at most 3 times a second) | Strength: 0 to 100% (default 70%) · Speed: 0 to 100% (default 30%) · Colour: any colour (default #FFFFFF) |
| Strobe | Hard light-and-dark pulses, like a strobe light (kept slow for comfort). (flashes at most 3 times a second) | Speed: 0 to 100% (default 50%) · Strength: 0 to 100% (default 60%) |
| Sparkle | Little star-shaped glints twinkle all over the picture. (particles) | Amount: 0 to 100% (default 50%) · Size: 0 to 100% (default 40%) · Colour: any colour (default #FFF4C2) |
| Rainbow Light | Soft rainbow-coloured light drifts across the picture. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 40%) · Angle: 0 to 360° (default 45°) |
| Thermal | False colours like a heat camera: dark blue cold, through red, to white hot. | Strength: 0 to 100% (default 100%) |
| Fog | Soft banks of fog drift slowly across the picture. | Amount: 0 to 100% (default 55%) · Speed: 0 to 100% (default 30%) · Colour: any colour (default #DDE3EA) |

### Party

| Effect | What it does | Settings |
|---|---|---|
| Confetti | Colourful paper confetti tumbles down over the picture. (particles) | Amount: 0 to 100% (default 60%) · Size: 0 to 100% (default 40%) · Speed: 0 to 100% (default 50%) |
| Disco Lights | Coloured spotlights sweep over a dimmed picture, with a soft beat. (flashes at most 3 times a second) | Strength: 0 to 100% (default 60%) · Speed: 0 to 100% (default 40%) |
| Snow | Soft snowflakes drift down, blown by the wind. (particles) | Amount: 0 to 100% (default 50%) · Size: 0 to 100% (default 40%) · Wind: -100 to 100 (default 0) |
| Rain | Streaks of rain fall at a slant over a darker, stormy picture. (particles) | Amount: 0 to 100% (default 60%) · Slant: -40 to 40° (default 10°) · Speed: 0 to 100% (default 50%) |

### Style

| Effect | What it does | Settings |
|---|---|---|
| Teal & Orange | The cinema grade: cool teal shadows, warm orange skin and highlights. | Strength: 0 to 100% (default 70%) |
| Noir | Hard black and white with deep shadows and dark corners, like an old crime film. | Strength: 0 to 100% (default 100%) · Contrast: 0 to 100% (default 60%) |
| Infrared | Infrared film: green leaves turn pink and white, skies go deep. | Strength: 0 to 100% (default 85%) |
| Cross Process | Film developed in the wrong chemicals: punchy greens, yellow highlights, blue shadows. | Strength: 0 to 100% (default 75%) |
| Hue Cycle | Every colour slowly travels round the colour wheel and back to where it began. | Strength: 0 to 100% (default 100%) · Speed: 0 to 100% (default 30%) |
| Comic | A comic-book panel: flat bright colours with bold black ink outlines. | Strength: 0 to 100% (default 100%) · Lines: 0 to 100% (default 50%) |
| Oil Paint | Smooth patches of colour with crisp edges, like a painting in oils. | Strength: 0 to 100% (default 100%) · Brush size: 0 to 100% (default 40%) |
| Watercolor | Soft washes of colour that pool darker at the edges, on rough paper. | Strength: 0 to 100% (default 90%) |
| Pixel Drip | Bright colours melt downwards in long streaks, like wet paint. | Strength: 0 to 100% (default 60%) · Threshold: 0 to 100% (default 55%) |
| Hex Mosaic | The picture rebuilt from flat honeycomb tiles. | Tile size: 0 to 100% (default 35%) · Edges: 0 to 100% (default 50%) |
| Prism | Rainbow fringes fan outwards from the middle, as through a glass prism. | Strength: 0 to 100% (default 60%) · Spread: 0 to 100% (default 40%) |
| CRT TV | An old tube television: curved glass, glowing colour dots and scan lines. | Strength: 0 to 100% (default 80%) · Curve: 0 to 100% (default 40%) |
| LED Screen | The picture shown on a giant stadium screen of round coloured lights. | Light size: 0 to 100% (default 30%) · Glow: 0 to 100% (default 50%) |
| Shockwave | A ring of force bursts from the middle and bends the picture as it passes. | Strength: 0 to 100% (default 60%) · Speed: 0 to 100% (default 40%) |
| Spin Blur | The picture smeared round its middle, as if the camera were spinning. | Strength: 0 to 100% (default 50%) |
| Heat Haze | The air shimmers and wobbles as above a hot road. | Strength: 0 to 100% (default 50%) · Speed: 0 to 100% (default 50%) |
| Underwater | Blue-green water with gentle waves and dancing light from the surface. | Strength: 0 to 100% (default 70%) · Speed: 0 to 100% (default 40%) |
| Film Burn | Orange and white light burns slowly in from the edge of the film. | Strength: 0 to 100% (default 70%) · Speed: 0 to 100% (default 30%) |
| Bokeh | Soft out-of-focus circles of coloured light drift over the picture. | Amount: 0 to 100% (default 50%) · Size: 0 to 100% (default 50%) |
| Light Rays | Beams of light stream out from the bright parts, like sun through trees. | Strength: 0 to 100% (default 60%) · Direction: 0 to 360° (default 270°) |

### Body

| Effect | What it does | Settings |
|---|---|---|
| Neon Outline | A bright neon line traced round the person, with a soft glow. | Colour: any colour (default #00E5FF) · Width: 0 to 100% (default 40%) · Glow: 0 to 100% (default 60%) |
| Glow Aura | A soft glowing aura surrounds the person and breathes slowly. | Colour: any colour (default #FFD54F) · Size: 0 to 100% (default 50%) · Strength: 0 to 100% (default 70%) |
| Shadow Clone | Fading copies of the person stand beside them on both sides. | Distance: 0 to 100% (default 40%) · Opacity: 0 to 100% (default 60%) |
| Color Pop | The person stays in full colour while everything around turns black and white. | Strength: 0 to 100% (default 100%) |
| Background Blur | The background melts into a soft blur and the person stays sharp. | Strength: 0 to 100% (default 60%) |
| Spotlight | The background goes dark as if a stage spotlight falls on the person. | Strength: 0 to 100% (default 75%) |
| Fire Edge | Flames flicker upwards from the person's outline. | Strength: 0 to 100% (default 70%) · Height: 0 to 100% (default 50%) |
| Sparkle Edge | Little stars twinkle all along the person's outline. | Amount: 0 to 100% (default 60%) · Size: 0 to 100% (default 40%) |
| Electric Edge | Crackling lightning runs round the person's outline. | Colour: any colour (default #7FB2FF) · Strength: 0 to 100% (default 70%) |
| Hologram | The person turns into a flickering see-through hologram with scan lines. | Colour: any colour (default #40E0FF) · Strength: 0 to 100% (default 80%) |
| Rainbow Body | Rainbow colours flow over the person while the background stays as it is. | Strength: 0 to 100% (default 70%) · Speed: 0 to 100% (default 40%) |
| Background Colour | The background is replaced by one flat colour behind the person. | Colour: any colour (default #1E88E5) · Strength: 0 to 100% (default 100%) |
| Lightning Hands | Crackling lightning runs down both forearms and leaps between the hands. | Colour: any colour (default #9FD8FF) · Size: 0 to 100% (default 50%) · Strength: 0 to 100% (default 80%) |
| Fire Hands | Flames burn on both hands and follow every move. | Size: 0 to 100% (default 50%) · Strength: 0 to 100% (default 80%) |
| Neon Skeleton | Glowing neon lines trace the arms, legs and body like a light-up skeleton. | Colour: any colour (default #39FF14) · Width: 0 to 100% (default 40%) · Glow: 0 to 100% (default 60%) |
| Light Trails | Hands and feet leave glowing streaks of light as they move. | Colour: any colour (default #FF4FD8) · Width: 0 to 100% (default 50%) · Strength: 0 to 100% (default 80%) |
| Energy Orb | A swirling ball of energy floats between the hands and grows as they part. | Colour: any colour (default #7C4DFF) · Size: 0 to 100% (default 50%) · Strength: 0 to 100% (default 80%) |
| Power Fists | The fists glow with power and send out rings when they move fast. | Colour: any colour (default #FFB300) · Size: 0 to 100% (default 50%) · Strength: 0 to 100% (default 80%) |
| Sparkle Steps | Sparkles burst from the feet with every step. | Amount: 0 to 100% (default 60%) · Size: 0 to 100% (default 50%) |
| Laser Eyes | Bright laser beams shoot from the eyes the way the face is turned. | Colour: any colour (default #FF1744) · Width: 0 to 100% (default 40%) · Strength: 0 to 100% (default 80%) |

## Memory and speed

Effect passes draw into framebuffers from a reused pool. Its size limit is 1/16 of the phone's physical RAM, between
192 MB and 768 MB, and never more than the GPU's largest texture. If an effect would need more, the frame shows (or the
export fails with) a readable message instead of running out of memory. On the emulator, a 4K export with three stacked
effects (Lens Blur, Glitch, Snow) is part of `EffectsRenderTest`.
