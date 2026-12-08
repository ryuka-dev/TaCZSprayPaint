# TaCZ Spray Paint configuration

This document covers the mod's configuration files and commands: crafting switches, odds, series, custom finishes,
painting a finish by hand, and giving spray cans. Everything is set up through files, with no code. Clients do not need to install anything else.

## Configuration folder

The files are in `config/taczspray/`: under the server's folder on a dedicated server, under the game folder in single
player.

```
config/taczspray/
  settings.toml          settings: crafting switches, odds, what plain spray cans draw from
  series/<id>.json       series (like weapon cases)
  finishes/<id>/         custom finishes, one folder each: pattern.png and finish.json
                         (or paint.png, for a finish painted by hand)
  studio/<name>/         work folders of finishes being painted by hand (not loaded)
  examples/              this document and examples (not loaded)
```

When a player joins, the server sends them the series names and the names and patterns of custom finishes.

## Applying changes

Run `/reload` or restart after a change. A file with an error is skipped, and the log gives the file and the reason;
the other files load as normal.

## Examples

On the first start the mod writes this document and some examples into `config/taczspray/examples/`. Nothing in that
folder is loaded. To use an example, copy it to the matching place outside `examples/`:

- `examples/series/metal.json` to `config/taczspray/series/metal.json`
- the whole folder `examples/finishes/example_copper/` to `config/taczspray/finishes/example_copper/`

Once `examples/` is deleted, it is not written again.

## Settings (`settings.toml`)

The file is created on the first start, with a comment on each setting.

