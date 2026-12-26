# TaCZ Spray Paint configuration

This document covers the mod's configuration files and commands: crafting switches, odds, series, and giving spray cans. Everything is set up through files, with no code. Clients do not need to install anything else.

To make finishes of your own, see [Making your own finishes](making-finishes.md).

## Configuration folder

The files are in `config/taczspray/`: under the server's folder on a dedicated server, under the game folder in single player.

```
config/taczspray/
  settings.toml          settings: crafting switches, odds, what plain spray cans draw from
  client.toml            a player's own settings, only in a game with a screen (see Player settings)
  guns/<any name>.json   how guns of other gun packs are painted, on the player's side (see Guns of other gun packs)
  series/<id>.json       series (like weapon cases)
  finishes/<id>/         custom finishes, one folder each (see Making your own finishes)
  studio/<name>/         work folders of finishes being painted by hand (not loaded)
  examples/              the two guides and examples (not loaded)
```

When a player joins, the server sends them the series names and the names and pictures of custom finishes.

## Applying changes

Run `/reload` or restart after a change. A player's `client.toml` and `guns/` are the exception: see [Player settings](#player-settings-clienttoml) and [Guns of other gun packs](#guns-of-other-gun-packs-experimental). A file with an error is skipped, and the log gives the file and the reason. The other files load as normal.

## Examples

On the first start the mod writes this document, the guide to making finishes with its pictures, and some examples into `config/taczspray/examples/`. Nothing in that folder is loaded. To use an example, copy it to the matching place outside `examples/`:

- `examples/series/metal.json` to `config/taczspray/series/metal.json`
- the whole folder `examples/finishes/example_copper/` to `config/taczspray/finishes/example_copper/`

Once `examples/` is deleted, it is not written again. The folder is written when `config/taczspray/` does not exist yet. On an installation updated from an earlier version, the mod replaces the old copies of the guides with this version's, where you have not changed them. Versions before 1.2.0 wrote a single guide; beside that one, the guide to making finishes is put as well. A guide you deleted is not written again, and nothing else in the folder is touched. Both guides are also at <https://github.com/ryuka-dev/TaCZSprayPaint/tree/main/docs>.

## Grades, wear and odds

Each spray gives the gun a finish, which is made of three things:

- **The pattern**: which finish it is.
- **The grade**: every finish belongs to one of five grades, and a higher grade is rarer. The grade also sets the colour of the name.
- **The wear**: a number from 0 to 1. 0 is new and 1 is the most worn. The same finish looks newer or older depending on it.

A spray first draws a grade by weight, then picks evenly among the patterns this gun has in that grade.

| Grade | Name | Default weight |
|---|---|---|
| 1 | Standard | 79.92 |
| 2 | Modified | 15.98 |
| 3 | Custom | 3.2 |
| 4 | Collector's | 0.64 |
| 5 | Unique | 0.26 |

**Only grades the gun has a pattern in take part in the draw.** When a gun has no pattern in some grade, that grade's share is split among the others in proportion, and the spray never comes up empty. Among the built-in finishes, for example, only nine guns have one of the Unique grade (the finishes painted by hand, below), so on every other gun plain spray cans never give that grade.

Wear is divided into five levels. A spray draws a level by weight, then takes a number inside it:

| Level | Wear | Default weight |
|---|---|---|
| Factory New | below 0.07 | 3 |
| Minimal Wear | 0.07 to 0.15 | 24 |
| Field-Tested | 0.15 to 0.38 | 33 |
| Well-Worn | 0.38 to 0.45 | 24 |
| Battle-Scarred | 0.45 to 1 | 16 |

Weights are not percentages. Only their proportions matter: `[3, 24, 33, 24, 16]` and `[6, 48, 66, 48, 32]` do the same thing.

## Settings (`settings.toml`)

The file is created on the first start, with a comment on each setting.

