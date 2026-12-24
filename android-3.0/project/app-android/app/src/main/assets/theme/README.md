# Making an Emufii theme

This package is Emufii's own look with every value written out. Change what you want, zip it again, and
install it with **Settings → Appearance → My themes → Import a file**.

A theme is data only: colours, numbers, images, fonts and sounds. It never runs code. Anything you leave
out stays Emufii's, so a theme can be as small as one colour.

## The package

A `.emufiitheme` file is a plain zip. Its files sit at the root of the zip (zipping the folder that holds
them works too, the enclosing folder is dropped):

| Path | Required | What it is |
|---|---|---|
| `manifest.json` | yes | Name, author, version, id. See `manifest.schema.json`. |
| `tokens.json` | yes | Every value the theme sets. See `tokens.schema.json` and below. |
| `previews/card.png` | no | Shown in *My themes* next to the theme. 16:9, 1280×720 is plenty (`.png`, `.webp`, `.jpg`). |
| `fonts/*.ttf`, `fonts/*.otf` | no | Fonts named in `tokens.json`. 4 MB each at most. |
| `sounds/*.ogg`, `*.wav`, `*.mp3` | no | Sounds named in `tokens.json`. 2 MB each at most. |
| `images/*` | no | Pictures and textures named in `tokens.json` under `surfaces` (`.png`, `.webp`, `.jpg`). 8 MB each at most. |
| `LICENCE.txt`, `README.md` | no | Yours. |

No other file or folder is accepted. Limits: 20 MB for the zip, 64 MB once unpacked, 400 files, images up to
4096 px on their longest side.

### manifest.json

```json
{
  "format": "emufii-theme",
  "schemaVersion": 1,
  "id": "yourname.sakura",
  "name": "Sakura",
  "author": "Your name",
  "version": "1.0",
  "description": "Powder pink, soft wooden sounds.",
  "licence": "CC-BY-4.0",
  "minAppVersion": 63
}
```

- `id`: lowercase letters, digits, `.`, `_`, `-`, 3 to 64 characters. Keep it for every version of the
  theme: installing a package with an id already installed replaces it. **Change it from
  `emufii.template`** before sharing.
- `name` and `author`: 40 characters at most. `version`: 16. `description`: 300.
- `files` (optional): the SHA-256 of every other file, in lowercase hex. When it is there, every file must
  be listed and match, or the theme is refused. Themes shared by hand can leave it out.

## tokens.json

Five parts. A player can take each part from a different theme, so a theme that only sets sounds is a sound
pack, and one that only sets colours is a palette.

| Part in *My themes* | Keys in tokens.json |
|---|---|
| Colours | `palette`, `colors` |
| Backdrop | `backdrop` |
| Cursor and plates | `material`, `cursor` |
| Fonts | `fonts` |
| Sounds | `sounds` |

Colours are `#RRGGBB` or `#AARRGGBB` (alpha first, as on Android).

### palette

The colours the whole app is built from. Three modes: light (`day`, `shell.light`, `plate.light`…), dark
(`night`, `shell.dark`…) and OLED (`oled`, `*.oled`).

- `play.*`: the main accent, the cursor and the primary action (cyan in Emufii).
- `social.*`: friends and sessions (pink in Emufii).
- `depth.*`: the third tone, in the sky and some glows (violet in Emufii).
- `shell.*`: the floor behind everything. `plate.*`: the plates on it. `edge.*`: their hairlines.
- `ink.*`, `night.ink*`, `day.ink*`: text.
- `semantic.*`: good, warning, error and information.

**Text must stay readable.** The body text is checked against the plates it sits on (contrast 4.5:1),
and the primary action's label against its fill (3:1). If the palette fails, the whole Colours part is set
aside and Emufii's colours are drawn; *My themes* says so under the theme.

### colors

Colours drawn in one place each, named by where they are: `library.popups.hint`,
`server-sheet.flag-eu-blue`, `session-cartridge.slot-glow`… The template lists every one this version of
Emufii draws, at its default. A name this version does not know is skipped, so a theme made for a newer
Emufii still installs.

The colour of a game always comes from its cover. A theme sets how covers light the room, never what colour
a game is.

### backdrop

The light behind the library, one list for the light mode (`day`) and one for the dark (`night`), up to 6
glows each, drawn in order. Each glow is an ellipse:

