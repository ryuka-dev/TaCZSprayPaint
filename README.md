# TaCZ Spray Paint

English | [中文](README.zh_cn.md)

An add-on for [Timeless and Classics Zero](https://modrinth.com/mod/timeless-and-classics-zero) (TaCZ) that adds
spray paint finishes for guns.

![Four painted guns being inspected](docs/media/grid_inspect.gif)

![The five dessert finishes, each on its gun](docs/media/dessert_collection.png)

The mod has two modes, and each world is in one of them:

- **Spray mode** (the default): a finish is sprayed onto one gun and stays with that gun.
- **Unlock mode**: players unlock finishes and set them for their guns. See [Unlock mode](#unlock-mode).

## Spray mode

- **Spray Can**: gives a gun a random finish. Finishes come in five grades, the rarer the harder to get. The grade is
  drawn first, by its odds, then one of the patterns this gun has in that grade. The wear is drawn separately, so no
  two guns come out the same. A gun can be sprayed again any number of times.
- **Spray Can Case**: rolls ten finishes at once. The player picks one of them for the gun, and the other nine are
  gone. Closing the screen before picking loses nothing: `/taczspray choose` opens it again.
- **Paint Remover**: removes the finish from a gun. The spray can is not given back.

To use one, hold it in the main hand and a gun in the off hand, then press and hold right-click; a ring around the
crosshair shows how much longer to hold. Letting go early uses nothing up, and a finished use consumes one item. After
spraying, a screen shows the painted gun and its wear; any key skips it, and the result is posted in chat.

![A ring around the crosshair fills while a spray can is held](docs/media/ring.gif)

The default recipes:

| Item | Made from |
|---|---|
| Spray Can | an iron nugget, three iron ingots and any dye (nugget on top, dye in the middle, ingots left, right and below) |
| Spray Can Case | eight spray cans around a diamond |
| Paint Remover | a glass bottle, gunpowder and sugar, in any place |

With the default odds the rarest grade, Unique, comes up about once in four hundred sprays, and only 14 guns have a
finish of it. The odds of every grade are under
[Grades, wear and odds](docs/server-owners.md#grades-wear-and-odds).

![A spray landing on Gold](docs/media/reveal_gold.gif)

![Picking one of ten from a case](docs/media/case_pick.gif)

![One finish with four different amounts of wear](docs/media/wear_titanium.gif)

Finishes change how a gun is drawn: its colours, and for a hand-painted finish also which parts are see-through or
hidden. The gun pack's model files, animations, sounds and stats are unchanged.

## Unlock mode

Unlock mode is meant for servers and modpacks, and works in single player too. Spray cans and cases then unlock finishes
for the player rather than painting one gun, and no gun has to be held to use them. A case unlocks everything its ten
draws give, with nothing to pick. A duplicate from a can gives nothing back.

![The My Finishes screen](docs/media/my_finishes.png)

Press the `U` key to open "My Finishes". Click an unlocked finish on the right, then pick on the left what it is for:
this model, its type or all guns. A gun shows the settings of whoever holds it, so it changes when it is handed to
someone else. On the ground, in item frames and on pegboards it is shown unpainted.

- Unlocked finishes have no wear. They always look new, and no copy of a pattern is better than another.
- Besides spray cans, finishes can be drawn with Paint Credits. A duplicate drawn with credits gives back Pigment, which
  can be exchanged for credits or for a chosen pattern. A draw decided by the guarantee gives none back.
- Where credits come from, the prices, the guarantee (a high grade within a set number of draws) and the exchanges are
  up to the server owner. `/taczspray odds` shows the odds, the guarantee and the player's own progress.
- Guns of other gun packs can show pattern finishes too (experimental).

To switch a world to unlock mode, set the mode in `taczspray/mode.toml` in the world's folder to `unlock` and enter the
world again. The mode of new worlds is chosen on the mod's settings page in the game's list of mods. Spray cans cannot
be crafted in this mode by default; for single player, turning that on, on the same page, is recommended. See the
[configuration guide](docs/server-owners.md#unlock-mode).

## Configuration

The mod is configured through files in `config/taczspray/`. No code is needed. Players need only this mod and TaCZ: the
server sends them its custom finishes when they join.

- **Custom finishes**: a folder with a tiling `pattern.png` and a short `finish.json`. To share one, give someone the
  folder; it goes into `config/taczspray/finishes/` on their side.
- **Finishes painted by hand**: run `/taczpaint new <name>` holding a gun, paint on it in Blockbench, and the gun in
  the game changes each time you save. A painted finish can also make parts of the gun glass, hide them, or put an
  item inside the gun; the player holding the gun sees these in first person, and other players see the gun solid.
- **Series**: groups of finishes with their own odds, drawn with spray cans of the series or with credits.
- **Cans for one specific finish**, and the `/taczspray give` command for shops, crates and rewards.
- **Settings**: crafting switches, grade and wear odds, what plain spray cans draw from, and whether wear is shown.
- **Unlock mode**: prices, the guarantee, refunds, exchanges and the names of the two currencies; credits from a
  scoreboard objective; commands that run when a player unlocks something. Each world has its own mode, and switching
  deletes nothing.
- **A log of every draw**, kept by the server and read with `/taczspray log`.
- **Guns of other gun packs** can show pattern finishes in unlock mode; spray cans do not work on them. This is
  experimental: the mod guesses what to paint from the names of the model's parts. Where it guesses wrong, a modpack's
  author can correct it with a file.
- **Each player's own settings**, in `config/taczspray/client.toml` in that player's game folder: if glass on a
  painted gun shows as a hole, black, or flickers with a shader pack, set `see_through_glass = false`. Where
  many painted guns make the game stutter, lower the other two: `painted_display_guns` sets how many painted guns on
  TaCZ's pegboards and display cases show their finishes (the 32 nearest by default), and `painted_held_guns` how many
  on other players, mobs and armor stands do (the 38 nearest by default). The common ones are also on the mod's
  settings page in the game's list of mods.

Making a finish of your own is covered step by step in [Making your own finishes](docs/making-finishes.md)
([中文](docs/making-finishes.zh_cn.md)). Settings, series and commands are in the
[configuration guide](docs/server-owners.md) ([中文](docs/server-owners.zh_cn.md)). On the first start the mod also
writes both guides and some examples into `config/taczspray/examples/`.

## Languages

English and Simplified Chinese are written by hand. The other 18 are the languages TaCZ ships with, machine translated
and then checked by translating each line back. They use TaCZ's word for "gun" and Minecraft's words for "main hand"
and "off hand", so both mods use the same terms in each language.

Corrections are welcome. Each language is one file in `common/src/main/resources/assets/taczspray/lang/`; F3+T reloads it in
game. Lines missing from a file are shown in English.

## Download

[GitHub Releases](https://github.com/ryuka-dev/TaCZSprayPaint/releases) or
[CurseForge](https://www.curseforge.com/minecraft/mc-mods/tacz-spray-paint). Each Minecraft version has its own file:
`taczspray-forge-1.20.1-<version>.jar` or `taczspray-neoforge-1.21.1-<version>.jar`.

## Requirements

- Minecraft 1.20.1 with Forge 47: Timeless and Classics Zero 1.1.6-hotfix, 1.1.7-hotfix, 1.1.7-hotfix2,
  1.1.8-hotfix, 1.1.8-hotfix2, 1.2.0-hotfix or 1.2.0-hotfix2
- Minecraft 1.21.1 with NeoForge 21.1.172 or newer: Timeless and Classics Zero 1.2.0-hotfix or 1.2.0-hotfix2
- The unmodified releases of Timeless and Classics Zero
- The built-in finishes painted by hand need Timeless and Classics Zero 1.1.7-hotfix or newer
- Install the same version on the server and on the clients

## License

GPL-3.0, the same as Timeless and Classics Zero, for the code and the data, except for what is listed here.

Two things in the mod are made for TaCZ's default gun pack, by Serene Wave Studio and Timeless Squad (art by
NekoCrane, Receke and Pos_2333), which is licensed under
[CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/):

- `common/src/main/resources/assets/taczspray/finishes/layouts.json`: for each gun of the pack that the mod paints,
  the sizes of its textures and SHA-256 digests of where the faces of its models lie on them, worked out from the
  pack's models. The mod uses it to check that a finish painted by hand fits the gun that is installed.
- The finishes painted by hand, in `common/src/main/resources/assets/taczspray/painted/`. They are the mod's own
  pictures, and none of their colours come from the pack's textures, but each one is painted to fit the texture of one
  of the pack's guns and keeps its outlines.

These two are shared under the pack's license, for non-commercial use only; `NOTICE.txt` in the `finishes` folder gives
the details. The mod carries none of the pack's model or texture files, though some pictures in its guides show guns of
the pack, which stay under its license. Up to 1.3 it also carried region files taken from the pack's models (which
faces of each gun to paint, and where on its texture). From 1.4, those are worked out in the game from the gun packs
installed there, on the player's own machine or, where a modpack includes the result, on its author's, and finishes are
painted onto the textures of the installed packs.

The TaCZ developers were asked about the region files the mod carried then, the finishes painted by hand and the
pictures on the mod's pages in [MCModderAnchor/TACZ#830](https://github.com/MCModderAnchor/TACZ/issues/830). One of
them replied that they don't object to addons using the default pack's assets where needed, or making things based on
them, as long as none of it is sold. They also said this isn't a formal license, since the assets were made by several
people and they can't speak for all of them. If any of the pack's authors would like something changed here, please
open an issue.