| Setting | Default | Description |
|---|---|---|
| `[crafting] spray_can` | `true` | Whether spray cans can be crafted. When off, the recipe does not exist (it is not in the recipe book or JEI either), and spray cans only come from `/taczspray give`. |
| `[crafting] spray_case` | `true` | Whether spray can cases can be crafted (eight spray cans and a diamond). A case gives ten finishes at once and the player picks one. |
| `[crafting] paint_remover` | `true` | Whether paint remover can be crafted. |
| `[odds] grades` | `[]` | Weights for the five grades, Standard to Unique. Empty uses the default, `[79.92, 15.98, 3.2, 0.64, 0.26]`. A weight can be 0, and the weights need not add up to 100. A grade weighted 0 never comes from plain spray cans, or from series without their own `grades`. Cans for one specific finish are not affected. |
| `[odds] wear_bands` | `[]` | Weights for the five wear levels, Factory New to Battle-Scarred. Empty uses the default, `[3, 24, 33, 24, 16]`. For example, `[3, 24, 33, 0, 0]` never gives the two most worn. A custom finish with a `wear` range only comes out within that range, by these weights. If the whole range falls in levels weighted 0, the range takes precedence. |
| `[plain_can] series` | `""` | The series plain spray cans and plain cases draw from. "Plain" means crafted, or given without a series or a finish. Empty draws from every finish, except custom finishes with `"plain_cans": false`. With a series set, only the patterns that series lists count, the series' own `grades` (if it has any) are used in place of `[odds] grades`, and `plain_cans` no longer has any effect. If the series does not exist, plain cans cannot be used and show the reason. |
| `[wear] show` | `true` | Whether painted guns show how worn they are. When off, every player sees every painted gun at the least wear of its finish: normally 0, and for a custom finish with a `wear` range the lowest value of that range. The wear level, the number and the wear bar are not shown either, in tooltips, when a finish is revealed or when picking from a case. The guns keep their wear, and spraying still gives them one, so turning it on again restores everything. Players cannot change it for themselves. Applies in spray mode and in unlock mode alike. |

An invalid value, such as a negative weight or a number of weights other than five, is not used, and the log gives the reason in a line that starts with `settings.toml`. On every start and `/reload` the log also has lines `settings.toml in effect: ...` with the odds in use, what plain cans draw from and whether wear shows. The game keeps the file in its own shape: an entry it does not know is removed, and one that is missing is put back.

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

## Player settings (`client.toml`)

Each player has a `config/taczspray/client.toml` of their own, in their game folder. A game with a screen creates it on its first start with this version of the mod, with a comment on each setting. A dedicated server has none, and the server's settings do not change it. A setting only affects that player's own game, not what other players see.

| Setting | Default | Description |
|---|---|---|
| `[shaders] see_through_glass` | `true` | Glass on painted guns while a shader pack is on. `true` draws it see-through, as without a shader pack. `false` draws it as solid paint. Without a shader pack it does nothing. |
| `[displays] painted_display_guns` | `32` | How many painted guns on TaCZ's gun pegboards and in its display cases (TaCZ 1.2.0) are drawn with their finishes: the nearest ones. The rest show plain. `0` shows them all plain. |
| `[others] painted_held_guns` | `38` | How many guns with a finish on other players, mobs and armor stands (in either hand, or on the back) are drawn with their finishes: the nearest ones, counted gun by gun. The rest show plain. The player's own guns are not counted and always show their finishes. Applies in spray mode and in unlock mode alike. `0` shows them all plain. |
| `[regions] prewarm` | `default_guns` | When the game works out which parts of a gun a finish covers, before the gun is seen (below). `default_guns`: on the title screen for TaCZ's own guns, and in a world, while a screen such as the inventory or the pause menu is open, for the guns that can have a finish there. `all_guns`: the same, and on the title screen for the guns of every installed gun pack. `in_game`: only in a world, while a screen is open. `off`: not before a gun is seen with a finish. |
| `[regions] title_threads` | `1` | With `prewarm = "all_guns"`, how many guns are worked out at once on the title screen, from 1 to 4. More take less time and use more of the processor and the memory. With the other values, and in a world, it is always one. |
| `[regions] generate_regions` | `true` | Whether guns are worked out on this computer at all. `false`: only what is on disk already, or came with a modpack, is used, and other guns show without their finishes. |

