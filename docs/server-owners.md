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
start over, copy `original.png` from the work folder over `textures/entity/gun.png`. Once nothing is painted any
more, `paint.png` is taken out of the finish folder again.

For finer detail, make the texture 2 or 4 times as large: right-click the texture, Resize Texture..., set **Mode** to
**Scale**, and double or quadruple both sizes. The largest side allowed is 1024 pixels, so a gun whose texture is
512 pixels can only be doubled. A picture also has to pack to 1 MB or less to be sent to players. Noise and fine
gradients all over a large texture can go past that; the game says so when it happens, and flatter colours or a
smaller size bring it back under.

The work folder holds the gun pack's own model and texture, so it stays on your computer. Leave `original.png` and
`studio.json` as they are.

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

### The finish folder

Every save also writes the finish to `config/taczspray/finishes/<name>/`:

- `paint.png`: your paint alone, transparent everywhere else. It is rewritten on every save.
- `wear.png`: your marks of where the paint comes off, transparent everywhere else. It is there only while you
  have marked something. Written by hand, it is a picture of `paint.png`'s size, or 2 or 4 times larger or
  smaller, read by its brightness as in the table above.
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
custom finish. `cover`, `projection`, `pixel`, `guns` and the `flow` effect belong to patterns: a painted finish
with any of them is refused. While the painting is open the game says what is wrong with `finish.json` and goes on
showing the painting without it; on a server the log says so and the finish is left out.

A `pattern.png` in the same folder, if there is one, is the small swatch shown on the reveal screen. It has to be a
pattern image like any other (square, 8 to 128 pixels), or the finish is left out. Without it the swatch is made
from the paint's colours.

### Using it

- In single player the folder is already in place: the finish is loaded when the world is opened, or on `/reload`,
  and then comes out of spray cans like any other. `/taczspray give @s look custom_<name>` gives a can for it. Both
  commands need cheats to be allowed in the world.
- On a server, copy `config/taczspray/finishes/<name>/` (not the work folder) into the server's
  `config/taczspray/finishes/` and run `/reload`. Players need nothing: the server sends them the picture. Pictures
  go out a little at a time, so on a server with many large ones the last show up a few seconds after joining.

A painted finish belongs to one gun. TaCZ releases sometimes arrange a gun's texture differently; a finish painted
on one release is left out on a release where that gun's arrangement differs, and the log says so. A `paint.png`
over 4 MB is not read; packed for sending, one picture may take up to 1 MB and all of them together up to 8 MB.

## Other notes

- Each use of a spray can, case or paint remover uses up one. A gun can be sprayed again as often as you like.
  Nothing is used up in creative mode.
- Finishes only change colours, not models, animations or sounds. With the mod removed, every gun is back to normal.
- The server and every client need the mod, at the same version.
