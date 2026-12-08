# Changelog

English | [中文](CHANGELOG.zh_cn.md)

## 1.2.0 (2026-12-09)

- The mod comes with five finishes painted by hand, of the unique grade, on TaCZ 1.1.7 and later: Amethyst for the
  AK-47, Diamond for the M4A1, Emerald for the AWP, Gilded Blackstone for the Desert Eagle and Redstone for the
  Vector. A plain spray can gives one rarely (the fifth grade's weight); a series can list them as `amethyst`,
  `diamond`, `emerald`, `gilded` and `redstone`, and `/taczspray give <player> look amethyst` gives a can for one.
- Finishes painted by hand: `/taczpaint new <name>` writes the held gun's model and texture to a work folder that
  opens in Blockbench. Paint on the gun and save, and the gun in the game shows it about a second later.
  `/taczpaint wear` previews wear. The result is a finish folder that works like any custom finish, for that one gun.
- Wear takes a painted finish's paint off only where its painter marked it on a second texture, `wear.png`, and as
  readily as the mark is bright. Unmarked paint only darkens.
- A custom finish folder may hold `paint.png` (a picture painted for one gun) in place of `pattern.png`.
- A painted finish can make parts of the gun glass or leave them out, marked on a third texture, `glass.png`, and put
  an item inside the gun (`"inside"` in `finish.json`). The paint of a pattern finish can be see-through too
  (`"glass"` in `finish.json`). Only the player holding the gun sees these, in first person, and on TaCZ 1.2.0 on the
  reveal and case screens: the simpler model TaCZ draws everywhere else, which is what other players see, stays
  solid, and under a shader pack glass is drawn solid as well.
- A custom finish can do something of its own while its gun is inspected: `"on_inspect"` in `finish.json` lists key
  frames that move the item inside the gun, make the gun glow or send a band of light along it. Amethyst turns its
  shard. Only the player inspecting sees it.
- A painted finish can have parts that light up: a second picture, `lit.png`, holds how they look lit, `"lit"` in
  `finish.json` says how far they are lit, and `on_inspect` can switch them. It is a change of picture, not a light.
- `"inside"` can list up to four items, and an item can stand in for something the gun has, such as its cartridges.
  `"roll"` lays a flat item flat. `"seated"` says how an item in a cartridge's place sits while the round is in the
  gun, so that it sits the same however the gun pack's animations leave the cartridge's bone turned.
- On the reveal and in a case, a finish painted by hand is shown by the gun itself in place of its flat texture, and
  any custom finish can bring a picture of its own, `icon.png` or an animated `icon.gif`. The mod's own five each
  have one.
- That simpler model can be painted on a texture of its own: `/taczpaint new` also writes `models/far.geo.json`.
  While it is left unpainted, the painting on the gun is carried over to it.
- A painted finish paints the gun's longer magazines too: `/taczpaint new` writes them into the model, and the paint
  on them wears and moves like the rest. Pattern finishes leave them as they are, as before.
- Making a finish has a guide of its own, step by step and with pictures: `docs/making-finishes.md`. The
  configuration guide keeps settings, series and commands. The mod writes both into `config/taczspray/examples/`.
- The server's custom finishes are sent to a joining player a little at a time instead of all at once.
- While a painting is open, the chat says what `finish.json` was read as each time that changes, names the problems
  with the items, `lit.png` and the icon together, and points out a field it does not know, with the name that was
  probably meant. `lit.png` and the icon are read when they are saved.
- A part named in `"bone"` is checked against the gun pack's own model, so an item on a cartridge's part is no longer
  reported as a mistake.
- `/taczpaint new` writes a bolt that the gun pack hangs beside a cartridge, such as the M700's, into the model, so
  it can be painted. Paint there shows and does not wear.
- The log says in plainer words why a finish or a series was left out, lists fields it does not know, says what each
  custom finish was read as and which settings are in effect. A field whose name starts with `_` is a note and is
  passed over.
- `/taczspray give ... look` with a finish folder's name alone suggests the name with `custom_` in front.
- An installation updated from 1.0.0 or 1.1.0 gets the new guides in `config/taczspray/examples/` when the old one
  there was not changed. Nothing else in the folder is touched.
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
