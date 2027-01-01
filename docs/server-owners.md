# TaCZ Spray Paint configuration

![Test results without shaders: 0 frames over 50 ms in three runs with the mod and 0 without it. Each painted gun adds about 0.05 ms to a frame. A four-hour run ended without a crash.](media/guide/performance-1.4.png)

All the figures, with their conditions, are under [Performance figures](#performance-figures).

This document covers the mod's configuration files and commands: the two modes, crafting switches, odds, series, credits and pigment in unlock mode, and giving spray cans. Everything is set up through files, with no code. Players need TaCZ and this mod and no other files: the server sends them what it has set up. The one exception is files that say how [guns of other gun packs](#guns-of-other-gun-packs-experimental) are painted, which are optional and go on the players' side.

How custom finishes are made is described in [Making your own finishes](making-finishes.md). What changes for a server that has an earlier version is under [Updating from version 1.3.1 or earlier](#updating-from-version-131-or-earlier).

## Configuration folder

The files are in `config/taczspray/`: under the server's folder on a dedicated server, under the game folder in single player.

```
config/taczspray/
  settings.toml          settings: crafting switches, odds, what plain spray cans draw from, unlock mode, draw log
  client.toml            a player's own settings, only in a game with a screen (see Player settings)
  guns/<any name>.json   how guns of other gun packs are painted, on the player's side (see Guns of other gun packs)
  baked-regions.bin      guns worked out beforehand, on the player's side (see Including worked-out guns in a modpack)
  series/<id>.json       series (like weapon cases)
  finishes/<id>/         custom finishes, one folder each (see Making your own finishes)
  studio/<name>/         work folders of finishes being painted by hand (not loaded)
  examples/              the two guides and examples (not loaded)
```

When a player joins, the server sends them the series names and the names and pictures of custom finishes.

Files that belong to one world are in `taczspray/` in the world's folder:

```
<world>/taczspray/
  mode.toml              the mode of this world
  players/               unlocks and balances of each player, in unlock mode
  deposits.tsv           batches of deposits from objectives
  drawlog/               the draw log
  odds-<pool>.txt        a table of odds, once /taczspray odds export has written it
```

The game maintains all of these except `mode.toml`. They do not need to be edited.

## The two modes

| Mode | For | Finishes |
|---|---|---|
| Spray mode, `spray` (default) | Survival, single player and small multiplayer worlds | Spray cans paint the gun in hand. The finish has wear and stays with the gun. |
| Unlock mode, `unlock` | Servers and modpacks | Spray cans and Paint Credits unlock patterns for the player. No wear is rolled for them, and they stay with the player. |

Each world has its own mode, in `<world>/taczspray/mode.toml`. A world without this file, such as a new one or one from version 1.3.1 or earlier, gets it at its next start, with the mode that `[unlock] default_mode` in `settings.toml` names: spray mode, unless that setting was changed. A change of the file takes effect after a restart of the server (in single player, on entering the world again); `/reload` does not apply it. The quotes around the word can be left out. When the file has a mistake, the world does not start, and the log and the crash report give the reason, so that it never runs in the wrong mode.

Switching deletes nothing: see [Switching modes](#switching-modes).

## Applying changes

Run `/reload` or restart after a change. A world's `mode.toml` and `[draw_log] enabled` need a restart. A player's `client.toml` and `guns/` are described separately: see [Player settings](#player-settings-clienttoml) and [Guns of other gun packs](#guns-of-other-gun-packs-experimental). A series, custom finish or `guns/` file with an error is skipped, and the log gives the file and the reason. The others load as normal. A mistake in `mode.toml` keeps the world from starting (see above).

A mistake in the format of `settings.toml`, such as a missing bracket or quotation mark, affects the whole file. What happens depends on the loader:

- **Forge**: while the server runs, the settings from before stay in effect and the log says so. At a start, the server or game does not start, and the crash report names the file and the mistake. Correct it and start again.
- **NeoForge**: whether such a file is saved while the server runs or is there when it starts, the loader keeps it as `settings-1.toml.bak`, puts a new `settings.toml` with every setting at its default in its place, and writes a warning to the log. When it happens on a running server, the defaults take effect at once or at the next `/reload`. The draw log is then also cleaned up by the defaults, 180 days and 1024 MB, so a server that keeps more should put its settings back soon.

To get the settings back on NeoForge, stop the server or game, correct the mistake in `settings-1.toml.bak`, delete the new `settings.toml`, give the corrected file that name, and start again.

## Examples

On its first start, when `config/taczspray/` does not exist yet, the mod writes this document, the guide to making finishes with its pictures, and some examples into `config/taczspray/examples/`. Nothing in that folder is loaded. To use an example, copy it to the matching place outside `examples/`:

- `examples/series/metal.json` to `config/taczspray/series/metal.json`
- the whole folder `examples/finishes/example_copper/` to `config/taczspray/finishes/example_copper/`

Once `examples/` is deleted, it is not written again. On an installation updated from an earlier version, the mod replaces the old copies of the guides with this version's, unless they have been edited. Versions before 1.2.0 wrote a single guide; beside that one, the guide to making finishes is put as well. A deleted guide is not written again, and nothing else in the folder is touched. Both guides are also at <https://github.com/ryuka-dev/TaCZSprayPaint/tree/main/docs>.

## Updating from version 1.3.1 or earlier

- Update the server and every client together. Versions before 1.4 and version 1.4 cannot join each other. On Forge the player who is turned away sees both version numbers. NeoForge shows none: it says `Channel of mod "TaCZ Spray Paint" failed to connect: This channel is missing on the client side, but required on the server!` (or missing on the server side), which here means that the two versions differ.
- Tested on Forge 1.20.1 and NeoForge 1.21.1 with TaCZ 1.2.0: a world played with 1.3.1 was opened with 1.4.0 in spray mode, then in unlock mode, then in spray mode again. It had 142 painted guns, spray cans, cases and paint removers in an inventory, in a chest, in item frames, on pegboards and on armor stands, edited settings, two series and custom finishes. Every item kept its data, finish and name, and every kind of can and case still worked in both modes.
- Settings, series and custom finishes stay as they are. New settings are added to `settings.toml` with their defaults. There are two exceptions for custom finishes. `metal`, `plain_cans` and `interpolate` in `finish.json` take only `true` or `false`, and a finish with anything else there no longer loads. A picture named `under.png` or `far_under.png` in a finish's folder is now its second layer, which shows where the paint has worn off. The log gives the reason in each case.
- Worlds stay in spray mode, unless `[unlock] default_mode` is changed before a world's first start with this version.
- Guns that are already painted keep their finish, its wear and the place of its pattern. Worn guns with Amethyst, Gilded Blackstone or Copper look different where the paint has come off: a second painted layer shows there instead of the gun.
- The AA12, DB-2 Durin, UMP45, M249 and M1911 now have a finish of the Unique grade (the desserts), so plain cans can give one on these five guns too. A fifth weight of 0 in `[odds] grades` keeps every Unique finish out of plain cans, the minerals included. To leave out the desserts only, list the other patterns in a series and set it as `[plain_can] series`.
- A data pack's recipe named `spray_can.json`, `spray_case.json` or `paint_remover.json` now follows the crafting switches: while the switch is off, the recipe does not exist. Before, it could be crafted all the same. [Changing recipes](#changing-recipes) has the way to write one that does not follow them.
- The mod no longer carries data on TaCZ's guns. Each player's game works out once, for each gun, which parts a finish covers, so a gun may be unpainted for a moment the first time (see `prewarm` under [Player settings](#player-settings-clienttoml)).
- The server now keeps a [draw log](#draw-log) in the world's folder, up to 1024 MB by default. `[draw_log]` changes the limit or turns it off.
- On other players, mobs and armor stands, each player's game draws the nearest 38 guns with their finishes and the rest unpainted. Every player can change the number (`painted_held_guns` under [Player settings](#player-settings-clienttoml)).
- An older copy of `examples/series/metal.json` is not replaced. Only this version's copy has a price in Paint Credits.

To go back to an earlier version, first copy `config/taczspray/settings.toml` elsewhere. Earlier versions delete the settings they do not know from it, among them `[unlock]`, `[wear]`, `[ten_pull]` and `[draw_log]`; put the copy back before starting this version again. In a player's `client.toml` they delete `[others]`, `[screen]` and `[regions]` in the same way, so a player who has changed those copies that file as well. A gun with a finish the earlier version does not have, such as one of the desserts, is shown unpainted there and keeps its finish. A spray can for such a finish does nothing there and is not used up. Earlier versions only have spray mode; the record of unlocks is not affected. This was tested on both loaders with TaCZ 1.2.0: the world described above, with unlocks in it and the desserts on guns, was opened with 1.3.1, a gun was sprayed there, and it was opened with 1.4.0 again after the copy of `settings.toml` was put back. Every item kept its data, and the unlocks, balances and settings were as before.

## Grades, wear and odds

This section describes spray mode. In [unlock mode](#unlock-mode) the grades have the same weights, but a draw is not for one gun: it takes from the patterns of all guns, and no wear is rolled.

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

**Only grades the gun has a pattern in take part in the draw.** When a gun has no pattern in some grade, that grade's share is split among the others in proportion, and the spray never comes up empty. Among the built-in finishes, for example, only fourteen guns have one of the Unique grade (the finishes painted by hand, below), so on every other gun plain spray cans never give that grade.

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

The file is created on the first start, with a comment on each setting. In the tables of this guide a setting has the name of its section in front, in square brackets. `[crafting] spray_can` is the line `spray_can` below the line `[crafting]`:

```toml
[crafting]
	spray_can = false

[odds]
	grades = [80, 15, 4, 1, 0]
```

The file is saved as UTF-8. The comments are the mod's own and are put back when they are changed, so notes belong in another file.

| Setting | Default | Description |
|---|---|---|
| `[crafting] spray_can` | `true` | Whether spray cans can be crafted in spray mode (for unlock mode, see `[unlock] craft_cans`): an iron nugget, three iron ingots and any dye. When off, the recipe does not exist (it is not in the recipe book or JEI either), and spray cans only come from `/taczspray give` or from a [recipe with a name of its own](#changing-recipes). |
| `[crafting] spray_case` | `true` | Whether spray can cases can be crafted in spray mode (eight spray cans and a diamond). A case gives ten finishes at once and the player picks one. Cans that were given out can be made into cases too. |
| `[crafting] paint_remover` | `true` | Whether paint remover can be crafted, from a glass bottle, gunpowder and sugar. |
| `[odds] grades` | `[]` | Weights for the five grades, Standard to Unique. Empty uses the default, `[79.92, 15.98, 3.2, 0.64, 0.26]`. A weight can be 0, and the weights need not add up to 100. A grade weighted 0 never comes from plain spray cans, or from series without their own `grades`. Cans for one specific finish are not affected. |
| `[odds] wear_bands` | `[]` | Weights for the five wear levels, Factory New to Battle-Scarred. Empty uses the default, `[3, 24, 33, 24, 16]`. For example, `[3, 24, 33, 0, 0]` never gives the two most worn. A finish with a `wear` range only comes out within that range, by these weights. If the whole range falls in levels weighted 0, the range takes precedence. |
| `[plain_can] series` | `""` | The series plain spray cans and plain cases draw from. "Plain" means crafted, or given without a series or a finish. Empty draws from every finish, except custom finishes with `"plain_cans": false`. With a series set, only the patterns that series lists count, the series' own `grades` (if it has any) are used in place of `[odds] grades`, and `plain_cans` no longer has any effect. If the series does not exist, plain cans cannot be used and show the reason. |
| `[wear] show` | `true` | Whether painted guns show how worn they are. When off, every player sees every painted gun at the least wear of its finish: normally 0, and for a finish with a `wear` range the lowest value of that range. The wear level, the wear value and the wear bar are not shown either, in tooltips, when a finish is revealed or when picking from a case. The guns keep their wear, and spraying still gives them one, so turning it on again restores everything. Players cannot change it for themselves. Applies in spray mode and in unlock mode alike. |
| `[ten_pull] keep_original` | `false` | In spray mode, whether the pick screen of a spray can case offers to keep the current finish. The gun then stays as it was before the case, all ten finishes are given up, and the case is used up all the same. When off, one of the ten has to be picked. |
| `[unlock]` | | See [Unlock mode](#unlock-mode). |
| `[draw_log]` | | See [Draw log](#draw-log). |

An invalid value, such as a negative weight or a number of weights other than five, is not used, and the log gives the reason in a line that starts with `settings.toml`. On every start and `/reload` the log also has lines `settings.toml in effect: ...` with the odds in use, what plain cans draw from and whether wear shows, and in unlock mode also prices, the guarantee and refunds. The game keeps the file in its own shape: an entry it does not know is removed, and one that is missing is put back.

### Changing settings in the game

In the main menu's mod list, the Config button of this mod opens a page with the most common settings: the mode for new worlds, spray can crafting in unlock mode, showing wear, and four of the [player settings](#player-settings-clienttoml): see-through glass with shaders, painted guns on display blocks, painted guns held by others, and whether "My Finishes" closes when the player is hurt. The other settings are changed in `settings.toml` and `client.toml`.

- "Done" writes only what was changed. Everything else in the files, comments included, stays as it is. When a value in the file is not valid, the page shows the default in use and says so, and leaves the file's value alone unless it is changed.
- The mode for new worlds does not affect worlds that already exist.
- Changes to crafting and wear made while in a world take effect after `/reload` or on entering the world again.
- On another server, that server's settings apply.

### Changing recipes

Recipes can be replaced with a data pack, a folder in `datapacks/` in the world's folder. `/reload` loads it. To replace
the spray can's recipe, `datapacks/my_recipes/` holds two files. The first is `pack.mcmeta`, with `48` in place of `15` on
Minecraft 1.21.1:

```json
{"pack": {"pack_format": 15, "description": "My recipes"}}
```

The second is `data/taczspray/recipes/spray_can.json` (`data/taczspray/recipe/spray_can.json` on Minecraft 1.21.1). On
Minecraft 1.20.1:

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

The spray can case's recipe file is `spray_case.json`, the paint remover's is `paint_remover.json`. Recipes
with these three names still follow the crafting switches: while the switch for the world's mode is off, a replaced
recipe does not exist either.

A recipe that should not follow the switches, such as a costly spray can only for unlock mode, uses its own namespace
and file name: `data/my_pack/recipes/costly_can.json` (`data/my_pack/recipe/costly_can.json` on Minecraft 1.21.1). Such
a recipe always exists. KubeJS and CraftTweaker can also
change recipes.

## Unlock mode

This section applies only to worlds in unlock mode. Spray mode ignores everything under `[unlock]` except `default_mode`.

What is unlocked is a pattern, not a single skin: there is no wear, no difference in where the pattern sits and no better or worse copy, and nothing to trade between players. For those differences, use spray mode.

### What players get

- Players unlock patterns. No wear is rolled for an unlocked finish: it is always shown at its least wear, normally 0 (new), and no copy of a pattern is better than another. What only shows on a more worn gun, such as the gold under the paint of Gilded Blackstone, is not seen on an unlocked finish.
- Unlocks are kept for each player, not on the guns. In "My Finishes" a player sets a finish for one gun, a gun type or all guns, and a gun shows the settings of whoever holds it. Handed to someone else it shows that player's settings. On the ground, in an item frame or on a pegboard it is shown unpainted, unless it was sprayed in spray mode (below).
- New players have no finish, and their guns are unpainted. A finish that was just unlocked is not put on any gun by itself. When a draw or a can is opened, the result screen has buttons to put the finish on one gun or on all guns, and the second one can be undone until the screen is closed.
- A gun sprayed in spray mode keeps the paint on it and shows it everywhere, whoever holds it. After Paint Remover is used it follows the player's settings.
- Finishes come from four places: spray cans and cases, draws paid with Paint Credits, exchanges for Pigment, and admin commands.
- A spray can draws 1 finish and a case draws 10. No gun has to be held, and no credits are spent. A duplicate from a can is not refunded and gives no pigment.
- A draw takes from every pattern of its pool, whatever guns the player has. It can also give a finish painted by hand for a gun the player does not have yet.
- A can for one specific finish unlocks that finish. It cannot be used, and is not used up, when the player already has it. Cases for one specific finish cannot be given in unlock mode.
- In "My Finishes" a player can also choose **Random · Favorites** or **Random · Unlocked**: each gun then gets one finish out of the player's favorites, or out of everything they have unlocked, and gets another when the player respawns. For a player who uses this, the list of their unlocked finishes is sent to the games of the other players on the server, so that those can draw the guns they hold.

### The "My Finishes" screen

It opens with the `U` key. Its third tab, "Draw", has the draws paid with Paint Credits, from the default pool and from every series that has a price. The key is changed in the game's controls, under "TaCZ Spray Paint". Xaero's Minimap uses `U` for its list of waypoints by default; with both mods installed, one of the two needs another key (a world in spray mode does not use this mod's key). A modpack sets the key it wants in the `options.txt` it ships.

Besides the mouse and Tab with the arrow keys, these work:

| Input | What it does |
|---|---|
| Double-click on a finish | Applies it to the gun shown, as "Apply" beside "This model only" does |
| `F` | Adds the finish under the pointer to the favorites, or takes it out. After the keys were used to move the focus it is the finish with the focus. When there is none, it is the one being previewed |
| `Ctrl` + `1`, `2`, `3` | Goes to the first, second or third tab |
| `Home`, `End` | Goes to the top or the end of the list |

By default the screen closes when the player takes damage. A player can turn that off with `[screen] close_when_hurt` in their [player settings](#player-settings-clienttoml).

### Getting started

On a server:

1. Start the server once, let the world generate, and stop it.
2. In the world's folder, change `taczspray/mode.toml` to `mode = "unlock"`. Changing only `default_mode` in `settings.toml` does nothing for a world that already exists. When a world is in spray mode while `default_mode` is `unlock`, the log has a warning with the file's location.
3. Start the server. The log has a line `This world is in unlock mode`.

In a modpack: set `default_mode = "unlock"` in `config/taczspray/settings.toml` before players create a world. Every new world is then in unlock mode.

With the default settings players have no way to earn credits or spray cans by themselves. Where credits come from is the server owner's decision: [deposits from an objective](#turning-scores-into-credits), commands, or letting cans be crafted (`craft_cans`). In single player, cans and credits come only from commands by default, so turning `craft_cans` on is recommended there.

### Unlock mode settings

| Setting | Default | Description |
|---|---|---|
| `[unlock] default_mode` | `"spray"` | The mode a world starts in the first time, `"spray"` or `"unlock"`. Once a world has its own `mode.toml`, this no longer applies to it. |
| `[unlock] craft_cans` | `false` | Whether spray cans and cases can be crafted in unlock mode. Off by default, because crafted cans are draws that cost no credits, and a case turns 8 cans (8 draws) into 10. `spray_can` and `spray_case` under `[crafting]` are for spray mode only; `paint_remover` applies in both modes. |
| `[unlock] duplicates` | `true` | Whether a draw can give a pattern the player already has. When off, only patterns not yet unlocked are drawn, and a draw that asks for more new patterns than are left is refused and costs nothing. |
| `[unlock] price`, `ten_price` | `100`, `1000` | Credits for 1 draw and for 10 draws from the default pool. Neither follows the other: when only the price of one draw is changed, ten still cost the same. |
| `[unlock.pity] enabled` | `true` | Whether draws have a guarantee (a pity). |
| `[unlock.pity] grade`, `draws` | `4`, `90` | Within how many draws which grade or higher is guaranteed (1 Standard to 5 Unique). By default, Collector's or higher within 90 draws. |
| `[unlock.pigment] per_grade` | `[1, 3, 10, 40, 100]` | Pigment refunded when a draw paid with credits gives a duplicate, Standard to Unique. Each is a whole number and can be `0`. If one is not a whole number, the default list is used. |
| `[unlock.exchange] credits` | `true` | Whether pigment can be exchanged for credits. |
| `[unlock.exchange] credits_percent` | `10` | What 1 pigment is worth, in percent of the price of one draw from the default pool. By default 1 pigment gives 10 credits. |
| `[unlock.exchange] patterns` | `true` | Whether pigment can unlock a chosen pattern. A pattern can be chosen when the default pool has it, or a series that credits can draw from. A custom finish with `"plain_cans": false` therefore has to be in such a series. |
| `[unlock.exchange] pattern_prices` | `[20, 50, 150, 600, 0]` | Pigment for a chosen pattern, Standard to Unique. `0` means that grade is not available in exchange. |
| `[unlock.names] credits`, `pigment` | `[]` | This server's names for Paint Credits and Pigment, by language: `["*=Coins", "zh_cn=金币"]`, where `*` stands for every language not listed. Empty uses the translations. |
| `[unlock.deposit]` | | See [Turning scores into credits](#turning-scores-into-credits). |
| `[unlock.commands]` | | See [Running commands on events](#running-commands-on-events). |

How the rules work:

- The guarantee counts for each pool separately, and draws from cans count as well as draws paid with credits. A draw of the guaranteed grade or higher starts the count again. In a pool that has no pattern of that grade or higher, such as a series without one, the guarantee does nothing, and the log says so.
- When the guaranteed draw gives a duplicate, no pigment is refunded. Otherwise cans could bring the count to the last draw, and one draw paid with credits would collect the refund.
- The two uses of pigment, credits and patterns, can each be turned off and priced separately.
- A change of prices or odds applies to later draws only. Unlocks and balances stay as they are. At their next login players are told that prices or odds have changed. A higher price devalues credits already saved, so it is better to start high and lower prices later.

### Prices and refunds

Once a player has every pattern of a pool, every draw is a duplicate. If the pigment refunded then bought back nearly the price of the draw, credits would grow by drawing. So when the average refund of a pool is worth 80% of its price or more, refunds are turned off for that pool. The price of one draw and the price of ten are checked separately, and both have to pass. Other pools are not affected, and the log gives the reason and the lowest price needed. The default pool is different: what pigment is worth is counted from its price for one draw, so when that price does not pass, a higher one does not help. `credits_percent` or `per_grade` has to be lower, and the log says so. With `exchange.credits` off there is no such limit.

`/taczspray odds admin [pool]` shows how much pigment a draw from the pool refunds on average, and how many credits one pigment may be worth at most for the refund to stay within that limit. When refunds are off, it also shows the lowest price needed. For any other exchange of pigment, such as a shop that buys it, these are the numbers to set prices by.

The log has a line when the prices of one draw and of ten do not fit together: ten cost more than ten single draws, less than one, or less than half of ten single draws.

### Series and credits

By default a series is drawn from only with its own spray cans. With `credits` in the series file, credits can be used too:

```json
"credits": {"price": 260, "ten_price": 2600}
```

Both prices are required. A series that leaves out most Standard patterns refunds more pigment than the default pool does, so its price has to be higher. If the price is too low, refunds are turned off for that series; the lowest price is in the log and in `/taczspray odds admin <series>`. The prices in `examples/series/metal.json` are set for the default rules, with refunds on. Changing `[odds] grades`, `[unlock] price`, `per_grade`, `credits_percent`, or the `grades` or patterns of a series changes the lowest price.

### Turning scores into credits

`/taczspray deposit <players> <objective> [rate]` exchanges the points in a scoreboard objective for credits. Anything that can write to the scoreboard can be the source: kills, quests, vote plugins, shops, data packs.

```
/scoreboard objectives add kills playerKillCount
/taczspray deposit * kills 1:5
```

- `*` is every player in the objective, including those who are offline. `@a` is only the players who are online.
- The rate is written `points:credits`. `1:5` gives 5 credits for 1 point, and `50:1` gives 1 credit for 50 points. Without a rate, `[unlock.deposit] rate` is used.
- **A deposit takes the points it uses out of the objective.** Points that do not make up a whole share stay there. When the same number is also shown as a ranking, count the event in a second objective and deposit from only one of the two.
- Read-only objectives, whose value the game sets (the criteria `level`, `health`, `food`, `xp` and the like), cannot have points taken from them, so deposits from them are refused. `trigger` objectives are accepted, but players can raise those scores themselves with `/trigger`; the log has a warning once.
- Deposits do not happen by themselves. Something has to run the command repeatedly: a data pack, a command block, or a scheduled task of the server panel.

A data pack for the example above is a folder `my_pack` in `datapacks/` in the world's folder, with three files. It deposits every 60 seconds.

`pack.mcmeta`, with `48` in place of `15` on Minecraft 1.21.1:

```json
{"pack": {"pack_format": 15, "description": "Paint Credits for kills"}}
```

`data/minecraft/tags/functions/load.json` (`data/minecraft/tags/function/load.json` on Minecraft 1.21.1), the list of functions the game runs at every start and `/reload`:

```json
{"values": ["my_pack:pay"]}
```

`data/my_pack/functions/pay.mcfunction` (`data/my_pack/function/pay.mcfunction` on Minecraft 1.21.1):

```
# does nothing once the objective is there
scoreboard objectives add kills playerKillCount
taczspray deposit * kills 1:5
# the time until the next deposit
schedule function my_pack:pay 60s
```

`/reload` loads the data pack.

| Setting | Default | Description |
|---|---|---|
| `[unlock.deposit] rate` | `"1:1"` | The rate when the command gives none. |
| `[unlock.deposit] minimum` | `1` | Points a player needs at least. Below that nothing is taken. |
| `[unlock.deposit] most_per_deposit` | `1000000000` | Credits one player gets from one deposit at most. The points for the rest stay for the next one. |
| `[unlock.deposit] notify` | `true` | Whether players who are online are told what they received. |

The command reports the result. When targets were skipped, a second line counts them by reason, such as too few points or a name that matches several players. Each deposit has a batch number, kept in the objective `taczspray.batch`, which prevents the same points from being paid out twice after a rollback. That objective must not be reset.

After a crash the world is back at its last save, while the record of unlocks can be newer. The points deposited between that save and the crash are then in the objective again, although they were paid out. So the first deposits after the crash, as many as there were in that time, take points without giving credits. For each of them the server's log (`logs/latest.log`) has a line for each player with the words `was given batch`: it has the player's UUID and the points taken. Points earned after the crash are taken too when they fall into those deposits. The log cannot tell them apart, so the points in the line, at the rate of the deposit, are the most a player can have lost. `/taczspray credits add <UUID> <amount>` gives them back. None of this concerns restored backups, which take the unlocks back with the world.

#### Objectives that cannot be deposited from directly

Some mods keep a player's total themselves, and the objective is only a copy they write. When a deposit takes points from such an objective, the mod writes the whole total back the next time the player scores, and the same points are turned into credits again and again. `gd656killicon.score` of GD656Killicon is one: after every score it is set to the player's total.

To find out: run `/scoreboard players set <yourself> <objective> 0`, then score once. If the objective is back at the old total, it is a copy.

Such a source goes through a second objective: only what has been added since the last time is put into it, and the deposit is made from there. The data pack for GD656Killicon has the same three files as the one above, with `gd656_credits` in place of `my_pack` in the folder names and in `load.json`. It deposits every 60 seconds, at 1 credit for 10 points. This is its `pay.mcfunction`:

```
# these do nothing once the objectives are there
scoreboard objectives add score_seen dummy
scoreboard objectives add score_new dummy
scoreboard objectives add score_in dummy
# a player seen for the first time: the total they have now does not count. Without this line it is all deposited at first
execute as @a unless score @s score_seen = @s score_seen run scoreboard players operation @s score_seen = @s gd656killicon.score
# the points added since the last time
execute as @a run scoreboard players operation @s score_new = @s gd656killicon.score
execute as @a run scoreboard players operation @s score_new -= @s score_seen
execute as @a[scores={score_new=1..}] run scoreboard players operation @s score_in += @s score_new
execute as @a run scoreboard players operation @s score_seen = @s gd656killicon.score
# deposit from score_in only. GD656Killicon's own totals and rankings are not affected
taczspray deposit * score_in 10:1
# the time until the next deposit
schedule function gd656_credits:pay 60s
```

The points a new player scores before the function first runs with them on the server, at most 60 seconds, do not count either. The deposits take the points out of `score_in`; it does not have to be cleared. Do not run `/scoreboard players reset` on it.

### Running commands on events

`[unlock.commands]` has three entries, each a list of up to 16 commands:

| Setting | When | Placeholders |
|---|---|---|
| `on_unlock` | A player unlocks a pattern | `{look}` `{grade}` `{pool}` `{source}` (`can`, `draw`, `exchange` or `command`) |
| `on_duplicate` | A draw gives a pattern the player has | `{look}` `{grade}` `{pool}` `{refund}` (pigment refunded, 0 for a can) `{cost}` (credits paid for the draw; of 10 draws, for all ten) |
| `on_balance` | A balance of credits or pigment changes | `{currency}` (`credits` or `pigment`) `{amount}` `{change}` (signed) `{balance}` `{source}` (`draw`, `refund`, `exchange`, `deposit` or `command`) `{cost}` `{pool}` |

`{grade}` is the number of the grade, from 1 (Standard) to 5 (Unique). All three also have `{player}` (where a command picks a player, as `give` and `tp` do), `{name}` (the player's name, for text and scoreboard commands), `{uuid}`, and `{credits}` and `{pigment}` (the balances after the change).

`{look}` is the id of the pattern, such as `gold`, not the name shown to players. To show the name in chat:

```toml
on_unlock = ['tellraw @a ["{name}: ", {"translate": "taczspray.pattern.{look}", "fallback": "{look}"}]']
```

Built-in patterns then show under their name in each player's own language. The names of custom finishes are not in the language files, so for those the id in `fallback` is shown.

To announce only finishes of the Unique grade, run `/scoreboard objectives add announce dummy` once and use a score as the condition:

```toml
on_unlock = ['scoreboard players set #grade announce {grade}', 'execute if score #grade announce matches 5 run tellraw @a ["{name}: ", {"translate": "taczspray.pattern.{look}", "fallback": "{look}"}]']
```

The commands of a list run in order, as soon as the result is decided. The player's screen is still showing the draw then, so a message can give the result away.

Commands run at permission level 2, as the player when they are online, so `@s` is that player. Each command is written in single quotes; one that contains a single quote goes in triple single quotes. A command that fails is written to the log, at most once a minute; a condition of `execute if` that is not met is not a failure. `on_unlock` does not run when an admin unlocks several patterns at once.

`on_duplicate` also runs for a duplicate from a spray can. A fixed amount of credits, pigment or another currency given here means that cans can be turned into currency, without limit where cans can be crafted or come easily. To reward only the duplicates of draws paid with credits, give an amount based on `{refund}`, which is 0 for a can.

### Scoreboard and other mods

- Balances are copied to the objectives `taczspray.credits` and `taczspray.pigment` for data packs to read. They are copies only: changing a score does not change the balance, and the next change of the balance overwrites it. `/taczspray credits` and `/taczspray pigment` change balances. The titles of the two objectives come from `[unlock.names]`; a scoreboard has one title for all players, so the name for `*` is used, or the first one listed. A title set with `/scoreboard objectives modify ... displayname` is left alone.
- Other mods can read and change balances with `UnlockBalances` in `io.github.ryukadev.taczspray.api`, and listen for `FinishUnlockedEvent`, `FinishLockedEvent`, `BalanceChangedEvent` and `PigmentRefundEvent`.

### Switching modes

An existing world is switched, in either direction, by stopping the server, changing the mode in `<world>/taczspray/mode.toml` and starting it again. A world that does not have the file yet gets it when it is started once with this version. Switching deletes nothing:

- To unlock mode: paint already on guns stays. Spray cans players have saved up draw 1 finish each and cases 10 each, without credits, and count towards the guarantee. With large stocks, players unlock many patterns in a short time.
- Back to spray mode: unlocks and balances are kept and apply again once unlock mode is restored. Until then guns show only the paint on them, and draws, exchanges and `/taczspray deposit` are refused. A refused deposit takes no points.
- In either direction: when a player had not yet picked one of the ten finishes of a case, they stay on the gun, and `/taczspray choose` still opens them. A case for one specific finish cannot be used in unlock mode, and is kept.

What players do in the meantime is not undone by switching back: paint taken off with Paint Remover is gone, and cans that were used are used up.

### Publishing the odds

`/taczspray odds [pool]` shows every player the odds of each grade, the guarantee and their own progress. `/taczspray odds export [pool]` writes the full table of odds of one pool to `taczspray/odds-<pool>.txt` in the world's folder, which can go on a website or in an announcement: the default pool, or the series that is named. It has a line for each pattern, with its grade, its chance in one draw, its chance in the long run with the guarantee, and, when it is only for one gun, that gun. Some places require the odds of random draws to be published; whether that applies is for the server owner to judge by local law.

### Backups and several servers

Unlocks, balances, favorites and the finishes players have set in "My Finishes" are stored with the world. Restoring a backup of the world takes them back too. In a network of servers, each server (each world) has its own, and the mod does not synchronise them.

## Player settings (`client.toml`)

Each player has a `config/taczspray/client.toml` of their own, in their game folder. A game with a screen creates it on its first start with this version of the mod, with a comment on each setting. A dedicated server has none, and the server's settings do not change it. A setting only affects that player's own game, not what other players see.

The game reads the file again when it changes. If the guns do not change, restart the game. A value that is not valid is replaced with the default. A mistake in the format of the file, such as a missing quotation mark, has the same effect at a start as one in `settings.toml` (see [Applying changes](#applying-changes)).

| Setting | Default | Description |
|---|---|---|
| `[shaders] see_through_glass` | `true` | Glass on painted guns while a shader pack is on. `true` draws it see-through, as without a shader pack. `false` draws it as solid paint. Without a shader pack it does nothing. |
| `[displays] painted_display_guns` | `32` | How many painted guns on TaCZ's gun pegboards and in its display cases (TaCZ 1.2.0) are drawn with their finishes: the nearest ones. The rest are shown unpainted. `0` shows them all unpainted. |
| `[others] painted_held_guns` | `38` | How many guns with a finish on other players, mobs and armor stands (in either hand, or on the back) are drawn with their finishes: the nearest ones, counted gun by gun. The rest are shown unpainted. The player's own guns are not counted and always show their finishes. Applies in spray mode and in unlock mode alike. `0` shows them all unpainted. |
| `[screen] close_when_hurt` | `true` | In unlock mode, whether "My Finishes", and a draw opened from it, closes when the player takes damage. Death closes it either way. |
| `[regions] prewarm` | `"default_guns"` | When the game works out which parts of a gun a finish covers, before the gun is seen (below). `default_guns`: on the title screen for TaCZ's own guns, and in a world, while a screen such as the inventory or the pause menu is open, for the guns that can have a finish there. `all_guns`: the same, and on the title screen for the guns of every installed gun pack. `in_game`: only in a world, while a screen is open. `off`: not before a gun is seen with a finish. On a computer with one or two processors (threads) it is never done in a world, whatever the setting. |
| `[regions] title_threads` | `1` | With `prewarm = "all_guns"`, how many guns are worked out at once on the title screen, from 1 to 4. More take less time and use more of the processor and the memory. With the other values, and in a world, it is always one. |
| `[regions] generate_regions` | `true` | Whether guns are worked out on this computer at all. `false`: only what is on disk already, or came with a modpack, is used, and other guns show without their finishes. |

In testing, Complementary Reimagined, BSL, MakeUp, Solas 3.10, Sildur's Vibrant 2.03 Extreme and Super Duper Vanilla 1.3.9 draw the glass correctly. Photon 1.4, Bliss 2.1.2 and Nostalgia 5.1 draw it opaque, which looks much like `false`; the rest of the gun is drawn as it should be. Solas, Sildur's, Super Duper Vanilla, Bliss and Nostalgia were tried on Forge only. Other packs have not been tried. If the glass on a gun shows as a hole, comes out black, or flickers with a player's shader pack, that player sets `see_through_glass = false`.

TaCZ draws unpainted guns on pegboards and in display cases in a way that costs very little, and a gun with a finish cannot be drawn that way, so each painted gun costs more. In testing, 32 painted guns took about 2.5 ms more per frame with TaCZ's default settings. With TaCZ's `GunLodRenderDistance` raised, guns near the player are drawn with the full model, and each one costs about 0.6 ms. On a server with a shop wall of many painted guns, a player whose game stutters in front of it lowers `painted_display_guns`; a player with a fast computer can raise it. When a wall first comes into view, the finishes come on one gun at a time over a few seconds, and the game may stutter briefly while they do. Display blocks of other mods can draw guns in a way of their own and then show them unpainted, whatever the setting. TaCZ Wall Display does, in testing.

`painted_held_guns` does the same for guns on others. A player whose game stutters in a crowd of players with painted guns lowers it, to half of the default at first. The default comes from measurements on a mid-range laptop with TaCZ 1.2.0's default settings: that many painted guns make a frame up to about 3 ms longer than unpainted ones, and the slowest frames (1 in 100) up to about 6 ms. With TaCZ 1.2.0, a painted gun on someone, on the ground or in an item frame is shown unpainted until its finish is ready, and the first time TaCZ draws a gun of that kind this way it may be missing for a few frames, as TaCZ's own unpainted guns are.

Which parts of a gun a finish covers is worked out from the gun pack's files, once for each gun. It takes from a fraction of a second to some seconds of one processor core, away from the part of the game that draws, and the result is kept in `taczspray-cache` in the game folder. A gun that has not been worked out shows without its finish until it is. With `prewarm`, most guns are ready before they are seen. It runs at low priority, on one thread unless `title_threads` says otherwise, and stops when the screen is closed or a world is opened. A computer with one or two processors has none to spare in a world, so there it is done on the title screen only. A player whose computer should do no such work on the title screen sets `in_game` or `off`. The folder can be deleted at any time; the guns are then worked out again.

### Performance figures

How this version compares with 1.3.1 was tested in runs of four and a half minutes, with 8, 16 and then 32 simulated players around switching guns, painted ones for about half of the time and unpainted ones for the rest. The table has the frames that took longer than 50 ms, which is about where a hitch can be felt, and the longest frame of all runs:

| TaCZ and settings | 1.3.1, frames in each run | This version | Longest frame, 1.3.1 | This version |
|---|---|---|---|---|
| 1.2.0, default settings | 21, 25, 25 | 0, 0, 0 | 93.7 ms | 26.6 ms |
| 1.1.8, default settings | 59, 21, 54 | 0, 0, 0 | 96.5 ms | 31.3 ms |
| 1.2.0, `GunLodRenderDistance` 64 | 442, 422, 451 | 0, 0, 0 | 152.3 ms | 40.5 ms |
| 1.2.0, Complementary Reimagined | 157, 141, 155 | 0, 0, 1 | 126.4 ms | 54.0 ms |

The same runs were done without the mod, with the same guns unpainted. None of them had a frame over 50 ms; the longest frames were 24.7, 25.1, 25.0 and 40.7 ms, in the order of the table. This table has the usual length of a frame (the median) while the simulated players held painted guns, without the mod and then with it:

| TaCZ and settings | 8 guns | 16 guns | 32 guns |
|---|---|---|---|
| 1.2.0, default settings | 2.06 → 2.16 ms | 2.57 → 3.37 ms | 3.98 → 5.64 ms |
| 1.1.8, default settings | 2.08 → 2.12 ms | 3.18 → 3.27 ms | 5.23 → 5.57 ms |
| 1.2.0, `GunLodRenderDistance` 64 | 2.07 → 5.18 ms | 2.64 → 10.02 ms | 4.21 → 18.64 ms |
| 1.2.0, Complementary Reimagined | 6.70 → 6.79 ms | 7.21 → 9.21 ms | 8.22 → 16.03 ms |

The computer was a laptop with a Ryzen 7 5800H, an RTX 3050 Laptop and 16 GB of memory, the game had 2 GB, and the window was 1600x900. Guns nobody has painted took as long to draw as without the mod.

A long session was tested on the same computer, with TaCZ 1.2.0 on Forge. The game ran by itself for four hours: in and out of a world 22 times, 8,357 changes of the gun in hand and 660 uses of a spray can or a case, with 16 armor stands holding painted guns in view. It did not crash, and the log had no unexpected errors. Memory in use was read on the title screen after each world was left:

| | After 11 minutes | After 2 hours | After 4 hours |
|---|---|---|---|
| Java heap | 598 MB | 624 MB | 625 MB |
| Textures on the graphics card | 110 MB | 162 MB | 161 MB |

On Forge the game's commit size, a column on the Details page of the Windows task manager, went up by about 480 MB each time a world was entered. It did the same without this mod.

NeoForge 1.21.1 with TaCZ 1.2.0 ran the same test for two hours and ten minutes: in and out of a world 12 times, 4,558 changes of the gun in hand and 360 uses of a spray can or a case. It did not crash either, and the log had no unexpected errors. The Java heap on the title screen went from 666 MB after 11 minutes to 812 MB at the end, about 13 MB more for each world entered. Most of that is the game's own: in shorter runs, each in and out of a world 8 times, it went up by 11 MB for each world without this mod and by 12 MB with it.

What the mod takes in a large modpack was measured in NRG+ 1.15.3, which has about a hundred mods and several gun packs, with TaCZ 1.1.8 and 6 GB for the game. 256 different guns were taken in hand one after another, with 32 armor stands holding guns in view, three times each without the mod, in spray mode and in unlock mode. The table has the middle one of the three; the heap differed by less than 15 MB between them.

| After 256 different guns | Without this mod | Spray mode | Unlock mode |
|---|---|---|---|
| Java heap | 2357 MB | 2435 MB | 2607 MB |
| Textures on the graphics card | 1656 MB | 1727 MB | 1536 MB |
| Commit size of the game | 8960 MB | 9543 MB | 9557 MB |

In unlock mode the guns of other gun packs are painted too, and most of the difference in the heap is the record of which parts of those guns to paint. That record takes at most 256 MB, or an eighth of the memory the game is given if that is less, and is let go when the player leaves the world or the server. The commit size is memory set aside for the game, in use or not. It was about 600 MB higher with the mod; the heap and the textures account for part of that, and the rest was not traced.

The same modpack also ran by itself for two hours, in and out of a world 11 times and with 4,170 changes of the gun in hand, and did not crash. The heap went up by about 150 MB for each world entered; in that modpack it goes up by about 140 MB for each without this mod.

With Accelerated Rendering 1.0.13 installed, painted guns take about 200 MB more of the graphics card's memory. In an hour of the same test this went up for the first 40 minutes and then stayed level.

## Guns of other gun packs (experimental)

This whole section is about unlock mode. In spray mode only TaCZ's own guns can be painted.

In unlock mode, guns the mod has no finishes of its own for show finishes too: the guns of other gun packs, and guns that a later version of TaCZ adds. Only patterns go on them: the built-in patterns, and a server's custom finishes made of a pattern, when the finish does not list its `guns`. A finish painted by hand is made for one gun and never shows on another. The finish goes with the player who holds the gun and is not written on it: in an item frame, on a pegboard, in a display case or on the ground these guns are shown unpainted. A spray can does not work on these guns.

There is nothing to set up. The first time a gun is needed, each player's own game works out from the gun pack's files which parts to paint, and keeps the result. Until it is done, which can take a few seconds, the gun is shown unpainted. For each gun it uses the first of these that it can:

1. **What a file in `config/taczspray/guns/` says**, if there is one for the gun (below).
2. **The names of the model's parts.** Some patterns paint only the shell: the body of the gun with its stock and grip. The game leaves out the parts named as a barrel, a magazine, a sight, a rail, a bolt, a trigger and so on, and takes the rest as the shell. The built-in patterns that paint the whole gun instead are `anodized`, `chrome`, `damascus`, `flames`, `gold`, `hazard`, `lava`, `neon`, `sunset`, `titanium`, `violetscale` and `waves`. The other built-in patterns paint the shell only. For a custom finish, `cover` in its `finish.json` says which of the two it is.
3. **The whole gun**, when the names tell nothing.

Some guns cannot be painted, and are shown unpainted with every finish: those with a model in a format other than Bedrock's 1.12 geometry or later, those that take all their colours from a few pixels of their texture (unless a file has an entry for the gun), those whose texture is not of the proportions the model file gives, and pairs held one in each hand whose whole model hangs from the hands. The player's log says which gun it is and why, once. If only the far model cannot be painted, the gun shows its finish up close and is unpainted at a distance, and the log says so as well.

### Choosing the painted parts (`guns/*.json`)

When a gun is painted in the wrong places, a file says what to paint. The player's game reads it, not the server, so a modpack includes it with the client. Without a modpack, each player puts the file into `config/taczspray/guns/` in their own game folder; those who do not see the gun as it was before. The file can have any name ending in `.json`, and holds any number of guns:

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

The id of a gun, such as `examplepack:rifle`, is what `/data get entity @s SelectedItem` shows after `GunId` with the gun in hand. The command needs cheats in single player, or operator rights on a server. Gun packs are in the `tacz` folder in the game folder, as folders or zip files. In a gun pack, `data/examplepack/index/guns/rifle.json` names the gun's display file in `display`, and that file, in `assets/examplepack/display/guns/`, names the model in `model`.

Each entry is a gun's id with either `false`, for a gun that is never painted, or any of these:

| Field | Description |
|---|---|
| `shell` | What the patterns that paint the shell cover. `include` lists the parts to paint and is required, `exclude` the parts under those to leave out. |
| `full` | What the patterns that paint the whole gun leave out, in `exclude`. |
| `lod` | For a gun whose far model (seen in other players' hands, and on the player's own gun in third person) is painted out of place with a shell pattern. The two models are lined up by their outer size; `{"scale": "none"}` takes them as they are. `{"facing": 0.7}` only matches surfaces that face the same way, from `0` (loosely) to `1` (exactly). Both can be given together: `"lod": {"scale": "none", "facing": 0.7}`. |
| `note` | A note for people. The game does not read it. |

A part is a bone of the gun's model, by its name in the model file (`assets/<gun pack>/geo_models/gun/` in the gun pack; Blockbench opens it and lists the bones). A bone stands for everything under it as well. Hands, ammunition, muzzle flash and parts TaCZ lights up are never painted and do not need to be listed.

Ammunition is known by the bone's name: one that starts with `bullet`, `shell` or `rocket`, one that contains `ammo`, `cartridge` or `casing`, and `case` or `round`, with or without a number. Ammunition under any other name has to be listed in `exclude`. A part whose name contains `ammo`, `cartridge` or `casing`, or is `case` or `round`, without being ammunition (`ammo_counter`, for example) is painted by shell patterns once `include` of `shell` names it, and never by patterns that cover the whole gun. A name that starts with `bullet`, `shell` or `rocket` is never painted, listed or not.

Press F3+T after a change, or restart the game. The files are read when one of these guns first shows a finish, and again after each F3+T. Mistakes are in the player's log from then on, with the file, the gun and the reason, and only the gun they are about loses its entry. If a part is not in the model, the field that names it (`shell` or `full`) is not used, and what it was to say is worked out from the names of the parts, or is the whole gun, as in steps 2 and 3 above. The log says this once, when the painted parts are worked out: the result is kept, and is not worked out again until the entry or the gun's files change. The guns the mod has finishes for cannot be changed this way.

The game reads up to 64 files of up to 256 KiB, with 4096 guns in all and 512 parts in one list.

### Including worked-out guns in a modpack

The author of a modpack can work out all of its guns once and include the result, so that the finishes are ready on every player's computer from the start. Without it nothing is missing: each player's game then works the guns out itself.

1. Start the game as players will have it: the same gun packs, versions of TaCZ and this mod, resource packs, and files in `config/taczspray/guns/`. Enter any world; its mode does not matter.
2. Run `/taczspray regions bake`. This is a command of the player's own game: it needs no rights, and the server's console does not have it. It works in the background and says in the chat how far it is. With many gun packs it takes some minutes. `/taczspray regions stop` ends it, and the same command later goes on from there.
3. Include `config/taczspray/baked-regions.bin` with the client, together with `config/taczspray/guns/` if there is one. Guns that are not in the file are worked out on the player's computer. If nothing at all should be worked out there, also include a `config/taczspray/client.toml` with `[regions] generate_regions = false`; guns that are not in the file then always show unpainted. A player's game reads the file when it starts. The game that baked it uses it from then on, without a restart.
4. Read `taczspray-cache/baked-regions.txt` in the game folder. It lists the guns that are left out, cannot be painted, have no display file or are not in this version of TaCZ, with the reasons, and what to include. The `taczspray-cache` folder itself does not belong in the modpack, and can be deleted afterwards.

The command's messages and the report are in English only. These forms of the command exist:

| Command | Description |
|---|---|
| `/taczspray regions bake [threads] [default_guns \| without <namespaces>]` | Works out the guns and writes the file. `threads`, from 1 to 8, is how many at once; the default is up to 4, depending on the processor. More take more memory; a game given less than 4 GB always works out one at a time, whatever number is given. `default_guns` leaves out the guns of other gun packs. `without` leaves out the gun packs that are named (below). |
| `/taczspray regions check [default_guns \| without <namespaces>]` | Tells what in the file is out of date or damaged, and what is not in it. With the words the file was baked with, what was left out is not counted as missing. When the file was baked with other words, it says so. A gun has up to two entries, `shell` for the patterns that paint its shell and `full` for those that paint all of it. It writes nothing. |
| `/taczspray regions stop` | Ends the bake or check that is running. |

After an update of TaCZ, of a gun pack or of this mod, `check` tells whether to bake again. A gun whose files have changed is worked out on the player's computer, so a file that is out of date never puts a finish in the wrong place. A file that is cut short, or was made by a version of this mod that works guns out differently, is not used at all; when a single entry is damaged, only that entry is left out. The player's log says so in both cases, and the player's computer works out what is missing. `/taczspray perf` shows how many entries came from the file.

The file holds data worked out from the models and textures of the gun packs. To share it, the licence of each of those packs, or its author, has to allow that. The same goes for a resource pack that replaces files of the guns; the report lists these. `default_guns` leaves out every pack but TaCZ's own.

A single pack is left out by its namespace, the part of a gun's id before the colon. Several are separated by spaces:

```
/taczspray regions bake without some_pack another_pack
```

A gun is left out when its id, its display file, the model that is drawn or a texture of that model is of one of these namespaces, for the full model or for the one shown at a distance. A gun of another pack that only borrows such a texture is left out too. Icons, crosshairs and animations do not count, as nothing of them is in the file. The report lists which guns were left out and for which file. A namespace that no gun uses stops the command, and it lists the ones there are. The players' computers work these guns out themselves.

## Commands

### Giving spray cans and cases

```
/taczspray give <players> [count]                  plain spray cans
/taczspray give <players> series <series> [count]  spray cans of a series
/taczspray give <players> look <pattern> [count]   spray cans for one specific finish
/taczspray give <players> case ...                 the same, giving spray can cases
```

For example, `/taczspray give @a case series metal 1` gives every player who is online one case of the `metal` series. `@a` is everyone online and `@s` is whoever runs the command. The count is per player.

- Requires permission level 2 (in single player, a world that allows cheats). Only players who are online can be given anything. The count is 1 to 1024. Series and patterns tab-complete.
- Any plugin or mod that can run commands can use it: shops, crates, vote rewards, quests.
- Items that do not fit in a player's inventory drop at their feet.
- In unlock mode, cases for one specific finish cannot be given: one can for that finish unlocks it.

### Picking from a case

`/taczspray choose` reopens the pick screen of a spray can case. Every player can use it, holding the gun the case was opened on. Until the player picks, the ten finishes are stored on the gun, so closing the screen loses nothing. Unlock mode has no such step: all ten are unlocked. Only the ten finishes of a case opened before the world was switched to unlock mode are still picked this way.

### Unlock mode commands

Admin commands require permission level 2. `<players>` takes names, UUIDs or selectors, and players who are offline work too.

```
/taczspray credits get <player>                     balance of credits
/taczspray credits add|take|set <players> <amount>  add, take or set credits
/taczspray pigment ...                              the same for pigment
/taczspray deposit <players> <objective> [rate]     turn scores into credits
/taczspray unlock <players> <pattern>               unlock one pattern
/taczspray unlock <players> all [pool]              unlock every pattern, or every one of a pool
/taczspray lock <players> <pattern>                 take an unlock back
/taczspray show <player>                            balances, unlocks and guarantee counts
/taczspray odds admin [pool]                        refunds and prices
/taczspray odds export [pool]                       write the odds to taczspray/ in the world's folder
/taczspray reroll <players>                         pick their random finishes anew
```

When `take` asks for more than one of the players has, the whole command has no effect and nothing is taken from anyone. In the answer of `show`, hovering over the number of unlocks lists the patterns by grade.

Player commands:

```
/taczspray draw [pool]                              1 draw
/taczspray draw ten [pool]                          10 draws
/taczspray exchange credits <pigment>               exchange pigment for credits
/taczspray exchange pattern <pattern>               unlock a chosen pattern with pigment
/taczspray odds [pool]                              odds, guarantee and the player's own progress
/taczspray reroll                                   pick the player's own random finishes anew
```

A pool is `plain` (the default pool) or the id of a series. Without one, the default pool is used. The default pool is what plain spray cans draw from, as set by `[plain_can] series` and by `plain_cans` in custom finishes.

### Commands of the player's own game

These work on any server and need no rights. `/taczspray regions` is under [Including worked-out guns in a modpack](#including-worked-out-guns-in-a-modpack), and `/taczpaint` in [Making your own finishes](making-finishes.md). `/taczspray perf` shows figures on the finishes the player's game is drawing, for looking into stutter, in the chat and in `logs/latest.log`. The last line, `render thread`, says how many frames were held up for more than 2, 5 and 16 milliseconds by making and updating finishes. When stutter shows no frames over 16 there, its cause is more likely elsewhere. `/taczspray perf reset` starts counting afresh.

### Spraying rules

These are the rules of spray mode. For unlock mode, see [Unlock mode](#unlock-mode).

- A spray can, a case or paint remover is held in the main hand, with the gun in the off hand, and used by holding right-click.
- A can for one specific finish still rolls the wear and where the pattern sits, so every gun comes out different. A case for one specific finish gives that finish with ten different amounts of wear. While wear is not shown (`[wear] show`), only the place of the pattern still differs visibly, and for a finish whose least wear is above 0 also where paint has come off. A hand-painted finish whose least wear is 0 then looks the same on every gun, and so do the ten from a case for it.
- If a can cannot be used on the gun in the off hand, it shows the reason and is not used up. This happens when the series has been deleted, the series has no finish for that gun, all its finishes for that gun are of grades with a weight of 0, or the gun does not have the given finish.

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

The mod also has fourteen finishes painted by hand, each for one gun. Nine are minerals: `amethyst` (AKM, which TaCZ calls `tacz:ak47`), `diamond` (M4A1), `emerald` (AWM, `tacz:ai_awp`), `gilded` (Desert Eagle), `redstone` (Vector), `ancient_debris` (RPG-7), `lapis_lazuli` (P90), `quartz` (M107) and `copper` (M870). Five are desserts: `creme_caramel` (AA12), `sweet_berries` (DB-2 Durin, `tacz:db_short`), `mint_chocolate` (UMP45), `honey` (M249) and `blueberry_cheesecake` (M1911). They are of the Unique grade, and nothing else built in is, so a plain can gives one about once in four hundred sprays on that gun. A fifth weight of 0 in `[odds] grades` keeps them out of plain cans. In a series and with `/taczspray give` they work like any pattern, on their own gun only. They need TaCZ 1.1.7 or later.

## Series (`series/<id>.json`)

A series is a set of patterns with its own odds, like a weapon case. Below, "a gun" is the gun that is sprayed in spray mode; in unlock mode a draw takes from all the patterns of the series, whatever gun they are for. The file name is the series id, using only lower-case letters, digits and `_`. To make one, copy `config/taczspray/examples/series/metal.json` into `config/taczspray/series/`, rename it (`winter.json` makes the series `winter`), change `name` and `looks`, adjust `grades` and `credits` or delete them, and run `/reload`. The example's `grades` give Standard and Unique no chance, so patterns of those two grades never come out until their weight is raised. The log then has the line `1 series loaded: [winter]`.

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属系列"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0],
  "credits": {"price": 260, "ten_price": 2600}
}
```

- The id cannot be `plain`, `ten`, `admin`, `export` or `all`, which have another meaning in the commands.
- `v`: always `1`. A file without it is not loaded.
- `name`: the series name, shown in the spray can's tooltip. Either one name, or one per language, using the game's language codes (`en_us`, `zh_cn`, `de_de` and so on). If the player's language is missing, another variety of the same language is used (a `zh_tw` player sees the `zh_cn` name), then English.
- `looks`: the patterns in the series. A gun only gets the patterns it has. A pattern that does not exist is skipped, and the log says so. Listing a pattern here does not take it out of plain spray cans. Only custom finishes can be kept out of them, with `"plain_cans": false`. When `[plain_can] series` names a series, plain cans draw from that series alone.
- `grades` (optional): five grade weights, written as in `[odds] grades`. When present they replace the weights from the settings outright, for this series only. When left out, the value from the settings is used, or the default if the settings have none.
- `credits` (optional): the price of 1 draw and of 10 draws in unlock mode, see [Series and credits](#series-and-credits). Without it, the series is drawn from only with its spray cans. Spray mode ignores it.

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
- With `"plain_cans": false` in its `finish.json`, a finish does not come from plain spray cans or plain cases. It only comes from a series, from a can for that finish, or from the command. The exception is a series set as `[plain_can] series`: plain cans then give everything that series lists.

## Draw log

The server logs every draw, exchange, deposit and admin change, in both modes. A deposit is one entry for all its players together, which `log recent` shows and `log <player>` does not. The files are in `taczspray/drawlog/` in the world's folder, one per day, tab-separated. When a player questions a result, the log shows what was drawn, what was paid and whether the guarantee decided the draw.

```
/taczspray log <player> [rows]   latest entries of one player
/taczspray log recent [rows]     latest entries of everyone
/taczspray log stats [days]      totals over a period
/taczspray history               a player's own entries, the latest 10 of the last 3 days
```

`log` requires permission level 2. It shows 10 rows unless told otherwise, and 100 at most; `stats` covers 30 days, and 366 at most. Every player can use `history`, once every 30 seconds.

The commands cannot look up a date. For a certain day, open that day's file, `draws-<year-month-day>.tsv`, with the date by the server's time zone. The columns needed most are `time`, `name` (the player), `kind` (`draw` for a draw), `look` (the pattern), `grade` (1 to 5), `pay` (what it was paid with) and `gun`. In spray mode a spray can case writes ten `draw` rows, one for each finish offered, and the one the player picked is the row whose `kind` is `pick`. After a crash of the server, draws that were not saved with the world are still in the file. The `log` command marks them, the file does not.

In the files, a row whose `kind` is `pick` and whose `look` is empty means that none of the ten finishes of a spray can case was picked and the gun stayed as it was.

| Setting | Default | Description |
|---|---|---|
| `[draw_log] enabled` | `true` | Whether the draw log is written. Read when the server starts. |
| `[draw_log] keep_days` | `180` | How many days are kept. `0` keeps all. |
| `[draw_log] max_total_mb` | `1024` | Limit for all the files together, in MB. Beyond it the oldest are deleted. `0` means no limit. |
| `[draw_log] player_history` | `true` | Whether players can use `/taczspray history`. |

The draw log is in the world's folder, so restoring a backup takes it back too. To keep it, copy the folder elsewhere first.

## Other notes

- Each use of a spray can, case or paint remover uses up one. A gun can be sprayed any number of times. Nothing is used up in creative mode.
- Finishes change how a gun is drawn, not its model files, animations, sounds or stats. With the mod removed, every gun is back to normal.
- The server and every client need the mod, at the same version.
- The finish is stored on the gun item and goes with it to another player, world or server. Where the server does not have the custom finish on a gun, the gun is shown unpainted, and keeps the finish.