In testing, Complementary Reimagined, BSL and MakeUp draw the glass correctly, and Photon 1.4 draws it opaque, which looks much like `false`. Other packs have not been tried. If the glass on a gun shows as a hole, comes out black, or flickers with a player's shader pack, that player sets `see_through_glass = false`. The game reads the file again when it changes; if the guns do not change, restart the game.

TaCZ draws plain guns on pegboards and in display cases in a way that costs very little, and a gun with a finish cannot be drawn that way, so each painted gun costs more. In testing, 32 painted guns took about 2.5 ms more per frame with TaCZ's default settings. With TaCZ's `GunLodRenderDistance` raised, guns near the player are drawn with the full model, and each one costs about 0.6 ms. On a server with a shop wall of many painted guns, a player whose game stutters in front of it lowers `painted_display_guns`; a player with a fast computer can raise it. When a wall first comes into view, the finishes come on one gun at a time over a few seconds, and the game may stutter briefly while they do.

`painted_held_guns` does the same for guns on others. A player whose game stutters in a crowd of players with painted guns lowers it. With TaCZ 1.2.0, a painted gun on someone, on the ground or in an item frame shows plain until its finish is ready, and the first time TaCZ draws a gun of that kind this way it may be missing for a few frames, as TaCZ's own plain guns are.

Which parts of a gun a finish covers is worked out from the gun pack's files, once for each gun. It takes from a fraction of a second to some seconds of one processor core, away from the part of the game that draws, and the result is kept in `taczspray-cache` in the game folder. A gun that has not been worked out shows without its finish until it is. With `prewarm`, most guns are ready before they are seen. It runs at low priority, on one thread unless `title_threads` says otherwise, and stops when the screen is closed or a world is opened. A player whose computer should do no such work on the title screen sets `in_game` or `off`. The folder can be deleted at any time; the guns are then worked out again.

## Guns of other gun packs (experimental)

In unlock mode, guns the mod has no finishes of its own for show finishes too: the guns of other gun packs, and guns that a later version of TaCZ adds. Only patterns go on them: the built-in patterns, and a server's custom finishes made of a pattern, when the finish does not list its `guns`. A finish painted by hand is made for one gun and never shows on another. The finish goes with the player who holds the gun and is not written on it: in an item frame, on a pegboard, in a display case or on the ground these guns show plain. In spray mode nothing changes, and a spray can does not work on these guns.

There is nothing to set up. The first time a gun is needed, each player's own game works out from the gun pack's files which parts to paint, and keeps the result. Until it is done, which can take a few seconds, the gun shows plain. For each gun it uses the first of these that it can:

1. **What a file in `config/taczspray/guns/` says**, if there is one for the gun (below).
2. **The names of the model's parts.** Some patterns paint only the shell: the body of the gun with its stock and grip. The game leaves out the parts named as a barrel, a magazine, a sight, a rail, a bolt, a trigger and so on, and takes the rest as the shell.
3. **The whole gun**, when the names tell nothing.

Some guns cannot be painted, and show plain with every finish: those with a model in a format other than Bedrock's 1.12 geometry or later, those that take all their colours from a few pixels of their texture (unless a file has an entry for the gun), those whose texture is not of the proportions the model file gives, and pairs held one in each hand whose whole model hangs from the hands. The player's log says which gun it is and why, once. If only the far model cannot be painted, the gun shows its finish up close and is plain at a distance, and the log says so as well.

### Choosing the painted parts (`guns/*.json`)

When a gun is painted in the wrong places, a file says what to paint. The player's game reads it, not the server, so a modpack includes it with the client. The file can have any name ending in `.json`, and holds any number of guns:

```json
{
  "examplepack:rifle": {
    "shell": {"include": ["body", "stock"], "exclude": ["side_rail"]},
    "full": {"exclude": ["scope_glass"]},
    "note": "the side rail is under the body"
  },
  "examplepack:laser_pointer": false
}
```

Each entry is a gun's id with either `false`, for a gun that is never painted, or any of these:

