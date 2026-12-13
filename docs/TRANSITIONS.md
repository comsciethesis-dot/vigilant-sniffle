# Transitions (Milestone 5 Part B)

VEDIT Studio has 30 transitions in 4 tabs (16, then 14 more in the second set). A transition sits at the cut between two clips that touch on the same video
track. Like effects, every transition is drawn inside `Compositor.renderFrame`, the one function that draws both the
preview and the export, so a transition looks the same in both.

## How a transition fits the timeline

- The transition is **centred on the cut** and the timeline keeps its length: no clip moves (owner decision,
  2026-12-11, DECISIONS.md). For the transition's length both clips show at once: the first clip runs on past its end
  and the second starts before its start.
- That extra picture comes from footage past each clip's edge in its file. When a file has none there (for example a
  video used from its very first or last frame), that clip's edge frame **holds** for its half of the transition. The
  Transitions panel says which clip holds and for how long; trim the clip to give it footage.
- Photos never hold: a photo is the same picture at any time.
- **A cut inside one video** (a split, or two clips that continue the same footage at the same speed): footage past
  the edges would be the very frames the other side shows, so a wipe or crossfade would be invisible. On such a cut
  each side plays **its own frames at half speed** across the transition instead: the first clip from where the
  transition starts up to its last frame, the second from its first frame on. Nothing jumps at either end, the two
  pictures stay half the transition's length apart, and the sound runs on unbroken (Crossfade sound has nothing to
  cross). The panel says so. Owner request, 2026-12-11.
- A transition is at least 0.1 s and at most 5 s long, and never longer than either clip (it uses at most half of each
  clip, so the transitions at a clip's two ends never overlap).
- A split, move, trim or delete that separates the two clips removes the transition; a trim that makes a clip too short
  for it shortens it.
- **Sound:** with **Crossfade sound** on (the default), the sound linked to the two clips crossfades over the same span
  (equal-power curves: the loudness stays even). Each sound runs past the cut only as far as its file has sound; where
  it has none, its fade ends at the cut. The crossfade replaces the clip's own fade at that edge while the transition
  is there.
- **Preview with heavy sources:** when both clips of a transition can't be decoded together (two 4K 60 fps videos
  need twice what the GT 50 Pro's decoders manage), playback shows one side as a still: before the cut the second
  clip holds its first frame, from the cut the first clip holds its last frame. Neither decoder has to seek, so the
  preview keeps up; a grey badge says "Transition preview simplified · export is full". Paused frames and exports
  always draw both sides in full.
- While a transition plays, its clips' blend modes are not used (they mix normally), and the track's own effects
  (Main track only, One layer) change the mixed picture.

## Using transitions in the editor

- Every cut between touching video or photo clips has a small **white button** on the timeline (hidden while one of
  its two clips is selected, so the trim handles keep working). Tap it to open the Transitions panel for that cut.
- Or select a video or photo clip that another clip touches at its end: the clip tools get **Transition**. It opens the
  Transitions panel in place of the timeline: the Basic, Slide, Wipe and Camera tabs, **Mine** (saved transitions), and
  four moving tiles per row with **None** first. Tapping a tile puts that transition at the cut (keeping the length if
  there was one) and plays it once with half a second either side. None removes it.
- Below the tiles, for the transition at that cut: **Transition length**, **Easing** (Linear, Ease in, Ease out, Ease
  in-out; the default is Ease in-out), the transition's own settings, **Crossfade sound**, **Apply to all** (the same
  transition at every cut of the track where one fits, each shortened to what its clips allow), **Save preset** and
  **Play transition**. Each change is one undo step. The check mark closes the panel.
- On the timeline a transition shows as a white bow-tie over the cut, as wide as the transition; tapping it opens the
  panel too.

## Presets (FX-11)

- **Transitions:** Save preset keeps the kind, length, easing, settings and sound choice as "<name> N" under **Mine**.
  Tapping a saved one puts it at the cut (shortened if the clips are shorter); the × deletes it.
