# Changelog

English | [中文](CHANGELOG.zh_cn.md)

## 1.4.0 (not released yet)

Update the server and every client together. 1.4 and earlier versions can't join each other.

Everything from 1.3.1 carries over: guns, cans, settings, series and custom finishes. This was tested on both loaders
with a world of 142 painted guns, cans and cases. A few custom finishes have to be changed before they load again; see
"For people who paint finishes".

### For everyone

- Hold right-click with a spray can, a case or paint remover, and a ring around the crosshair shows how much longer to
  hold. Let go too early and "Hold to use" appears under it.
- Painted guns cause far less stutter. Their finishes are now prepared in the background, as soon as you pick up a
  gun, switch to it or join with it in your inventory. A gun may look unpainted for its first few frames.
- How that was measured: up to 32 simulated players kept switching guns, painted ones about half of the time, in runs
  of four and a half minutes. In 1.3.1, 21 to 25 frames per run took longer than 50 ms, which is about where you feel
  a hitch. In 1.4, none did. With the shader pack Complementary Reimagined it was 141 to 157 frames per run in 1.3.1,
  and a single one across all three runs in 1.4. The longest frame went from 93.7 to 26.6 ms, and with the shader pack
  from 126.4 to 54.0 ms. (Forge 1.20.1, TaCZ 1.2.0 with its default settings, Ryzen 7 5800H, RTX 3050 Laptop,
  1600x900, three runs per version.)
- The game was also left playing by itself on that computer for four hours, with 22 trips in and out of a world and
  8,357 gun switches, and it didn't crash. The Java heap, read on the title screen, was 598 MB after 11 minutes, 624
  MB after two hours and 625 MB after four. NeoForge 1.21.1 ran for two hours and ten minutes, with 12 trips in and
  out of a world, and didn't crash either. Each trip there added about 13 MB to the heap, or about 11 MB without this
  mod.
- You can still get long frames when a shader pack uses the guns' specular maps and TaCZ's `GunLodRenderDistance` is
  turned up: 100 to 145 per run, down from 787 to 821 in 1.3.1.
- When other players, mobs or armor stands hold painted guns, the 38 nearest show their finish and the rest look
  unpainted. Your own guns always show theirs. You can change the number with `painted_held_guns` in
  `config/taczspray/client.toml`. Moving finishes stand still in other players' hands.
- The jar no longer contains the paint regions of TaCZ's default guns (which parts of a gun take paint, and where they
  are on its texture). Your game now works them out from the gun packs you have installed, and keeps them in
  `taczspray-cache` in the game folder. For TaCZ's default pack it does this on the title screen. Finishes look the
  same as before, and the jar went from 29 MB to about 10.
- The mod now has a settings page. Open it from the game's mod list.
- The recipe book now shows the recipes for the spray can, the case and paint remover.
- TaCZ 1.2.0-hotfix2 is supported, on Forge 1.20.1 and NeoForge 1.21.1.
- Five new finishes painted by hand, the desserts: Crème Caramel for the AA12, Sweet Berries for the DB-2 Durin, Mint
  Chocolate for the UMP45, Honey for the M249 and Blueberry Cheesecake for the M1911. They are Unique grade and need
  TaCZ 1.1.7 or later. In a series, list them as `creme_caramel`, `sweet_berries`, `mint_chocolate`, `honey` and
  `blueberry_cheesecake`. None of these guns had a Unique finish before, so plain cans can now give one on them too.
- On the desserts and on Amethyst, Gilded Blackstone and Copper, you now see a second painted layer where the paint
  has worn off, instead of the gun. A worn dessert looks bitten into, Amethyst shows paler crystal, Gilded Blackstone
  shows more gold, and Copper goes back to new copper. Guns you already sprayed with those three will look different
  where they are worn. In unlock mode finishes are always shown as new, so you won't see this layer there.

### Unlock mode (new, off by default)

- A second mode, for servers and modpacks. Spray cans and Paint Credits unlock finishes for the player instead of
  painting one gun. Unlocked finishes have no wear. They stay with the player and show on the guns that player holds,
  but on the ground, in item frames and on pegboards those guns look unpainted. Each world has its own mode. Existing
  worlds stay in spray mode, and switching deletes nothing.
- With the default settings, players in this mode can't get cans or credits on their own: cans can't be crafted, and
  credits only come from commands. Decide how players will earn them before you switch a server over.
