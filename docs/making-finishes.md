# TaCZ Spray Paint: making your own finishes

This guide shows how to make a finish of your own and get it out of a spray can. There is no code to write, and it works the same for a player in single player and for a server owner. Settings, commands and series are in the [configuration guide](server-owners.md).

The version with pictures is at <https://github.com/ryuka-dev/TaCZSprayPaint/blob/main/docs/making-finishes.md>.

There are two kinds of finish. Pick one first:

| | Pattern finish | Painted finish |
|---|---|---|
| What it is | A small picture that tiles, laid over the gun like the built-in patterns | Painted straight onto one gun, the way a skin is |
| Which guns | As many as you like | Only the gun it was painted on |
| What you need | Any image editor | The [Blockbench](https://www.blockbench.net/) desktop app (free) |
| What it can do | Colour, pattern, moving effects, see-through paint | You decide what goes on every part. It can also say where the paint wears off and what shows under it, turn parts into glass or hide them, put an item inside the gun, have lamps that light up, and lay a texture on parts, such as flowing lava |
| Where to read | [Part 1](#part-1-a-pattern-finish) | [Part 2](#part-2-a-painted-finish) |

## Before you start

- **The configuration folder** is `config/taczspray/` in the game folder. The game folder is the one that holds `mods`, `saves` and `logs`, and most launchers have a button that opens it. The folder appears once the mod has been installed and the game started. Its `examples/` subfolder holds a few examples.
- **A text editor.** Notepad is enough to edit `finish.json`.
- **Cheats.** Trying a finish out takes `/reload` and `/taczspray give`. In single player the world has to allow cheats (set when the world is created, or under Open to LAN). On a server you need operator rights, and the finish has to be on the server first (see [Putting it on a server](#putting-it-on-a-server)). It is easiest to make a finish in a single-player world and copy it to the server when it is done. `/taczpaint`, the command for painted finishes, needs no rights.
- **Using a spray can.** Hold the can in your main hand and a gun in your off hand, then press and hold right-click. This is how it works in spray mode, the mode a world has unless it was changed. In a world in unlock mode a can is used without a gun and unlocks the finish, which you then set in "My Finishes" (see the [configuration guide](server-owners.md#the-two-modes)).
- Finishes can be made for the 70 guns in TaCZ's own gun pack. Their ids are under [Gun ids](#gun-ids).

### Words this guide uses

| Word | What it means |
|---|---|
| Texture | The flat picture that is wrapped round a gun's model. When you paint on the gun in Blockbench, you paint on this picture |
| Part | A piece of the gun's model: one folder in Blockbench's Outliner. `finish.json` gives a part's name in the field `"bone"`, and some lines of the log call a part a bone |
| Cube | One of the small blocks a part is built from. Blockbench also calls it an element |
| Model unit | The unit that lengths on the model are given in. 16 of them make one block. The AK is about 43 long and the Desert Eagle about 13 |
| The reveal | The screen that opens when a spray can is used on a gun. A reel of finishes rolls past and stops on the one you got |
| Case | The spray can case, an item that sprays ten finishes at once and lets you keep one of them |
| Tooltip | The text that appears when the mouse is over an item in the inventory |
| Cartridge, round | One unfired shot of a gun: the brass body with the bullet at its tip. The guide uses both words for the same thing |
| Chamber | The place at the back of the barrel where the cartridge that is fired next sits |

### Three rules for `finish.json`

Every finish has a folder with a `finish.json` in it, which holds its name, its grade and so on. The file is JSON. Three rules cover it:

1. Each entry is written `"name": value`. Entries are separated by commas, and **there is no comma after the last one**. When you add an entry at the end, put a comma after the line that used to be last.
2. Text goes in double quotes, as in `"tacz:ak47"`. Numbers, `true` and `false` do not.
3. Every `{` needs its `}` and every `[` its `]`. Square brackets hold a list, with commas between its entries. All of these signs are the ordinary half-width ones. An entry of a list can be a group in `{ }` of its own, as in `"anim": [{"type": "pulse", "period": 2.5, "amount": 0.4}]`.

A mistake does not crash the game. That one finish is left out and the game says why. See [When something does not work](#part-3-when-something-does-not-work). A field the mod does not know is skipped, and the game says which one: in yellow in the chat while a painting is open, and in the log after a start or `/reload`. That covers a misspelt field name and a field written inside the wrong pair of brackets. A field whose name starts with `_` is a note of your own and is skipped without a word. Save the file as UTF-8, which is what Notepad does by default.

## Part 1: a pattern finish

### Your first pattern finish

1. Copy the whole folder `config/taczspray/examples/finishes/example_copper/` into `config/taczspray/finishes/` and rename the copy `my_copper`. A folder's name can only have lower-case letters, digits and `_`, 40 characters at most. `example_stripes` next to it is a second example.
2. Replace the `pattern.png` in it with your own picture (the rules are in [the next section](#patternpng)). The first time through you can leave it as it is.
3. Open `finish.json` in the folder and change it to:

   ```json
   {
     "v": 1,
     "name": "My Copper",
     "grade": 3
   }
   ```

4. Enter a world and run `/reload`.
5. Run `/taczspray give @s look custom_my_copper`. A finish's pattern name is `custom_` followed by its folder's name.
6. Hold the can in your main hand and a gun in your off hand, then press and hold right-click.

**It worked if** step 5 answers "Spray cans given to" with your name and `1`, the can's tooltip has the line "Finish: My Copper", the gun changes once it is sprayed, and the chat says "New finish: My Copper · Custom · ...". Custom is the name of grade 3.

**If it did not**, step 5 answers `No finish called "custom_my_copper"`, which means the finish was not loaded. Open `logs/latest.log` in the game folder and search for `my_copper`. The line you find gives the reason. The common ones are listed under [When something does not work](#part-3-when-something-does-not-work).

After that, run `/reload` each time you change `pattern.png` or `finish.json`. The game does not need a restart, and guns that already carry the finish change too.

### `pattern.png`

- A square, 8 to 128 pixels on a side, in a file of 1 MB at most.
- It repeats across the gun like a tile, so its left edge has to meet its right edge and its top has to meet its bottom. The easy way is a plain background with the shapes kept away from all four edges.
- Transparency is ignored.
- The gun's own shading, wear and dirt are laid over the pattern, so even one flat colour looks good.

### Every field of `finish.json`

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

`v` and `grade` are required. Everything else can be left out.

| Field | If left out | Meaning |
|---|---|---|
| `v` | (required) | Always `1` |
| `name` | the folder's name | The finish's name. Write one name (`"name": "My Copper"`) or one per language. Languages use the game's codes (`en_us`, `zh_cn`, `de_de` and so on). A player whose language is not listed gets another variant of the same language if there is one, then English |
| `grade` | (required) | The grade, 1 to 5: 1 Standard, 2 Modified, 3 Custom, 4 Collector's, 5 Unique. A higher number is rarer. With the default settings the five grades come out about 80%, 16%, 3.2%, 0.64% and 0.26% of the time on a gun that has finishes of all five. The details are under [Grades, wear and odds](server-owners.md#grades-wear-and-odds). The grade also sets the colour of the name |
| `cover` | `"shell"` | How much of the gun is sprayed. `"shell"` sprays only the gun's shell, and the grip, the magazine and such keep their own look. `"full"` sprays the whole gun |
| `wear` | `[0, 1]` | The least and the most wear. 0 is new and 1 is the most worn. `[0, 0.5]` means this finish never comes out more worn than 0.5. When unlocked in unlock mode, or on a server with wear display turned off (`[wear] show`), the finish is always shown at the least wear. To see it worn, write `[0.9, 1]` for a while, run `/reload` and spray again. The wear also gives the gun its wear level: below 0.07 it is Factory New. The levels are listed under [Grades, wear and odds](server-owners.md#grades-wear-and-odds) |
| `guns` | every gun | The only guns it goes on, by [gun id](#gun-ids). Guns the mod has no finishes for are skipped, and the log says so. In unlock mode a pattern without `guns` also goes on guns of other gun packs, as told under [Guns of other gun packs](server-owners.md#guns-of-other-gun-packs-experimental) |
| `projection` | `"box"` | How the pattern is laid on. `"side"` casts it onto the gun from the side in one piece, so all the stripes or waves on one gun run the same way. `"box"` lays it on each face separately. Either way, each spray starts the pattern at another place and turns it by one of four quarter turns. Two guns with the same finish therefore differ, and you cannot fix whether stripes run along the gun or across it |
| `pixel` | `0.25` | How large one pixel of the pattern is on the gun, 0.05 to 2. A larger number gives a coarser pattern. The unit is the model unit, and 16 of them make one block. At 0.25 a picture 32 pixels across repeats every 8 model units, on an AK about 43 long |
| `anim` | none | Moving effects, 8 at most. See the table below. Only the player holding the gun sees them, as explained under [What other players see](#what-other-players-see) |
| `material` | plain paint | The material under a shader pack: `smoothness` from 0 to 1, and `metal`, which is `true` or `false`. Shader packs do not read it unless the player turns that on. See [The material under a shader pack](#the-material-under-a-shader-pack) |
| `plain_cans` | `true` | With `false`, spray cans and cases that name no series and no finish never give this one. It only comes from a series, from a can for this finish, or from the command. The one exception is `[plain_can] series` in the [configuration guide](server-owners.md#settings-settingstoml) |
| `glass` | `0` | How see-through the paint is, from 0.05 (barely) to 0.85 (very). 0 is solid. Who gets to see it is under [What other players see](#what-other-players-see) |
| `on_inspect` | none | An animation for when the gun is inspected. A pattern finish can use `glow` and `sweep` from it. See [Step 8](#step-8-an-animation-for-the-inspection) |

The `type` of each entry in `anim`:

| `type` | What it does | Settings |
|---|---|---|
| `sweep` | A bright band travels along the gun. Good on metal | `period`, the seconds between sweeps. `width`, the band's width in model units, 64 at most. `strength`, 0 to 1 |
| `pulse` | The whole finish brightens and dims | `period`, the seconds from one bright moment to the next. `amount`, how far the light colours go toward white at the brightest moment, 0 to 2. 0.3 is gentle, and at 1 the lightest colours turn white. Dark colours hardly change. A `period` of 2 is quick and 6 is slow |
| `hue` | The colour shifts back and forth | `period`. `degrees`, how far the hue shifts, -180 to 180 |
| `flow` | The pattern drifts | `speed`, pattern pixels per second, -64 to 64 |

`period` is more than 0 and at most 3600. Every setting in a row has to be written, and `width` is more than 0.

One of each, as they are written:

```json
"anim": [
  {"type": "sweep", "period": 3.0, "width": 4, "strength": 0.5},
  {"type": "pulse", "period": 2.5, "amount": 0.4},
  {"type": "hue", "period": 6.0, "degrees": 20},
  {"type": "flow", "speed": 4}
]
```

A finish can have a small picture of its own for the reveal. Put an `icon.png` or an `icon.gif` in its folder, next to `pattern.png`. The rules are under [The picture a finish is shown by](#the-picture-a-finish-is-shown-by).

#### The material under a shader pack

`material` is written into the gun's specular map, in the LabPBR format. It shows only under a shader pack that reads those maps, and no pack tried here reads them by default. Each player turns it on in the shader pack's own settings:

| Shader pack | Setting |
|---|---|
| BSL (10.1.9) | **Material** → **Advanced Materials**: on. **Material Format** stays at labPBR 1.3 |
| Complementary Reimagined (r5.10) | **RP Support**: labPBR. It replaces the pack's own materials, so blocks look different too |
| Photon (1.4) | **Materials** → **Specular Mapping**: on |
| MakeUp Ultra Fast (9.6b) | None. It does not read specular maps |

The [far model](#what-other-players-see) has no specular map, so `material` does not show on it. Guns in other players' hands are usually far models.

## Part 2: a painted finish

A painted finish is made in Blockbench while the game runs. Each time you save, the gun in your hand changes. The steps below make one finish for the AK (id `tacz:ak47`, called AKM in TaCZ) and call it `my_ak`. After the first three steps you have a finish you can use. Each later step adds one thing, and you can skip the ones you do not need. Two sections after the steps matter for every painted finish: [What other players see](#what-other-players-see) and [Finer detail](#finer-detail).

### Step 1: start and paint a first stroke

1. In the game, hold the gun you want to paint and run `/taczpaint new my_ak`. The name can only have lower-case letters, digits and `_`, 40 characters at most.
   The chat answers `Painting "my_ak" started. Open ...\studio\my_ak\models\gun.geo.json in Blockbench, ...` and ends with an **[Open folder]** link.
2. Start Blockbench. Click the link. It opens the folder `config/taczspray/studio/my_ak/models/`, which holds `gun.geo.json`. Drag that file onto the Blockbench window (or click **Open Model** on Blockbench's start page and pick it). The gun appears with its texture on it.
   Use the desktop app. The web version cannot save the texture back to the file.
3. Click **Paint** at the top right (1 in the picture).
4. Pick the **Paint Brush** (2), choose a colour on the right (or type a colour code such as `#2a9d8f` into the box marked 5), and paint a few strokes on the gun. The first number box on the toolbar is the brush's size. At 1, a click paints one pixel. To turn the view, hold the left button on the empty space beside the gun and drag. The wheel zooms.
5. Save with Ctrl+S.
6. Go back to the game. About a second later the line above the hotbar reads `Painting updated: N pixels`, and the gun in your hand shows what you painted.

![Blockbench in Paint mode](media/guide/blockbench-paint.png)

The numbers: 1 Paint mode, 2 Paint Brush, 3 Paint Bucket, 4 Eraser, 5 colour code, 6 Outliner (the list of the gun's parts), 7 Textures panel.

![The gun in the game](media/guide/first-paint.png)

**If nothing changes**, check that you pressed Ctrl+S in Blockbench, then look for red text in the chat. It gives the reason (see [When something does not work](#part-3-when-something-does-not-work)).

A few rules:

- Only what you paint becomes the finish. The rest of the gun keeps its own look.
- To give a spot its own look back, rub it out with the **Eraser** (4).
- To start over, close the model in Blockbench, copy `original.png` in the work folder over `textures/entity/gun.png`, and open the model again. If it stays open, Blockbench's next save writes the old painting back.
- If one pixel is too large for what you want to paint, the texture can be made finer at any time, and what is painted stays. See [Finer detail](#finer-detail).
- `/taczpaint stop` closes the painting and the gun looks as it did. Leaving the world closes it too. Nothing is lost. To go on with it, see [Going on another day](#going-on-another-day).

### Step 2: fill a whole part

Covering a part stroke by stroke is slow. It can be filled in one go. For that you need the **Outliner** at the lower right (6 in the picture above). It lists every part of the gun. A folder is a part, and folders open to show what is inside.

**Finding a part's name.** Switch to **Edit** mode and click the part on the gun. The Outliner jumps to the cube you hit, inside the folder it belongs to. A part is often several folders deep, so that folder may be only a piece of what you want. Click a folder in the Outliner and everything in it is outlined on the gun, the folders inside it included. Go outward one folder at a time until what is outlined is the whole part. Click the AK's wooden handguard and you land in `wood4`. One folder out is `handguard2`, which holds `wood4` and `steel4`: the whole handguard. The AK's receiver cover is `cover2`. It is inside `upper2`, the upper half of the receiver, and the lower half is `lower2`.

Moving a cube by accident in **Edit** mode does not change the gun in the game, but it puts the model in Blockbench out of shape. Undo it with Ctrl+Z before you save.

A folder can also hold more than its name says. The AUG's `receiver` has the barrel and the gas tube in it. Look at what is outlined before you fill. If it is too much, fill the folders inside it one at a time. When the cubes you want lie loose in a folder and the ones you do not want are in the folders inside it, select only the loose ones. In **Edit** mode click the first of them in the Outliner, hold Shift and click the last. Then go back to **Paint** mode and fill. The selection stays.

**Hiding parts that lie on top of each other.** The model has every part this gun can show, including the ones that only appear with an attachment fitted: the three extended magazines `mag_extended_1`, `mag_extended_2` and `mag_extended_3`, a few stocks, the sight mount. They all sit in place at once, one over another, so a stroke can land on a part you cannot see. Click the eye to the right of a name in the Outliner to hide what you are not painting. This only hides it in Blockbench and changes nothing about the finish. The parts show again when the model is reopened, so hide them again then.

![The eye in the Outliner](media/guide/blockbench-parts.png)

If you are not sure which parts need an attachment, compare with the gun in the game with nothing fitted. What you cannot see there is one of them. Some of them are a second version of a part the gun already has, which TaCZ swaps in when a certain attachment is fitted: another handguard, a grip cover, a stock adapter. Paint or mark every version you want the finish on. To learn which attachment brings a part out, fit the gun's attachments in the game one at a time and look. On many guns they are the folders inside `attachment_adapter`. Others are named after what they replace, such as `handguard_tactical`. A folder with nothing in it needs nothing.

**Filling.**

1. Back in **Paint** mode, click the part's folder in the Outliner (1 in the picture). All of its cubes are selected, including the ones in the folders inside it.
2. Pick the **Paint Bucket** (2).
3. Set **Fill Mode** on the toolbar (3) to **Selected Elements**.
4. Choose a colour and click the part on the gun (4).
5. Ctrl+S.

![Filling a part with the Paint Bucket](media/guide/blockbench-fill.png)

Two things to know:

- A part filled with one colour loses the gun's own shading and looks flat. If that bothers you, brush a slightly darker shade into the grooves and along the underside, and a slightly lighter one along the top edges. It is optional.
- Some parts use the same place on the texture, most often the left and right halves of something symmetrical. Paint one and the other changes with it. The gun's model is built that way, and the two cannot be painted differently. To see everything a fill changed, show the hidden parts again and look over the whole gun. When a fill lands on a part you did not pick, this is why. Leave it, or undo the fill and do without that piece. Erasing it there takes it off the part you wanted too.

### Step 3: make it a finish

Each time you save, the mod also writes the finish into `config/taczspray/finishes/my_ak/`. That folder is the finish. The mod writes its `finish.json` once, and from then on the file is yours to edit:

```json
{
  "v": 1,
  "name": "my_ak",
  "grade": 5,
  "gun": "tacz:ak47",
  "layout": "ak47_full_12",
  "paper": {
    "near": "16a93a281c0461a3eba5f4daa2ff5d2469b92dd623984c26bd630e38cc0f6e30",
    "far": "c95b8965fc295028eeddf73b1d5930f380a665a0bd9c96b0ae8c869920ac7c24"
  }
}
```

- Change `name` to the name you want. It is written the same way as for a pattern finish.
- `grade` is the grade, as in [the table above](#every-field-of-finishjson). It starts at 5 (Unique), the rarest. A plain spray can gives a Unique finish about once in four hundred sprays, and the Unique finishes of a gun share that chance (the AK already has one, Amethyst). Lower it to make the finish more common.
- `gun` and `layout` are filled in by the mod and say which gun the picture was painted for. **Do not change them.**
- `paper` is filled in by the mod too. Its two codes stand for how the gun's texture, and its far model's, were laid out on the model you painted on (see [Putting it on a server](#putting-it-on-a-server)). **Do not change it either.** The examples further down have the codes of the AK and the P90 of TaCZ 1.2.0. Keep the ones in your own file.
- You can add `wear`, `anim`, `material` and `plain_cans`, which work as they do for a pattern finish. `cover`, `projection`, `pixel`, `guns`, `glass` and the `flow` effect belong to pattern finishes only, and a painted finish that has one of them is refused.

While the painting is open, a change to `finish.json` takes effect in the game as soon as you save the file. If the file has a mistake, the chat says what it is in red. When the file reads, the chat says in grey what it was read as, in a line that starts `Read finish.json:`. The line comes when what was read differs from the last time, and once more after a mistake is put right. You see the name and the grade on the can in the next paragraph.

**Getting the finish.** This works in single player. For a server, copy the finish folder there first (see [Putting it on a server](#putting-it-on-a-server)). Close the painting with `/taczpaint stop`, run `/reload`, then run `/taczspray give @s look custom_my_ak` and spray the can on an AK. `@s` means yourself. A finish's pattern name is `custom_` followed by its folder's name.

**It worked if** the can's tooltip reads "Finish:" and the name you gave, and the sprayed gun looks like your painting.

#### Going on another day

1. In the game, run `/taczpaint open my_ak`. You do not have to hold the gun for this, only to see the painting on it. Pictures you saved while the painting was closed are read now.
2. In Blockbench, open `models/gun.geo.json` from the work folder again (the chat has the **[Open folder]** link). `gun.png` comes with it. If you use the other pictures of the steps below, such as `wear.png` and `glass.png`, drag them onto Blockbench again: the model file does not remember them.

`/taczpaint new` with a name you have used before is refused. To start a painting from nothing, use another name, or first move both of its folders, `studio/my_ak/` and `finishes/my_ak/`, somewhere else.

#### The two folders

A painted finish has two folders. Know which is which before you change anything:

| | Work folder `studio/my_ak/` | Finish folder `finishes/my_ak/` |
|---|---|---|
| What it is for | Where you paint in Blockbench | The finish the game loads. This is also what goes on a server |
| What is in it | The gun's model and texture. They come from the gun pack, so keep them on your own computer and do not pass them on | Only what you painted |
| Who writes it | You, by saving in Blockbench | The mod, which rewrites the pictures in it every time it reads the painting |

| File | Where to change it | Notes |
|---|---|---|
| The gun's model | Work folder, `models/gun.geo.json` | The file you open in Blockbench. `models/far.geo.json` beside it is the far model |
| The painting | Work folder, `textures/entity/gun.png` | It becomes `paint.png` in the finish folder |
| Where the paint comes off | Work folder, `textures/entity/wear.png` | See [Step 4](#step-4-where-the-paint-comes-off) |
| What shows where the paint has come off | Work folder, `textures/entity/under.png` | See [A second layer under the paint](#a-second-layer-under-the-paint) |
| Glass and hidden parts | Work folder, `textures/entity/glass.png` | See [Step 6](#step-6-glass-and-hidden-parts) |
| The far model | Work folder, `textures/entity/far.png`, `far_wear.png` and `far_under.png` | See [What other players see](#what-other-players-see) |
| `finish.json` | Finish folder | The mod writes it once and never changes it after that |
| `lit.png` | Finish folder | You put it there and the mod leaves it alone. See [Step 7](#step-7-parts-that-light-up) |
| `icon.png` or `icon.gif` | Finish folder | You put it there and the mod leaves it alone. See [The picture a finish is shown by](#the-picture-a-finish-is-shown-by) |
| The pictures `tiles` names (`lava.png` and the like) | Finish folder | You put them there and the mod leaves them alone. See [Step 9](#step-9-textures-laid-on-parts) |
| Shapes added to the gun | Work folder, the groups named `shape_...` in `models/gun.geo.json` | The mod writes them to `shapes.geo.json` in the finish folder. See [Step 10](#step-10-shapes-added-to-the-gun) |

`paint.png`, `wear.png`, `under.png`, `glass.png`, `far.png`, `far_wear.png` and `far_under.png` in the finish folder are rewritten from the work folder every time, and deleted when the work folder has nothing for them. The two of the second layer, `under.png` and `far_under.png`, are the exception: when the one in the work folder is missing or cannot be read, the one in the finish folder stays, and the chat says so. And while the work folder has no far model, `far.png`, `far_wear.png` and `far_under.png` stay as they are. **Do not edit those seven pictures in the finish folder.** Leave `original.png`, `far_original.png`, `studio.json` and `written.json` in the work folder as they are.

### Step 4: where the paint comes off

A sprayed gun has a wear value from 0 (new) to 1 (the most worn). `/taczpaint wear 0.6` shows your painting at that much wear. It goes back to 0 when the painting is opened again. The word "wear" stands for three things here. This command is a preview. `wear.png`, below, says where paint comes off. The `wear` field of `finish.json` limits how worn a sprayed gun can come out, as it does for a pattern finish.

By default a painting does **not** wear off. With no marks, the picture stays whole however worn the gun is. It only gets darker and dirtier. To have the paint come off somewhere, mark the place on another picture, `textures/entity/wear.png` in the work folder:

1. Drag `wear.png` onto the Blockbench window. In the **Load Images** box that opens, choose **Import Texture**.

   ![Load Images](media/guide/blockbench-load-images.png)

2. Click `wear.png` in the **Textures** panel on the left (1 in the picture below). The gun now shows that picture. It is a dark, bluish copy of the gun's original texture, there so you can see where you are. **Your painting does not show on it.** Click `gun.png` whenever you need to check where something is.
3. Paint grey where the paint should come off. The Paint Bucket from [Step 2](#step-2-fill-a-whole-part) fills a whole part. The lighter the grey, the sooner the paint goes:

   | Colour | Code | On a worn gun |
   |---|---|---|
   | White | `#ffffff` | Starts to go early and is all gone from wear 0.65 up |
   | Mid grey | `#808080` | Comes off as much as on the built-in finishes |
   | Dark grey | `#404040` | Hard-wearing. Only a little is gone even at the most worn |
   | Nothing, or black | `#000000` | Never comes off |

4. Ctrl+S, then run `/taczpaint wear 0.6` in the game to look. The grey line in the chat has a part like `Wear marks on 157 pixels`, the number of painted pixels that carry a mark. Click `gun.png` in the Textures panel to go back to painting.

![Marking on wear.png](media/guide/blockbench-wear.png)

In the picture above the receiver cover is filled mid grey and the white stripes are left unmarked. Here is the gun in the game at wear 0.6, without marks on the left and with them on the right. The cover's paint is chipping and the stripes are whole.

![Wear 0.6, without marks and with them](media/guide/wear-marks.png)

- Where paint comes off, the gun's own look shows through, unless you paint [a second layer](#a-second-layer-under-the-paint). Inside a marked area, edges and exposed places go first and recesses last, and every gun gets its own scratches.
- A common way to use this: keep the main motif whole and let the base colour around it wear as usual. Fill the part mid grey with the Paint Bucket, then paint black over the motif. The motif does not show on `wear.png`, so go by the shape of the gun, look in the game with `/taczpaint wear 0.6`, and correct what you missed. For a mark only a few pixels across, the shape of the gun is not enough to go by. Either cover it with a black patch somewhat larger than the mark, and the paint right around it stays as well. Or open `gun.png` and `wear.png` from `textures/entity/` in an image editor that shows the cursor's position, such as Paint.NET or GIMP. When the two pictures are the same size, a pixel has the same position on both. After changing a picture outside Blockbench, drag it onto Blockbench again, or Blockbench's next save writes its old copy back. If the Textures panel then lists it twice, right-click the older one and choose **Delete**. The file stays.
- Mark in white, grey and black, not in colour. To remove a mark, erase it or paint it black.
- A mark only does something where there is paint.
- With no marks at all, a worn gun still gets darker and dirtier. To keep a finish clean, limit its wear in `finish.json` with `"wear": [0, 0.4]`.

#### A second layer under the paint

A worn gun can show a second painting where the first has come off, in place of the gun's own surface: another colour of paint, or bright copper under a green crust. It has a picture of its own, `textures/entity/under.png` in the work folder.

1. Mark on `wear.png` where the paint comes off, as above. The second layer shows only there.
2. Drag `under.png` onto the Blockbench window, choose **Import Texture**, and click it in the **Textures** panel. It is the gun's original texture, so it looks the same as a `gun.png` with nothing painted on it. Check the name in the panel before you paint. Neither your painting nor your marks show on it.
3. Paint what should show where the paint has come off. Filling the whole part is the simplest: which of it shows is decided by the wear. Where you leave it unpainted, the gun shows.
4. Ctrl+S, then run `/taczpaint peel` in the game. It hides all the paint that can come off, so you see the whole second layer at once. `/taczpaint wear 0` brings the paint back, and `/taczpaint wear 0.6` shows the gun as it looks when worn.

The same gun at wear 0.6, without a second layer (left) and with one (right). The paint has come off in the same places:

![Wear 0.6, without a second layer and with one](media/guide/second-layer.png)

The grey line in the chat has a part like `Second layer on 5120 pixels, showing on 812 of the 850 marked to wear that are not glass`. In this example 38 marked pixels have no second layer, and the gun shows there. Once `far.png` is painted, the line also says what the far model shows: `the gun's second layer carried over`, `a second layer of its own on 96 pixels` or `no second layer`.

- How much of it shows is the gun's wear. A gun sprayed with little wear shows next to none: with marks of mid grey, about 5% of the marked paint has come off at wear 0.3 and about 22% at 0.6. To have it show on every gun, give the finish a least wear in `finish.json`, such as `"wear": [0.4, 1]`.
- Finishes unlocked in unlock mode, and all finishes on a server that does not show wear (`[wear] show` in `settings.toml`), are drawn at their least wear. That is 0 unless `"wear"` says otherwise, and at 0 the second layer is not seen. A finish should therefore be complete at its least wear. If it is not, add to the paint first, and raise the least wear only when that is not enough.
- Use a colour that is easy to tell from the paint. When nearly all of it is the paint's own colour, a yellow line says that nothing will be seen to change.
- The second layer does not wear off itself. It gets darker and dirtier with the rest of the gun.
- It stands still: `anim`, the inspection animation, `lit.png` and `tiles` change the paint over it and not the second layer. Under a shader pack it has the finish's `material`, as the paint does.
- There is none under glass. Where glass loses its paint, the gun's own solid surface shows.
- `under.png` is counted in the painting's 1 MB. When the two do not fit together, a red line says so, and the painting is shown and saved without its second layer: `under.png` is taken out of the finish folder until it fits again.
- An `under.png` that you put into the finish folder yourself is taken into the work folder when the painting is opened. When a second layer is painted there already, yours is left where it is and nothing is written over it: a red line says so, and you decide which of the two to keep. The same goes for `far_under.png`.

### Step 5: stocks and extended magazines

The model has every part of the gun, including the ones that need an attachment: the gun's own stocks and stock adapter, the sight mount, and the three extended magazines (`mag_extended_1` to `mag_extended_3`). They can be painted, marked for wear and marked as glass like the rest of the gun.

- To paint an extended magazine, hide `mag_standard` and the other two with the eye, as in [Step 2](#step-2-fill-a-whole-part).
- On many guns the three extended magazines are one magazine drawn once, so painting one paints all three. On other guns each has its own place on the texture. To find out, fill one and show the others again: the ones that changed with it are drawn in the same place. Check the standard magazine the same way.
- To see them in the game, fit the attachment to the gun.
- What you do to the standard magazine reaches an extended one only when the two are drawn in the same place. Otherwise paint and mark each of them.
- A magazine marked as glass shows the cartridges in it. The game draws them, although the model here has none. To hide or replace them, see [An item in place of a cartridge](#an-item-in-place-of-a-cartridge).
- The AK's stock is inside `attachment_adapter`. TaCZ 1.2.0 has three: `oem_stock_tactical`, which a new AK has fitted, `oem_stock_heavy` and `oem_stock_light`. What you paint on one shows while that one is fitted. Earlier versions of TaCZ have other names, such as `stock_default`.
- Attachments that are items of their own (sights, muzzles, foregrips, most stocks) have their own model and texture. They are not part of this gun and cannot be painted. The gun's own grip can.

### Step 6: glass and hidden parts

Parts of the gun can be made see-through like glass, or not drawn at all. This is marked on another picture, `textures/entity/glass.png` in the work folder, in the same way as `wear.png`: drag it onto Blockbench, choose **Import Texture**, click it in the Textures panel (it is a dark, reddish copy), and paint. For glass in a colour of your choice, first paint the part in that colour on `gun.png`, then mark it here.

| Colour | Code | In the game |
|---|---|---|
| White | `#ffffff` | Not drawn. The part is gone |
| Light grey | `#c0c0c0` | Very clear glass |
| Mid grey | `#808080` | Half see-through |
| Dark grey | `#404040` | Barely see-through |
| Nothing, or black | `#000000` | Solid, as usual |

After you save, the line above the hotbar becomes `Painting updated: N pixels painted, N glass, N hidden, N on the far model`. Use it to check that the marks were read. The last number counts what you painted on the far model yourself, and 0 is normal (see [What other players see](#what-other-players-see)).

- Glass takes the colour of what is there. Where you painted, it is glass of that colour. Where you did not, it is glass of the gun's own colour. A finish can have glass marks and no paint at all.
- Any grey between the ones in the table works too: the lighter it is, the clearer the glass. `#e6e6e6` and any lighter grey count as white.
- A magazine made of glass shows the cartridges in it, as Step 5 says. An item put in that magazine shares the space with them. To hide them, mark them white on `glass.png` as in [An item in place of a cartridge](#an-item-in-place-of-a-cartridge).
- A face lying right under a glass face is not drawn either, so what you see through the glass is the inside of the gun.
- Parts that use the same place on the texture turn to glass together, or disappear together.
- On a worn gun, glass whose paint has come off shows the gun's own solid surface. To avoid that, leave the glass black on `wear.png`.
- **Only the player holding the gun sees these effects**, in first person, during the inspection too, and in the reveal on TaCZ 1.2.0. Other players see a solid gun. The reason and the exceptions are under [What other players see](#what-other-players-see).
- With a shader pack on, glass is drawn as it is without one. Some packs draw it opaque instead: in testing, Photon 1.4, Bliss 2.1.2 and Nostalgia 5.1 do. A player who sees a hole, black, or flickering where the glass should be can turn see-through glass off in their own `client.toml` (see [Player settings](server-owners.md#player-settings-clienttoml)); glass is then drawn solid under a shader pack. Hidden parts stay hidden either way.
- With Accelerated Rendering installed, guns with glass or items are drawn without its speed-up.

#### An item inside the gun

An `inside` entry in `finish.json` puts an item in the gun, from vanilla or from another mod. Here is the whole `finish.json` of `my_ak` with one. The receiver cover is marked mid grey on `glass.png` and an emerald lies flat inside it. The new line is `inside`. The file the mod wrote ends with `paper`: put a comma after the `}` that closes `paper`, and add the new line below it.

```json
{
  "v": 1,
  "name": "my_ak",
  "grade": 5,
  "gun": "tacz:ak47",
  "layout": "ak47_full_12",
  "paper": {
    "near": "16a93a281c0461a3eba5f4daa2ff5d2469b92dd623984c26bd630e38cc0f6e30",
    "far": "c95b8965fc295028eeddf73b1d5930f380a665a0bd9c96b0ae8c869920ac7c24"
  },
  "inside": {"item": "minecraft:emerald", "at": [0, 9.6, 4.2], "size": 2.6, "roll": -90}
}
```

![A glass receiver cover with an emerald inside](media/guide/glass-item.png)

The item is always drawn where you put it, whatever is around it. To be seen, it needs the parts in front of it marked as glass or hidden.

**`item`: the item's id.** In the game, press F3+H to turn on advanced tooltips and hover over the item. The last line of the tooltip is its id, such as `minecraft:emerald`. Items the game draws in a special way (shields, tridents, banners, heads, chests and the like) cannot be used.

**`at`: where the middle of the item goes**, written `[x, y, z]` in Blockbench's coordinates. They are counted on the whole gun, whatever `bone` says:

- `x` is left and right. 0 is the middle of the gun.
- `y` is up and down. Larger is higher.
- `z` is front and back. **Smaller is nearer the muzzle.**

To find the coordinates of a place, click a cube there in **Edit** mode (1 in the picture). In the **Transform** panel at the top right, **Position** (2) is the cube's lowest corner. Add half of **Size** (3) to each of the three numbers and you have the middle of the cube. Size has a fourth box: that is **Inflate**, which grows or shrinks a cube on every side. Leave it as it is here ([Step 10](#step-10-shapes-added-to-the-gun) uses it). The cube selected in the picture is on the handguard: Position `-0.75, 9.375, -9.5`, Size `1.5, 0.75, 4.5625`, so its middle is `[0, 9.75, -7.2]`.

![Reading Position and Size in the Transform panel](media/guide/blockbench-position.png)

If the cube's **Rotation** is not `0 0 0`, the result is off. Use a cube next to it that is not rotated, or use the rotated one and correct by eye. It does not have to be exact: while the painting is open the game updates as soon as you save `finish.json`, so write a rough position and nudge it.

To put an item in the hollow of a part, inside a handguard for example, read a cube on each side of the hollow (left and right, or top and bottom) and take the point halfway between their middles. What is already in there, such as a barrel, stays, and the item is drawn through it. If it is in the way, hide it by marking it white on `glass.png`. A cube cannot be hidden in part. Everything drawn in that place on the texture goes with it.

**`size`: how large the item is**, 0.25 to 16, or 1.5 if left out. The item's whole picture, empty margin included, is that many model units across on the gun. An item that fills half of its picture, as a gold nugget does, looks half that size. The handguard cube in the picture is about 4.6 long, which gives you something to measure against. A long item drawn from corner to corner, such as an arrow or a blaze rod, is about 1.3 times `size` long.

**`turn`, `tilt`, `roll`: which way the item faces**, in degrees from -360 to 360, or 0 if left out.

- With all three at 0, a flat item stands upright and its face looks out of the side of the gun.
- `tilt` turns the item within its own plane. Most long vanilla items (arrows, swords, blaze rods, amethyst shards) are drawn from the bottom left to the top right, so at `tilt` 0 they sit at a slant. **At -45 they lie level along the barrel with the tip toward the muzzle.** At 45 they stand up with the tip on top. At 135 they lie level with the tip toward the stock.

  ![An arrow at four values of tilt](media/guide/tilt.png)

- `roll` tips the item over about the line that runs front to back. At 90 or -90 a flat item lies flat, as if on a table. One of the two shows its face on top and the other its back. The emerald above uses `"roll": -90`. Both faces show the item's picture, one of them mirrored, so for most items it does not matter which is on top.
- `turn` turns the item about the upright line. At 90 its face looks along the barrel.

**Making it move** (all optional):

| Field | Written as | What it does |
|---|---|---|
| `spin` | seconds, 0.5 to 3600 | The item turns about the upright line, once in that many seconds. A negative number turns it the other way |
| `bob` | `[distance, seconds]` | It floats up and down: that many model units each way (4 at most), once in that many seconds (0.5 to 3600) |
| `sway` | `[degrees, seconds]` | It rocks: it leans that many degrees (45 at most) and goes round once in that many seconds (0.5 to 3600, negative for the other way). The two ends of an item lying along the barrel each trace a small circle |

With different lengths for `bob` and `sway`, the item looks like it is floating:

```json
"inside": {"item": "minecraft:amethyst_shard", "at": [0, 8.7, -6.6], "size": 3.2, "tilt": -45, "bob": [0.18, 4.3], "sway": [6, 6.7]}
```

**`bone`: the part the item moves with.** Left out, the item moves with the whole gun. Give it the name of a folder in the Outliner and the item moves with that part. Name the folder the magazine is in, for example, and the item leaves the gun with the magazine during a reload. The AK's magazine is `mag_standard`. The `magazine` folder around it holds the standard magazine and the three extended ones, so with `"bone": "magazine"` the item goes along whichever magazine is fitted. It keeps the same `at` in all of them, and an extended magazine has another shape, so check in the game that the item still sits inside each. When TaCZ does not draw the part (an item on `mag_extended_1` while no level 1 extended magazine is fitted, say), the item is not drawn either. A gun without these folders works the same way: name any folder the magazine's cubes are inside, such as the P90's `p90_mag_standard` or the folder `Mag` inside it. Names like `root` and `camera` and the ones ending in `view` belong to TaCZ and are not parts of the gun.

The middle of the AK's standard magazine is about `[0, 3.8, 0]`, so an item in it can start from this, with the magazine marked as glass:

```json
"inside": {"item": "minecraft:emerald", "at": [0, 3.8, 0], "size": 3, "bone": "magazine"}
```

**More than one item.** `inside` can be a list in square brackets, 4 items at most:

```json
"inside": [
  {"item": "minecraft:emerald", "at": [0, 9.6, 4.2], "size": 2.6, "roll": -90},
  {"item": "minecraft:gold_nugget", "at": [0, 9.6, 7.5], "size": 1.5, "roll": -90}
]
```

While the painting is open, a `bone` the gun does not have or an item id that does not exist gets the red chat message `Item inside the gun not shown: ...`. For a misspelt `bone` the message offers the name you probably meant. The mistakes with the items are listed together, and with several items each reason starts with the item it is about, as in `item 2:`. When an item is read without a problem, the grey line names it and its part.

#### An item in place of a cartridge

An item can also stand in for something the gun already has. The usual case is a cartridge: mark the cartridge as not drawn, hang the item on the cartridge's part, and the magazine or the chamber now holds the item. Emerald (on the AWM) and Gilded Blackstone (on the Desert Eagle), which come with the mod, are made this way.

This takes more work than anything above, because the model `/taczpaint` writes **has no cartridges in it**. You cannot mark them on that model or look up the names of their parts in it. The far model has none either, so other players see nothing of this. Use the model from the gun pack:

1. In the game folder, go to `tacz/tacz_default_gun/assets/tacz/geo_models/gun/`. It has the model of every gun, named after the gun's id: the model of `tacz:ai_awp` is `ai_awp_geo.json`. **Copy the file somewhere else**, to the desktop for example, and open only the copy. Blockbench rewrites a model file when it saves, and the original in the gun pack should stay as it is.
2. Drag the copy onto Blockbench. It has no texture and shows in a few flat colours.
3. Drag `glass.png` from the work folder onto it, choose **Import Texture**, and click it in the Textures panel. If `glass.png` is already open in the tab where you paint the gun, save it there and take it out of that Textures panel first (right-click it and choose **Delete**; the file stays), and drag it back in when you are done here. With both open, the one saved last overwrites the other.
4. Find the cartridge parts in the Outliner. They are the folders whose names start with `bullet`. Their names and their number differ from gun to gun. The AWM has four: `bullet_in_mag` is the top round in the magazine, `bullet_in_barrel` is the round in the chamber, and `bullet` and `bullet_in_bolt` show at certain moments of the animations. A folder with no cubes in it needs nothing. A cartridge folder inside the magazine's folder moves with the magazine. When you cannot tell what a cartridge is for, hide it like the others and watch a reload and an inspection in the game.
5. The cartridges lie on top of each other, and the magazine or the bolt is in the way. Hide what is in the way and the other cartridges with the eye. When a cartridge's folder is inside the part that covers it, click the eye of the outer folder to hide all of it, then the eye of the cartridge's folder to show the cartridge again. Fill every cartridge white with the Paint Bucket as in [Step 2](#step-2-fill-a-whole-part), the ones you put no item on as well, or brass shows up in some animation.
6. Ctrl+S. In the game, the "hidden" number in the line above the hotbar goes up. A gun's cartridges are usually all drawn in the same place on the texture, so the number goes up once and not once for each cartridge. On a gun whose cartridges each have a place of their own, it goes up every time.

![A cartridge filled white](media/guide/blockbench-cartridge.png)

Then hang the item on the cartridge's part in `finish.json`. Its `bone` is the folder the cartridge's cubes are directly in. On some guns that is the `bullet` folder itself and on others a folder inside it. This is the emerald in the magazine of the mod's own Emerald (`86x2` is the folder inside `bullet_in_mag` that holds the cartridge's cubes):

```json
"inside": {"item": "minecraft:emerald", "at": [0, 9.15, 4.2], "size": 4.0, "bone": "86x2"}
```

`at` is worked out as in [the section before](#an-item-inside-the-gun), from the **Position** and **Size** of the cartridge's largest cube, its brass body. That cube is the rear part of the cartridge, so an item centred on it sits a little to the rear. `size` is the item's whole picture: the emerald above is 4.0 on a cartridge about 3.4 long. To get the cartridge's whole length and its middle, read the cubes at its two ends as well: it runs from the Position of the first to the Position plus Size of the last, along its longest direction. For a long item drawn corner to corner, write `size` as that length divided by 1.3, and adjust in the game. Before you write the angles, read the point below about cartridges modelled standing up.

A few points about cartridges:

- TaCZ draws a cartridge's part only while the gun has rounds in it, and an item on that part goes by the same rule. Load the gun before you look.
- The empty cases a gun throws out when it fires are a separate model of TaCZ's. Nothing here changes them.
- While the painting is open, an item on a cartridge's part gets a yellow line in the chat saying that TaCZ shows that part only at times. It is a reminder, not a mistake. The item is drawn whenever the cartridge is, so load the gun to see it. A misspelt cartridge part gets the red message like any other part.
- A cartridge is often modelled standing up, tip on top, and its folder is then laid down along the barrel as a whole. You can tell by the Size of its largest cube: the middle number is the largest. The item's `at` and angles count from before the folder was laid down. The Position in the Transform panel is from before as well, so the sum above still holds, although the result does not match where the cartridge appears in the 3D view. The item is laid down together with the folder. So write a long item the way it would stand in the upright cartridge, with `"tilt": 45` (tip on top), and in the game it lies along the barrel with its tip toward the muzzle. `turn` then turns it about its own length: at 0 its flat face looks out of the side of the gun, and at 90 it faces up. This arrow lies in the chamber of the MK14:

  ```json
  {"item": "minecraft:arrow", "at": [0, 6.31, 0.33], "size": 3.4, "tilt": 45, "bone": "bullet_in_barrel"}
  ```

  To move the item toward the cartridge's tip, raise the second number of `at`. When the last number of that cube's Size is the largest, the cartridge was modelled lying down and nothing lays it down afterwards. Write the item as you would anywhere else on the gun, with `"tilt": -45` for a long one. Its tip points at the muzzle, so lower the third number of `at` to move the item toward the tip.
- Only white (not drawn) is dependable on cartridges. A grey glass mark may not work on them.

**`seated`: when the round in the chamber gets turned.** A cartridge is round, so a gun pack's animation is free to spin it about its own length. The AWM's inspection takes the round out of the chamber and puts it back, and the round ends up a quarter turn further round than it started. Nobody can tell on a round cartridge. A flat item in its place goes from standing to lying, and its edges poke out of the receiver on both sides. Give the item a `seated` entry and that turn is taken out whenever the item is in the chamber. `seated` is wanted in two cases: an animation leaves the item turned, or the item should sit differently in the chamber than in the hand. To find out about the first, write the item without `seated`, load the gun, inspect it and reload it, and watch the item. The Emerald's is written like this:

```json
"inside": {"item": "minecraft:emerald", "at": [-0.1, 9.8, -0.68], "size": 3.4, "turn": 90, "bone": "86x5",
           "seated": {"bone": "AWP_body", "twist": 90}}
```

- The `bone` inside `seated` names the **gun's body**. In the Outliner, go outward from the item's folder one folder at a time. Pass the cartridge's own folders and any part that moves, such as a bolt, a slide or a charging handle. A folder that holds nothing but such parts counts as one of them, like the M16A4's `pull2` with the bolt and the charging handle in it. The next folder out is the body. It is usually named after the gun, and the receiver and the barrel are somewhere inside it. On the AWM the cartridge's cubes are in `86x5`, and going outward the folders are `shell_part`, `bullet_in_barrel` and `AWP_body`. The first two hold only the cartridge, so the answer is `AWP_body`. On the MK14 they are `bullet_in_barrel`, `bolt2` and `mk14`. `bolt2` is the bolt, so the answer is `mk14`. `seated` has to have this `bone`, and it cannot be the same as the item's own `bone`.
- `twist` is how far the item is turned about the barrel while it is in the chamber, -180 to 180, or 0 if left out. Which way a positive number turns depends on the gun. Try 90, and if the item comes out upside down, use -90. For an item that looks the same from both sides, either will do.
- How the angles add up: the item's own `turn`, `tilt` and `roll` always apply. Out of the chamber, taken out and held in the hand, they are all there is. In the chamber the item has the same angles and is then turned `twist` degrees about the barrel, and the turn the animation gave the cartridge is left out. On a cartridge modelled lying down, a blaze rod written with `"tilt": -45` lies along the barrel with its flat face to the side. Give it `seated` with `"twist": 90` and the flat face looks up while the rod is in the chamber, and to the side again in the hand. On a cartridge modelled standing up, write `"tilt": 45` as described above, and the rest is the same.
- The mod works out by itself whether the item is in the chamber, from where the cartridge's part is and which way it points at that moment. You do not need to know the animation's timing.
- If `seated` names a part that the item's part does not sit inside, the chat says so in yellow and lists the parts going outward from the item's part. The item is then drawn as if `seated` were not there. A name the gun does not have at all is said in yellow too, with the name you probably meant. To see `seated` at work, load the gun, inspect it, and watch whether the item keeps its seat in the chamber. When the receiver hides the chamber, keep a copy of `glass.png`, mark the parts over the chamber light grey (`#c0c0c0`) for the check, with any shader pack off, and put the copy back afterwards. If the item sits the same with and without `seated` all through an inspection and a reload, this gun's animations do not turn the round, and `seated` only adds its `twist`.

### Step 7: parts that light up

A painted finish can have parts with two looks, lit and unlit. A lamp is the usual example. The unlit look is what you paint on the gun. The lit look goes on another picture, `lit.png`, in the **finish folder** (not the work folder). `/taczpaint` does not write this file. You make it:

1. Finish painting the unlit look and save. If you mean to make the texture finer ([Finer detail](#finer-detail)), do that first.
2. Copy `paint.png` in the finish folder, keep the copy in the same folder and name it `lit.png`.
3. Drag `lit.png` onto Blockbench, choose **Import Texture**, and click it in the Textures panel. The gun shows only its painted parts, and the rest is black.
4. Repaint the lamp in the colour it has when lit. If you may change the painting later, erase everything but the lamp to transparent as well (see the note "If you change the painting later" below), with the **Eraser**, or in another image editor by selecting the lamp, inverting the selection and deleting. Ctrl+S.
5. If the lamp is normally on, add `"lit": 1` to `finish.json` in the finish folder and save it. If it is normally off, leave `"lit"` out and switch the lamp on in [Step 8](#step-8-an-animation-for-the-inspection).

`"lit"` is how much of the lit look shows normally. 0 is the unlit look, 1 is `lit.png`, and a number in between mixes the two. Left out it is 0, and then the lamp only lights up when [the inspection animation](#step-8-an-animation-for-the-inspection) sets `lit`. To look at a lamp that is normally off, write `"lit": 1` for a moment and take it out again. The grey line in the chat says how many pixels `lit.png` changes and whether anything shows them. With `"lit"` written and no `lit.png` in the folder, the chat says so in red.

- The game reads `lit.png` when you save it, as it reads the files in the work folder. A pixel of `lit.png` in the same colour as the paint changes nothing, so the grey line counts only the pixels that differ. This is so that a texture laid on a part ([Step 9](#step-9-textures-laid-on-parts)) keeps moving while the lamp is lit: a copy of `paint.png` left whole would otherwise cover it with the paint's still colour.
- A lamp can be on a part marked as glass. `lit.png` changes its colour, and the glass stays as see-through as it was.
- `lit.png` has to be the same size as `paint.png`. If you enlarge the painting's texture later (see [Finer detail](#finer-detail)), make `lit.png` again.
- If you change the painting later, the rest of `lit.png` still holds the old look. So make `lit.png` last, and after changing the painting copy it again and repaint the lamp. You can also erase everything but the lamp to transparent in an image editor, and then later changes do not matter: a transparent pixel means "no different when lit".
- `lit.png` does nothing where there is no paint.
- This swaps a picture. It is not a light source. It does not light up its surroundings, and a shader pack does not make it glow.
- Everyone sees the normal brightness. Only the player holding the gun sees it change during an inspection.
- A finish that uses `lit` (a `"lit"` above 0, or `lit` in its inspection animation) and has no `lit.png` is not loaded. Pattern finishes cannot use it.

### Step 8: an animation for the inspection

When the gun is inspected (the H key in TaCZ by default), the finish can play an animation of its own: the item inside spins, a lamp goes on and off, the paint brightens, a band of light sweeps along it. It is written in `on_inspect` in `finish.json` as a list of **keyframes**. Each frame gives a time `t`, in seconds from the start of the inspection, and the number some value should have reached by then. The values move smoothly from one frame to the next. `on_inspect` goes at the top level of the file, next to `inside`. Written inside an item it is skipped, and the game says where it belongs.

This spins the item inside the gun twice between second 1 and second 3 of the inspection. In a finish with several items, all of them move together. One item cannot be moved by itself. To have one item turn by itself, give it a `spin` in `inside`. It then turns all the time, inspection or not.

```json
"on_inspect": [
  {"t": 1.0, "roll": 0},
  {"t": 3.0, "roll": 720}
]
```

A lamp that is normally on and goes out for a moment at second 1 (it needs `lit.png` and `"lit": 1`):

```json
"on_inspect": [
  {"t": 1.0, "lit": 1},
  {"t": 1.05, "lit": 0},
  {"t": 1.35, "lit": 0},
  {"t": 1.4, "lit": 1}
]
```

A lamp that is normally off and flashes twice while a band of light crosses the gun (it needs `lit.png`, and no `"lit"`):

```json
"on_inspect": [
  {"t": 1.0, "lit": 0, "sweep": -0.2},
  {"t": 1.05, "lit": 1},
  {"t": 1.5, "lit": 1},
  {"t": 1.55, "lit": 0},
  {"t": 1.9, "lit": 0},
  {"t": 1.95, "lit": 1},
  {"t": 2.4, "lit": 1},
  {"t": 2.45, "lit": 0, "sweep": 1.2}
]
```

Where `on_inspect` goes in a whole `finish.json`, here after a list of two items:

```json
{
  "v": 1,
  "name": "my_ak",
  "grade": 5,
  "gun": "tacz:ak47",
  "layout": "ak47_full_12",
  "paper": {
    "near": "16a93a281c0461a3eba5f4daa2ff5d2469b92dd623984c26bd630e38cc0f6e30",
    "far": "c95b8965fc295028eeddf73b1d5930f380a665a0bd9c96b0ae8c869920ac7c24"
  },
  "inside": [
    {"item": "minecraft:emerald", "at": [0, 9.6, 4.2], "size": 2.6, "roll": -90},
    {"item": "minecraft:gold_nugget", "at": [0, 9.6, 7.5], "size": 1.5, "roll": -90}
  ],
  "on_inspect": [
    {"t": 1.0, "roll": 0},
    {"t": 3.0, "roll": 720}
  ]
}
```

The values a frame can set:

| Value | At rest | What it does | Range |
|---|---|---|---|
| `roll` | 0 | Turns the item inside about the line along the barrel, in degrees. A long item lying along the barrel turns like a drill bit, and a flat one laid level tumbles over | -36000 to 36000 |
| `spin` | 0 | Turns the item about the gun's upright line, in degrees. An item laid level turns like a record on a table | -36000 to 36000 |
| `tilt` | 0 | Leans the item further within its own plane, in degrees | -360 to 360 |
| `lift` | 0 | Raises the item, in model units | -4 to 4 |
| `size` | 1 | Makes the item this many times its size | 0.25 to 4 |
| `glow` | 0 | Brightens the paint, light colours more than dark ones. Parts with no paint do not change, and neither do items in the gun | 0 to 1 |
| `sweep` | none | Where a band of light is on the gun: 0 is the muzzle end of the painted part and 1 is its other end. The band is about 6 model units wide and is only there between its first frame and its last. It shows on painted places only: with nothing but the stock painted, 0 and 1 are the two ends of the stock and the band crosses the stock alone | -0.2 to 1.2 |
| `lit` | the finish's own `"lit"` | How much of `lit.png` shows | 0 to 1 |

The rules:

- **The first and the last frame of each value have to be its value at rest**, so nothing jumps when the animation starts or ends. For `roll` and `spin` any whole number of turns (360, 720 and so on) counts as rest. For `lit`, rest is the finish's own `"lit"`. `sweep` has no value at rest and can start and end anywhere. Start it at -0.2 and end it at 1.2, and the band comes in from beyond the muzzle and leaves past the other end. From 0 to 1 it would appear on the gun and vanish on the gun.
- Each frame sets at least one value, and each value appears in at least two frames. One frame can set several values, and each value only goes by the frames that set it.
- 32 frames at most. `t` runs from 0 to 30, and each frame comes later than the one before.
- A frame can have an `"ease"`. It sets the pace at which each value in that frame gets there from the frame before that set the same value: `"linear"` for an even pace (the default), `"in"` to start slow, `"out"` to end slow, `"in_out"` for both.
- `roll`, `spin`, `tilt`, `lift` and `size` move the items in `inside`, all of them together, so the finish needs an `inside`. They come on top of what the item has in `inside`. `size` here multiplies the item's own size. `spin` here is in degrees, while the `spin` of `inside` is in seconds. `lit` needs a `lit.png`. `glow` and `sweep` work on any custom finish, pattern finishes included, and this `sweep` needs no `sweep` in `anim`.
- A finish that breaks these rules is not loaded.

How long an inspection lasts is set by the gun pack and differs from gun to gun. It is the "Inspection" column under [Gun ids](#gun-ids). The AK's is 7.7 seconds, so its animation fits best between 0 and 7.7. The inspection of an empty gun or a gun with an extended magazine can be a different length. If the inspection is cut short, by a shot for example, the animation still runs to its last frame. Switching to another gun stops it. Inspecting again while it is playing does not restart it.

Only the player holding the gun sees the animation, in first person. TaCZ does not play inspections for other players, whatever their settings. To check the animation, load the gun and press H while the painting is open. A frame that breaks one of the rules above gets red text in the chat. When the animation is read, the grey line in the chat has a part like `on_inspect: 12 frames from 1 s to 6.25 s, moving sweep, lit`. If it has `no on_inspect` (or `No on_inspect`), the field was not read, and a yellow line names the field that was misspelt.

### Step 9: textures laid on parts

A part of the gun can take a texture laid over it edge to edge, the way a texture covers a block: lava that flows, a liquid in a colour of your own, the face of a block, or frames you draw yourself, such as a small screen. Where a texture goes is marked on a picture of its own, a **marks picture**, and `finish.json` says what goes there, in a list called `tiles`.

This makes a ring of the game's own lava round the AK's handguard:

1. Paint the ring on the gun first, in a colour close to lava's, such as orange, and save. The texture only goes where there is paint, and that colour is what shows wherever the texture cannot be read (see [The texture's name](#the-textures-name) below).
2. Make the marks picture. It has to be the same size as `paint.png` in the finish folder, so start from that: open `paint.png` in an image editor (Paint.NET or GIMP, for example), select all of it, fill it with black, and save it in the **finish folder** (not the work folder) as `lava.png`. Black means "no texture here".
3. Add `tiles` to `finish.json` in the finish folder and save it. The file the mod wrote ends with `paper`: put a comma after the `}` that closes `paper`, and add `tiles` below it:

   ```json
   {
     "v": 1,
     "name": "my_ak",
     "grade": 5,
     "gun": "tacz:ak47",
     "layout": "ak47_full_12",
     "paper": {
       "near": "16a93a281c0461a3eba5f4daa2ff5d2469b92dd623984c26bd630e38cc0f6e30",
       "far": "c95b8965fc295028eeddf73b1d5930f380a665a0bd9c96b0ae8c869920ac7c24"
     },
     "tiles": [
       {"marks": "lava.png", "texture": "minecraft:block/lava_still"}
     ]
   }
   ```

4. Drag `lava.png` onto Blockbench, choose **Import Texture**, and click it in the Textures panel. The gun shows black. Paint white over the ring. The Paint Bucket from [Step 2](#step-2-fill-a-whole-part) fills a whole part, and the brush does a band. Click `gun.png` whenever you need to check where something is. Ctrl+S.
5. In the game, the ring flows like lava. The grey line in the chat has a part like `tiles: lava.png 214 px, minecraft:block/lava_still, 20 frames, scale 2`: how many painted pixels the marks reach, the texture, how many frames it has, and its scale.

While the painting is open, the game reads the marks picture each time you save it, as it reads `lit.png`, once `finish.json` names it. Otherwise run `/reload`.

How the marks picture is read:

| Colour | Code | On the gun |
|---|---|---|
| White | `#ffffff` | The texture as it is |
| Mid grey | `#808080` | The texture, half as bright |
| Nothing, or black | `#000000` | No texture. The paint shows as painted |

- Any grey between them works: the lighter it is, the brighter the texture. Mark in white, grey and black. A colour is read as its brightness.
- The marks picture is the same size as `paint.png`, or half or a quarter of it each way. One pixel of a picture half the size covers 2 by 2 pixels of the painting.
- Marks only work on paint. Marks where nothing is painted, or on parts marked as not drawn on `glass.png`, show nothing, and the chat says how many in yellow: `lava.png: 5 pixels it marks are on no paint, and show nothing`.
- These pixels wear and turn to glass like the rest of the paint. Where the paint comes off, the texture goes with it.
- Where a frame of the texture is see-through, the paint shows as painted.

#### The texture's name

`texture` is written `namespace:path`, the way block models name a texture. The file `assets/minecraft/textures/block/lava_still.png` in a resource pack is `minecraft:block/lava_still`. That name with `.png` on the end, or the whole `minecraft:textures/block/lava_still.png`, is read the same way, and the grey line gives the short form. A few vanilla textures that move: `minecraft:block/lava_still`, `minecraft:block/lava_flow`, `minecraft:block/water_still`, `minecraft:block/nether_portal`, `minecraft:block/magma`, `minecraft:block/prismarine`.

- Each player's game reads the texture from its own resources, and it plays the way its own `.mcmeta` says: which frames, how many ticks each, whether they fade into each other. A resource pack that changes lava changes the lava on the gun too. The mod sends none of the game's pixels.
- A texture of another mod works the same way, for players who have that mod.
- Where a player's game cannot read the texture (the mod it belongs to is not installed, or the name is wrong), the paint under the marks shows instead. While the painting is open, a name your game does not have gets a yellow line: `finish.json: this game could not take minecraft:block/lava from its resources (it has none of that name, or it is larger than tiles take), so the tiles that take it show paint.png's colours`.
- Water's texture is grey in the file, because the game tints it by biome. On the gun it stays grey unless you give it colours (next section).
- In a resource pack whose frames are not 16 pixels wide, the frames are scaled to 16 wide first, so the pattern is the same size whatever the pack. A texture that is very large (more than 256 frames, for example) is not used: the paint shows there, and the log says why.

#### Colours of your own

`colours` lays the texture's light and dark on colours you choose, darkest first. Lava in greens makes an experience liquid:

```json
"tiles": [
  {"marks": "xp.png", "texture": "minecraft:block/lava_still",
   "colours": ["#1f4a0c", "#3f8a19", "#7acb2e", "#c2f266", "#f2ffc0"]}
]
```

- 2 to 16 colours, each written `"#RRGGBB"`, from dark to light. The darkest parts of each frame take the first colour, the lightest take the last, and the rest falls in between.
- Left out, the texture keeps its own colours.
- It works the same on frames of your own (below).

#### A texture that does not move

A texture with one frame is laid the same way and stays still. Ancient debris over the stock, one pixel of the texture to one pixel of the gun's:

```json
"tiles": [
  {"marks": "debris.png", "texture": "minecraft:block/ancient_debris_side", "scale": 1}
]
```

`scale` is how large the texture is on the gun: how many pixels of the gun's texture, at its original size, one pixel of the texture covers each way. At 1 it is one for one, and at 2 one pixel of the texture covers 2 by 2.

- It can be 1, 2, 3 or 4. On a painting enlarged to twice the size ([Finer detail](#finer-detail)) it can also be 0.5, and on one enlarged to 4 times, 0.25 as well. A scale that would split a pixel of `paint.png` is refused, and the chat says which values work.
- Left out, it is 2 for a texture of the game's. For frames of your own it is one pixel of the frame to one pixel of `paint.png`.
- The texture starts at the top left corner of the painted pixels its marks picture marks, and repeats from there.

#### Frames of your own

`texture` can also be a picture in the finish folder, with its frames one under another, as a block texture is in a resource pack: a picture 16 wide and 64 tall holds four frames of 16 by 16. `animation` says how they play. It is written exactly like the `"animation"` part of a `.mcmeta` file, so one can be pasted in. This shows the four frames of `display.png` half a second each on a screen marked on `screen.png`:

```json
"tiles": [
  {"marks": "screen.png", "texture": "display.png", "animation": {"frametime": 10}}
]
```

| In `animation` | If left out | Meaning |
|---|---|---|
| `frametime` | `1` | How many ticks each frame shows, 1 to 600. 20 ticks are one second |
| `interpolate` | `false` | `true` fades each frame into the next |
| `frames` | every frame in turn | The order, 128 entries at most. Each is a frame's number, counted from 0, or `{"index": 2, "time": 30}` for a frame that shows for its own number of ticks |
| `width`, `height` | a square as wide as the picture | The size of one frame, for frames that are not square or lie side by side. Frames then go left to right, then down |

- Without `animation` the whole picture is one frame, and it does not move.
- Write only what is inside the `.mcmeta`'s `"animation"`: `{"frametime": 2}`, not `{"animation": {"frametime": 2}}`. The second is refused, and the chat says so.
- `animation` next to a texture of the game's does nothing, and a yellow line says so. Those play the way their own `.mcmeta` says.
- A frame is 1 to 64 pixels a side, with 64 frames at most. All the frame pictures of one finish together have 65,536 pixels at most (16 frames of 64 by 64, or 64 frames of 32 by 32), and each file is 1 MB at most.

**Lining the frames up with a screen.** The frames start at the top left corner of the painted pixels the marks picture marks. To have one frame sit exactly on a screen, mark an area exactly one frame in size: for frames of 16 by 16 at the default scale, 16 by 16 pixels of `paint.png`. An image editor that shows the cursor's position helps here, since a pixel has the same position on `paint.png` and on a marks picture of the same size. Keep that one area alone on its marks picture. A second screen marked on the same picture moves the corner. Give the second screen an item of its own in `tiles`, with its own marks picture. Both items can take the same frame picture, with the same `animation`.

The corner is the top left of the gun's texture, not of the gun. On the model some faces are turned or mirrored. If the screen shows upside down or mirrored, turn or flip the frames in the picture.

#### More than one

`tiles` can list up to 4 items, each with a marks picture of its own. This puts ancient debris on the stock and a ring of lava round the handguard:

```json
"tiles": [
  {"marks": "debris.png", "texture": "minecraft:block/ancient_debris_side", "scale": 1},
  {"marks": "lava.png", "texture": "minecraft:block/lava_still"}
]
```

A pixel can take only one texture. When two marks pictures mark the same pixel, the finish is refused, and the chat says which two, how many pixels, and where the first one is on the second picture: `tiles: debris.png and lava.png both mark 12 pixels, the first at x 40, y 18 of lava.png: a pixel takes one tile`.

#### Good to know

- **Who sees it move.** Only the full model moves: your own first-person view, the inspection, and the reveal on TaCZ 1.2.0. The far model, which other players see ([What other players see](#what-other-players-see)), shows the first frame. When you painted `far.png` yourself, the far model shows that, and no texture is laid on it, so paint the far model in the colours the texture should have from a distance.
- Marks on parts of the gun's texture this mod does not know show only the first frame. The chat says so in yellow: `lava.png: 3 pixels it marks are on parts of the gun's texture this mod does not know, and show the first frame of minecraft:block/lava_still only`.
- The frames go by the clock, 20 ticks a second. Every gun with the finish moves in step. The same texture on a block in the world may not be.
- Under a shader pack the texture is drawn as it is. Lava on the gun does not glow or light up its surroundings.
- The texture is laid first, then `lit.png`, then the moving effects (`anim`, and `glow` and `sweep` of the inspection). Where `lit.png` has a colour of its own over a texture, it covers the texture while lit.
- Name the pictures with lower-case letters, digits and `_`, then `.png`, such as `lava.png`. They cannot have a name the folder already uses (`paint.png`, `wear.png`, `under.png`, `glass.png`, `far.png`, `far_wear.png`, `far_under.png`, `lit.png`, `icon.png`, `pattern.png`), each item needs a marks picture of its own, and one picture cannot be both a marks picture and a frame picture.
- A marks picture or frame picture that is missing or cannot be read gets red text in the chat, and after `/reload` the finish is not loaded.
- The marks are sent as part of the painting, so they count toward its 1 MB. The frame pictures count toward the 8 MB of all pictures (see [Putting it on a server](#putting-it-on-a-server)).
- Only painted finishes can use `tiles`.

### Step 10: shapes added to the gun

A finish can add plain boxes of its own to the gun, covered with a texture: liquid filling a glass magazine, a bar of gold along the receiver, a block set into the stock. You make them in Blockbench, in the gun's model, and `finish.json` says what covers them, in an entry called `shapes`.

This fills a P90's magazine with glowing experience liquid. The magazine is marked as glass first, so the liquid can be seen:

1. Mark the magazine light grey (`#c0c0c0`) on `glass.png`, as in [Step 6](#step-6-glass-and-hidden-parts). On `gun.png`, paint the magazine the liquid's green. Wherever the glass is drawn solid, the shape cannot be seen, and the magazine shows as a solid green bar: on the far model, under a shader pack that draws glass opaque, and for a player who turned see-through glass off. On `wear.png`, leave the glass black: where paint comes off glass, the gun's own solid surface shows.
2. In Blockbench, switch to **Edit** mode and click, in the Outliner, the folder of the part the shape goes with. For the P90's magazine that is `Mag`, which is inside `p90_mag_standard`. Click **Add Group** at the top of the Outliner and name the new group `shape_xp`: `shape_`, then lower-case letters, digits and `_`. If the group does not land inside `Mag`, drag it there. The shape moves with that part, so during a reload the liquid leaves the gun with the magazine.
3. With `shape_xp` selected, click **Add Cube**. The cube goes into the group.
4. Give the cube its place and size. The P90's magazine has many cubes, but its body is two long ones that cross: a wider one (Size about `2, 0.75, 10.56`) and a taller one (about `1.75, 1, 10.56`). Click the wider one in `Mag` and read its **Position** and **Size** in the **Transform** panel (see [An item inside the gun](#an-item-inside-the-gun)). Click your cube and type those numbers in, rounded to two decimals. Then set **Inflate**, the fourth box of **Size**, to `-0.05`: the cube gets that much smaller on each side, and a thin wall of glass is left around the liquid. Add a second cube to `shape_xp` for the taller one in the same way.
   - The thin strips along the edges and the small cubes at the ends do not need a cube of their own: the liquid fills the body, and they are glass around it.
   - Where you do make a cube for one that is turned (it has a **Rotation**), copy its **Pivot Point** and **Rotation** as well, or yours will lie elsewhere.
   - Type the numbers in yourself. Do not copy the gun's cubes into the group: the copies would bring the gun's own mapping on `gun.png` with them.
5. Ctrl+S. In the chat a yellow line says `shapes.geo.json: the model has the group shape_xp, and "shapes" in finish.json does not list it, so it is not drawn`. The mod has found the group.
6. Add `shapes` to `finish.json` in the finish folder, after a comma behind the last entry, and save it:

   ```json
   {
     "v": 1,
     "name": "my_p90",
     "grade": 5,
     "gun": "tacz:p90",
     "layout": "p90_full",
     "paper": {
       "near": "64151e96e30f497835d92d4ad21761d6b12edd7abb5e0f473bdf69fe367fd973",
       "far": "d19b029ac6a30fa63a8e9d21857b3fe9572cf576fe68fdccd1cba545c9b70cc2"
     },
     "shapes": {
       "shape_xp": {"texture": "minecraft:block/lava_still",
                    "colours": ["#1f4a0c", "#3f8a19", "#7acb2e", "#c2f266", "#f2ffc0"],
                    "light": 15}
     }
   }
   ```

7. In the game, the magazine is a glass case of flowing green liquid. The grey line in the chat has a part like `shapes: shape_xp 2 cubes on Mag, minecraft:block/lava_still, 20 frames, 5 colours, scale 1, light 15`: how many cubes, the part it is on, the texture, its frames and colours, its scale and its light.

**Do not paint on the cubes of a shape.** A new cube in Blockbench is mapped onto some place of `gun.png`, and painting on it changes the gun's paint there. What covers the shape is set in `finish.json` only.

The fields of each shape:

| Field | Left out | What it does |
|---|---|---|
| `texture` | (required) | What covers the shape. Written as in `tiles`: a texture of the game's, such as `"minecraft:block/gold_block"`, or a picture in the finish folder, such as `"liquid.png"`. See [The texture's name](#the-textures-name). For a single colour, use a picture 1 pixel across in that colour |
| `animation` | one still frame | For a picture of your own, how its frames play, as in [Frames of your own](#frames-of-your-own) |
| `colours` | the texture's own | 2 to 16 colours, dark to light, as in [Colours of your own](#colours-of-your-own) |
| `scale` | `1` | How large one pixel of the texture is on the shape, in model units: 0.25, 0.5, 1, 2, 3 or 4. At 1 it is as large as on a block in the world, since a block is 16 model units across |
| `light` | `0` | How lit the shape is, 0 to 15, like the light a torch or lamp gives in the world. It shows in that light or in the block light around it, whichever is brighter; daylight is as around it. At 15 it is fully lit even in the dark, and has no shading: every face is equally bright, as the glowing parts of TaCZ's guns are. 0 follows the light around it |

- The texture is laid on each face from the model's origin outward, and repeats. Two cubes side by side, with faces in the same plane, show one surface without a seam. The top of the texture is toward the top of the gun.
- Transparent pixels of the texture leave holes in the shape.
- A cube can be turned: give it a **Pivot Point** and a **Rotation**. The group itself cannot be turned, and a group cannot hold another group.
- When TaCZ does not draw the part the shape is in, the shape is not drawn either. A shape in the standard magazine is gone while an extended magazine is fitted. A shape in a cartridge's folder shows only while the gun is loaded, and the chat says so in yellow.
- The mod writes the groups to `shapes.geo.json` in the finish folder each time the model is saved, and deletes the file when there are none. Do not edit it. It goes to a server with the rest of the finish folder.
- `shapes` names up to 4 groups. A group holds 1 to 16 cubes, and all of them together 32. A group in the model that `shapes` does not name is not drawn, and nothing in it is checked: the chat says so in yellow, and the finish loads all the same.
- A group's name is lower case. A group called `Shape_xp` is taken for a part of the gun, and the chat says so in yellow.
- When the groups that `shapes` names cannot be read, or a picture they take cannot, the chat says why in red and the painting is shown without the shapes, with everything else in the finish. A server leaves such a finish out.
- The faces of all shapes are cut where the texture's frames end, and together they are drawn in at most 4,096 pieces. A large shape with a small `scale` comes to many, and the chat says in red which shape is not drawn. Make `scale` larger, or the cubes smaller.
- Frame pictures of shapes count toward the same 65,536 pixels as those of `tiles`.
- Only painted finishes can use `shapes`.

**Who sees them.** As with glass and items inside, only the player holding the gun sees the shapes, in first person, in the inspection, and in the reveal on TaCZ 1.2.0. They are not on the far model. Where glass is drawn solid (see step 1), a shape behind it is out of sight; this is why the glass is painted in the liquid's colour. Under a shader pack, `light` does not make a shape glow or light up its surroundings.

### What other players see

TaCZ has two models for each gun, a full one and a simple one. TaCZ calls the simple one the LOD model, and this guide calls it the **far model**. With TaCZ's default settings the full model is only used in your own first-person view. Almost everywhere else it is the far model, however close: guns in other players' hands, third person, item frames, TaCZ's gun pegboards and display cases, guns lying on the ground. The exceptions are the reveal and the screen where you pick from a case, which draw the full model on TaCZ 1.2.0.

The picture shows one gun twice. On the left is the far model, which is what other players see. On the right is the full model.

![What others see and what you see](media/guide/others-see.png)

| | You, in first person | Other players (default settings) |
|---|---|---|
| The painting, its wear and its second layer | Shown | Shown, carried over to the far model |
| Normal brightness (`"lit"`) | Shown | Shown |
| Glass | Shown | Drawn solid |
| Hidden parts | Hidden | Drawn as usual where the far model has them. It has no cartridges |
| Items inside | Shown | Not there |
| `anim` effects | Shown | Not there |
| Inspection animation | Shown | Not there |
| Textures laid on parts (`tiles`) | Shown, moving | The first frame, carried over. None on a far model you painted yourself |
| Shapes (`shapes`) | Shown | Not there |

- A player who raises `GunLodRenderDistance` in `config/tacz-client.toml` (0 by default) sees the full model within that many blocks, with everything in the table except the inspection animation. On guns in other players' and mobs' hands, though, what moves (`anim` effects, moving `tiles`) stands still: it moves on your own guns, in the reveal, in item frames and on the ground. A gun in someone else's hand with the same finish as one moving there moves along with it.
- With a shader pack on, items inside are still drawn, and glass is drawn as without one. Under a pack that draws glass opaque, or for a player who turned see-through glass off, an item behind glass is out of sight.
- In the reveal and in the screen where you pick from a case, TaCZ 1.2.0 draws the full model and TaCZ 1.1.6 to 1.1.8 draw the far model.
- The far model is a separate, simpler model. It often has parts the full model lacks (the stock on the left in the picture). It only ever has the standard magazine, and it has no cartridges. What you paint on an extended magazine does not reach it: its magazine follows the standard one.

**Where the far model's paint comes from.** If you do not paint it, the mod carries the painting over from the gun by position. The result is close, but the two models are shaped differently and it can look rough. The far model's texture is also coarser, so detail finer than its pixels is lost. A detail that fine, a small lamp for example, reaches other players only if you paint the far model yourself:

1. In Blockbench, open `models/far.geo.json` from the work folder (the same folder as `gun.geo.json`). It opens in a tab of its own, with `far.png` as its texture.
2. Paint it as you painted the gun. Ctrl+S. The far model is usually a single part, `lod`, so the Outliner cannot pick out a piece of it for the Paint Bucket. Set **Fill Mode** to **Element** and the bucket fills the one cube you click. `far.png` starts as the far model's own texture, and what the mod would carry over does not show on it. To find the cubes that stand for a part, turn the model and compare it with the gun in the other tab. The far model is cruder and need not match the gun cube for cube. It can have a whole part where the gun has only a piece of it under that name. Paint the cubes that stand where your painted part is, by eye.
3. In the game, put the gun in an item frame or switch to third person to look at it. While the painting is open, every gun of this kind shows it in your own game, the one in the frame too.

- Once the far model has any paint of its own, it shows only that. Nothing is carried over from the gun any more, and what you left unpainted has the gun's original look. So **paint all of it or none of it**: whatever you painted on the gun has to be painted here too.
- `far.png` can be enlarged in the same way as the gun's texture. It can be 2 or 4 times its own original size, whatever the gun's texture is. See [Finer detail](#finer-detail). How large one of its pixels is on the gun differs from gun to gun, so judge the result in an item frame.
- Where its paint comes off is marked on `textures/entity/far_wear.png`, in the same way as `wear.png`: drag it onto this tab, choose **Import Texture**, click it, paint grey. With no marks of its own it wears by the marks on the gun.
- What shows there is painted on `textures/entity/far_under.png`, in the same way as [`under.png`](#a-second-layer-under-the-paint). While `far_wear.png` has no marks, you can leave it out: the gun's second layer is carried over with the gun's marks. Once `far_wear.png` has marks, nothing is carried over, and without a `far_under.png` the far model's own surface shows. A yellow line reminds you.
- If the finish uses `lit.png`, a far model you painted yourself does not get brighter with it. Paint `far.png` at the brightness it should normally have.
- A painted far model alone is not a finish. The gun itself has to have paint or glass.
- A gun without a far model has none of these files in its work folder.
- `far.png` is drawn only on a far model laid out as the one you painted it on. Where a resource pack or gun pack lays the far model out otherwise, or another TaCZ release changed it, the painting is carried over to it as though there were no `far.png`, and the log says so once. When `/taczpaint open` finds the far model laid out otherwise, it says so in yellow and leaves the far model out of the work folder; `far.png`, `far_wear.png` and `far_under.png` in the finish folder stay as they are. Whenever the work folder has no far model, saving leaves those three files alone.

### Finer detail

One pixel of the texture is fairly large on the gun. For finer detail, enlarge the texture to 2 or 4 times its size:

1. Right-click `gun.png` in the Textures panel and choose **Resize Texture...**.
2. Set **Mode** to **Scale**. It has to be this one. A texture enlarged with **Crop/Expand** cannot be read by the game.
3. Change both numbers to 2 or 4 times what they were, and click **Confirm**. Then press Ctrl+S.

![Resize Texture](media/guide/blockbench-resize.png)

- The longer side can be 1024 at most. A gun whose texture is 512 can only be doubled, and one at 256 can go to 4 times. Each gun's size is under [Gun ids](#gun-ids).
- Enlarging keeps what is already painted, so it can be done at any time.
- `wear.png`, `under.png` and `glass.png` do not have to follow. Each can be 1, 2 or 4 times the original size on its own. `lit.png` has to match the painting. All of these pictures cover the same texture, so one pixel of a `wear.png` left at the original size covers a block of 2 by 2 pixels on a painting enlarged to twice the size. For marks as fine as the painting, enlarge `wear.png` the same way.
- The marks pictures of `tiles` ([Step 9](#step-9-textures-laid-on-parts)) can stay as they are, as long as each is still the same size as the painting, or half or a quarter of it. A frame picture without `scale` goes pixel for pixel with the painting, so after enlarging it is smaller on the gun. Write a `scale` to keep its size.
- After enlarging, the pixel counts above the hotbar are counted at the new size.
- The gun's painting can be 1 MB at most once compressed, with its marks, its second layer and the marks of `tiles` counted in. The far model's painting has 1 MB of its own. What is larger cannot be sent to players, and the game tells you so. Large areas of noise or fine gradients on a big texture are what push it over. Use flatter colours or go down a size.

### The picture a finish is shown by

On the reel of the reveal and in the ten cells of a case, each finish is shown by a small square picture. A pattern finish shows its pattern. A painted finish has the gun itself drawn in the cell. To choose the picture yourself, put an `icon.png` or an `icon.gif` in the finish's folder, `config/taczspray/finishes/<name>/`. Both kinds of finish can have one, and any image editor that saves PNG or GIF will do.

- A square, 16 to 64 pixels on a side, scaled up pixel for pixel. Transparent pixels show the cell's dark background.
- A cell in a case is 40 across and a cell on the reel is 60, so a picture 20 across scales evenly in both. A strip along the bottom of the cell (4 of the 40, 5 of the 60) is covered by the grade's colour. The finish you get is then shown once more, larger.
- A GIF loops. It can have 32 frames at most, and frames times side times side can be 65,536 at most: 16 frames at 64 pixels, the full 32 at 45 pixels and under. Each frame stays at least 0.04 seconds, and a frame with no time set stays 0.1 seconds.
- Use one of the two. With both in the folder, a picture that breaks these rules, or a file over 1 MB, the whole finish is not loaded.
- Saving the picture changes nothing in the game by itself. Run `/reload`, then spray a can to see it in the reveal. While a painting is open, a picture that breaks these rules gets a red line in the chat that starts `icon:`.

### Putting it on a server

- In single player the finish folder is already in the right place. After `/reload`, or the next time the world is opened, the finish comes out of spray cans like any other. If `[plain_can] series` in `settings.toml` names a series, plain cans give only what that series lists, so add `custom_my_ak` to it.
- For a server, copy the **finish folder** `config/taczspray/finishes/my_ak/` (not the work folder) into the server's `config/taczspray/finishes/` and run `/reload`. Players need the mod and none of these files. The server sends the pictures to their clients, `lit.png`, the icon and the pictures `tiles` and `shapes` name included, and the shapes from `shapes.geo.json`. The server's `config/taczspray/` appears once the mod is installed there and the server has been started.
- A finish with `"plain_cans": false` reaches players through `/taczspray give <players> look custom_my_ak` or through a series. Both are in the [configuration guide](server-owners.md).
- The pictures are sent in batches. On a server with many large painted finishes, the last ones show up a few seconds after a player joins.
- When a finish uses another mod's item and the server does not have that item, the server only notes it in its log and loads the finish anyway. Players whose client has the item see it, and the others see the finish without it.

Limits:

- 64 custom finishes at most, pattern and painted finishes counted together.
- A picture file over 4 MB is not read. Once compressed, the gun's picture and the far model's picture can each be 1 MB at most, and the pictures of all painted finishes and all icons together 8 MB. The marks of `tiles` are part of the gun's picture, and the frame pictures of `tiles` and `shapes` count toward the 8 MB.
- A painted finish belongs to one gun, laid out as it was where you painted it: which pixel of the texture lands where on the model. TaCZ releases sometimes rearrange a gun's texture, and so can a resource pack or gun pack that changes the gun's model. A server leaves the finish out on a TaCZ release where the gun is laid out differently, and the log says so. A player's game does not draw it on a gun laid out differently from the one it was painted on, and its log says so; that player sees the gun's own texture. Paint on the TaCZ release the server runs. Guns are laid out the same in 1.2.0-hotfix and 1.2.0-hotfix2.
- A finish painted on a gun whose model a pack of yours has changed is painted for that model: the workbench says so in yellow when you start. It shows only for players whose gun is laid out the same way, such as players with the same pack. Players without the pack see the gun's own texture, not your painting in the wrong places. If only the far model is changed, they see the painting up close and the far model takes its colours from it.
- A finish painted with such a pack in version 1.3 or earlier of this mod does not say which model it was painted on, and is drawn only where the gun is laid out as TaCZ's own gun pack lays it out: not for players with the pack. Start it again with `/taczpaint new`, under another name, on this version to have it shown there.

## Part 3: when something does not work

First, where the game tells you:

| When | Where to look |
|---|---|
| While a painting is open (`/taczpaint`) | The line above the hotbar counts what the last save painted. In the chat, red text is a problem, and what follows its first colon is the reason. Yellow text is something in the file that does nothing as it is written. The grey line that starts `Read finish.json:` is what the file was read as. Problems with the items, `lit.png` and the icon are listed together, at most five lines of each colour. A mistake in a field of `finish.json` stops the reading there, so putting it right can bring up the next |
| After `/reload` or a start | `logs/latest.log` in the game folder, or the server's log on a server. Search for the finish's folder name or for `Custom finish` |

When all is well the log has a line like `3 custom finishes loaded: [custom_my_ak, custom_my_copper, ...]`, listing the finishes that loaded, and after it one line for each saying what it was read as, like `Custom finish custom_my_ak: grade 5, wear 0 to 1. ...`. A finish that was refused has a line `Custom finish <folder> left out: <reason>`. The common reasons:

| What the log or the chat says | What it means | What to do |
|---|---|---|
| `there is no finish.json in the folder` | The folder has no `finish.json` | Add one |
| `finish.json is not valid JSON: a comma, quote or bracket is missing, extra or typed full-width. Unterminated object at line 4 column 4 path $.name` | A comma is missing, or a comma, quote or bracket was typed full-width, as a Chinese or Japanese keyboard does. `line` is the line number, usually the line **after** the mistake. The name after `path` is the entry just before it (here the comma after `name` is missing) | Check it against the [three rules](#three-rules-for-finishjson) |
| The same, ending `Expected name at line 4 column 2 path $.grade` | There is a comma after the last entry (here on the `grade` line) | Take the comma out |
| `a value in finish.json is the wrong kind, such as text where a number goes or one value where a list in [ ] goes` | A number is in quotes, or a field that takes a list has a single value, or the other way round. The words in brackets at the end are the parser's and often quote the value | Find that value and compare its field with [the table of fields](#every-field-of-a-painted-finishs-finishjson) |
| `finish.json is not saved as UTF-8` | The file was saved in another encoding | Save it again as UTF-8 |
| `"..." is not a field this version of the mod reads` (a warning, and the finish still loads) | The field's name is misspelt, or it is in the wrong pair of brackets. When a known field is close the line adds `The closest name is ...` | Correct the name, or move the field where the line says |
| `"v" must be 1`, `no "grade" (1 to 5)` | A required entry is missing | Add `"v": 1` and a `"grade"` |
| `no pattern.png (a pattern) and no paint.png (a painted finish)` | The folder has no picture | A pattern finish needs a `pattern.png`. A painted finish has a `paint.png`, which the mod writes |
| `"metal" in "material" is true or false, not "gold"`, and the same for `"plain_cans"` and `"interpolate"` | The entry has a word such as the name of a metal, or a number | Write `true` or `false`, without quotes |
| `under.png has no see-through pixels: it is to hold only the second layer ...` | The gun's whole texture was saved as the finish folder's `under.png` | Paint it on `under.png` in the work folder, as in [A second layer under the paint](#a-second-layer-under-the-paint). The mod writes the one in the finish folder |
| `under.png: 40 pixels painted, and none of it shows ...` (yellow) | The second layer is painted where the paint never comes off, or on glass | Mark those places on `wear.png` |
| `under.png: 40 pixels painted, and nothing is painted on gun.png ...` (yellow) | `under.png` and an unpainted `gun.png` look the same, and the wrong one was painted | Undo it there, and paint on `gun.png` first |
| `under.png: the one in the finish's folder was put there by hand and could not be taken into the painting ...` | The `under.png` you put in the finish folder cannot be read back from the gun's texture. The rest of the line says why | Move it out of the folder, run `/taczpaint open` again, and paint the second layer in the work folder |
| `under.png: the one in the finish's folder was not written from here, and is not the one painted here ...` | The finish folder holds an `under.png` that did not come from the work folder, and a second layer is painted in the work folder too | To keep the one in the work folder, move the other out of the finish folder and save again. To keep the other, delete `textures/entity/under.png` from the work folder and run `/taczpaint open` again |
| `under.png: 40 of the 42 pixels that show are the paint's own colour ...` (yellow) | The second layer has the colour of the paint over it | Paint it in a colour that is easy to tell from the paint |
| `under.png: the one in the finish's folder is left as it is, and a server reads it ...` (yellow) | `under.png` in the work folder is gone, or does not read (a red line says why), so the last one written stays in the finish folder | Put `under.png` right in the work folder and save. Or delete it there and run `/taczpaint open` again: it is made anew from the one in the finish folder |
| `far_under.png: 40 pixels painted, and nothing is painted on far.png ...` (yellow) | The far model has a second layer and no painting of its own | Paint `far.png`, or leave `far_under.png` unpainted: the gun's second layer is then carried over with the painting |
| `far_under.png: nothing is painted on it, and far_wear.png marks where ...` (yellow) | The far model has marks of its own and no second layer, and the gun has one | Paint `far_under.png`, or take the marks off `far_wear.png` |
| `the folder's name: lower-case letters, digits and _ only, at most 40` | The folder's name breaks the rule | Rename it |
| `"cover" is for a pattern (pattern.png) ...` | A painted finish has a field that belongs to pattern finishes | Take the entry out |
| `"lit" needs the picture lit.png, and this finish has none, or none with a pixel on the paint` | The finish has `"lit"`, or its inspection animation uses `lit`, and there is no `lit.png`, or nothing in it is on a painted pixel | Make `lit.png` as in [Step 7](#step-7-parts-that-light-up), or take `lit` out |
| `there is no lava.png in the finish's folder, which "tiles" names as a picture of marks` (or `as a picture of frames`) | A picture `tiles` names is not in the finish folder | Check the name, and that the picture is in the finish folder, not the work folder. See [Step 9](#step-9-textures-laid-on-parts) |
| `tiles: debris.png and lava.png both mark 12 pixels, the first at x 40, y 18 of lava.png: a pixel takes one tile` | Two marks pictures mark the same pixels | Paint those pixels black on one of the two |
| `"scale" 0.5 of the tile lava.png marks would make one of the texture's pixels a part of one of paint.png's ...` | The scale would split a pixel of `paint.png` | Use one of the values the line ends with, or enlarge the painting ([Finer detail](#finer-detail)) |
| `"animation" holds another "animation" ...` | The whole `.mcmeta` was pasted into `animation` | Keep only what is inside its `"animation"` |
| `... a frame is a square as wide as the picture, frames one under another, so its height is a whole number of times 16` | The frame picture's height is not a whole number of frames | Make the picture's height a whole number of times its width, or give `width` and `height` in `animation` |
| `"tiles" is for a finish painted for one gun (paint.png) ...` | A pattern finish has `tiles` | Take it out. Only painted finishes can use it |
| `"shapes": shape_xp is not a group in the model (shapes.geo.json has ...)` | `shapes` names a group the model does not have. The line offers the name you probably meant | Check the name, or make the group in Blockbench as in [Step 10](#step-10-shapes-added-to-the-gun) and save the model |
| `shapes.geo.json: the model has the group shape_xp, and "shapes" in finish.json does not list it, so it is not drawn` (yellow) | The group is in the model and `shapes` does not name it | Add it to `shapes`, or delete the group |
| `Shape not drawn: shape_xp is inside Magg, and this gun has no part called Magg ...` | The group is in a folder the gun does not have | Drag the group into the folder of the part it goes with, in the Outliner |
| `the group shape_in is inside shape_xp: a shape's group holds cubes only ...` | A group is inside a shape's group | Take it out, in the Outliner |
| `the group shape_xp is turned itself ...` | The group has a Rotation | Set the group's Rotation to 0 0 0 and turn its cubes instead |
| `the group shape_xp has 0 cubes; a shape has 1 to 16` | The group is empty, or has too many cubes | Add a cube, or split it into two shapes |
| `the group shape_xp is not inside any part of the gun ...` | The group is at the top of the Outliner | Drag it into the folder of the part it goes with |
| `Shape not drawn: shape_xp: cut where the frames of ... end, ... its faces come to ... pieces ...` | The cubes are large and the texture's pixels small, so the shapes' faces together would be cut into more than 4,096 pieces | Make `scale` larger, or the cubes smaller |
| `models/gun.geo.json: the group Shape_xp is no shape ...` (yellow) | A group's name starts with `Shape_` or `SHAPE_` | Rename it with a lower-case `shape_` |
| `... ; the shapes are not drawn, the rest of the finish is` | The groups `shapes` names, or a picture they take, could not be read. The part before it says why | Put that right and save. A server would leave the finish out |
| `lava.png: 5 pixels it marks are on no paint, and show nothing` (yellow) | The marks reach places with no paint, or parts that are not drawn | Paint those places on the gun, or take the marks off |
| `finish.json: this game could not take minecraft:block/lava from its resources ...` (yellow) | Your game cannot read that texture. The name is wrong, its mod is not installed, or the texture is too large | Check the name as under [The texture's name](#the-textures-name) |
| `is not on [tacz:awp]: no finish of ours is on those guns` | That id in `guns` is not a gun finishes can be made for. If every id is wrong, a second line follows: `left out: it is on no gun` | Check it against [Gun ids](#gun-ids). The AWM is `tacz:ai_awp`, for example |
| `No finish called "..."` | The pattern name is wrong, or the finish was not loaded | The pattern name is `custom_` plus the folder's name. When you gave the folder's name alone, the message adds `(tip: the custom finish is named custom_...)`. Otherwise check the log |
| `This gun has no ... finish` | The finish loaded but does not go on the gun in your hand | A painted finish only goes on the gun it was painted on. For a pattern finish, check `guns` |
| While painting: `The texture was made larger without being scaled...` | Resize Texture was not set to Scale | Undo and do it again. See [Finer detail](#finer-detail) |
| While painting: `This gun's texture is currently ...` | A resource pack has replaced this gun's texture | Turn that resource pack off to paint |
| `paint.png was painted for tacz:ak47 as TaCZ 1.1.7, 1.1.8 lays its texture out (ak47_full_117); TaCZ 1.2.0 lays it out differently (ak47_full_12) ...` | The finish was painted on another TaCZ release, which lays this gun's texture out otherwise | Paint it again on this release |
| `... is drawn with the gun's own texture: the gun packs here lay out the texture of ... otherwise than the gun it was painted on ...` (in a player's log) | In this player's game a resource pack or gun pack changes the gun's model, or TaCZ's own gun pack in `tacz/` was left from another TaCZ release | If no pack changes the gun: close the game, delete `tacz/tacz_default_gun` and start the game again, and TaCZ unpacks it afresh. It does so only while `DefaultPackDebug` in TaCZ's `tacz-pre.toml` is off, as it is unless you turned it on. That file is in `tacz/` on Forge and in `config/` on NeoForge |
| `... it was painted on a model a resource pack or gun pack changed ...` (in a player's log) | The finish was painted with a pack that changes the gun's model, and this player does not have that pack, or the pack has changed the model since | Install the pack. If the pack changed the model since, paint the finish again |
| `Custom finish ...: TaCZ ... lays out the far model's texture of ... otherwise than the TaCZ release it was painted for ...` (in a player's log) | The finish was painted on another TaCZ release, whose far model of this gun is laid out otherwise: `far.png` is not drawn, and the painting is carried over to the far model | Paint the far model again on this release, or take `far.png` out |
| `Custom finish ...: the gun packs here lay out the far model's texture of ... otherwise ...` (in a player's log) | The same causes as for `... is drawn with the gun's own texture ...` and `... it was painted on a model ...` above, for the far model only: `far.png` is not drawn, and the painting is carried over to the far model | As in those two rows |
| `... the picture is ...x... and the texture here is ...x..., which it was not painted for ...` (in a player's log) | `paper` in `finish.json` was changed by hand, and no longer belongs to the picture | Put back the `paper` the mod wrote, or take it out |
| While painting: `"..." was painted on ... laid out otherwise than here` | The painting was started with a pack that changes the gun's model and that pack is off now; or it was started without and such a pack is on now; or the pack has changed the model since; or TaCZ's own gun pack in `tacz/` is another release's | Turn on the pack it was painted with, or turn off the one it was painted without. If the pack changed the model since, start the painting again under another name. Otherwise have TaCZ unpack its gun pack afresh as above. A painting started with such a pack in version 1.3 or earlier cannot be opened with the pack on: start it again |
| While painting (yellow): `The gun packs here lay out the texture of ..., or of its far model, differently from TaCZ's own gun pack` | A pack of yours changes this gun's model. You can paint, but the finish is for that model | Nothing, if that is what you want. Otherwise as above |
| While painting (yellow): `The gun packs here lay out the texture of the far model of ...` | The painting is opened again where the far model is laid out otherwise than it was painted on. It is left out of the work folder, and `far.png` in the finish folder is kept | As for `"..." was painted on ... laid out otherwise than here` above |
| While painting (yellow): `This version of TaCZ lays out the texture of the far model of ...` | The painting is opened on another TaCZ release, whose far model of this gun is laid out otherwise. It is left out of the work folder, and `far.png` in the finish folder is kept | To paint the far model for this release, start a new painting on it |
| While painting: `finish.json has a mistake, so the painting is shown without it: ...` | `finish.json` has a mistake, given after the colon | Fix it and save. The message goes away |

A few things that are not errors:

- You painted and nothing changes, or the line reads `Nothing has been painted yet`. A colour identical to the gun's own colour at that place does not count as paint. Use another colour.
- A plain spray can never gives your finish. A grade 5 finish is meant to be that rare. Get it with `/taczspray give @s look custom_<name>`, or lower its `grade`.
- Glass and items do not show in an item frame or in someone else's hand. See [What other players see](#what-other-players-see).
- Lava or frames laid on a part do not move in an item frame or in someone else's hand. See [Good to know](#good-to-know).
- A field does nothing. The mod skips fields it does not know and names each one. In the chat it is a yellow line, which comes once, together with the grey line or with the red line of a file that was refused. Press T to scroll back. In the log, search for the folder's name followed by `: finish.json:`. A field whose name starts with `_` is skipped without a word.

### You see the finish and another player does not

Go through these in order:

1. Close the painting with `/taczpaint stop`. An open painting is drawn in the painter's own game only.
2. The finish folder has to be in the server's `config/taczspray/finishes/`, and `/reload` has to have been run there. With a single-player world opened to LAN, the server is the computer of the player who opened it.
3. Search the server's log for the folder's name. `left out` means the server refused the finish, and the reason follows.
4. The gun has to have been sprayed with a can from the server, after step 2.
5. Both players need the same TaCZ release and the same gun packs. Where a gun is laid out differently, its finish is not drawn, and that player's log says so.
6. In the other player's own [`client.toml`](server-owners.md#player-settings-clienttoml), `painted_held_guns` and `painted_display_guns` limit how many guns show their finishes, and `generate_regions = false` can keep finishes from showing.
7. Glass, items in the gun, shapes and `anim` effects are not shown to others with TaCZ's default settings. See [What other players see](#what-other-players-see).

## Part 4: reference

### The `/taczpaint` commands

| Command | What it does |
|---|---|
| `/taczpaint new <name>` | Starts a painting for the gun in your hand |
| `/taczpaint open <name>` | Goes on with a painting |
| `/taczpaint wear <0 to 1>` | Shows the open painting at that much wear |
| `/taczpaint peel` | Hides all the paint that can come off, to show the second layer |
| `/taczpaint stop` | Closes the painting |

### Every field of a painted finish's `finish.json`

| Field | If left out | Meaning |
|---|---|---|
| `v` | (required) | Always `1` |
| `name`, `grade`, `wear`, `anim`, `material`, `plain_cans` | | As for a [pattern finish](#every-field-of-finishjson). `anim` cannot use `flow` |
| `gun`, `layout` | (filled in by the mod) | The gun the picture was painted for and the way its texture is laid out. Do not change them |
| `paper` | (filled in by the mod) | How the gun's texture (`near`) and its far model's (`far`) were laid out on the model it was painted on, each 64 hexadecimal digits. Without it a finish is drawn only where the gun is laid out as TaCZ's own gun pack lays it out. Do not change it |
| `inside` | none | The items inside the gun, one or a list of up to 4. See [An item inside the gun](#an-item-inside-the-gun) |
| `lit` | `0` | How much of `lit.png` shows normally, 0 to 1. See [Step 7](#step-7-parts-that-light-up) |
| `on_inspect` | none | The inspection animation. See [Step 8](#step-8-an-animation-for-the-inspection) |
| `tiles` | none | Textures laid on parts, a list of up to 4. See [Step 9](#step-9-textures-laid-on-parts) |
| `shapes` | none | Shapes added to the gun, by the name of their group, up to 4. See [Step 10](#step-10-shapes-added-to-the-gun) |

The fields of each item in `inside`:

| Field | If left out | Range |
|---|---|---|
| `item` | (required) | An item id |
| `at` | (required) | `[x, y, z]`, each from -128 to 128 |
| `size` | `1.5` | 0.25 to 16 |
| `turn`, `tilt`, `roll` | `0` | -360 to 360 |
| `spin` | `0` (no turning) | 0.5 to 3600, or negative |
| `bob` | none | `[distance, seconds]`: distance 4 at most, seconds 0.5 to 3600 |
| `sway` | none | `[degrees, seconds]`: degrees 45 at most, seconds 0.5 to 3600, or negative |
| `bone` | moves with the whole gun | The name of a folder in the Outliner |
| `seated` | none | `{"bone": ..., "twist": ...}` with `twist` from -180 to 180. See [An item in place of a cartridge](#an-item-in-place-of-a-cartridge) |

The fields of each item in `tiles`:

| Field | If left out | Range |
|---|---|---|
| `marks` | (required) | The marks picture's file name in the finish folder, such as `"lava.png"` |
| `texture` | (required) | A texture of the game's, `"minecraft:block/lava_still"`, or a frame picture's file name in the finish folder, `"display.png"` |
| `animation` | one still frame | Frame pictures only. As in a `.mcmeta`: `frametime` 1 to 600, `interpolate`, `frames` (128 at most), `width` and `height` 1 to 64. See [Frames of your own](#frames-of-your-own) |
| `colours` | the texture's own | 2 to 16 colours, `"#RRGGBB"`, dark to light |
| `scale` | `2` for a texture of the game's, one pixel of `paint.png` for a frame picture | 0.25, 0.5, 1, 2, 3 or 4. See [A texture that does not move](#a-texture-that-does-not-move) |

The limits of `tiles`: 4 items per finish. A frame 1 to 64 pixels a side, 64 frames per picture, 65,536 pixels for all the frame pictures of a finish together, and 1 MB per file.

The fields of each item in `shapes` are in the table of [Step 10](#step-10-shapes-added-to-the-gun). The limits of `shapes`: 4 shapes per finish, 1 to 16 cubes in each and 32 in all. Each number of a cube within 128 of the model's origin, each side 0.01 to 64 with Inflate taken in, Inflate within 4, Rotation within 360. `shapes.geo.json` 64 KB at most. The frame pictures of `shapes` and `tiles` share the 65,536 pixels.

### The painted finishes that come with the mod

The mod has fourteen painted finishes of its own. Look at them in the game to see what these features look like (`/taczspray give @s look amethyst`):

| Pattern name | Gun | What it uses |
|---|---|---|
| `amethyst` (Amethyst) | AK (`tacz:ak47`) | A glass handguard, a hidden stretch of barrel, a floating shard that spins during the inspection, a second layer (paler crystal) |
| `diamond` (Diamond) | M4A1 (`tacz:m4a1`) | Paint and wear marks only |
| `emerald` (Emerald) | AWM (`tacz:ai_awp`) | Items in place of cartridges, `seated` |
| `gilded` (Gilded Blackstone) | Desert Eagle (`tacz:deagle`, called Deagle 50 in TaCZ) | An item in place of a cartridge, a second layer (gold under the blackstone) |
| `redstone` (Redstone) | Vector (`tacz:vector45`) | Lamps that are lit, and go out for a moment during the inspection |
| `ancient_debris` (Ancient Debris) | RPG-7 (`tacz:rpg7`) | Two `tiles`: the ancient debris block's texture over the tube, and lava from the game in a ring |
| `lapis_lazuli` (Lapis Lazuli) | P90 (`tacz:p90`) | A glass magazine, a `shapes` box in it, and frames drawn for the finish (`tiles`) as a glowing experience liquid that flows |
| `quartz` (Quartz) | M107 (`tacz:m107`) | Two items, one on each side of the magazine, on the bone all its magazines share |
| `copper` (Copper) | M870 (`tacz:m870`) | A second layer: new copper under the weathered |
| `creme_caramel` (Crème Caramel) | AA12 (`tacz:aa12`) | Two `shapes`, a cherry and its stem, with pictures of their own, and a second layer |
| `sweet_berries` (Sweet Berries) | DB-2 Durin (`tacz:db_short`) | Shells painted as berries, which show on a reload, and a second layer |
| `mint_chocolate` (Mint Chocolate) | UMP45 (`tacz:ump45`) | A see-through receiver, a list of three items in it that turn during the inspection, and a second layer |
| `honey` (Honey) | M249 (`tacz:m249`) | A glass ammo box, a `shapes` box in it with the game's honey block texture, and a second layer |
| `blueberry_cheesecake` (Blueberry Cheesecake) | M1911 (`tacz:m1911`) | Paint, wear marks and a second layer |

### Gun ids

These are the ids to write in `guns` and `gun`, and the guns `/taczpaint` can paint. "Texture" is the side of the gun's whole texture, which decides how far it can be enlarged. "Inspection" is the length of the inspection animation in seconds, with the standard magazine and rounds in the gun. The numbers are from the gun pack of TaCZ 1.2.0. Older versions of TaCZ have fewer of these guns, 42 on TaCZ 1.1.6, 47 on 1.1.7 and 54 on 1.1.8, and a gun a version does not have takes no finishes there. The M4A1's texture is 512 on TaCZ 1.1.6 to 1.1.8.

| Gun (its name in TaCZ) | Id | Texture | Inspection (seconds) |
|---|---|---|---|
| AA12 Shotgun | `tacz:aa12` | 512 | 5.5 |
| Accuracy International AWM | `tacz:ai_awp` | 256 | 12.8 |
| AK-12 Assault Rifle | `tacz:ak12` | 512 | 10.3 |
| AKM | `tacz:ak47` | 256 | 7.7 |
| AK-74M | `tacz:ak74m` | 256 | 9.7 |
| AUG | `tacz:aug` | 256 | 5.1 |
| B93R | `tacz:b93r` | 512 | 8.4 |
| CZ 75 | `tacz:cz75` | 256 | 6.7 |
| DB-4 Ursus | `tacz:db_long` | 256 | 7.9 |
| DB-2 Durin | `tacz:db_short` | 256 | 7.9 |
| Deagle 50 | `tacz:deagle` | 512 | 9.0 |
| Golden Deagle 357 | `tacz:deagle_golden` | 512 | 9.0 |
| FN EVOLYS Machine Gun | `tacz:fn_evolys` | 512 | 7.8 |
| FN FAL Battle Rifle | `tacz:fn_fal` | 512 | 8.1 |
| G36K | `tacz:g36k` | 512 | 5.9 |
| Glock 17 | `tacz:glock_17` | 1024 | 11.2 |
| H.C.A.R "Heavy Counter-Assault Rifle" | `tacz:hcar` | 512 | 7.3 |
| HK-416A5 | `tacz:hk416d` | 512 | 7.9 |
| HK G3 Battle rifle | `tacz:hk_g3` | 512 | 6.8 |
| MK23 Offensive Pistol | `tacz:hk_mk23` | 1024 | 5.7 |
| HK-MP5A5 | `tacz:hk_mp5a5` | 512 | 7.0 |
| MP7A1 PDW | `tacz:hk_mp7a1` | 512 | 5.1 |
| HM50B .50 Cal Antimaterial | `tacz:hm50b` | 512 | 6.4 |
| Mauser Kar98k Rifle | `tacz:kar98` | 256 | 7.6 |
| .30-06 Lonetrail Hand Cannon | `tacz:lonetrail` | 512 | 13.8 |
| M1014 Battle Shotgun | `tacz:m1014` | 256 | 10.3 |
| M107 Sniper Rifle | `tacz:m107` | 512 | 6.3 |
| M16A1 Service Rifle | `tacz:m16a1` | 256 | 6.2 |
| M16A4 Service Rifle | `tacz:m16a4` | 512 | 6.2 |
| Winchester 1866 Rifle | `tacz:m1866` | 256 | 6.3 |
| M1897 “Trench Gun” | `tacz:m1897` | 256 | 10.8 |
| M1911 | `tacz:m1911` | 512 | 4.5 |
| M249 Machine Gun | `tacz:m249` | 256 | 9.1 |
| M320 Grenade Launcher | `tacz:m320` | 256 | 5.9 |
| M4A1 Carbine | `tacz:m4a1` | 256 | 8.9 |
| M700 Sniper Rifle | `tacz:m700` | 256 | 5.7 |
| M870 | `tacz:m870` | 256 | 11.5 |
| M95 .50 Cal Antimaterial | `tacz:m95` | 512 | 7.2 |
| M9A4 | `tacz:m9a4` | 256 | 8.4 |
| MCX Spear LT | `tacz:mcx_spear_lt` | 256 | 4.3 |
| M134 Minigun | `tacz:minigun` | 512 | 13.8 |
| MK14 EBR | `tacz:mk14` | 512 | 7.3 |
| MK18 MOD 1 | `tacz:mk18` | 512 | 8.9 |
| MRAD Sniper Rifle | `tacz:mrad` | 512 | 7.0 |
| P320 | `tacz:p320` | 512 | 6.0 |
| P90 PDW | `tacz:p90` | 256 | 7.7 |
| PKM GPMG | `tacz:pkm` | 512 | 8.1 |
| QBZ-191 Assault Rifle | `tacz:qbz_191` | 512 | 11.3 |
| QBZ-95 "Longbow" | `tacz:qbz_95` | 512 | 9.3 |
| QR-24 "Prototype" Assault Rifle | `tacz:qr_24` | 512 | 7.0 |
| .357 Rhino Revolver | `tacz:rhino357` | 512 | 13.5 |
| RPG-7 | `tacz:rpg7` | 256 | 5.9 |
| RPK | `tacz:rpk` | 512 | 8.5 |
| SCAR-H Battle Rifle | `tacz:scar_h` | 256 | 6.7 |
| SCAR-L Assault Rifle | `tacz:scar_l` | 512 | 6.7 |
| SCAR-MK20 DMR | `tacz:scar_mk20` | 512 | 6.7 |
| Sks Tactical Rifle | `tacz:sks_tactical` | 512 | 5.9 |
| SPAS-12 Multi-purpose Shotgun | `tacz:spas_12` | 256 | 9.5 |
| SPR-15 HB "Sagittarius" | `tacz:spr15hb` | 512 | 7.6 |
| Springfield 1873 Trapdoor Rifle | `tacz:springfield1873` | 256 | 11.3 |
| SVD | `tacz:svd` | 256 | 6.7 |
| Taurus "Raging Hunter" Hand Cannon | `tacz:taurus500` | 512 | 9.5 |
| .22 Modle 943 Revolver | `tacz:taurus943` | 512 | 8.1 |
| TEC-9 | `tacz:tec_9` | 128 | 6.9 |
| Timeless .50 Z-Type | `tacz:timeless50` | 512 | 7.4 |
| Type 81-1 Service Rifle | `tacz:type_81` | 256 | 8.8 |
| UMP45 SMG | `tacz:ump45` | 256 | 4.7 |
| URGI Assault Rifle | `tacz:urgi` | 256 | 8.9 |
| UZI | `tacz:uzi` | 256 | 5.1 |
| Vector SMG | `tacz:vector45` | 256 | 8.1 |