| Setting | Default | Description |
|---|---|---|
| `[crafting] spray_can` | `true` | Whether spray cans can be crafted. When off, the recipe does not exist (it is not in the recipe book or JEI either), and spray cans only come from `/taczspray give`. |
| `[crafting] spray_case` | `true` | Whether spray can cases can be crafted (eight spray cans and a diamond). A case gives ten finishes at once and the player picks one. |
| `[crafting] paint_remover` | `true` | Whether paint remover can be crafted. |
| `[odds] grades` | `[]` | Weights for the five grades (standard, modified, custom, collector's, unique). Empty uses the default, `[79.92, 15.98, 3.2, 0.64, 0.26]`. A weight can be 0, and the weights need not add up to 100. A grade weighted 0 never comes from plain spray cans, or from series without their own `grades`. Cans for one specific finish are not affected. |
| `[odds] wear_bands` | `[]` | Weights for the five wear levels (factory new, minimal wear, field-tested, well-worn, battle-scarred). Empty uses the default, `[3, 24, 33, 24, 16]`. For example, `[3, 24, 33, 0, 0]` never gives the two most worn. A custom finish with a `wear` range only comes out within that range, by these weights. If the whole range falls in levels weighted 0, the range takes precedence. |
| `[plain_can] series` | `""` | The series plain spray cans draw from. Plain cans are crafted cans and cans given without a series or a finish. Empty draws from every finish, except custom finishes with `"plain_cans": false`. If the series does not exist, plain cans cannot be used and show the reason. |

An invalid value, such as a negative weight or a number of weights other than five, is not used, and the log gives
the reason. The file is left as written; it is not rewritten automatically.

### Changing recipes

Recipes can be replaced with a data pack. Put a `pack.mcmeta` and `data/taczspray/recipes/spray_can.json`
(`data/taczspray/recipe/spray_can.json` on Minecraft 1.21.1) in `world/datapacks/my_recipes/` to replace the
spray can's recipe. On Minecraft 1.20.1:

```json
{
  "type": "minecraft:crafting_shaped",
  "pattern": [" N ", "IDI", " I "],
  "key": {
    "N": {"item": "minecraft:iron_nugget"},
    "I": {"item": "minecraft:iron_ingot"},
    "D": {"tag": "forge:dyes"}
  },
  "result": {"item": "taczspray:spray_can"}
}
```

On Minecraft 1.21.1 the dye tag is `c:dyes`, and the result is written `"result": {"id": "taczspray:spray_can"}`.

The spray can case's recipe file is `spray_case.json`, the paint remover's is `paint_remover.json`. A replaced recipe
is no longer controlled by the crafting switches above; to keep the switch, add this line to the recipe:
`"conditions": [{"type": "taczspray:craftable", "item": "spray_can"}],` on 1.20.1, or
`"neoforge:conditions": [{"type": "taczspray:craftable", "item": "spray_can"}],` on 1.21.1. KubeJS and CraftTweaker
can also change recipes.

## Commands

### Giving spray cans and cases

```
/taczspray give <players> [count]                  plain spray cans
/taczspray give <players> series <series> [count]  spray cans of a series
/taczspray give <players> look <pattern> [count]   spray cans for one specific finish
/taczspray give <players> case ...                 the same, giving spray can cases
```

For example, `/taczspray give @a case series metal 1` gives every player one case of the `metal` series.

- Requires permission level 2. Series and patterns tab-complete.
- Any plugin or mod that can run commands can use it: shops, crates, vote rewards, quests.
- Items that do not fit in a player's inventory drop at their feet.

### Picking from a case

`/taczspray choose` reopens the pick screen of a spray can case. Every player can use it, holding the gun the case
was opened on. Until the player picks, the ten finishes are stored on the gun, so closing the screen loses nothing.

### Spraying rules

- A can for one specific finish still rolls the wear and where the pattern sits, so every gun comes out different.
  A case for one specific finish gives that finish with ten different amounts of wear.
- If a can cannot be used on the gun in the player's hand, it shows the reason and is not used up. This happens when
  the series has been deleted, the series has no finish for that gun, or the gun does not have the given finish.

### Built-in patterns

`sakura`, `celadon`, `ice`, `rust`, `lava`, `neon`, `hazard`, `candy`, `marble`, `brass`, `dots`, `sunset`, `waves`,
`tartan`, `brushed`, `chrome`, `anodized`, `gold`, `titanium`. A custom finish's pattern name is `custom_<folder>`.

The mod also has finishes painted by hand, each for one gun: `amethyst` (AK-47), `diamond` (M4A1), `emerald` (AWP),
`gilded` (Desert Eagle) and `redstone` (Vector). They are of the unique grade, so a plain can gives one about once in
four hundred sprays on that gun; a fifth weight of 0 in `[odds] grades` keeps them out of plain cans. In a series and
with `/taczspray give` they work like any pattern, on their own gun only. They need TaCZ 1.1.7 or later.

## Series (`series/<id>.json`)

A series is a set of patterns with its own odds, like a weapon case. The file name is the series id, using only
lower-case letters, digits and `_`.

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属收藏"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0]
}
```

- `name`: the series name, shown in the spray can's tooltip. Either one name, or one per language, using the game's
  language codes (`en_us`, `zh_cn`, `de_de` and so on). If the player's language is missing, another variety of the
  same language is used (a `zh_tw` player sees the `zh_cn` name), then English.
- `looks`: the patterns in the series. A gun only gets the patterns it has. A pattern that does not exist is skipped,
  and the log says so.
- `grades` (optional): five grade weights, written as in `[odds] grades`. When left out, the value from the settings
  is used, or the default if the settings have none.

## Custom finishes (`finishes/<id>/`)

Each finish is a folder holding `pattern.png` and `finish.json`. The folder name uses only lower-case letters, digits
and `_`, at most 40 characters. The finish's pattern name is `custom_<folder>`; use it in series, in cans for one
specific finish, and in commands.

**`pattern.png`**: a square image that tiles seamlessly, 8 to 128 pixels a side. It is repeated over the gun like
the built-in patterns. Transparency is ignored. The gun's own shading, wear and dirt are laid over the pattern, so
flat colours work well too.

**`finish.json`**:

```json
{
  "v": 1,
  "name": {"en_us": "Polished Copper", "zh_cn": "抛光紫铜"},
  "grade": 3,
  "cover": "full",
  "wear": [0.0, 0.5],
  "guns": ["tacz:ak47", "tacz:m4a1", "tacz:deagle"],
  "projection": "side",
  "anim": [{"type": "sweep", "period": 3.0, "width": 4, "strength": 0.5}],
  "material": {"smoothness": 0.8, "metal": true},
  "plain_cans": false
}
```

`v` and `grade` are required; everything else is optional.

| Field | Default | Description |
|---|---|---|
| `name` | the folder name | The finish name. Either one name, or one per language. |
| `grade` | (required) | 1 standard, 2 modified, 3 custom, 4 collector's, 5 unique. Sets the name's colour and how often it comes out. |
| `cover` | `"shell"` | What gets painted. `"shell"` paints only the gun's outer shell, as the lower grades do; `"full"` paints the whole gun. |
| `wear` | `[0, 1]` | The least and the most wear. |
| `guns` | every gun | TaCZ gun ids it applies to. Only guns with built-in finishes (the default gun pack's) are supported; others are skipped, and the log says so. |
| `projection` | `"box"` | How the pattern is laid on. `"side"` projects it from the side of the gun, so stripes and waves keep one direction; `"box"` lays it on each face in that face's own direction. |
| `pixel` | `0.25` | The size of one pattern pixel on the gun, in model units (1/16 of a block), from 0.05 to 2. |
| `anim` | none | Moving effects, at most 8; see below. |
| `material` | plain paint | The material under shader packs that support LabPBR: `smoothness` from 0 to 1, and `metal` for whether it is metal. No effect without such a shader pack. |
| `plain_cans` | `true` | When `false`, plain spray cans never give this finish; it only comes from a series, a can for this finish, or a command. |
| `on_inspect` | none | What the finish does while its gun is inspected; see [When the gun is inspected](#when-the-gun-is-inspected-on_inspect). |
| `glass` | `0` | How see-through the paint is, from 0.05 (barely) to 0.85 (very clear); 0 is ordinary paint. Seen only in first person, and on TaCZ 1.2.0 on the reveal and case screens; see [who sees this](#glass-hidden-parts-and-an-item-inside). |

The `type` of each `anim` entry can be:

| `type` | Effect | Parameters |
|---|---|---|
| `sweep` | A band of light moving along the gun, good for metal | `period` in seconds; `width` in model units, at most 64; `strength` from 0 to 1 |
| `pulse` | A glow that comes and goes | `period`; `amount` from 0 to 2 |
| `hue` | The colour shifts back and forth | `period`; `degrees`, from -180 to 180 |
| `flow` | The pattern moves | `speed` in pattern pixels per second, from -64 to 64 |

A `period` must be over 0 and at most 3600.

There can be at most 64 custom finishes, painted ones included. A `pattern.png` over 1 MB is not read. After `/reload`, players see new
finishes without rejoining, and no resource pack is needed.

### The picture a finish is shown by (`icon.png`, `icon.gif`)

On the reveal's reel and among the ten of a case, every finish is shown by a small square picture. A pattern is shown
by its pattern. A finish painted by hand is shown by the gun itself, drawn there with the finish on it: its picture
is the gun's texture laid out flat, which tells nothing of how the gun looks.

To choose the picture yourself, put `icon.png` or `icon.gif` in the finish's folder. This works for patterns and
painted finishes alike.

- A square picture, 16 to 64 pixels a side, drawn with hard pixels. Where it is transparent the cell's dark
  background shows.
- A cell is 40 pixels of the interface a side in a case and 60 on the reel, so a picture of 20 or 40 pixels a side
  keeps its pixels even in both. The grade's colour covers the lowest tenth of a cell.
- A GIF plays in a loop. It may have at most 32 frames, and its frames times its side times its side may be at most
  65,536: 16 frames at 64 pixels, 32 frames at 45 pixels or fewer. A frame stays for at least 0.04 seconds; one
  with no delay of its own stays for 0.1.
- A folder holds one of the two. With both, or with a picture that breaks these rules, the finish is left out and
  the log says why. A file over 1 MB is not read.
- The server sends the icon to players with the finish. Icons count towards the 8 MB all pictures may take together.

### When the gun is inspected (`on_inspect`)

A finish can do something of its own while its gun is inspected: grow brighter, send a band of light along the gun,
switch its lit parts on or off, or move the items inside it. `on_inspect` in `finish.json` lists key frames on a clock that starts with the
inspection:

```json
"on_inspect": [
  {"t": 1.2, "roll": 0},
  {"t": 1.8, "roll": 360, "ease": "in"},
  {"t": 7.0, "roll": 3600, "ease": "out"}
]
```

This turns the item inside the gun about its own length: from 1.2 seconds on it gathers speed through one turn, then
slows down through nine more and stops at 7 seconds.

A frame has `t`, the seconds since the inspection began, and the values it sets. A value is where its frame says at
that frame's `t`, and gets there from the frame before that set it in the way the frame's `ease` says: `linear`
(the default), `in` (slow at first), `out` (slow at the end) or `in_out`. Each value goes by the frames that name
it, so two values need not share their frames.

| Value | At rest | What it does |
|---|---|---|
| `roll` | 0 | Turns the item inside about the line it lies along, in degrees, from -36000 to 36000. An item laid along the barrel turns as a drill does, its two ends staying where they are. On top of its own `roll`. |
| `spin` | 0 | Turns the item about the upright axis, in degrees, from -36000 to 36000, on top of its own `turn` and `spin`. |
| `tilt` | 0 | Leans the item further in its own plane, in degrees, from -360 to 360. |
| `lift` | 0 | Raises the item, in model units, from -4 to 4. |
| `size` | 1 | The item's size, times its own, from 0.25 to 4. |
| `glow` | 0 | The whole gun brighter, its bright places the most, from 0 to 1. |
| `sweep` | none | Where a band of light lies along the gun: 0 at the muzzle, 1 at the other end, from -0.2 to 1.2, both of which are off the gun. The band is there only between the first frame that sets it and the last. |
| `lit` | the finish's `lit` | How much of `lit.png` shows in place of the paint, from 0 to 1; see [Parts that light up](#parts-that-light-up-litpng). |

- There may be at most 32 frames; `t` goes from 0 to 30, each frame later than the one before.
- A value's first and last frames have to set it to its rest, so that nothing jumps: for `roll` and `spin` a whole
  number of turns (0, 360, 720 and so on) is rest, and for `lit` the finish's own `lit`. A value needs at least two
  frames.
- `roll`, `spin`, `tilt`, `lift` and `size` move the items of `inside`, all of them alike, which only a painted
  finish has. `lit` needs a painted finish with a `lit.png`. `glow` and `sweep` work on any custom finish.
- A finish whose `on_inspect` breaks these rules is left out, and the log says why.
- The clock starts when TaCZ starts the gun's inspection animation and runs to the last frame even when the
  inspection is cut short. Inspecting again while it runs does not start it over; taking another gun in hand stops
  it. A gun pack whose gun has no animation named `inspect` gives the clock nothing to start on.
- How long a gun's inspection takes is in its gun pack: `animation_length` of `inspect` in the gun's file under
  `animations/`. The AK-47's is 7.7 seconds.
- Only the player holding the gun sees it, in first person: TaCZ plays an inspection for nobody else.

## Painting a finish by hand

A finish can also be painted straight onto one gun, the way a skin is painted, instead of being a repeating pattern.
It is painted in [Blockbench](https://www.blockbench.net/) while the game is running, and the gun in your hand
changes every time you save. Any player can do this, in single player or on any server: the commands below run on
the player's own computer and need no permission. The guns that can be painted are the ones this mod has finishes
for, which are those of TaCZ's own gun pack.

### Painting

1. In the game, hold the gun and run `/taczpaint new <name>`. The name uses only lower-case letters, digits and `_`,
   at most 40 characters. The mod writes a work folder, `config/taczspray/studio/<name>/`, and the chat message has a
   link that opens the folder its model is in.
2. In Blockbench, open `models/gun.geo.json` from the work folder (File > Open Model, or drag the file in). The gun
   shows up with its texture on it. Use the desktop app: the web version cannot save back to the file.
3. Switch to Paint mode and paint on the gun. Save with Ctrl+S. About a second later the gun in the game shows what
   you painted, and so does every other gun of that kind you can see.
4. `/taczpaint wear <0 to 1>` shows the painting at that much wear, for example `/taczpaint wear 0.6`.
5. `/taczpaint stop` closes the painting, and guns look as they did. Leaving the world closes it too.
   `/taczpaint open <name>` goes on with it later.

Only what you paint becomes the finish; the rest of the gun keeps its own look. Unworn paint looks in the game as it
does in Blockbench, each face as you painted it. On a worn gun the paint gets darker and dirtier, and it comes off
only where you say it does (see [Where the paint comes off](#where-the-paint-comes-off)). To get
the gun's own look back in one spot, erase there: what is transparent in the saved texture counts as not painted. To
start over, copy `original.png` from the work folder over `textures/entity/gun.png`. Once nothing is painted and
nothing is marked as glass any more, the finish's pictures are taken out of the finish folder again.

For finer detail, make the texture 2 or 4 times as large: right-click the texture, Resize Texture..., set **Mode** to
**Scale**, and double or quadruple both sizes. The largest side allowed is 1024 pixels, so a gun whose texture is
512 pixels can only be doubled. A picture also has to pack to 1 MB or less to be sent to players. Noise and fine
gradients all over a large texture can go past that; the game says so when it happens, and flatter colours or a
smaller size bring it back under.

The work folder holds the gun pack's own models and textures, so it stays on your computer. Leave `original.png`,
`far_original.png` and `studio.json` as they are.

The finish folder of a painting is written from its work folder each time the painting is read: a picture there that
the work folder does not account for is replaced or removed. So change the pictures in the work folder, not in the
finish folder. `finish.json` is yours to edit and is never written over.

### Stocks and longer magazines

The model holds every part that belongs to the gun itself, also the ones it shows only with an attachment on: its
own stocks and their adapter, a sight mount, and its longer magazines (`mag_extended_1`, `mag_extended_2` and
`mag_extended_3` in Blockbench's outliner, one for each level of extended magazine). What you paint on them wears,
moves with the finish's effects and can be glass, like the rest of the gun.

- In Blockbench they all lie where they sit on the gun, on top of one another. Hide the ones you are not painting
  with the eye next to their names in the outliner: to paint a longer magazine, hide `mag_standard` and the other two
  levels.
- On many guns the three levels are one magazine drawn once, and painting one paints all three. On others each level
  has a picture of its own.
- To see them in the game, put the attachment on the gun.
- The far model has the standard magazine only, whatever is on the gun.
- Attachments that are items of their own (scopes, muzzles, grips, most stocks) bring their own model and texture.
  They are not part of the gun and are not painted.

### Where the paint comes off

Wear never takes away what you painted unless you mark where it may. Without marks the painting stays whole however
worn the gun is, and only darkens. To let it wear, mark the places on a second texture, `textures/entity/wear.png`
in the work folder:

1. Drag `wear.png` into Blockbench as a second texture and click it in the Textures panel, so that the gun shows
   it. It is a dark, bluish copy of the gun's texture, there so that you can see where you are.
2. Paint over the places where the paint should come off. How bright the mark is says how readily:

   | Mark | On a worn gun |
   |---|---|
   | White | Comes off early, and is gone altogether once the gun is badly worn |
   | Mid grey (128) | Comes off as the paint of the built-in finishes does |
   | Dark grey | Holds on longer |
   | Nothing, or black | Never comes off; it only gets darker and dirtier |

3. Save, and look at it with `/taczpaint wear 0.6`. Click `gun.png` in the Textures panel to go on painting.

Where paint comes off, the gun's own look shows under it. Within the places you marked, which spots go first follows
the gun's shape, edges and exposed parts before sheltered ones, with scratches that differ from gun to gun. So a
picture in the middle of the gun can be left unmarked and stay whole, while the paint around it is marked grey and
wears as usual.

The marks do not need the painting's size: either may be 1, 2 or 4 times the gun's texture. To clear the marks, erase
them or delete `wear.png`; the next `/taczpaint open` writes a fresh one.

### Glass, hidden parts and an item inside

**Who sees this.** Only you, in first person, and on TaCZ 1.2.0 also on this mod's reveal and case screens.
Everywhere else TaCZ draws a simpler model of the gun (TaCZ calls it the LOD model; this guide calls it the far
model), and on TaCZ 1.1.6 to 1.1.8 it draws it on those screens too. The far model is always solid: glass shows as
ordinary paint, hidden parts are still there, and nothing is inside. So with TaCZ's default settings other players
never see what this section describes: not on the gun in your hands, not in an item frame, not on the ground. A
player who raises `GunLodRenderDistance` in `config/tacz-client.toml` (0 by default) sees the full model, and these
effects, on guns within that many blocks.

Parts of the gun can be made see-through like glass, or left out altogether. Both are marked on a third texture,
`textures/entity/glass.png` in the work folder:

1. Drag `glass.png` into Blockbench as another texture and click it in the Textures panel. It is a dark, reddish
   copy of the gun's texture (the one for wear is bluish).
2. Paint over the places that should be glass or should not be drawn:

   | Mark | In the game |
   |---|---|
   | White | Not drawn at all: the part is gone |
   | Light grey | Clear glass |
   | Mid grey (128) | Half see-through |
   | Dark grey | Barely see-through |
   | Nothing, or black | Solid, as always |

3. Save. Click `gun.png` in the Textures panel to go on painting.

To clear a mark, paint black over it or erase it; deleting `glass.png` clears them all, and the next
`/taczpaint open` writes a fresh one. Like the wear marks, `glass.png` may be 1, 2 or 4 times the gun's texture,
whatever the painting's size; each pixel of the painting takes the mark at its place, so marks finer than the
painting gain nothing.

Mark in white, black and greys, on this texture and on `wear.png`. A soft brush is fine: a mark laid on at half
strength counts as half as bright, whatever part of the gun is under it.

Glass takes the colour of what is there: where you painted, it is glass of your paint's colour; where you did not,
it is glass of the gun's own colour. A finish may be marks alone, with nothing painted. Greys brighter than 229 count
as white. On a worn gun, where the paint has come off glass, the gun's own surface shows solid.

Things to know:

- TaCZ's models often lay several faces on top of one another. A face lying exactly under a glass or hidden face is
  left out with it, so that glass shows the inside of the gun and not the same surface again.
- Marks follow the texture. Two parts that share the same place on the texture turn to glass, or disappear,
  together. Hands, attachments, bullets and shells are not the gun's texture and are never affected.
- With a shader pack on, glass is drawn as solid paint. Hidden parts stay hidden and an item inside is still drawn,
  so it is seen only where the part in front of it is hidden, not through glass.
- With Accelerated Rendering installed, guns with such a finish are drawn without it.

To put an item inside the gun, where glass or a hidden part lets it be seen, add `inside` to `finish.json`. It is
one item, or a list of up to 4 of them in square brackets:

```json
"inside": {"item": "minecraft:amethyst_shard", "at": [0, 8.8, -6], "size": 1.5, "turn": 0, "spin": 4, "bone": "root"}
```

An item that lies along the barrel and floats there, rising and sinking a little while its ends go round small
circles:

```json
"inside": {"item": "minecraft:amethyst_shard", "at": [0, 8.7, -6.6], "size": 3.2, "tilt": -45, "bob": [0.18, 4.3], "sway": [6, 6.7]}
```

| Field | Default | Description |
|---|---|---|
| `item` | (required) | The item's id; items from other mods work too. Items the game draws with special code (shields, tridents, banners, heads, chests and the like) cannot be used. |
| `at` | (required) | Where the middle of the item is, `[x, y, z]`, in the coordinates Blockbench shows for the gun's model, each within 128 of the origin. Select a cube at the spot: its Position is the cube's lowest corner, so add half its Size on each axis to get the middle. |
| `size` | `1.5` | How large the item is, in model units (1/16 of a block), from 0.25 to 16. |
| `turn` | `0` | How far the item is turned about the upright axis, in degrees. At 0 a flat item shows its face to the side of the gun. From -360 to 360. |
| `tilt` | `0` | How far the item is turned in its own plane, in degrees, from -360 to 360. An item whose picture runs from corner to corner, as a shard's does, lies level at 45 or -45; which of the two points it at the muzzle depends on the picture. |
| `roll` | `0` | How far the item is turned about the line it lies along, in degrees, from -360 to 360: the line across its face from side to side, which runs along the gun while `turn` is 0. At 90 or -90 a flat item lies flat, its face up or down. |
| `spin` | `0` | Seconds for one full turn, from 0.5 to 3600; negative turns the other way; 0 keeps it still. |
| `bob` | none | `[how far, seconds]`: the item rises and sinks by up to that many model units (at most 4) either side of its place, once in that many seconds (0.5 to 3600). |
| `sway` | none | `[degrees, seconds]`: the item leans by that many degrees (at most 45) and its ends go round a circle once in that many seconds (0.5 to 3600; negative goes round the other way). With `bob` at another pace it looks afloat. |
| `bone` | `"root"` | The bone of the model the item moves with, as named in Blockbench's outliner. Hang it on the magazine's bone, for example, and it leaves with the magazine on a reload. It is not drawn while that bone is hidden. Where the bone, or one above it, is rotated in the model, `at` and the angles are counted before that rotation, as Blockbench shows the cubes under that bone: a cartridge is often modelled upright and then laid down, so an item hung on it lies along it by `turn`, not by `tilt`. |
| `seated` | none | For an item in the place of something round, such as a cartridge: how it sits while that is in its place, `{"bone": ..., "twist": ...}`. See [below](#an-item-in-a-cartridges-place-seated). |

The item is drawn at its place whatever is around it; it is up to you to make the part in front of it glass, or to
hide it. While the painting is open the game says so in chat when the bone or the item does not exist. On a server
an item the server does not have is logged and the finish loads all the same: players whose game has the item see
it, the others see the finish without it. A bone the gun does not have, or an item drawn with special code, is
logged on the player's side and the item is left out.

An item need not be behind glass. It can stand in for something the gun already has: hide the gun's cartridges
with `glass.png`, hang an item on a cartridge's bone, and the magazine is loaded with it.

#### An item in a cartridge's place (`seated`)

A cartridge is round, so a gun pack's animations are free to leave its bone turned about its own length by any
angle. The AWP's inspection puts the chambered round back a quarter turn round from where it rests, and it stays so
until the animation ends. Nothing of that shows on a cartridge. A flat item in its place lies down where it stood,
and sticks out of the receiver. `seated` says how the item sits while the round is in its place:

```json
"inside": {"item": "minecraft:emerald", "at": [-0.1, 9.8, -0.68], "size": 3.4, "turn": 90, "bone": "86x5",
           "seated": {"bone": "AWP_body", "twist": 90}}