- "My Finishes" (`U`) is where players set a finish for one gun, a gun type or all guns, draw one or ten with Paint
  Credits, and spend the Pigment they get back for duplicates.
- You can set the prices, the guarantee (a high grade within a set number of draws), the refunds, what Pigment buys,
  the names of the two currencies and whether cans can be crafted. `/taczspray deposit` turns scoreboard points into
  credits, and the server can run commands when a player unlocks something.
- Guns from other gun packs show pattern finishes too. This is experimental: the mod guesses what to paint from the
  names of the model's parts. If it guesses wrong, a file in `config/taczspray/guns/` can correct it. Some guns can't
  be painted at all.

### For server owners and modpack authors

- `[wear] show = false` in `settings.toml` hides wear: every gun is drawn with the least wear its finish can have. The
  guns keep their wear, so it comes back when you turn this on again.
- `[ten_pull] keep_original = true` adds "Keep the current finish" to the ten choices of a case.
- The server now keeps a log of every draw, in both modes: what came out, what was paid and whether the guarantee
  decided it. Read it with `/taczspray log`. Players can see their own last 10 draws from the past three days with
  `/taczspray history`.
- If a data pack replaces one of the mod's recipes (`spray_can.json`, `spray_case.json` or `paint_remover.json`), that
  item's crafting switch in `settings.toml` now applies to it. Before, it could still be crafted with the switch off.
  Recipes under any other name aren't affected.
- `/taczspray regions bake` works out the paint regions of every gun in a modpack once and writes them to a file. Ship
  that file with the pack, and players' computers don't have to do the work.

### For people who paint finishes

- A painted finish can have a second layer, which shows where the paint has worn off. Paint it on `under.png` in the
  work folder (`far_under.png` for the far model). To look at it, run `/taczpaint peel`, which hides all the paint
  that can come off. The guide has a section on it.
- `under.png` and `far_under.png` are now reserved names in a painted finish's folder. If your finish uses one of them
  for a picture of `tiles`, rename it. Any other file with one of these names is now read as a second layer too. If it
  has the wrong size or no transparency, the finish doesn't load, and the log says why.
- `"metal"` in `material`, `"plain_cans"` and `"interpolate"` in `animation` only take `true` or `false`. Anything
  else used to count as `false` without any message. Now the finish doesn't load, and you're told why.
- Painted finishes now go by how the gun's texture is laid out, not by the TaCZ version, so one painting works on
  every version that lays the gun out the same way. If a resource pack or gun pack moves parts of a gun to other
  places on its texture, the finish isn't drawn, and the log says why. It used to be drawn in the wrong places. Guns
  as TaCZ ships them aren't affected.
- `/taczpaint` now works on a gun whose model a pack has changed. The finish then shows for players whose gun is laid
  out the same way. If you started one like that in 1.3 or earlier, start it again.

### Fixed

- If you kept holding right-click after a spray had finished, another one could start behind the reveal screen and use
  up a second can. After paint remover, "Paint removed" was replaced by "This gun hasn't been painted". You now have to
  let go once before the next use starts.
- On TaCZ 1.2.0, the guns on the reveal and pick screens were missing the attachments they come with (the AKM had no
  stock). On NeoForge those guns were also too dark. Guns with a long stock, such as the DB-2 Durin, no longer stick
  out of their frame there.
- On Forge, `/reload` sometimes didn't apply changes to `settings.toml`.

## 1.3.1 (2026-12-14)

- What a spray can or a spray can case gives can no longer be worked out in advance. Draws used the player's own
  random numbers, which the game lets a client follow and move on (by throwing items, for one), so a player who knew
  how could tell what the next can would give and spray only when it suited them. Each can now draws from numbers of
  its own, taken from the system's secure random source. Nothing else changes: the odds, the reel and the finishes are
  as they were.

## 1.3.0 (2026-12-12)

- Every gun in TaCZ's own gun pack can now be sprayed: 33 more, 70 in all on TaCZ 1.2.0 (42 on TaCZ 1.1.6, 47 on
  1.1.7, 54 on 1.1.8). Each of the new guns has five Standard, five Modified, four Custom and three Collector's patterns. The new guns'
  ids are under Gun ids in the guide to making finishes, and a server owner's own finishes that do not list their
  `guns` are sprayed on them too.