- **Effects:** an effect clip's **Adjust** has **Save preset**, which keeps the effect and its settings at the
  playhead. The Effects panel's **My effects** button (folder icon) lists them; tapping one is like tapping an effect
  tile (it replaces the selected effect clip's effect, spans the selected video or photo clip, or goes at the playhead)
  with the saved settings. The × deletes it.
- Presets are kept in app storage (`fx-presets.json`), outside every project, so every project offers them. They are
  saved atomically; a file that can't be read is set aside as `fx-presets.json.bad`, never overwritten. A preset of a
  kind this version doesn't know stays in the file but isn't offered.

## The transitions

| Transition | Tab | What it does | Settings |
|---|---|---|---|
| Crossfade | Basic | The two pictures mix evenly. | None |
| Fade | Basic | The first clip fades out, then the second fades in; what is below the track shows between them. | None |
| Dissolve | Basic | The second clip appears in fine random specks. | Softness: 0 to 100% (default 30%) |
| Dip to Black | Basic | Fades to black, then from black into the second clip. | None |
| Dip to White | Basic | Fades to white, then from white into the second clip. | None |
| Slide | Slide | The second clip slides in over the first. | Direction: Left, Right, Up, Down (default Left) |
| Push | Slide | The second clip pushes the first out of the frame. | Direction: Left, Right, Up, Down (default Left) |
| Whip Pan | Slide | A fast push blurred along its motion, like a quick camera swing. | Direction: Left, Right, Up, Down (default Left) · Strength: 0 to 100% (default 60%) |
| Wipe | Wipe | A straight edge crosses the frame and reveals the second clip. | Direction: Left, Right, Up, Down (default Right) · Softness: 0 to 100% (default 10%) |
| Clock Wipe | Wipe | A hand sweeps clockwise from twelve o'clock. | Softness: 0 to 100% (default 5%) |
| Circle | Wipe | A circle opens from the centre. | Softness: 0 to 100% (default 10%) |
| Zoom In | Camera | Zooms into the first clip and lands on the second. | Strength: 0 to 100% (default 60%) |
| Zoom Out | Camera | The first clip shrinks away in front of the second. | Strength: 0 to 100% (default 60%) |
| Spin | Camera | The picture turns while the clips change; Strength sets how far (up to a full half turn). | Strength: 0 to 100% (default 60%) |
| Blur | Camera | The first clip blurs away and the second comes into focus. | Strength: 0 to 100% (default 60%) |
| Glitch | Camera | Torn, colour-shifted bands flicker between the clips. | Strength: 0 to 100% (default 60%) |
| Diamond | Wipe | A diamond opens from the centre. | Softness: 0 to 100% (default 10%) |
| Barn Doors | Wipe | Two edges open from the middle like barn doors; Direction sets which way. | Direction: Left, Right, Up, Down (default Left) · Softness: 0 to 100% (default 10%) |
| Blinds | Wipe | Slats open one after another, like window blinds. | Direction: Left, Right, Up, Down (default Left) · Softness: 0 to 100% (default 20%) |
| Checkerboard | Wipe | Squares turn over in a diagonal sweep, every other one a little later. | None |
| Shutter | Wipe | Black bars close from top and bottom, then open on the second clip. | Softness: 0 to 100% (default 10%) |
| Light Fade | Basic | The second clip shows first through the brightest parts of the first. | Softness: 0 to 100% (default 30%) |
| Flash | Basic | The picture overexposes into a bloom of light at the cut. | Strength: 0 to 100% (default 60%) |
| Elastic Slide | Slide | The second clip slides in, overshoots and springs back. | Direction: Left, Right, Up, Down (default Left) · Strength: 0 to 100% (default 60%) |
| Split | Slide | The first clip splits in half and the halves slide apart; Left or Right split it upright. | Direction: Left, Right, Up, Down (default Left) |
| Squeeze | Slide | The first clip is squeezed into one edge as the second stretches out. | Direction: Left, Right, Up, Down (default Right) |
| Pixelate | Camera | The picture breaks into blocks, the clips change, and the blocks sharpen. | Strength: 0 to 100% (default 60%) |
| Ripple | Camera | Rings spread from the centre like water while the clips mix. | Strength: 0 to 100% (default 60%) |
| Zoom Blur | Camera | A streaked rush towards the centre carries into the second clip. | Strength: 0 to 100% (default 60%) |
| Swirl | Camera | The picture twists into a whirl and unwinds as the second clip. | Strength: 0 to 100% (default 60%) |