```

- Write the item itself (`turn`, `roll`, `tilt`) as it should look once the round is out of the gun, in a hand or
  in the air. That is how it is drawn while the round's bones point away from where they rest.
- `twist` is how far the item is turned about the barrel while the round is in its place, in degrees from -180 to
  180 (0 when left out), counted from how the item would lie with the gun at rest. While the round is in its place,
  whatever turn about the barrel an animation has left on its bones is not followed. So the item sits the same at
  rest, after an inspection has put it back, and when an animation is cut short.
- `bone` is the gun's body: a bone the item's own hangs on, above every bone that only the round moves with. It is
  needed. On TaCZ's AWP the round's cubes are on `86x5`, which hangs on `shell_part`, that on `bullet_in_barrel`,
  that on `AWP_body`. What the bones below it are turned by is the round's doing; what it and the bones above it are
  turned by is the whole gun moving, and does not count.
- The round is in its place while it points within 20 degrees of where it rests and has been carried less than
  0.75 model units aside of the barrel's line; being pushed along the barrel does not count, and neither does the
  rocking of a shot. Beyond 40 degrees, or 2 units aside, it is out. In between the item eases from one to the
  other. No clock is involved, so the seconds of an animation need not be known.
- The barrel is taken to run along the model's z, as TaCZ's guns are built.
- A `seated` that names a bone the item's own does not hang on is reported as a missing bone is, and the item is
  drawn as if it were not seated. One with anything but `bone` and `twist` in it, or a twist out of range, keeps
  the finish from loading, and the log says why.
- It does not help where an animation leaves the round pointing somewhere else than where it rests.

### Parts that light up (`lit.png`)

A painted finish can have parts that look one way unlit and another way lit: a lamp, a row of windows, a gem that
glows. Paint them unlit in `paint.png`, and put a second picture, `lit.png`, in the finish's folder beside it:

- `lit.png` is exactly `paint.png`'s size. It holds only the pixels that look different lit, in the colours they
  have then; everywhere else it is transparent. A pixel of it where `paint.png` has no paint is ignored.
- `"lit"` in `finish.json` says how much of `lit.png` shows while nothing else is going on, from 0 (the paint as
  painted, the default) to 1 (the lit picture); a number between mixes the two.
- `on_inspect` can move it with the value `lit`, which begins and ends at the finish's own `lit`.

A lamp that is on all the time and goes out for a moment when the gun is inspected:

```json
"lit": 1,
"on_inspect": [{"t": 1.0, "lit": 1}, {"t": 1.05, "lit": 0}, {"t": 1.35, "lit": 0}, {"t": 1.4, "lit": 1}]
```

- Everybody sees the gun as lit as `"lit"` says, on the far model too: while the far model is left unpainted, the
  painting carried over to it is the one that is lit that much; a `far.png` of your own you paint as lit as it
  should look. What `on_inspect` does to it only the player holding the gun sees, as with everything else there.
- It is a change of picture, not a light: nothing around the gun is lit, and a shader pack does not make it glow.
- Wear and glass go by `paint.png` and its marks, lit or not.
- `lit.png` is a file you make yourself; `/taczpaint` does not write one. While the painting is open, a `lit.png`
  in the finish's folder is read at the next save, and the game says so when it does not fit.
- A finish that uses `lit` and has no `lit.png` is left out, and the log says why. Only a painted finish has one.
- On a server it is sent to players with the painting and counts towards the same limits.

### The far model: what other players see

The far model is what TaCZ draws wherever it does not draw the full one (see
[who sees this](#glass-hidden-parts-and-an-item-inside)): with default settings that is every gun other players see,
at any distance, not only far away. It is another model with a texture of its own. Unless you paint it, the mod
carries your painting over to it by position, which is close but can look rough, since the two models are not the
same shape.

To paint it yourself, open `models/far.geo.json` from the work folder in Blockbench. It shows the far model with
`textures/entity/far.png` on it; paint and save as on the gun. To see it in the game, put the gun in an item frame
or look at yourself in third person.

- Once anything is painted on it, the far model shows only what you painted there: nothing is carried over, and what
  you left unpainted shows the gun's own look. So paint all of it or none of it.
- `textures/entity/far_wear.png` marks where its paint comes off, in the same way as `wear.png`. Without marks of its
  own, the far model wears where your marks on the gun say.
- It can be made 2 or 4 times as large, like the gun's texture.
- A gun that has no far model has none of these files.
- Painting the far model alone makes no finish: something has to be painted on the gun itself, or marked as glass
  there.

### The finish folder

Every save also writes the finish to `config/taczspray/finishes/<name>/`:

- `paint.png`: your paint alone, transparent everywhere else. It is rewritten on every save, and is not there when
  the finish is glass marks alone.
- `wear.png`: your marks of where the paint comes off, transparent everywhere else. It is there only while you
  have marked something. Written by hand, it is a picture of `paint.png`'s size, or 2 or 4 times larger or
  smaller, read by its brightness as in the table under [Where the paint comes off](#where-the-paint-comes-off).
- `glass.png`: your marks of where the gun is glass or not drawn, there only while you have marked something.
  Written by hand, it may have the sizes `wear.png` may (the gun's texture's size, or 2 or 4 times it, when there is
  no `paint.png`), read by its brightness as in the table under
  [Glass, hidden parts and an item inside](#glass-hidden-parts-and-an-item-inside).
- `far.png` and `far_wear.png`: the far model's paint and its wear marks, there only while you have painted the far
  model.
- `lit.png`: yours to add, never written by the mod; see [Parts that light up](#parts-that-light-up-litpng).
- `finish.json`: written once, with the highest grade, then yours to edit. Changes show in the game while the
  painting is open.

```json
{
  "v": 1,
  "name": {"en_us": "Red Dragon", "zh_cn": "赤龙"},
  "grade": 5,
  "gun": "tacz:ak47",
  "layout": "ak47_full_12",
  "wear": [0.0, 0.4],
  "anim": [{"type": "sweep", "period": 3.0, "width": 4, "strength": 0.5}],
  "material": {"smoothness": 0.6, "metal": false},
  "plain_cans": false
}
```

`gun` and `layout` say which gun, and which arrangement of its texture, the picture was painted for; the mod fills
them in, and they must not be changed. `name`, `grade`, `wear`, `anim`, `material` and `plain_cans` work as for any
custom finish. `inside` is described [above](#glass-hidden-parts-and-an-item-inside), `lit` under
[Parts that light up](#parts-that-light-up-litpng), `on_inspect` under
[When the gun is inspected](#when-the-gun-is-inspected-on_inspect). `cover`, `projection`,
`pixel`, `guns`, `glass` and the `flow` effect belong to patterns: a painted finish with any of them is refused. While the painting is open the game says what is wrong with `finish.json` and goes on
showing the painting without it; on a server the log says so and the finish is left out.

On the reveal and in a case a painted finish is shown by the gun itself, or by `icon.png` or `icon.gif` when the
folder has one; see [The picture a finish is shown by](#the-picture-a-finish-is-shown-by-iconpng-icongif). A
`pattern.png` beside `paint.png` is not used, and the log says so.

### Using it

- In single player the folder is already in place: the finish is loaded when the world is opened, or on `/reload`,
  and then comes out of spray cans like any other. `/taczspray give @s look custom_<name>` gives a can for it. Both
  commands need cheats to be allowed in the world.
- On a server, copy `config/taczspray/finishes/<name>/` (not the work folder) into the server's
  `config/taczspray/finishes/` and run `/reload`. Players need nothing: the server sends them the picture. Pictures
  go out a little at a time, so on a server with many large ones the last show up a few seconds after joining.

A painted finish belongs to one gun. TaCZ releases sometimes arrange a gun's texture differently; a finish painted
on one release is left out on a release where that gun's arrangement differs, and the log says so. A picture file
over 4 MB is not read. Packed for sending, the gun's picture and the far model's may each take up to 1 MB, and all
pictures together up to 8 MB.

## Other notes

- Each use of a spray can, case or paint remover uses up one. A gun can be sprayed again as often as you like.
  Nothing is used up in creative mode.
- Finishes change how a gun is drawn, not its model files, animations, sounds or stats. With the mod removed, every
  gun is back to normal.
- The server and every client need the mod, at the same version.