| Field | Description |
|---|---|
| `shell` | What the patterns that paint the shell cover. `include` lists the parts to paint, `exclude` the parts under those to leave out. |
| `full` | What the patterns that paint the whole gun leave out, in `exclude`. |
| `lod` | For a gun whose far model (seen in other players' hands, and on the player's own gun in third person) is painted out of place with a shell pattern. The two models are lined up by their outer size; `{"scale": "none"}` takes them as they are. `{"facing": 0.7}` only matches surfaces that face the same way, from `0` (loosely) to `1` (exactly). |
| `note` | A note for people. The game does not read it. |

A part is a bone of the gun's model, by its name in the model file (`assets/<gun pack>/geo_models/gun/` in the gun pack; Blockbench opens it and lists the bones). A bone stands for everything under it as well. Hands, ammunition, muzzle flash and parts TaCZ lights up are never painted and do not need to be listed.

Ammunition is known by the bone's name: one that starts with `bullet`, `shell` or `rocket`, one that contains `ammo`, `cartridge` or `casing`, and `case` or `round`, with or without a number. Ammunition under any other name has to be listed in `exclude`. A part whose name contains `ammo`, `cartridge` or `casing`, or is `case` or `round`, without being ammunition (`ammo_counter`, for example) is painted by shell patterns once `include` of `shell` names it, and never by patterns that cover the whole gun. A name that starts with `bullet`, `shell` or `rocket` is never painted, listed or not.

Press F3+T after a change, or restart the game. The files are read when one of these guns first shows a finish, and again after each F3+T. Mistakes are in the player's log from then on, with the file, the gun and the reason, and only the gun they are about loses its entry. If a part is not in the model, that field is skipped and the next step above is used. The log says this once, when the painted parts are worked out: the result is kept, and is not worked out again until the entry or the gun's files change. The guns the mod has finishes for cannot be changed this way.

The game reads up to 64 files of up to 256 KiB, with 4096 guns in all and 512 parts in one list.

### Including worked-out guns in a modpack

The author of a modpack can work out all of its guns once and include the result, so that the finishes are ready on every player's computer from the start. Without it nothing is missing: each player's game then works the guns out itself.

1. Start the game as players will have it: the same gun packs, versions of TaCZ and this mod, resource packs, and files in `config/taczspray/guns/`. Enter any world; its mode does not matter.
2. Run `/taczspray regions bake`. It works in the background and says in the chat how far it is. With many gun packs it takes some minutes. `/taczspray regions stop` ends it, and the same command later goes on from there.
3. Include `config/taczspray/baked-regions.bin` with the client, together with `config/taczspray/guns/` if there is one. The game reads the file when it starts.
4. Read `taczspray-cache/baked-regions.txt` in the game folder. It lists the guns that are left out or cannot be painted, with the reasons, and what to include. The `taczspray-cache` folder itself does not belong in the modpack, and can be deleted afterwards.

The command's messages and the report are in English only. These forms of the command exist:

| Command | Description |
|---|---|
| `/taczspray regions bake [threads] [default_guns]` | Works out the guns and writes the file. `threads`, from 1 to 8, is how many at once; the default is up to 4, depending on the processor. More take more memory; a game given less than 4 GB always works out one at a time, whatever number is given. `default_guns` leaves out the guns of other gun packs. |
| `/taczspray regions check` | Tells what in the file is out of date or damaged, and what is not in it. A gun has up to two entries, `shell` for the patterns that paint its shell and `full` for those that paint all of it. It writes nothing. |
| `/taczspray regions stop` | Ends the bake or check that is running. |

After an update of TaCZ, of a gun pack or of this mod, `check` tells whether to bake again. A gun whose files have changed is worked out on the player's computer, so a file that is out of date never puts a finish in the wrong place. A file that is cut short, or was made by a version of this mod that works guns out differently, is not used at all; when a single entry is damaged, only that entry is left out. The player's log says so in both cases, and the player's computer works out what is missing. `/taczspray perf` shows how many entries came from the file.

