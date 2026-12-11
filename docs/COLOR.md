# Colour (Milestone 5 Part C)

Colour grading, LUTs, filters and chroma key. Like effects, every colour tool is drawn inside `Compositor.renderFrame`,
the one function that draws both the preview and the export, so a grade looks the same in both (COL-08 checks it).

## Where the buttons are

- **Main toolbar › Filters / Adjust** add an **Adjust** clip at the playhead on an Effects track. It changes everything
  below it (CapCut's adjustment layer) and opens the colour panel on the Filters or Adjust tab.
- **Selected video or photo clip › Filters / Adjust** add an Adjust clip that spans the clip and changes that clip's layer
  only (Main track only on the main track). Tapping it again reopens the same clip instead of adding another.
- **Selected video or photo clip › Chroma key** adds a Chroma key clip over the clip in the same way and opens its settings.
  A chroma key always applies before the same clip's Adjust, so the key reads the clip's own colours.
- **Selected Adjust or Chroma key clip:** Adjust, Apply to, Split, Duplicate, Delete. They trim, move and split like
  effect clips; splitting keeps settings, keyframes and the LUT on both parts.

## The colour panel

It opens in place of the timeline and toolbar; the preview and control row stay above it. Every value is the one at the
playhead: the keyframe diamond animates every colour setting (a change goes into the keyframe at the playhead, or a new one
is added there). A drag shows live and is one undo step when the finger lifts. **Reset** puts the open tab back to its
defaults; the check mark closes the panel. **Hold the compare button** (two squares, top right) to see the picture without
grading (Adjust clips); release to see it graded. Compare never changes the project or an export.

| Tab | What it does |
|---|---|
| Filters | None and 14 built-in looks (Vivid, Warm, Cool, Mono, Noir, Fade, Teal & Orange, Vintage, Cinematic, Pastel, Sunset, Forest, Matte, Neon); each tile shows the look on skin, sky and foliage. **Strength** scales the look. A filter is added on top of the clip's own sliders, so they still work under it. **Mine**: Save preset keeps the clip's settings and LUT; tap a saved look to use it. |
| Adjust | Exposure (±2 stops), Brightness, Contrast, Saturation, Temperature, Tint, Highlights, Shadows, Whites, Blacks; −100..100, 0 = unchanged. |
| HSL | Eight hue ranges (Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta), each with Hue (±30°), Saturation and Lightness. Greys are never changed. |
| Curves | Master, Red, Green and Blue curves, each through five points: drag the ends up or down, the three middle points anywhere between their neighbours. The curve never overshoots between points. |
| Wheels | Lift (shadows), Gamma (midtones) and Gain (highlights): drag the dot towards a hue to tint that range, further for more; Brightness below each. |
| LUT | **Import .cube** reads a 3D `.cube` file (sizes 2–65) through the system file picker, checks it fully and keeps a copy in the app (the original is never changed). The library is offered in every project; tap one to use it, **Intensity** mixes it in, **Remove LUT** takes it off. 1D LUTs and damaged files are refused with the reason. |

## Chroma key (VID-11)

Key colour (green and blue screen swatches first), Intensity (how far from the key colour is removed), Edge softness and
Spill removal (takes the key colour's tint off what remains, such as green on hair edges). The keyed areas are transparent,
so the layers below show.

## How it works

- Adjust (`color`) and Chroma key (`chroma_key`) are effect clips (`ColorDefs`), not in the effects library. Their settings
  are numbers in the clip's values, so keyframes, presets, split and undo work as for effects. The filter choice holds
  between keyframes; everything else blends.
- `ColorMath` (`:core:model`) is the CPU reference: exposure and white balance in linear light → brightness → contrast →
  highlights/shadows → whites/blacks → saturation → HSL → lift/gamma/gain → curves → LUT. `ColorGlsl.GRADE` follows it step
  by step; `ColorRenderTest` compares the two on 24 patches on the emulator.
- Curves are 256-entry byte tables (`ToneCurve`) in a 256×4 texture; LUTs are half-float 3D textures, trilinear.
- LUTs are stored in `files/luts/<id>.cube` (id = start of the SHA-256) with `luts.json` as the index (rebuilt from the
  files if lost). A project refers to its LUT by id. LUTs are not inside `.vedit` archives, so after a fresh install a
  restored project reports "Its LUT is missing" until the `.cube` file is imported again.
- Manifest schema v12 adds `lutId` to video effects (`Migrations.v11ToV12`).
