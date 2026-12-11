# TaCZ Spray Paint 配置说明

本文说明本 mod 的配置文件与指令：合成开关、概率、系列，以及发放喷漆罐。配置全部通过文件完成，不需要编写代码；客户端也不需要额外安装任何内容。

想做自己的外观，见[外观制作说明](making-finishes.zh_cn.md)。

## 配置目录

配置文件放在 `config/taczspray/` 中。专用服务端是服务端目录下的 `config/taczspray/`，单人游戏是游戏目录下的 `config/taczspray/`。

```
config/taczspray/
  settings.toml          设置：合成开关、概率、普通喷漆罐的抽取范围
  client.toml            玩家自己的设置，只在有画面的游戏里（见“玩家自己的设置”）
  series/<编号>.json     系列（类似武器箱）
  finishes/<编号>/       自定义外观，每个外观一个文件夹，做法见《外观制作说明》
  studio/<名字>/         手绘外观的工作文件夹（不会被加载）
  examples/              两份说明与示例（不会被加载）
```

玩家进入服务器时，服务端会把系列名、自定义外观的名字和图发送给客户端。

## 生效方式

修改后执行 `/reload` 或重启即可生效（玩家自己的 `client.toml` 除外，见[玩家自己的设置](#玩家自己的设置clienttoml)）。某个文件有错误时只跳过该文件，日志中会写明文件名和错误原因，其他文件照常加载。

## 示例

首次启动时，mod 会把本说明、《外观制作说明》和它的配图、几个示例写入 `config/taczspray/examples/`。这个文件夹里的内容不会被加载。要启用某个示例，把它复制到 `examples/` 外的对应位置：

- `examples/series/metal.json` 复制到 `config/taczspray/series/metal.json`
- `examples/finishes/example_copper/` 整个文件夹复制到 `config/taczspray/finishes/example_copper/`

删除 `examples/` 后不会再次生成。这个文件夹在 `config/taczspray/` 还不存在时写入。从旧版本升级上来的游戏里，旧的说明如果没被改过，会被换成这一版的。1.2.0 以前的版本只写一份说明，在它旁边还会放上《外观制作说明》。删掉的说明不会再写，文件夹里别的东西都不动。两份说明也可以在 <https://github.com/ryuka-dev/TaCZSprayPaint/tree/main/docs> 看到。

## 等级、磨损和概率

每喷一次，枪得到一个外观，由三样东西组成：

- **图案**：喷的是哪一个外观。
- **等级**：每个外观属于五个等级之一，越高越稀有。等级也决定名字的颜色。
- **磨损**：0 到 1 之间的一个数，0 是全新，1 是最旧。同一个外观磨损不同，看起来新旧不同。

抽取时先按权重抽等级，再从这把枪在该等级的图案里平均抽一个。

| 等级 | 名字 | 默认权重 |
|---|---|---|
| 1 | 制式 | 79.92 |
| 2 | 改型 | 15.98 |
| 3 | 定制 | 3.2 |
| 4 | 珍藏 | 0.64 |
| 5 | 孤品 | 0.26 |

**只有这把枪有图案的等级才参加抽取。** 某个等级在这把枪上一个图案都没有时，它的机会按比例分给其余等级，不会喷空。例如内置图案里，有 21 把枪没有珍藏级的图案，这些枪上普通喷漆罐不会喷出珍藏级。

磨损按“成色”分成五档，喷漆罐先按权重抽一档，再在这一档里取一个数：

| 成色 | 磨损 | 默认权重 |
|---|---|---|
| 崭新出厂 | 低于 0.07 | 3 |
| 略有磨损 | 0.07 到 0.15 | 24 |
| 久经沙场 | 0.15 到 0.38 | 33 |
| 破损不堪 | 0.38 到 0.45 | 24 |
| 战痕累累 | 0.45 到 1 | 16 |

权重不是百分比，只看相互之间的比例：`[3, 24, 33, 24, 16]` 和 `[6, 48, 66, 48, 32]` 效果相同。

## 设置（`settings.toml`）

该文件在首次启动时生成，文件中附有各项说明。

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[crafting] spray_can` | `true` | 是否允许合成喷漆罐。关闭后配方不存在（配方书和 JEI 中也不显示），喷漆罐只能通过 `/taczspray give` 获得 |
| `[crafting] spray_case` | `true` | 是否允许合成喷漆箱（8 个喷漆罐加 1 颗钻石）。喷漆箱一次给出十个外观，玩家从中选择一个 |
| `[crafting] paint_remover` | `true` | 是否允许合成去漆剂 |
| `[odds] grades` | `[]` | 五个等级的权重，从制式到孤品。留空时使用默认值 `[79.92, 15.98, 3.2, 0.64, 0.26]`。权重可以为 0，总和不必为 100。权重为 0 的等级不会从普通喷漆罐中出现，也不会从没有设置 `grades` 的系列中出现；指定外观的喷漆罐不受此项影响 |
| `[odds] wear_bands` | `[]` | 五档成色的权重，从崭新出厂到战痕累累。留空时使用默认值 `[3, 24, 33, 24, 16]`。例如 `[3, 24, 33, 0, 0]` 表示不出现最旧的两档。设置了 `wear` 范围的自定义外观，只在该范围内按这些权重取值；范围全部落在权重为 0 的档内时，以范围为准 |
| `[plain_can] series` | `""` | 普通喷漆罐和普通喷漆箱从哪个系列中抽取。“普通”指合成得到的，以及发放时没有指定系列或外观的。留空时从全部外观中抽取，设置了 `"plain_cans": false` 的自定义外观除外。填写了系列时，只看这个系列列出的图案，系列自己写了 `grades` 就用它代替 `[odds] grades`，`plain_cans` 不再起作用。填写的系列不存在时，普通喷漆罐无法使用，并会提示原因 |

无效的值（例如负数权重、权重不是五个）不会生效，日志中会写明原因，那一行以 `settings.toml` 开头。每次启动和 `/reload` 时，日志里还有一行 `settings.toml in effect: ...`，写着正在用的概率和普通喷漆罐从哪里抽。游戏会让这个文件保持它自己的格式：不认识的项会被删掉，缺的项会补回来。

### 修改配方

配方可以用数据包替换。在 `world/datapacks/my_recipes/` 中放入 `pack.mcmeta` 和 `data/taczspray/recipes/spray_can.json`（Minecraft 1.21.1 上是 `data/taczspray/recipe/spray_can.json`），即可替换喷漆罐的配方。Minecraft 1.20.1 上：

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

Minecraft 1.21.1 上染料标签是 `c:dyes`，产物写作 `"result": {"id": "taczspray:spray_can"}`。

喷漆箱的配方文件是 `spray_case.json`，去漆剂的是 `paint_remover.json`。替换后的配方不再受上面的合成开关控制；如需保留开关，在配方中加上这一行：
`"conditions": [{"type": "taczspray:craftable", "item": "spray_can"}],`（1.20.1），或
`"neoforge:conditions": [{"type": "taczspray:craftable", "item": "spray_can"}],`（1.21.1）。也可以使用 KubeJS、CraftTweaker 修改配方。

## 玩家自己的设置（`client.toml`）

每个玩家的游戏目录里有一份自己的 `config/taczspray/client.toml`，有画面的游戏装上这一版 mod 后第一次启动时生成，每项都带注释。专用服务端没有这个文件，服务端的设置也不会改它。这里的设置只影响这个玩家自己的游戏，不影响别的玩家看到什么。

| 设置项 | 默认值 | 说明 |
|---|---|---|
| `[shaders] see_through_glass` | `true` | 开着光影包时上了漆的枪上的玻璃怎么显示。`true` 是透明的，和不开光影时一样；`false` 按实心的漆显示。不开光影包时不起作用。 |
| `[displays] painted_display_guns` | `32` | TaCZ 的枪械挂板和展示柜（TaCZ 1.2.0）上，最多几把上漆枪显示外观：最近的几把。其余的显示原样。`0` 是全部显示原样。 |

实测 Complementary Reimagined、BSL、MakeUp 能正确显示这些玻璃，Photon 1.4 会把它画成不透明的，看起来和 `false` 差不多。别的光影包没有试过。如果玩家开着光影包时，枪上的玻璃显示成一个洞、一片黑色或者闪烁，就把这个玩家的 `see_through_glass` 改成 `false`。文件改动后游戏会重新读取；枪没有变化时，重启游戏。

TaCZ 画挂板和展示柜上没上漆的枪用的是一种很省的办法，带外观的枪没法这样画，所以每把上漆枪更费事。实测在 TaCZ 默认设置下，32 把上漆枪每帧多用约 2.5 毫秒；调大 TaCZ 的 `GunLodRenderDistance` 后，离玩家近的枪画完整模型，每把约 0.6 毫秒。服务器上有一面挂满上漆枪的商店墙时，在墙前卡顿的玩家把 `painted_display_guns` 调小；电脑快的玩家可以调大。第一次看到一面墙时，外观会在几秒内一把一把地出现，这期间可能短暂卡顿。

## 指令

### 发放喷漆罐与喷漆箱

```
/taczspray give <玩家> [数量]                  普通喷漆罐
/taczspray give <玩家> series <系列> [数量]    指定系列的喷漆罐
/taczspray give <玩家> look <图案> [数量]      指定外观的喷漆罐
/taczspray give <玩家> case ...                同上，发放的是喷漆箱
```

例如 `/taczspray give @a case series metal 1` 给所有在线的玩家各一个 `metal` 系列的喷漆箱（`@a` 是所有在线的玩家，`@s` 是自己）。数量是每人的数量。

- 需要权限等级 2（单人世界要允许作弊）。数量 1 到 1024。系列和图案可以用 Tab 补全
- 商店、开箱、投票奖励、任务等任何能执行指令的插件或 mod 都可以调用
- 玩家背包放不下时，物品掉落在玩家脚下

### 选择喷漆箱的结果

`/taczspray choose`：重新打开喷漆箱的选择界面。所有玩家都可以使用，执行时需要手持那把枪。喷漆箱给出的十个外观在玩家选择之前保存在枪上，关闭界面不会丢失。

### 喷漆规则

- 喷漆罐、喷漆箱、去漆剂拿在主手，枪拿在副手，长按右键使用
- 指定外观的喷漆罐，磨损和图案位置仍是随机的，因此每把枪的结果都不相同。指定外观的喷漆箱给出该外观的十种不同磨损
- 喷漆罐无法用于副手的枪时，会提示原因，并且不会被消耗。这些情况包括：系列已被删除、系列中没有这把枪的外观、这把枪没有指定的外观

### 内置图案

系列的 `looks`、`/taczspray give ... look` 里写的是图案名。内置图案和它们的等级：

| 等级 | 图案名 |
|---|---|
| 1 制式 | `brass`、`celadon`、`dots`、`rust`、`tartan` |
| 2 改型 | `brushed`、`candy`、`ice`、`marble`、`sakura` |
| 3 定制 | `anodized`、`chrome`、`hazard`、`neon`、`waves` |
| 4 珍藏 | `gold`、`lava`、`sunset`、`titanium` |

制式和改型的十个图案每把枪都有。定制和珍藏的图案每把枪只有其中几个：

| 枪 | 定制 | 珍藏 |
|---|---|---|
| `tacz:aa12` | `anodized`、`chrome`、`hazard`、`neon` | `gold`、`lava`、`titanium` |
| `tacz:ai_awp` | `neon`、`waves` | 无 |
| `tacz:ak47` | `waves` | `gold`、`lava`、`titanium` |
| `tacz:aug` | `neon` | `sunset` |
| `tacz:cz75` | `neon`、`waves` | `sunset` |
| `tacz:deagle` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:fn_evolys` | `anodized`、`chrome`、`hazard`、`neon` | 无 |
| `tacz:fn_fal` | `anodized`、`chrome`、`hazard` | 无 |
| `tacz:g36k` | `neon`、`waves` | 无 |
| `tacz:hk416d` | `neon` | 无 |
| `tacz:hk_g3` | `anodized`、`chrome`、`hazard` | 无 |
| `tacz:hk_mp5a5` | `neon`、`waves` | `sunset` |
| `tacz:m1014` | `anodized`、`chrome`、`hazard`、`waves` | 无 |
| `tacz:m107` | `anodized`、`chrome`、`hazard` | `gold`、`lava`、`titanium` |
| `tacz:m16a1` | `anodized`、`chrome`、`hazard` | 无 |
| `tacz:m16a4` | `waves` | 无 |
| `tacz:m249` | `anodized`、`chrome`、`hazard` | `gold`、`lava`、`titanium` |
| `tacz:m320` | `anodized`、`chrome`、`hazard` | 无 |
| `tacz:m4a1` | `neon`、`waves` | `sunset` |
| `tacz:m700` | `waves` | `sunset` |
| `tacz:m870` | `anodized`、`chrome`、`hazard`、`waves` | 无 |
| `tacz:m95` | `anodized`、`chrome`、`hazard` | 无 |
| `tacz:minigun` | `anodized`、`chrome`、`hazard` | `gold`、`lava`、`titanium` |
| `tacz:mk14` | `neon`、`waves` | 无 |
| `tacz:p90` | `neon` | `sunset` |
| `tacz:qbz_191` | `neon` | 无 |
| `tacz:qbz_95` | `neon`、`waves` | 无 |
| `tacz:rpg7` | `anodized`、`chrome`、`hazard` | `gold`、`lava`、`titanium` |
| `tacz:rpk` | `anodized`、`chrome`、`hazard` | `gold`、`lava`、`titanium` |
| `tacz:scar_h` | `neon` | 无 |
| `tacz:scar_l` | `neon`、`waves` | `sunset` |
| `tacz:spas_12` | `anodized`、`chrome`、`hazard`、`waves` | 无 |
| `tacz:spr15hb` | `neon` | 无 |
| `tacz:taurus500` | `anodized`、`chrome`、`hazard`、`waves` | 无 |
| `tacz:type_81` | `anodized`、`chrome`、`hazard`、`waves` | 无 |
| `tacz:ump45` | `neon`、`waves` | 无 |
| `tacz:vector45` | `neon` | `sunset` |

自定义外观的图案名是 `custom_<文件夹名>`。

mod 还自带九张手绘外观，每张只对应一把枪：`amethyst`（AK）、`diamond`（M4A1）、`emerald`（AWP）、`gilded`（沙漠之鹰）、`redstone`（Vector）、`ancient_debris`（RPG-7）、`lapis_lazuli`（P90）、`quartz`（M107）、`copper`（M870）。它们是孤品级，也是仅有的孤品级内置外观，普通喷漆罐在那把枪上大约四百次出一次；
把 `[odds] grades` 的第五个权重写成 0，普通喷漆罐就不会喷出它们。在系列里和 `/taczspray give` 里，它们和别的图案一样用，
只是只能喷在各自那把枪上。需要 TaCZ 1.1.7 或更高版本。

## 系列（`series/<编号>.json`）

系列是一组图案及其概率，类似武器箱。文件名就是系列编号，只能使用小写字母、数字和 `_`。想做一个自己的：把 `config/taczspray/examples/series/metal.json` 复制到 `config/taczspray/series/`，改个名字（叫 `winter.json` 的系列编号就是 `winter`），改 `name` 和 `looks`，执行 `/reload`。日志里会有一行 `1 series loaded: [winter]`。

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属收藏"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0]
}
```

- `v`：固定写 `1`，不写这个文件不会加载。
- `name`：系列名，显示在喷漆罐的悬停说明中。可以只写一个名字，也可以按语言分别写。语言使用游戏的语言代码（`en_us`、`zh_cn`、`de_de` 等）。没有写玩家所用语言时，先使用同一语言的其他变体（例如繁体中文玩家看到 `zh_cn` 的名字），再使用英文
- `looks`：系列包含的图案。每把枪只会喷出其中这把枪有的图案。不存在的图案会被跳过，日志中会说明
- `grades`（可选）：五个等级权重，写法与设置中的 `[odds] grades` 相同。写了就整个取代设置里的权重，只对这个系列有效；不写时使用设置中的值，设置中也没有写时使用默认值

`looks` 和 `grades` 一起决定结果：`looks` 决定有哪些图案，每个图案的等级是它自己的（内置图案见上表，自定义外观看它 `finish.json` 里的 `grade`），`grades` 决定各等级的机会。上面的例子里：

- `brushed` 是改型，`chrome`、`anodized` 是定制，`gold`、`titanium` 是珍藏，`custom_example_copper` 是定制。
- `grades` 把制式和孤品写成 0，改型、定制、珍藏的机会是 50 比 35 比 15。
- 抽到定制时，在这把枪有的定制图案里平均抽一个。
- 某把枪上系列里没有定制级的图案时，定制不参加抽取：改型和珍藏按 50 比 15 分。
- 系列里一个图案都没有的等级，权重写多少都一样，它不参加抽取。

想让系列里稀有的外观更容易出，把 `grades` 里对应等级的权重调大即可，例如 `[0, 0, 50, 50, 0]` 让定制和珍藏各占一半。

## 自定义外观

自定义外观放在 `config/taczspray/finishes/<编号>/`，每个外观一个文件夹。有平铺的图案外观和画在一把枪上的手绘外观两种，做法、全部字段和出错时的排查都在[外观制作说明](making-finishes.zh_cn.md)里。和服务器有关的几点：

- 外观只需要放在服务端，执行 `/reload` 后玩家无需重新进入服务器即可看到，也不需要资源包。
- 自定义外观最多 64 个。手绘外观的图和全部预览图压缩后合计最多 8 MB。
- 手绘外观是玩家用 `/taczpaint` 在自己的电脑上画的，不需要权限；放到服务器上要由服主把外观文件夹复制到服务端。
- 外观的 `finish.json` 里写 `"plain_cans": false`，它就不会从普通喷漆罐和普通喷漆箱里出现，只能通过系列、指定外观的喷漆罐或指令获得。

## 其他

- 喷漆罐、喷漆箱和去漆剂每次使用消耗一个，同一把枪可以反复喷涂。创造模式下不消耗
- 外观只改变枪显示出来的样子，不改动模型文件、动画、枪声和属性。卸载本 mod 后，所有枪恢复原样
- 服务端和所有客户端都需要安装本 mod，且版本一致