The file holds data worked out from the models and textures of the gun packs. To share it, the licence of each of those packs, or its author, has to allow that. The same goes for a resource pack that replaces files of the guns; the report lists these. `default_guns` leaves out every pack but TaCZ's own.

## Commands

### Giving spray cans and cases

```
/taczspray give <players> [count]                  plain spray cans
/taczspray give <players> series <series> [count]  spray cans of a series
/taczspray give <players> look <pattern> [count]   spray cans for one specific finish
/taczspray give <players> case ...                 the same, giving spray can cases
```

For example, `/taczspray give @a case series metal 1` gives every player who is online one case of the `metal` series. `@a` is everyone online and `@s` is yourself. The count is per player.

- Requires permission level 2 (in single player, a world that allows cheats). The count is 1 to 1024. Series and patterns tab-complete.
- Any plugin or mod that can run commands can use it: shops, crates, vote rewards, quests.
- Items that do not fit in a player's inventory drop at their feet.

### Picking from a case

`/taczspray choose` reopens the pick screen of a spray can case. Every player can use it, holding the gun the case was opened on. Until the player picks, the ten finishes are stored on the gun, so closing the screen loses nothing.

### Spraying rules

- A spray can, a case or paint remover is held in the main hand, with the gun in the off hand, and used by holding right-click.
- A can for one specific finish still rolls the wear and where the pattern sits, so every gun comes out different. A case for one specific finish gives that finish with ten different amounts of wear. While wear is not shown (`[wear] show`), only the place of the pattern still differs visibly, and for a finish whose least wear is above 0 also where paint has come off. A hand-painted finish whose least wear is 0 then looks the same on every gun, and so do the ten from a case for it.
- If a can cannot be used on the gun in the off hand, it shows the reason and is not used up. This happens when the series has been deleted, the series has no finish for that gun, or the gun does not have the given finish.

### Built-in patterns

A series' `looks` and `/taczspray give ... look` take pattern names. The built-in patterns and their grades:

| Grade | Pattern names |
|---|---|
| 1 Standard | `brass`, `carbon`, `celadon`, `dots`, `malachite`, `rust`, `tartan`, `walnut` |
| 2 Modified | `argyle`, `brushed`, `candy`, `fret`, `hexgrid`, `ice`, `marble`, `sakura`, `tiger` |
| 3 Custom | `anodized`, `chrome`, `damascus`, `hazard`, `neon`, `waves` |
| 4 Collector's | `flames`, `gold`, `lava`, `sunset`, `titanium`, `violetscale` |

Each gun has some of them:

| Gun | Standard | Modified | Custom | Collector's |
|---|---|---|---|---|
| `tacz:aa12` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `neon` | `gold`, `lava`, `titanium` |
| `tacz:ai_awp` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `chrome`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:ak12` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `hazard`, `waves` | `flames`, `gold`, `sunset` |
| `tacz:ak47` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `damascus`, `hazard`, `neon`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:ak74m` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:aug` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `chrome`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:b93r` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `hazard` | `flames`, `gold`, `violetscale` |
| `tacz:cz75` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:db_long` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `chrome`, `damascus`, `hazard`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:db_short` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `damascus`, `hazard`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:deagle` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:deagle_golden` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:fn_evolys` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `neon` | `flames`, `gold`, `sunset` |
| `tacz:fn_fal` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `damascus`, `hazard` | `flames`, `gold`, `sunset` |
| `tacz:g36k` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:glock_17` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `hazard`, `neon` | `flames`, `gold`, `violetscale` |
| `tacz:hcar` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:hk416d` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `neon`, `waves` | `gold`, `titanium`, `violetscale` |
| `tacz:hk_g3` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `damascus`, `hazard` | `flames`, `gold`, `sunset` |
| `tacz:hk_mk23` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:hk_mp5a5` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `damascus`, `hazard`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:hk_mp7a1` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `neon`, `waves` | `flames`, `titanium`, `violetscale` |
| `tacz:hm50b` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:kar98` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:lonetrail` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `hazard` | `flames`, `gold`, `violetscale` |
| `tacz:m1014` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `flames`, `gold`, `titanium` |
| `tacz:m107` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:m16a1` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `damascus`, `hazard` | `flames`, `gold`, `titanium` |
| `tacz:m16a4` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:m1866` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `chrome`, `damascus`, `hazard`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:m1897` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `chrome`, `damascus`, `neon`, `waves` | `gold`, `titanium`, `violetscale` |
| `tacz:m1911` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `hazard`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:m249` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:m320` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `flames`, `titanium`, `violetscale` |
| `tacz:m4a1` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:m700` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `damascus`, `hazard`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:m870` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `flames`, `gold`, `sunset` |
| `tacz:m95` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `flames`, `gold`, `titanium` |
| `tacz:m9a4` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `neon` | `flames`, `gold`, `titanium` |
| `tacz:mcx_spear_lt` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:minigun` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:mk14` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `hazard`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:mk18` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `damascus`, `hazard`, `neon`, `waves` | `gold`, `titanium`, `violetscale` |
| `tacz:mrad` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `hazard`, `neon`, `waves` | `flames`, `gold`, `sunset` |
| `tacz:p320` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:p90` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `damascus`, `neon` | `gold`, `sunset`, `violetscale` |
| `tacz:pkm` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `waves` | `flames`, `titanium`, `violetscale` |
| `tacz:qbz_191` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `neon`, `waves` | `flames`, `sunset`, `violetscale` |
| `tacz:qbz_95` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `damascus`, `neon`, `waves` | `flames`, `gold`, `titanium` |
| `tacz:qr_24` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `neon` | `gold`, `sunset`, `violetscale` |
| `tacz:rhino357` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `hazard`, `neon` | `gold`, `titanium`, `violetscale` |
| `tacz:rpg7` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `neon` | `gold`, `lava`, `titanium` |
| `tacz:rpk` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `lava`, `titanium` |
| `tacz:scar_h` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `damascus`, `hazard`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:scar_l` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `chrome`, `hazard`, `neon`, `waves` | `flames`, `gold`, `sunset` |
| `tacz:scar_mk20` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:sks_tactical` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `hazard`, `neon`, `waves` | `flames`, `gold`, `titanium` |
| `tacz:spas_12` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:spr15hb` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `damascus`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:springfield1873` | `brass`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `fret`, `tiger` | `chrome`, `hazard`, `neon`, `waves` | `flames`, `gold`, `sunset` |
| `tacz:svd` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `damascus`, `hazard`, `neon`, `waves` | `flames`, `titanium`, `violetscale` |
| `tacz:taurus500` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `hexgrid`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `flames`, `titanium`, `violetscale` |
| `tacz:taurus943` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `neon` | `flames`, `titanium`, `violetscale` |
| `tacz:tec_9` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `chrome`, `damascus`, `hazard`, `neon` | `flames`, `gold`, `violetscale` |
| `tacz:timeless50` | `brass`, `carbon`, `malachite`, `tartan`, `walnut` | `argyle`, `candy`, `fret`, `hexgrid`, `tiger` | `anodized`, `chrome`, `damascus`, `hazard` | `gold`, `titanium`, `violetscale` |
| `tacz:type_81` | `brass`, `celadon`, `dots`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `candy`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `hazard`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:ump45` | `brass`, `celadon`, `dots`, `malachite`, `rust`, `tartan` | `brushed`, `candy`, `fret`, `ice`, `marble`, `sakura` | `anodized`, `chrome`, `neon`, `waves` | `flames`, `gold`, `titanium` |
| `tacz:urgi` | `carbon`, `malachite`, `rust`, `tartan`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `chrome`, `hazard`, `neon`, `waves` | `gold`, `sunset`, `violetscale` |
| `tacz:uzi` | `brass`, `carbon`, `malachite`, `rust`, `walnut` | `argyle`, `brushed`, `fret`, `hexgrid`, `tiger` | `anodized`, `damascus`, `hazard`, `neon` | `flames`, `gold`, `titanium` |
| `tacz:vector45` | `brass`, `carbon`, `celadon`, `dots`, `rust`, `tartan` | `brushed`, `candy`, `ice`, `marble`, `sakura`, `tiger` | `anodized`, `chrome`, `neon`, `waves` | `flames`, `gold`, `sunset` |

`malachite` is never worn past 0.45. The table has every gun of TaCZ 1.2.0's own gun pack. Older versions of TaCZ have fewer of them: 42 on 1.1.6, 47 on 1.1.7 and 54 on 1.1.8.

A custom finish's pattern name is `custom_<folder>`.

The mod also has nine finishes painted by hand, each for one gun: `amethyst` (AKM), `diamond` (M4A1), `emerald` (AWM), `gilded` (Desert Eagle), `redstone` (Vector), `ancient_debris` (RPG-7), `lapis_lazuli` (P90), `quartz` (M107) and `copper` (M870). They are of the Unique grade, and nothing else built in is, so a plain can gives one about once in four hundred sprays on that gun. A fifth weight of 0 in `[odds] grades` keeps them out of plain cans. In a series and with `/taczspray give` they work like any pattern, on their own gun only. They need TaCZ 1.1.7 or later.

## Series (`series/<id>.json`)

A series is a set of patterns with its own odds, like a weapon case. The file name is the series id, using only lower-case letters, digits and `_`. To make one, copy `config/taczspray/examples/series/metal.json` into `config/taczspray/series/`, rename it (`winter.json` makes the series `winter`), change `name` and `looks`, and run `/reload`. The log then has the line `1 series loaded: [winter]`.

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属系列"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0]
}
```