- `x`, `y`: centre, as a share of the screen (`0` left/top, `1` right/bottom; -0.5 to 1.5).
- `rx`, `ry`: radii, same unit (0.05 to 1.5).
- `source`: where its colour comes from: `cover-a` and `cover-b` (the selected game's two cover tones),
  `play`, `social`, `depth` (the palette's accents).
- `alpha`: 0 to 0.6.

### material

The plates' shadows: `shadow-ink` (opaque colour), `reach` (0 to 6), and the strengths of the two shadows
in each mode (`spot-*`, `ambient-*`, 0 to 1). `shelf-light`, `shelf-dark`, `shelf-oled` (0 to 0.5) set how
strongly the shelf under the covers is lit.

### cursor

The pad's ring. `start-light`, `start-dark` and `end` are its gradient (`null` follows `play.bright`), always
drawn opaque. `band` (0.06 to 0.3) is the ring's thickness as a share of the target, `halo-*` and `edge-*`
(0 to 1) its glow and white edges, `breath-ms` (600 to 4000) one breath. Where the cursor goes and how it
moves are not a theme's to change: the cursor always stays visible.

### fonts

`body` and `titles`, each a path in `fonts/`. Titles fall back to the body font, the body to Figtree. Sizes,
weights and spacing stay Emufii's: the layout was measured for them. Prefer a font with a bold weight built
in; a regular-only font is emboldened by Android. The pad's key caps keep Figtree so the buttons stay
readable.

### sounds

One entry per sound, each a path in `sounds/`:

| Slot | When |
|---|---|
| `hover` | the cursor moves |
| `click` | a press |
| `confirm` | a choice is made |
| `pop` | a popup opens |
| `notify` | a notification |
| `toggle` | a switch flips |
| `tick` | a value steps |
| `card_touch`, `card_seat` | a cartridge is picked up, then clicks into place |
| `disc_draw` | a disc slides in |
| `notch_open`, `notch_close` | the status box opens and closes |

A sound the theme leaves out is Emufii's. A player who chose a folder of their own sounds keeps hearing
those: a theme never overrides the player's own settings, light/dark mode included.

### surfaces

Pictures laid on the app's surfaces, for the light mode (`day`) and the dark one (`night`). `night` is
optional: a surface it does not name uses the `day` picture. A surface with no picture is drawn as usual.

```json
"surfaces": {
  "day": {
    "page": { "image": "images/paper.jpg", "fit": "cover", "opacity": 1.0 },
    "page.library": { "image": "images/shelf.jpg", "fit": "cover", "opacity": 0.6, "tint": "#40221B26" },
    "plate": { "image": "images/grain.png", "fit": "tile", "opacity": 0.35 }
  },
  "night": {
    "page": { "image": "images/paper-night.jpg" }
  }
}
```

| Surface | What it is |
|---|---|
| `page` | The background of every page that has none of its own below. |
| `page.library`, `page.sessions`, `page.settings`, `page.store` | The background of that page. On the library it sits under the game's art, which still fades over it. |
| `plate` | Every plate: buttons' plates, lists, the status notch. A plate filled with a colour of its own (an accent, a state) keeps it bare. |
| `card` | Popups and cards (a game's menu, a theme's card, the friends list), the sheets that float over a page, and the plates the settings are read on. Falls back to `plate`. |
| `rail` | The rail on the left. Falls back to `plate`. |
| `strip` | The console tabs' strip and the buttons beside it. Falls back to `plate`. |
| `panel` | The second screen's background on a two-screen console. Falls back to `page`. |

| Key | Values | Default |
|---|---|---|
| `image` | A file in `images/`. Required. | |
| `fit` | `cover` (fills, cropped, centred), `tile` (repeated from the top left at its own size: one pixel of the picture on one pixel of the screen), `stretch` (fills, deformed). | `cover` |
| `opacity` | 0 to 1: how much of the picture shows over the surface's own colour. | 1 |
| `tint` | A colour laid over the picture, `#AARRGGBB` or `#RRGGBB`. | none |

Pictures larger than 2048 px on a side are read at half size or less; a tile still repeats at the size of the file.
Text must stay readable: the surface's own colour from `palette` is still what the contrast check looks at, so keep
it close to the picture's tone.

A surface looks for its own picture first, in `night` then in `day`, and only then for its fallback's: a `card`
named in `day` alone is kept at night, even over a `plate` that `night` names. The black (OLED) mode uses `night`.
A page's picture covers the sky and its planet; under an `opacity` of 1 they show through it. Each plate crops or
repeats the picture for itself: `tile` suits plates, `cover` suits pages.

### layout

Moves, resizes or hides the blocks of a page. Each key is a block's id; `assets/theme/layout-blocks.json` in
the app's sources lists them all with where Emufii puts them on an 833 × 468 dp screen.

```json
"layout": {
  "home.shelf": { "dy": -12 },
  "home.logo": { "dx": -120, "scale": 0.8 },
  "shell.status": { "hidden": true }
}
```

| Key | Values | Default |
|---|---|---|
| `dx`, `dy` | Dp from the block's usual place, right and down positive, -2000 to 2000. | 0 |
| `scale` | 0.6 to 1.6, around the block's centre. | 1 |
| `hidden` | `true` removes the block. Only blocks marked `hideable` can be hidden. | false |

| Block | Page | What it is | Can be hidden |
|---|---|---|---|
| `shell.rail` | every page | The rail of tabs on the left, or the bar at the foot with `"flow": "row"`. | no |
| `shell.status` | every page | The notch with Wi-Fi, battery and time. | yes |
| `home.logo` | library | The selected game's logo, with the whole band it sits in. | yes |
| `home.strip` | library | The name of what the row shows, at the start of the line under it. | no |
| `home.options` | library | The Options key, at the end of the line under the row. | no |
| `home.apps` | library | The way to the apps, on the line under the row; the way back to the games while they show. | no |
| `home.shelf` | library | The row of games, and the row of apps that takes its place. | no |
| `sessions.title` | sessions | The title and the count of open rooms. | yes |
| `sessions.search` | sessions | The room search: at the end of the page's foot beside a rail, in the title's line without one. | no |
| `sessions.refresh` | sessions | The refresh button, after the search. | no |
| `sessions.tickets` | sessions | The row of rooms. | no |
| `sessions.code` | sessions | The friend's code field at the foot of the page. | no |
| `sessions.hints` | sessions | The key hint beside the friend's code, shown while no room is open and the refresh button is not on that line. | yes |

Two entries of `layout` are not moves:

```json
"layout": {
  "shell.rail": { "flow": "row" },
  "shell.notices": { "corner": "bottom-start", "enter": "vertical" }
}
```

| Key | Values | Default |
|---|---|---|
| `shell.rail` `flow` | `"row"` lays the rail flat at the foot of the screen, as the bar a phone held upright already has; pages take the room it frees on the left. `"column"` is the rail. | `"column"` |
| `shell.notices` `corner` | `"top-end"`, `"top-start"`, `"bottom-end"`, `"bottom-start"`: where notifications stack. | chosen by Emufii, top right unless the cursor is there |
| `shell.notices` `enter` | `"side"`: through the screen's side edge. `"vertical"`: through the top or bottom edge of the corner; needs a `corner`. | `"side"` |

A flat rail can still take `dx`, `dy` and `scale`. On a two-screen console with its panel on, the rail stays
upright. With `"vertical"`, only the notification at the head of the stack comes through the top or bottom
edge, and only while the status notch is not in that corner and the flat rail does not run under it:
otherwise it comes from the side, so a plate never crosses another.

A block moves alone: its neighbours stay where Emufii puts them, and a hidden block leaves its room empty.
The pictures and lights behind a block (the game's art, the glow behind a room) do not follow it; the floor
under the games does, up and down. The pad's cursor and the finger follow the block wherever it goes; a hidden block keeps its
key, so hiding the notch leaves ZR opening its quick settings.

The app keeps every block wholly on its screen: a move that would push one past an edge stops at the edge,
at the block's drawn size, and a block scaled larger than the screen is centred on it. The only part allowed
past an edge is what Emufii itself already puts there. Offsets are in dp, not a share of the screen: a
layout made on one console lands differently on a larger one, so check it on the devices you make it for.

The library's grid and list views, the settings and the bottom screen of a two-screen console have no
blocks. On two screens the top screen's logo, the rail and the sessions blocks take the same ids.
Settings are never moved, so a theme can always be changed or removed from there. Holding Start and Select
together for two seconds goes back to Emufii's own look from anywhere.

## Checking your theme

- After installing, open the theme in *My themes*: anything adjusted on install (a value out of its bounds, an
  unknown name) is listed under it.
- **Try for 30 s** wears it without changing your mix.
- If Emufii closes twice right after starting with a theme, it puts its own look back by itself.
