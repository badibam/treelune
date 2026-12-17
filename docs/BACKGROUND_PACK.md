# Background packs

A background, what a tile or a page shows behind its content, is made of a scene (a landscape), of decorations, or of both. The app draws no image itself: whoever makes them, by hand, with a tool of their own or with an AI, makes the images outside the app, describes them in a JSON file and puts all of it in a pack, a `.zip`. The user imports it from the Background page of a zone's or a tool's settings (« Import a pack »). A pack holds no data of the user's and can be shared as it is.

A `.zip` holds a `scene.json`, a `lot.json`, or both (a scene that brings its own decorations), and the PNG images they name, anywhere in the archive. Anything else is left out.

## A scene

```json
{
  "id": "lake",
  "name": "Lake at night",
  "description": "A wooden hut in the middle, a lake across the lower third, a boat on it, the moon at the top right.",
  "credit": "Drawn by …",
  "size": [288, 640],
  "cell": 56,
  "render": "pixels",
  "dimensions": [
    {"name": "time", "values": ["day", "night"], "start": "day"},
    {"name": "fireflies", "values": ["none", "many"]}
  ],
  "layers": [
    {"name": "sky", "images": [
      {"file": "sky-day.png", "when": {"time": "day"}},
      {"file": "sky-night.png", "when": {"time": "night"}}
    ]},
    {"name": "boat", "place": [100, 500, 30, 12], "images": [{"file": "boat.png"}]},
    {"name": "fireflies", "place": [40, 300, 200, 120], "frames": 12, "fps": 8,
     "images": [{"file": "fireflies.png", "when": {"fireflies": "many", "time": "night"}}]}
  ],
  "content_above": "boat"
}
```

- `id`: the name the app keeps it under, lower case and hyphens; an import of an id the app has already asks before replacing it.
- `description`, optional: what it shows and where, and what each dimension changes. The app's AI, which sees no image, frames the scene by it; a lot takes one too.
- `size`: the scene's width and height in its own pixels. Draw it taller than a tile: the same scene serves every size of tile and the page, which runs through its height as it scrolls. Two screens high for a real descent from the sky to the ground, one for a scene that barely moves.
- `cell`: how many of its pixels make one cell of the tiles' grid (a quarter of the grid's width). The grain is then the same on every tile and every phone, and a 1×1 tile shows the same part of the drawing everywhere. Draw the subject in the middle: a tile frames the scene by a position in percent, the middle by default.
- `render`: `pixels` (each pixel drawn as a square of whole screen pixels, never smoothed) or `smooth` (a picture, by default).
- `dimensions`: what can change in the scene, each a closed list of named values. A tile sets a dimension by weights on its values (`time: day 30, night 70`), never a layer. `start` is the value a tile shows first, the first one by default. A shared vocabulary (time of day: day, dusk, night; season: summer, winter) lets a scene and decorations from elsewhere follow the same setting.
- `layers`: from the back to the front. A layer's `images` each say in `when` the values they show at, naming only the dimensions that concern them; an image that names none always shows. An image shows at the product of the weights of the values it names: between two images of the same drawing in two colours, a mix is the night falling; between two different drawings, one seen through the other. Three dimensions per layer at most is advice: a layer's images are the product of their values.
- `place`: `[x, y, width, height]` in the scene's pixels, a layer smaller than the scene; all its images have that size. Without it, a layer covers the whole scene.
- `frames` and `fps`: a layer that moves is a sheet, its steps side by side in one PNG, each `place`'s size, shown one after the other at `fps` steps a second. A GIF is converted to a sheet: a sheet keeps every pixel's transparency, where a GIF has a pixel opaque or not.
- `content_above`: the layer the tile's content (its icons, its texts) comes right above; without it, the content is in front of every layer. What is above the content passes in front of it: keep it light (a branch, falling snow), never over a text.

## A lot of decorations

```json
{
  "id": "halloween",
  "name": "Halloween",
  "description": "Cobwebs, a lantern lit at night, a ghost that floats, a vine, falling snow.",
  "cell": 56,
  "render": "pixels",
  "dimensions": [{"name": "time", "values": ["day", "night"]}],
  "pieces": [
    {"name": "web", "kind": "corner", "images": [
      {"file": "web-tl.png", "at": "top_left"}, {"file": "web-tr.png", "at": "top_right"}
    ]},
    {"name": "lantern", "kind": "edge", "y": 30, "images": [{"file": "lantern.png", "at": "left", "when": {"time": "night"}}]},
    {"name": "ghost", "kind": "free", "x": 50, "y": 40, "frames": 4, "fps": 4, "images": [{"file": "ghost.png"}]},
    {"name": "vine", "kind": "frieze", "images": [
      {"file": "vine-start.png", "at": "top", "part": "start"},
      {"file": "vine.png", "at": "top", "part": "middle"}
    ]},
    {"name": "snow", "kind": "ambiance", "frames": 8, "fps": 6, "images": [{"file": "snow.png"}]}
  ]
}
```

Decorations adorn the tile's frame, not the landscape's world. A lot offers pieces, which the user places one by one; each piece has the size its pixels give at the lot's `cell`, the same on every tile, and a zoom set where it is placed.

| `kind` | Placed | Images |
|---|---|---|
| `corner` | in a corner | one per corner offered, `at`: `top_left`, `top_right`, `bottom_left`, `bottom_right` |
| `edge` | along an edge, at a place along it | one per edge offered, `at`: `top`, `right`, `bottom`, `left` |
| `free` | anywhere, its middle at `x` and `y` | one |
| `frieze` | along a whole edge, its middle repeated, the last repetition cut by the edge | per edge offered, a `middle`, and an optional `start` and `end` (`part`) |
| `ambiance` | over the whole surface, its image repeated | one |

- A piece's orientation at each corner or edge is its drawing's: the app turns and flips nothing. Another variant is another piece.
- `x` and `y` are where a piece placed starts, in percent of the tile, the middle of the piece at that point: 0 is its middle on the left edge, half of it outside. A piece moves on its own only by its sheet; anything else (a ghost crossing) is a program, written on the tile.
- The images of one piece at one spot and part have one size, its steps side by side.
- `dimensions`: those its pieces follow, by name, as a scene's; a dimension of the same name as the scene's is the same setting.

## The files of an image

Beside each image `X.png`, three optional companions, of the same size, never named in the description:

- `X.dark.png`, its version for the dark mode, which may change shape (one window lit more). Without it, `X.png` shows in both modes.
- `X.tint.png`, the part that takes the colour set for the zone or the tool: a grey PNG, its lightness the shade, its transparency the strength, laid over the image in that colour. Without a colour set, the image as drawn. A shared scene so carries no colour chosen, and the same hut has two roofs on two zones.
- `X.dark.tint.png`, that of the dark version, `X.tint.png` otherwise.

## Weight

An image is held once, shared by every tile and the page that show it; only the images shown are read. Drawing costs by the area covered on the screen, not by the image's size. What weighs is a page that moves: a sheet drawn as small as what moves in it (fireflies in their corner, not across the whole scene). A phone without the memory for an image leaves its layer empty and says so.