- `v`: always `1`. A file without it is not loaded.
- `name`: the series name, shown in the spray can's tooltip. Either one name, or one per language, using the game's language codes (`en_us`, `zh_cn`, `de_de` and so on). If the player's language is missing, another variety of the same language is used (a `zh_tw` player sees the `zh_cn` name), then English.
- `looks`: the patterns in the series. A gun only gets the patterns it has. A pattern that does not exist is skipped, and the log says so.
- `grades` (optional): five grade weights, written as in `[odds] grades`. When present they replace the weights from the settings outright, for this series only. When left out, the value from the settings is used, or the default if the settings have none.

`looks` and `grades` decide the result together. `looks` says which patterns there are. Each pattern has its own grade (the table above for built-in patterns, the `grade` in its `finish.json` for a custom finish). `grades` sets the odds of each grade. In the example:

- `brushed` is Modified, `chrome` and `anodized` are Custom, `gold` and `titanium` are Collector's, and `custom_example_copper` is Custom.
- `grades` puts Standard and Unique at 0, and gives Modified, Custom and Collector's odds of 50 to 35 to 15.
- When Custom is drawn, one of the Custom patterns this gun has is picked evenly.
- On a gun that has no Custom pattern of the series, Custom is not in the draw, and Modified and Collector's share it 50 to 15.
- The weight of a grade the series has no pattern in does not matter. That grade is never in the draw.

To make the rare finishes of a series come up more often, raise the weight of their grade in `grades`. `[0, 0, 50, 50, 0]`, for example, gives Custom and Collector's half each.

## Custom finishes

Custom finishes go in `config/taczspray/finishes/<id>/`, one folder each. There are pattern finishes, which tile, and painted finishes, which are painted onto one gun. How to make them, all their fields and what to check when one does not load are in [Making your own finishes](making-finishes.md). What matters for a server:

- A finish only has to be on the server. After `/reload` players see it without rejoining, and no resource pack is needed.
- 64 custom finishes at most. The pictures of painted finishes and all icons together can be 8 MB at most once compressed.
- Players paint a finish with `/taczpaint` on their own computer, which needs no rights. To put it on a server, the owner copies the finish folder into the server's files.
- With `"plain_cans": false` in its `finish.json`, a finish never comes from plain spray cans or plain cases. It only comes from a series, from a can for that finish, or from the command.

## Other notes

- Each use of a spray can, case or paint remover uses up one. A gun can be sprayed again as often as you like. Nothing is used up in creative mode.
- Finishes change how a gun is drawn, not its model files, animations, sounds or stats. With the mod removed, every gun is back to normal.
- The server and every client need the mod, at the same version.
