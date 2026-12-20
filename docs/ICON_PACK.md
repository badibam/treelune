# The icon pack

An icon pack brings icons into Treelune's vocabulary, beside Lucide's, which is built in. Anyone can make one, by hand, with a tool of their own or with an AI: the person imports it in Settings › Interface › Icons, as a `.zip` or as files chosen together. This document is the whole contract; `scripts/icon_pack.py` makes the `.zip` from a folder.

## An icon

An icon is named by its file, in lower case, every run of other characters a hyphen (`My Hut.png` is `my-hut`). It is one of two kinds.

**A drawing in one ink**, an SVG (`hut.svg`): shapes of a single colour, which each theme tints and may redraw in its own way. A second colour, a gradient, an image or a transform is refused, said in words.

**A picture in its own colours**, a PNG, with up to four optional files beside it:

| File | What it is |
|---|---|
| `hut.png` | The picture. Transparent around the drawing. |
| `hut.dark.png` | Its version for the dark mode. Without it, the picture serves both. |
| `hut.tint.png` | The part that takes the colour the person set for the zone or the tool. |
| `hut.dark.tint.png` | The tinted part of the dark version. Without it, `hut.tint.png` serves both. |
| `hut.mono.png` | Its silhouette, for where one ink alone shows: the status bar, a texture, a chart. Only its transparency counts. Without it, the app makes one from the picture, light areas plain, dark ones faded. |

The files of an icon all have the same size, or the icon is refused. It is a still image: nothing in it moves.

## The tinted part

It holds that part alone (the roof, the sail), in greys, the rest transparent, at the same place as in the picture, which it covers. Each of its pixels says two things:

- **its grey, the shade**: the middle grey (128) is the colour exactly, a lighter one goes towards white, a darker one towards black;
- **its opacity, the strength**: opaque, it replaces the picture; half transparent, it tints it.

Both are standard operations: the grey laid on the colour by the blend mode `hard-light`, the result laid on the picture as usual (`normal`). So a web page or a drawing program shows the icon before it is imported.

Without a colour set, the part is not laid: the picture must be whole without it. Without `hut.dark.tint.png`, the same part serves the light and the dark version, whose shapes are then the same; with it, the dark version may change shape. The colour is the theme's own for that name, deep on a light page, light on a dark one.

## Size

512 pixels across at most. A larger smooth picture is brought down to it. A drawing in pixels may come enlarged, each of its pixels a square: it is brought back to its own size, and refused when that size is over 512. Small drawings keep the app light: a drawing in pixels of 32 to 64 across, or a smooth picture of 256, is plenty.

## The pack.json

Optional, at the root of the `.zip`:

```json
{
  "id": "harbour",
  "name": "Harbour",
  "credit": "CC0, drawn by its author",
  "restyle": false,
  "pixel": 44,
  "icons": [{ "name": "hut", "tags": ["house", "home", "cabin"], "categories": ["places"] }],
  "categories": [{ "id": "places", "icon": "hut" }]
}
```

| Field | What it is |
|---|---|
| `id` | The prefix of its icons' stored names (`harbour/hut`), kept for good: importing a pack of the same id replaces it, its icons still found. Without one, an id is drawn at random. |
| `name`, `credit` | Shown beside the pack; `credit` says its licence and its author. |
| `restyle` | Whether every theme redraws its icons. `false` lays them as drawn. The retro theme brings a picture that is redrawn to its own grid of 22 pixels, in colours: right for a smooth picture, harmful to a finer drawing in pixels. The e-reader theme shows any picture in black and white. The other themes lay a picture as it is either way. Without `restyle`, the app tells: an SVG pack of even strokes and smooth pictures are redrawn, anything else is laid as drawn. |
| `pixel` | How many pixels across its icons are drawn in. Without it, the app finds it when the drawing is clear-cut: enlarged squares, or at most 128 across, in at most 64 colours, without half-transparent edges. |
| `icons` | For each icon, the words it is searched by, in English first, and its categories. An icon left out is found by the words of its name. |
| `categories` | The pack's categories, each with the icon that stands for it. |
