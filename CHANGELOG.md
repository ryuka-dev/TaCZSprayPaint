# Changelog

English | [中文](CHANGELOG.zh_cn.md)

## Unreleased

- Finishes painted by hand: `/taczpaint new <name>` writes the held gun's model and texture to a work folder that
  opens in Blockbench. Paint on the gun and save, and the gun in the game shows it about a second later.
  `/taczpaint wear` previews wear. The result is a finish folder that works like any custom finish, for that one gun.
- Wear takes a painted finish's paint off only where its painter marked it on a second texture, `wear.png`, and as
  readily as the mark is bright. Unmarked paint only darkens.
- A custom finish folder may hold `paint.png` (a picture painted for one gun) in place of `pattern.png`.
- The server's custom finishes are sent to a joining player a little at a time instead of all at once.
- A greyscale `pattern.png` keeps its greys; they came out brighter than in the file.
- Server and clients must both be updated: older versions of the mod cannot join.

## 1.1.0 (2026-12-06)

- Minecraft 1.21.1 with NeoForge (21.1.172 or newer): works with Timeless and Classics Zero 1.2.0-hotfix. Under shader packs, painted
  guns keep their specular maps with Iris, as with Oculus on 1.20.1.
- A world from 1.20.1 opened on 1.21.1 keeps its painted guns and labelled spray cans.
- Minecraft 1.20.1: also works with Timeless and Classics Zero 1.1.6-hotfix, 1.1.7-hotfix and 1.1.7-hotfix2, with
  finish data made from each release's default gun pack.
- The mod shows its icon in Forge's mod list.

## 1.0.0 (2026-11-26)

First release. Works with Timeless and Classics Zero 1.1.8-hotfix, 1.1.8-hotfix2 and 1.2.0-hotfix on Minecraft
1.20.1 (Forge 47).

- Spray Can: gives a gun a random finish (pattern, grade and wear), shown on a reveal screen with the painted gun.
- Spray Can Case: gives ten finishes at once; the player picks one. Unpicked finishes stay on the gun and can be
  picked later with `/taczspray choose`.
- Paint Remover: removes a gun's finish.
- 19 patterns, five grades and five wear levels, on the 37 guns of TaCZ's default gun pack.
- Configuration in `config/taczspray/`: custom finishes, series with their own odds, crafting switches, grade and
  wear odds, and `/taczspray give` for cans and cases of a series or of one finish.
- Under shader packs that read LabPBR maps (with Oculus), painted guns keep their specular maps, and metal
  finishes look like metal.
- 20 languages.