- Ten new patterns: Walnut, Carbon Fiber and Malachite (Standard), Argyle, Hexgrid, Fret and Tiger (Modified),
  Damascus (Custom, with a moving highlight), Flames (Collector's, moving) and Violet Scale (Collector's, with a moving
  highlight). Malachite is never worn past 0.45. The 37 guns that had finishes each get one new Standard and one new
  Modified pattern, and Custom and Collector's ones up to four and three, so the odds of the patterns they had go
  down. A gun already sprayed keeps its finish.
- On seven guns that had finishes, the paint up close now covers what it should, and guns already sprayed with a shell
  finish change with it: the AUG's barrel is left bare; the SPAS-12's folded stock is painted; the Desert Eagle's and
  the CZ 75's grips are painted, and as the grip is the magazine, so is the magazine; the M16A4's carry handle is
  painted; the M320's grenade is left bare, even by finishes that paint the whole gun; the minigun's handles are
  painted. A server owner's own finishes with `"cover": "shell"` change on these guns too.
- On eight guns the paint on the far model (in item frames, on pegboards, in third person and in other players' hands)
  didn't line up with the paint up close: the AK-47, HK G3, RPK and M249 on TaCZ 1.2, the SCAR-H on TaCZ 1.1.8 and
  1.2, and the M107, the Vector and the SCAR-L on every release. It lines up now; the AK-47's grip, for example, was
  bare and its magazine painted. The whole-gun finishes and finishes painted by hand are not affected.
- The mod comes with four more finishes painted by hand, of the Unique grade, for TaCZ 1.1.7 and later: Ancient
  Debris for the RPG-7, Lapis Lazuli for the P90, Quartz for the M107 and Copper for the M870. A series can list them
  as `ancient_debris`, `lapis_lazuli`, `quartz` and `copper`.
- A painted finish can lay textures over parts of the gun, edge to edge as on a block (`"tiles"` in `finish.json`, up
  to four): one of the game's own, such as lava, which each player's game reads from its own resources and plays as
  it does on a block, or frames drawn for the finish and played as a `.mcmeta`'s `"animation"` says. A grey picture
  of marks beside `paint.png` says where each goes and how bright, `"colours"` lays the texture on colours of the
  finish's own (lava in greens for an experience liquid), and `"scale"` sets its size. Only the full model moves; the
  far model shows the first frame. The guide has a new step for it.
- A painted finish can add plain boxes of its own to the gun (`"shapes"` in `finish.json`, up to four): made as
  groups named `shape_...` in the gun's model in Blockbench, under the part they move with, and covered with a texture
  as `"tiles"` are, with `"scale"` and a `"light"` level of their own. The workbench writes them to `shapes.geo.json`
  in the finish's folder. That is how a glass magazine can hold a glowing liquid that leaves with the magazine on a reload. As
  with glass and items inside, only the player holding the gun sees them, in first person; the far model has none.
  The guide has a new step for it.
- Under a shader pack, glass on painted guns (painted finishes' `glass.png`, patterns' `"glass"`) is now see-through,
  as it is without one. It used to be drawn as solid paint. Tested with Complementary Reimagined, BSL and MakeUp, on
  Oculus and on Iris: the glass shows as it does without a pack. Photon 1.4 draws it opaque. On TaCZ 1.1.6 to 1.1.8
  the glass of the gun in the hand is drawn on its own for this, with or without a shader pack. A player whose shader
  pack shows the glass as a hole, black, or flickering can set `see_through_glass = false` in their own
  `config/taczspray/client.toml`, which brings back solid glass under a shader pack. The file is new: a game with a
  screen writes it on its first start with this version, and a server has none. The configuration guide has a
  section on it.
- Painted guns on TaCZ's gun pegboards and in its display cases (TaCZ 1.2.0) now show their finish; they used to
  show plain (suggested by snoweii). As in an item frame, they show the far model, which does not move, unless TaCZ's
  `GunLodRenderDistance` is raised. A gun drawn with its finish costs the game more than a plain one, so each
  player's game draws the 32 nearest with their finishes and the rest plain; `painted_display_guns` in
  `config/taczspray/client.toml` sets how many, and `0` draws them all plain. When a wall of painted guns first comes
  into view, the finishes come on one gun at a time over a few seconds.
- Many different painted guns in view at once, in item frames or on display blocks, no longer make the game stutter
  every frame. Above 24 they used to: the mod kept only 24 textures and made them again each frame.
- Finishes are made a little faster the first time a gun is seen.
- The guides that 1.2.0 put in `config/taczspray/examples/` are replaced by this release's, unless they were changed
  since.
- Server and clients must both be updated: older versions of the mod cannot join.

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
