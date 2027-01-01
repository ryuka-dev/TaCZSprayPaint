# TaCZ Spray Paint 配置说明

![未开启光影的测试结果：安装前后各三次测试，超过 50 毫秒的帧数均为 0；每把上漆的枪使每帧增加约 0.05 毫秒；连续运行四小时，无崩溃。](media/guide/performance-1.4.zh_cn.png)

全部测试数据和测试条件见[性能测试数据](#性能测试数据)。

本文说明本 mod 的配置文件与指令：两种模式、合成开关、概率、系列、解锁模式的漆券与颜料，以及发放喷漆罐。配置全部通过文件完成，不需要编写代码。玩家只需要安装 TaCZ 和本 mod，不需要其他文件，服主配置的内容由服务端发送。唯一的例外是指定[其他枪包的枪](#其他枪包的枪实验性)涂哪些部位的文件，它们可有可无，放在玩家这一边。

自定义外观的制作见[外观制作说明](making-finishes.zh_cn.md)。已经装有旧版本的服务器升级后有哪些变化，见[从 1.3.1 或更早的版本升级](#从-131-或更早的版本升级)。

## 配置目录

配置文件放在 `config/taczspray/` 中。专用服务端是服务端目录下的 `config/taczspray/`，单人游戏是游戏目录下的 `config/taczspray/`。

```
config/taczspray/
  settings.toml          设置：合成开关、概率、普通喷漆罐的抽取范围、解锁模式、抽取记录
  client.toml            玩家自己的设置，只在有画面的游戏里（见“玩家自己的设置”）
  guns/<任意名字>.json   其他枪包的枪涂哪些部位，放在玩家这一边（见“其他枪包的枪”）
  baked-regions.bin      提前算好的枪，放在玩家这一边（见“在整合包里附带算好的枪”）
  series/<编号>.json     系列（类似武器箱）
  finishes/<编号>/       自定义外观，每个外观一个文件夹，做法见《外观制作说明》
  studio/<名字>/         手绘外观的工作文件夹（不会被加载）
  examples/              两份说明与示例（不会被加载）
```

玩家进入服务器时，服务端会把系列名、自定义外观的名字和图发送给客户端。

和某个世界有关的文件在世界文件夹的 `taczspray/` 中：

```
<世界>/taczspray/
  mode.toml              这个世界的模式
  players/               解锁模式下每名玩家的解锁记录和余额
  deposits.tsv           从记分项存入的批次
  drawlog/               抽取记录
  odds-<池>.txt          概率表，由 /taczspray odds export 写出
```

除 `mode.toml` 外都由游戏维护，不需要手动修改。

## 两种模式

| 模式 | 适用 | 外观 |
|---|---|---|
| 喷漆模式 `spray`（默认） | 生存、单人和小型多人世界 | 喷漆罐喷在手里的枪上，带有磨损，跟着枪走 |
| 解锁模式 `unlock` | 服务器和整合包 | 喷漆罐和漆券为玩家解锁图案，不抽取磨损，跟着玩家走 |

每个世界有自己的模式，写在 `<世界>/taczspray/mode.toml` 中。没有这个文件的世界（新世界，以及 1.3.1 或更早版本留下的世界）在下一次启动时自动写入，模式取 `settings.toml` 中的 `[unlock] default_mode`，没有改过时是喷漆模式。更改后需要重启服务器（单人游戏为重新进入世界），`/reload` 不生效。单词的引号可以省略。文件写错时世界不会启动，日志和崩溃报告中写明原因，以免在错误的模式下运行。

切换模式不会删除任何内容，见[切换模式](#切换模式)。

## 生效方式

修改后执行 `/reload` 或重启即可生效。世界的 `mode.toml` 和 `[draw_log] enabled` 需要重启；玩家自己的 `client.toml` 和 `guns/` 另外说明，见[玩家自己的设置](#玩家自己的设置clienttoml)和[其他枪包的枪](#其他枪包的枪实验性)。某个系列、自定义外观或 `guns/` 文件有错误时只跳过该文件，日志中会写明文件名和错误原因，其他文件照常加载。`mode.toml` 有错误时世界无法启动（见上文）。

`settings.toml` 的格式有错误（例如少了括号或引号）时，影响的是整个文件，结果取决于加载器：

- **Forge**：服务器运行时，继续使用之前的设置，日志中会说明。启动时，服务器或游戏无法启动，崩溃报告会写明文件名和错误，改正后再启动即可。
- **NeoForge**：不论是运行中保存了写错的文件，还是启动时读到它，加载器都会把原文件改名为 `settings-1.toml.bak` 保留，另写一份全部是默认值的 `settings.toml`，日志中有一条警告。运行中保存时，默认值立刻生效或在下一次 `/reload` 后生效。抽取记录这时也按默认的 180 天和 1024 MB 清理；设置过更长时间或更大上限的服务器应尽快恢复。

在 NeoForge 上恢复原来的设置：关闭服务器或游戏，改正 `settings-1.toml.bak` 中的错误，删除新的 `settings.toml`，把改正后的文件改成这个名字，再启动。

## 示例

首次启动、还没有 `config/taczspray/` 时，mod 会把本说明、《外观制作说明》和它的配图、几个示例写入 `config/taczspray/examples/`。这个文件夹里的内容不会被加载。要启用某个示例，把它复制到 `examples/` 外的对应位置：

- `examples/series/metal.json` 复制到 `config/taczspray/series/metal.json`
- `examples/finishes/example_copper/` 整个文件夹复制到 `config/taczspray/finishes/example_copper/`

删除 `examples/` 后不会再次生成。从旧版本升级上来的游戏里，旧的说明如果没被改过，会被换成这一版的。1.2.0 以前的版本只写一份说明，在它旁边还会放上《外观制作说明》。删掉的说明不会再写，文件夹里别的东西都不动。两份说明也可以在 <https://github.com/ryuka-dev/TaCZSprayPaint/tree/main/docs> 看到。

## 从 1.3.1 或更早的版本升级

- 服务端和所有客户端需要一起更新，1.4 以前的版本和 1.4 不能互相连接。Forge 上被拒绝的玩家能看到双方的版本号；NeoForge 不显示版本号，只提示“模组的网络通道 "TaCZ Spray Paint" 连接失败：客户端缺少此服务端需要的网络通道！”（或服务端缺少），在这里表示两边的版本不同。
- 在 Forge 1.20.1 和 NeoForge 1.21.1（TaCZ 1.2.0）上测试过：把 1.3.1 的世界换成 1.4.0 打开，先用喷漆模式，再改成解锁模式，然后改回喷漆模式。世界里有 142 件上漆的枪、喷漆罐、喷漆箱和去漆剂，分别在背包、箱子、展示框、挂板和盔甲架上，另有改过的设置、两个系列和自定义外观。所有物品的数据、外观和名称都没有变化，各种喷漆罐和喷漆箱在两种模式下都能使用。
- 设置、系列和自定义外观照旧使用，新增的设置以默认值补进 `settings.toml`。自定义外观有两处例外：`finish.json` 里的 `metal`、`plain_cans`、`interpolate` 只能写 `true` 或 `false`，写成别的内容时该外观不再加载；外观文件夹里名为 `under.png`、`far_under.png` 的图现在表示磨损后露出的第二层。原因都写在日志里。
- 世界保持喷漆模式，除非在世界第一次用这个版本启动之前改了 `[unlock] default_mode`。
- 已经上漆的枪保留外观、磨损和图案位置。「紫水晶」「镶金黑石」「铜」磨损后的样子有变化：掉漆的位置露出另外画的第二层，不再露出枪身。
- AA12、DB-2 杜林人、UMP45、M249 和 M1911 现在有孤品级外观（甜点系列），普通喷漆罐在这五把枪上也会喷出孤品级。`[odds] grades` 的第五个权重写成 0 时，普通喷漆罐不再喷出任何孤品级，矿物系列也包括在内。只排除甜点系列时，写一个列出其他图案的系列，填进 `[plain_can] series`。
- 数据包中文件名为 `spray_can.json`、`spray_case.json`、`paint_remover.json` 的配方现在受合成开关控制，开关关闭时配方不存在；以前开关关闭时仍能合成。不受开关控制的写法见[修改配方](#修改配方)。
- mod 不再附带 TaCZ 自带枪的数据。每个玩家的游戏为每把枪算一次外观涂在哪些部位，所以某把枪第一次出现时可能短暂显示原样，见[玩家自己的设置](#玩家自己的设置clienttoml)中的 `prewarm`。
- 服务器会在世界文件夹里保存[抽取记录](#抽取记录)，默认最多占用 1024 MB。`[draw_log]` 可以更改上限或关闭记录。
- 别的玩家、生物和盔甲架身上的枪，每个玩家的游戏只显示最近 38 把的外观，其余显示原样。玩家可以自行更改这个数量，见[玩家自己的设置](#玩家自己的设置clienttoml)中的 `painted_held_guns`。
- 旧的 `examples/series/metal.json` 不会被替换，只有这个版本写出的那一份带有漆券价格。

退回旧版本之前，先把 `config/taczspray/settings.toml` 复制到别处。旧版本会从中删除它不认识的设置，包括 `[unlock]`、`[wear]`、`[ten_pull]` 和 `[draw_log]`；重新换回这个版本之前，把复制的文件放回去。玩家的 `client.toml` 也会这样丢失 `[others]`、`[screen]` 和 `[regions]`，改过这些设置的玩家同样先复制一份。旧版本没有的外观（例如甜点系列）在旧版本中显示原样，枪上的记录保留；指定了这类外观的喷漆罐在旧版本中不能使用，也不会被消耗。旧版本只有喷漆模式，解锁记录不受影响。在两个加载器上用 TaCZ 1.2.0 测试过：把上面那个世界加上解锁记录和喷了甜点系列的枪，用 1.3.1 打开并喷涂一把枪，再放回复制的 `settings.toml`，换回 1.4.0。全部物品的数据不变，解锁记录、余额和设置与之前相同。

## 等级、磨损和概率

本节说的是喷漆模式。[解锁模式](#解锁模式)下各等级的权重相同，但抽取不针对某一把枪，而是从所有枪的图案里抽，也不抽取磨损。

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

**只有这把枪有图案的等级才参加抽取。** 某个等级在这把枪上一个图案都没有时，它的机会按比例分给其余等级，不会喷空。例如内置外观里，只有十四把枪有孤品级的外观（下面说的手绘外观），别的枪上普通喷漆罐不会喷出孤品级。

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

该文件在首次启动时生成，文件中附有各项说明。本说明的表格里，方括号中是设置所在的小节。`[crafting] spray_can` 就是 `[crafting]` 这一行下面的 `spray_can`：

```toml
[crafting]
	spray_can = false

[odds]
	grades = [80, 15, 4, 1, 0]
```

文件用 UTF-8 保存。注释由 mod 写入，改动后会恢复原样，自己的备注需要写在别处。

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[crafting] spray_can` | `true` | 喷漆模式下是否允许合成喷漆罐（解锁模式见 `[unlock] craft_cans`）。默认配方是 1 个铁粒、3 个铁锭和任意一种染料。关闭后配方不存在（配方书和 JEI 中也不显示），喷漆罐只能通过 `/taczspray give` 或[使用自己文件名的配方](#修改配方)获得 |
| `[crafting] spray_case` | `true` | 喷漆模式下是否允许合成喷漆箱（8 个喷漆罐加 1 颗钻石）。喷漆箱一次给出十个外观，玩家从中选择一个。发放得到的喷漆罐同样可以合成喷漆箱 |
| `[crafting] paint_remover` | `true` | 是否允许合成去漆剂，材料是玻璃瓶、火药和糖 |
| `[odds] grades` | `[]` | 五个等级的权重，从制式到孤品。留空时使用默认值 `[79.92, 15.98, 3.2, 0.64, 0.26]`。权重可以为 0，总和不必为 100。权重为 0 的等级不会从普通喷漆罐中出现，也不会从没有设置 `grades` 的系列中出现；指定外观的喷漆罐不受此项影响 |
| `[odds] wear_bands` | `[]` | 五档成色的权重，从崭新出厂到战痕累累。留空时使用默认值 `[3, 24, 33, 24, 16]`。例如 `[3, 24, 33, 0, 0]` 表示不出现最旧的两档。设置了 `wear` 范围的外观，只在该范围内按这些权重取值；范围全部落在权重为 0 的档内时，以范围为准 |
| `[plain_can] series` | `""` | 普通喷漆罐和普通喷漆箱从哪个系列中抽取。“普通”指合成得到的，以及发放时没有指定系列或外观的。留空时从全部外观中抽取，设置了 `"plain_cans": false` 的自定义外观除外。填写了系列时，只看这个系列列出的图案，系列自己写了 `grades` 就用它代替 `[odds] grades`，`plain_cans` 不再起作用。填写的系列不存在时，普通喷漆罐无法使用，并会提示原因 |
| `[wear] show` | `true` | 上漆的枪是否显示磨损。关闭后，所有玩家看到的上漆的枪都按该外观的最小磨损显示：一般为 0，设置了 `wear` 范围的外观为该范围的最小值。悬停说明、揭晓和喷漆箱选择界面也不再显示成色、磨损数值和磨损条。枪上记录的磨损不会改变，喷漆时也照常抽取磨损，重新打开后全部恢复。玩家不能自行更改。喷漆模式和解锁模式都适用 |
| `[ten_pull] keep_original` | `false` | 喷漆模式下，喷漆箱的选择界面是否提供“保留当前外观”。选择后枪保持开箱之前的样子，十个外观全部放弃，喷漆箱照样消耗。关闭时必须从十个中选择一个 |
| `[unlock]` | | 见[解锁模式](#解锁模式) |
| `[draw_log]` | | 见[抽取记录](#抽取记录) |

无效的值（例如负数权重、权重不是五个）不会生效，日志中会写明原因，那一行以 `settings.toml` 开头。每次启动和 `/reload` 时，日志里还有几行 `settings.toml in effect: ...`，写着正在用的概率、普通喷漆罐从哪里抽、是否显示磨损，解锁模式下还有价格、保底和返还。游戏会让这个文件保持它自己的格式：不认识的项会被删掉，缺的项会补回来。

### 在游戏里更改

主菜单的“Mod”列表（1.21.1 中名为“模组”）中选中本 mod，点击“配置”，可以更改几项常用的设置：新世界的模式、解锁模式下合成喷漆罐、显示磨损，以及[玩家自己的设置](#玩家自己的设置clienttoml)中的四项：光影下的透明玻璃、展示方块上的上漆枪械数量、他人手持的上漆枪械数量、受伤时关闭「我的外观」。其余设置在 `settings.toml` 和 `client.toml` 中更改。

- 点击“完成”后只写入改过的项，文件中的其他内容和注释不变。文件中的值无效时，界面显示正在使用的默认值并注明；没有更改就保留文件中的原样。
- 新世界的模式不影响已有的世界。
- 在世界中更改喷漆罐合成和磨损显示后，执行 `/reload` 或重新进入世界后生效。
- 连接其他服务器时，以该服务器的设置为准。

### 修改配方

配方可以用数据包替换。数据包是世界文件夹的 `datapacks/` 中的一个文件夹，执行 `/reload` 后加载。替换喷漆罐的配方时，`datapacks/my_recipes/` 中有两个文件。第一个是 `pack.mcmeta`，Minecraft 1.21.1 上把 `15` 换成 `48`：

```json
{"pack": {"pack_format": 15, "description": "My recipes"}}
```

第二个是 `data/taczspray/recipes/spray_can.json`（Minecraft 1.21.1 上是 `data/taczspray/recipe/spray_can.json`）。Minecraft 1.20.1 上：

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

喷漆箱的配方文件是 `spray_case.json`，去漆剂的是 `paint_remover.json`。用这三个文件名的配方仍受合成开关控制：当前模式的开关关闭时，替换后的配方也不存在。

需要不受开关控制的配方时，例如只在解锁模式下以较高的代价合成喷漆罐，使用自己的命名空间和文件名：`data/my_pack/recipes/costly_can.json`（Minecraft 1.21.1 上是 `data/my_pack/recipe/costly_can.json`）。这样的配方始终存在。也可以使用 KubeJS、CraftTweaker 修改配方。

## 解锁模式

本节的内容只在解锁模式的世界中生效，喷漆模式忽略 `[unlock]` 的全部设置（`default_mode` 除外）。

解锁模式解锁的是图案，不是一件一件的皮肤：没有磨损、图案位置和好坏的差别，也不能在玩家之间交易。需要这些差别时使用喷漆模式。

### 玩家得到的是什么

- 解锁的是图案。解锁的外观不抽取磨损，一律按该外观的最小磨损显示，一般为 0，即全新。同一个图案没有好坏之分。磨损后才露出的内容，例如「镶金黑石」漆下的金，在解锁的外观上看不到。
- 解锁按玩家保存，不写在枪上。玩家在「我的外观」中为单把枪械、枪械类型或所有枪械设置外观，枪显示拿着它的玩家的设置。枪交给别人后显示那个人的设置；掉在地上、放进展示框或挂在挂板上时显示原样，喷漆模式下喷过的枪除外（见下）。
- 新玩家没有外观，枪显示原样。刚解锁的外观不会自动应用到任何枪上。抽取或使用喷漆罐后的结果界面有两个按钮，一个把外观应用到一把枪，一个应用到所有枪械；后一个在关闭界面之前可以撤回。
- 喷漆模式下喷过的枪保留枪上的漆，不论在谁手里、放在哪里都显示这层漆，使用去漆剂后按设置显示。
- 外观的来源有四种：喷漆罐和喷漆箱、用漆券抽取、用颜料兑换、管理员指令。
- 喷漆罐抽 1 款，喷漆箱抽 10 款，不需要拿着枪，不消耗漆券。罐子抽到重复的图案没有返还，不给颜料。
- 抽取的范围是整个池的图案，和玩家有哪些枪无关，也可能抽到为玩家还没有的枪画的外观。
- 指定外观的喷漆罐直接解锁该外观，已经解锁时不能使用，也不消耗。指定外观的喷漆箱在解锁模式下不能发放。
- 「我的外观」中还可以选择**随机 · 收藏**或**随机 · 已解锁**：每把枪从收藏的外观或全部已解锁的外观中各得到一款，玩家重生时更换。使用随机外观的玩家，其已解锁外观的列表会发送给同一服务器其他玩家的游戏，用来显示他拿着的枪。

### “我的外观”界面

默认按 `U` 键打开。第三个标签“抽取”用漆券抽取，可以选择默认池和有漆券价格的系列。按键在游戏的“选项”→“按键控制”→“按键绑定”中“发愤涂枪”一类里更改。Xaero 的小地图默认用 `U` 打开路径点列表，两个 mod 都装时，需要给其中一个换键（喷漆模式的世界用不到本 mod 的这个键）。整合包可以在附带的 `options.txt` 里写好按键。

除了鼠标，以及用 Tab 和方向键操作以外，还有以下快捷操作：

| 操作 | 作用 |
|---|---|
| 双击一款外观 | 应用到正在展示的枪，和“仅此型号”旁边的“应用”相同 |
| `F` | 收藏鼠标指着的外观，已收藏时取消。用按键移动焦点之后是有焦点的外观，都没有时是正在预览的外观 |
| `Ctrl` + `1`、`2`、`3` | 切换到第一、二、三个标签 |
| `Home`、`End` | 到列表的顶部、末尾 |

默认情况下，玩家受到伤害时界面自动关闭。玩家可以在[自己的设置](#玩家自己的设置clienttoml)里用 `[screen] close_when_hurt` 关掉这一项。

### 开始使用

服务器：

1. 启动一次服务器，等世界生成后关闭。
2. 把世界文件夹里的 `taczspray/mode.toml` 改成 `mode = "unlock"`。只改 `settings.toml` 的 `default_mode` 对已经生成的世界不起作用；世界是喷漆模式而 `default_mode` 是 `unlock` 时，日志会给出警告和文件的位置。
3. 启动服务器，日志中有一行 `This world is in unlock mode`。

整合包：在玩家建立世界之前写好 `config/taczspray/settings.toml` 中的 `default_mode = "unlock"`，之后新建的世界都是解锁模式。

默认设置下，玩家没有自行获得漆券和喷漆罐的途径。漆券的来源由服主决定：[从记分项存入](#从记分项存入漆券)、用指令发放，或允许合成喷漆罐（`craft_cans`）。单人世界中喷漆罐和漆券默认只能通过指令获得，建议开启 `craft_cans`。

### 解锁模式的设置

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[unlock] default_mode` | `"spray"` | 世界第一次启动时的模式，`"spray"` 或 `"unlock"`。世界有了自己的 `mode.toml` 之后不再看这一项 |
| `[unlock] craft_cans` | `false` | 解锁模式下是否允许合成喷漆罐和喷漆箱。默认关闭，因为合成的罐子相当于不花漆券的抽取，喷漆箱还会用 8 个罐子（8 次抽取）换来 10 次。`[crafting]` 里的 `spray_can`、`spray_case` 只管喷漆模式，`paint_remover` 两种模式都管 |
| `[unlock] duplicates` | `true` | 抽取是否会抽到已经解锁的图案。关闭后只抽没有解锁的；剩下的新图案不够这一次抽取的数量时，拒绝抽取并且不扣除 |
| `[unlock] price`、`ten_price` | `100`、`1000` | 从默认池抽 1 次、抽 10 次的漆券价格。两项互不影响：只改单抽价格时，十连价格不变 |
| `[unlock.pity] enabled` | `true` | 是否启用保底 |
| `[unlock.pity] grade`、`draws` | `4`、`90` | 多少次内必得哪个等级或更高（1 制式到 5 孤品）。默认是 90 次内必得珍藏或更高 |
| `[unlock.pigment] per_grade` | `[1, 3, 10, 40, 100]` | 用漆券抽到重复的图案时返还的颜料，从制式到孤品。每一项都是整数，可以是 `0`；有一项不是整数时，整个列表按默认值处理 |
| `[unlock.exchange] credits` | `true` | 是否允许用颜料兑换漆券 |
| `[unlock.exchange] credits_percent` | `10` | 1 颜料值默认池单次抽取价格的百分之几。默认值下 1 颜料换 10 漆券 |
| `[unlock.exchange] patterns` | `true` | 是否允许用颜料解锁指定的图案。默认池里有的图案、可以用漆券抽取的系列里有的图案才能指定，因此写了 `"plain_cans": false` 的自定义外观要放进这样的系列才能兑换 |
| `[unlock.exchange] pattern_prices` | `[20, 50, 150, 600, 0]` | 解锁指定图案需要的颜料，从制式到孤品。`0` 表示该等级不能兑换 |
| `[unlock.names] credits`、`pigment` | `[]` | 漆券和颜料在本服务器的名称，按语言写：`["*=Coins", "zh_cn=金币"]`，`*` 是没有单独写出的语言。留空时使用游戏语言的译名 |
| `[unlock.deposit]` | | 见[从记分项存入漆券](#从记分项存入漆券) |
| `[unlock.commands]` | | 见[事件发生时执行指令](#事件发生时执行指令) |

规则的细节：

- 保底按池分别计数，用罐子还是用漆券都计入。抽到保底等级或更高时重新计数。池里没有这个等级或更高的图案时（例如某个系列），保底不起作用，日志中会写明。
- 保底触发的那一次抽到重复的图案时不返还颜料。否则玩家可以用罐子把次数攒到保底前一次，再用一次漆券换取返还。
- 颜料的两个去处（换漆券、换图案）可以分别关闭，也可以分别定价。
- 更改价格或概率只影响以后的抽取，已有的解锁和余额不变。玩家下次进入服务器时会收到价格或概率有变动的提示。提高价格会让已经攒下的漆券贬值，因此宜先定高、之后下调。

### 价格和返还

玩家集齐一个池以后，每次抽取都是重复。如果这时返还的颜料换回的漆券接近抽取的价格，漆券就会越抽越多。因此某个池平均每次抽取返还的价值达到价格的 80% 时，该池的返还会自动关闭。单抽价格和十连价格分别检查，两者都要通过。其他池不受影响，日志中写明原因和需要的最低价格。默认池例外：颜料的价值按默认池的单抽价格计算，单抽价格没有通过时提高价格不起作用，需要降低 `credits_percent` 或 `per_grade`，日志中也会这样写。关闭 `exchange.credits` 后没有这个限制。

`/taczspray odds admin [池]` 显示该池平均每次抽取返还多少颜料，以及 1 颜料最多值多少漆券时返还仍在这个限度内。返还被关闭时，同时显示需要的最低单价。服主自行安排颜料的其他兑换方式时（例如在商店里收购颜料），按这里给出的数值定价。

单抽和十连的价格相差过大时，日志中有一行提示：十连比十次单抽还贵、比一次单抽还便宜，或不到十次单抽的一半。

### 系列和漆券

系列默认只能通过系列喷漆罐抽取。在系列文件中写上 `credits`，就可以用漆券从中抽取：

```json
"credits": {"price": 260, "ten_price": 2600}
```

两个价格都要写。系列去掉了大量制式图案，重复返还的颜料比默认池多，价格需要相应提高；设置得过低时该系列的返还会关闭，最低价格见日志或 `/taczspray odds admin <系列>`。`examples/series/metal.json` 里的价格按默认规则写成，返还是开启的。更改 `[odds] grades`、`[unlock] price`、`per_grade`、`credits_percent`，或系列的 `grades`、图案之后，最低价格会随之改变。

### 从记分项存入漆券

`/taczspray deposit <玩家> <记分项> [比例]` 把记分项里的分数换成漆券。能写进记分板的来源都可以使用：击杀数、任务、投票插件、商店、数据包。

```
/scoreboard objectives add kills playerKillCount
/taczspray deposit * kills 1:5
```

- `*` 是记分项中的全部玩家，包括不在线的；`@a` 只有在线的玩家。
- 比例写作 `分数:漆券`。`1:5` 是 1 分换 5 漆券，`50:1` 是 50 分换 1 漆券。不写时使用 `[unlock.deposit] rate`。
- **存入会从记分项中扣除用掉的分数**，不够一份的余数留在原处。同一个数值还要用作排行榜时，另建一个记分项统计同一件事，只从其中一个存入。
- 只读的记分项（准则为 `level`、`health`、`food`、`xp` 等，数值由游戏写入）不能扣分，因此不能存入。`trigger` 类型的记分项可以存入，但玩家能用 `/trigger` 自行增加分数，日志中有一次警告。
- 存入不会自动发生，需要有东西反复执行这条指令：数据包、命令方块，或服务器面板的定时任务。

上面这个例子的数据包，是世界文件夹的 `datapacks/` 中的文件夹 `my_pack`，里面有三个文件，每 60 秒存入一次。

`pack.mcmeta`，Minecraft 1.21.1 上把 `15` 换成 `48`：

```json
{"pack": {"pack_format": 15, "description": "Paint Credits for kills"}}
```

`data/minecraft/tags/functions/load.json`（Minecraft 1.21.1 上是 `data/minecraft/tags/function/load.json`），列出游戏每次启动和 `/reload` 时执行的函数：

```json
{"values": ["my_pack:pay"]}
```

`data/my_pack/functions/pay.mcfunction`（Minecraft 1.21.1 上是 `data/my_pack/function/pay.mcfunction`）：

```
# 记分项已经存在时，这一行不起作用
scoreboard objectives add kills playerKillCount
taczspray deposit * kills 1:5
# 多久以后存入下一次
schedule function my_pack:pay 60s
```

执行 `/reload` 后加载这个数据包。

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[unlock.deposit] rate` | `"1:1"` | 指令没有写比例时使用的比例 |
| `[unlock.deposit] minimum` | `1` | 至少有多少分才存入，不足时不扣除 |
| `[unlock.deposit] most_per_deposit` | `1000000000` | 一名玩家一次存入最多得到多少漆券，其余的分数留到下一次 |
| `[unlock.deposit] notify` | `true` | 是否告诉在线的玩家得到了多少 |

指令会显示存入的结果；有目标被跳过时，第二行按原因列出数量，例如点数不足或名称对应多名玩家。每次存入都有批次号，记在记分项 `taczspray.batch` 中，用来避免回档之后重复发放，不要重置它。

服务器崩溃后，世界会回到上一次保存时的状态，而解锁记录可能比它新。从那次保存到崩溃之间存入过的分数已经发放，却又回到了记分项里。因此这段时间里存入过几次，崩溃之后最先的几次存入就只扣分，不发放漆券。每一次，服务端的日志 `logs/latest.log` 中对每名玩家写一行，含有 `was given batch`，写着玩家的 UUID 和扣掉的分数。崩溃之后新得到的分数如果落在这几次里，也会被扣除。日志分不出其中哪些是新得到的，这一行的分数按存入的比例换算，就是这名玩家最多可能少得的漆券，用 `/taczspray credits add <UUID> <数量>` 补发。恢复备份没有这个问题，解锁记录会和世界一起回到备份时的状态。

#### 不能直接存入的记分项

有些 mod 自己保存总分，记分项只是它写出来的副本。从这样的记分项存入，扣掉的分数会在玩家下一次得分时被整个写回来，同一批分数就会反复换成漆券。GD656Killicon（GD656 击杀图标）的 `gd656killicon.score` 就是这样：它在玩家每次得分后写成这名玩家的总分。

判断的办法：执行 `/scoreboard players set <自己> <记分项> 0`，再得一次分。记分项回到原来的总数，就是副本。

这样的来源要经过另一个记分项：每次只把比上次多出来的分数加进去，再从那个记分项存入。GD656Killicon 的数据包同样是上面那三个文件，文件夹名和 `load.json` 里的 `my_pack` 换成 `gd656_credits`。每 60 秒存入一次，10 分换 1 漆券。它的 `pay.mcfunction` 是：

```
# 记分项已经存在时，这三行不起作用
scoreboard objectives add score_seen dummy
scoreboard objectives add score_new dummy
scoreboard objectives add score_in dummy
# 第一次见到的玩家：已有的总分不计。去掉这一行时，已有的总分会在第一次全部存入
execute as @a unless score @s score_seen = @s score_seen run scoreboard players operation @s score_seen = @s gd656killicon.score
# 比上次多出来的分数
execute as @a run scoreboard players operation @s score_new = @s gd656killicon.score
execute as @a run scoreboard players operation @s score_new -= @s score_seen
execute as @a[scores={score_new=1..}] run scoreboard players operation @s score_in += @s score_new
execute as @a run scoreboard players operation @s score_seen = @s gd656killicon.score
# 只从 score_in 存入。GD656Killicon 自己的总分和排行不受影响
taczspray deposit * score_in 10:1
# 多久以后存入下一次
schedule function gd656_credits:pay 60s
```

新玩家进入服务器后、这个函数第一次执行到他之前（最多 60 秒）得到的分数也不计。`score_in` 由存入来扣除，不需要另外清零。不要对它执行 `/scoreboard players reset`。

### 事件发生时执行指令

`[unlock.commands]` 有三项，每项是一个指令列表，最多 16 条：

| 设置 | 时机 | 可用的占位符 |
|---|---|---|
| `on_unlock` | 玩家解锁一个图案 | `{look}` `{grade}` `{pool}` `{source}`（`can`、`draw`、`exchange` 或 `command`） |
| `on_duplicate` | 抽到已经解锁的图案 | `{look}` `{grade}` `{pool}` `{refund}`（返还的颜料，罐子为 0）`{cost}`（这次抽取花的漆券，十连是十次的总价） |
| `on_balance` | 漆券或颜料的余额变化 | `{currency}`（`credits` 或 `pigment`）`{amount}` `{change}`（带正负号）`{balance}` `{source}`（`draw`、`refund`、`exchange`、`deposit` 或 `command`）`{cost}` `{pool}` |

`{grade}` 是等级的数字，从 1（制式）到 5（孤品）。三项都可以使用 `{player}`（写在 `give`、`tp` 这类指令选取玩家的位置）、`{name}`（玩家的名字，用于文字和记分板指令）、`{uuid}`、`{credits}` 和 `{pigment}`（变化之后的余额）。

`{look}` 是图案的编号，例如 `gold`，不是显示的名字。在聊天栏里显示名字的写法：

```toml
on_unlock = ['tellraw @a ["{name}: ", {"translate": "taczspray.pattern.{look}", "fallback": "{look}"}]']
```

内置图案会显示成每名玩家自己语言的名字。自定义外观的名字不在语言文件里，显示的是 `fallback` 中的编号。

只公告孤品时，先执行一次 `/scoreboard objectives add announce dummy`，再用一个分数作为条件：

```toml
on_unlock = ['scoreboard players set #grade announce {grade}', 'execute if score #grade announce matches 5 run tellraw @a ["{name}: ", {"translate": "taczspray.pattern.{look}", "fallback": "{look}"}]']
```

同一项里的指令按顺序执行，结果确定后立即执行。这时玩家的界面还在播放抽取过程，发到聊天栏的消息可能提前透露结果。

指令以权限等级 2 执行；玩家在线时以该玩家的身份执行，`@s` 就是他。整条指令写在单引号里，指令本身含有单引号时使用三个单引号。执行失败的指令写进日志，每分钟最多一次；`execute if` 的条件不成立不算失败。管理员一次解锁多个图案时不执行 `on_unlock`。

`on_duplicate` 对喷漆罐抽到的重复也会执行。在这里发放固定数量的漆券、颜料或其他货币，就等于让罐子可以换成货币；罐子能合成或能大量得到时，玩家可以无限获得。只给漆券抽取的重复发奖励时，按 `{refund}` 的数量发放，罐子的 `{refund}` 是 0。

### 记分板和其他模组

- 余额会同步到记分项 `taczspray.credits` 和 `taczspray.pigment`，供数据包读取。它们只是副本：直接修改分数不会改变余额，下次余额变化时会被覆盖。增减余额使用 `/taczspray credits` 和 `/taczspray pigment`。两个记分项的标题取自 `[unlock.names]`；标题是所有玩家共用的，所以取 `*` 的名称，没有 `*` 时取写在第一个的。用 `/scoreboard objectives modify ... displayname` 改过的标题不会被覆盖。
- 其他模组可以使用 `io.github.ryukadev.taczspray.api` 中的 `UnlockBalances` 查询和增减余额，并监听 `FinishUnlockedEvent`、`FinishLockedEvent`、`BalanceChangedEvent` 和 `PigmentRefundEvent`。

### 切换模式

已有的世界不论往哪边换，都是先关闭服务器，改 `<世界>/taczspray/mode.toml` 里的模式，再启动。世界里还没有这个文件时，用这个版本启动一次就会生成。切换不会删除任何内容：

- 换到解锁模式：枪上已有的漆保留。玩家囤下的喷漆罐每罐抽 1 款，喷漆箱每箱抽 10 款，不经过漆券，保底照常计数。换之前囤积的数量较多时，玩家会在短时间内解锁大量图案。
- 换回喷漆模式：解锁记录和余额保留，恢复解锁模式后继续有效。期间枪只显示枪上的漆，不能抽取、兑换，也不能用 `/taczspray deposit` 存入，被拒绝的存入不扣分。
- 不论往哪边换：喷漆箱开出的十个外观还没有选择时，它们仍然保存在枪上，`/taczspray choose` 照常打开。指定外观的喷漆箱在解锁模式下不能使用，也不会消耗。

换回来不会撤销玩家期间做过的事：用去漆剂去掉的漆不会恢复，用掉的罐子也不会退回。

### 公示概率

`/taczspray odds [池]` 对所有玩家显示各等级的概率、保底和自己的进度，`/taczspray odds export [池]` 把一个池的完整概率表写进世界文件夹的 `taczspray/odds-<池>.txt`，可以贴到网站或公告里。不写池时是默认池，写系列编号时是那个系列。表里每个图案一行，依次是图案、等级、单次抽到的概率、算上保底的长期概率，只属于一把枪的图案还有那把枪的编号。有些地区要求公示随机抽取的概率，是否适用由服主按当地法规判断。

### 备份和多个服务器

解锁记录、余额、收藏和玩家在「我的外观」里的设置都和世界存在一起，恢复世界的备份时一并回到当时的状态。多个服务器组成的群组服中，每个服务器（每个世界）各有一份，互不相通；本 mod 不提供跨服同步。

## 玩家自己的设置（`client.toml`）

每个玩家的游戏目录里有一份自己的 `config/taczspray/client.toml`，有画面的游戏装上这一版 mod 后第一次启动时生成，每项都带注释。专用服务端没有这个文件，服务端的设置也不会改它。这里的设置只影响这个玩家自己的游戏，不影响别的玩家看到什么。

文件改动后游戏会重新读取；枪没有变化时，重启游戏。无效的值会换成默认值。文件的格式有错误（例如少了引号）时，启动时的结果和 `settings.toml` 相同，见[生效方式](#生效方式)。

| 设置项 | 默认值 | 说明 |
|---|---|---|
| `[shaders] see_through_glass` | `true` | 开着光影包时上了漆的枪上的玻璃怎么显示。`true` 是透明的，和不开光影时一样；`false` 按实心的漆显示。不开光影包时不起作用。 |
| `[displays] painted_display_guns` | `32` | TaCZ 的枪械挂板和展示柜（TaCZ 1.2.0）上，最多几把上漆枪显示外观：最近的几把。其余的显示原样。`0` 是全部显示原样。 |
| `[others] painted_held_guns` | `38` | 别的玩家、生物和盔甲架身上（两只手里或背上）有外观的枪，最多几把显示外观：最近的几把，按枪数。其余的显示原样。自己的枪不算在内，永远显示外观。喷漆模式和解锁模式都管。`0` 是全部显示原样。 |
| `[screen] close_when_hurt` | `true` | 解锁模式下，玩家受到伤害时是否关闭「我的外观」和从中打开的抽取界面。死亡时一律关闭。 |
| `[regions] prewarm` | `"default_guns"` | 什么时候在看到枪之前就算出外观涂在枪的哪些部位（见下）。`default_guns`：在标题画面算 TaCZ 自带的枪；进入世界后，在打开背包、暂停菜单等界面时，算这个世界里能有外观的枪。`all_guns`：同上，并且在标题画面把装着的所有枪包的枪都算好。`in_game`：只在世界里、开着界面时算。`off`：不提前算，看到带外观的枪时再算。处理器只有一个或两个（线程）的电脑上，不论怎么设置，进入世界后都不提前算。 |
| `[regions] title_threads` | `1` | `prewarm = "all_guns"` 时，标题画面上同时算几把枪，1 到 4。调大用时更短，占用的处理器和内存更多。其他取值下、以及在世界里，始终是一把。 |
| `[regions] generate_regions` | `true` | 是否在这台电脑上算。`false`：只使用磁盘上已有的和整合包自带的结果，其余的枪不显示外观。 |

实测 Complementary Reimagined、BSL、MakeUp、Solas 3.10、Sildur's Vibrant 2.03 Extreme、Super Duper Vanilla 1.3.9 能正确显示这些玻璃。Photon 1.4、Bliss 2.1.2、Nostalgia 5.1 会把它画成不透明的，看起来和 `false` 差不多，枪的其他部分显示正常。其中 Solas、Sildur's、Super Duper Vanilla、Bliss、Nostalgia 只在 Forge 上试过。别的光影包没有试过。如果玩家开着光影包时，枪上的玻璃显示成一个洞、一片黑色或者闪烁，就把这个玩家的 `see_through_glass` 改成 `false`。

TaCZ 画挂板和展示柜上没上漆的枪用的是一种很省的办法，带外观的枪没法这样画，所以每把上漆枪更费事。实测在 TaCZ 默认设置下，32 把上漆枪每帧多用约 2.5 毫秒；调大 TaCZ 的 `GunLodRenderDistance` 后，离玩家近的枪画完整模型，每把约 0.6 毫秒。服务器上有一面挂满上漆枪的商店墙时，在墙前卡顿的玩家把 `painted_display_guns` 调小；电脑快的玩家可以调大。第一次看到一面墙时，外观会在几秒内一把一把地出现，这期间可能短暂卡顿。其他 mod 的展示方块可能用自己的方式画枪，这时不论怎么设置都显示原样，实测 TaCZ Wall Display 是这样。

`painted_held_guns` 对别人身上的枪也是这样。在一群拿着上漆枪的玩家中间卡顿的玩家把它调小，可以先减半。默认值来自中档笔记本电脑、TaCZ 1.2.0 默认设置下的实测：这么多把上漆枪和同样多的原样枪相比，每帧最多多用约 3 毫秒，最慢的百分之一的帧最多多用约 6 毫秒。TaCZ 1.2.0 上，别人身上、地上、展示框里的上漆枪在外观准备好之前显示原样；TaCZ 第一次这样画某一种枪时，这把枪可能有几帧看不到，TaCZ 自己的原样枪也是这样。

外观涂在一把枪的哪些部位，是从枪包的文件里算出来的，每把枪算一次，占用一个处理器核心零点几秒到几秒，不在负责画面的线程上，结果保存在游戏目录的 `taczspray-cache` 里。还没算好的枪先不显示外观，算好后再显示。开着 `prewarm` 时，多数枪在看到之前就已经算好。提前算以低优先级进行，除非 `title_threads` 另有设置，只用一个线程；关闭界面或进入世界时停下。处理器只有一个或两个的电脑在世界里没有空闲可用，所以只在标题画面提前算。不希望在标题画面占用处理器时，设为 `in_game` 或 `off`。这个文件夹可以随时删除，删除后会重新算。

### 性能测试数据

这个版本和 1.3.1 的对比是这样测的：每次四分半钟，周围先后有 8、16、32 名模拟的玩家不断切换枪械，约一半时间用上漆的枪，其余时间用没上漆的枪，每种情况各三次。表里是超过 50 毫秒的帧数（大约是能感觉到顿一下的界限）和三次里最长的一帧：

| TaCZ 和设置 | 1.3.1，每次的帧数 | 这个版本 | 最长的一帧，1.3.1 | 这个版本 |
|---|---|---|---|---|
| 1.2.0，默认设置 | 21、25、25 | 0、0、0 | 93.7 毫秒 | 26.6 毫秒 |
| 1.1.8，默认设置 | 59、21、54 | 0、0、0 | 96.5 毫秒 | 31.3 毫秒 |
| 1.2.0，`GunLodRenderDistance` 为 64 | 442、422、451 | 0、0、0 | 152.3 毫秒 | 40.5 毫秒 |
| 1.2.0，开 Complementary Reimagined | 157、141、155 | 0、0、1 | 126.4 毫秒 | 54.0 毫秒 |

不装本 mod 时也做了同样的测试，枪相同，都没上漆。这些测试里没有超过 50 毫秒的帧；最长的一帧按上表的顺序分别为 24.7、25.1、25.0、40.7 毫秒。下表是模拟的玩家拿着上漆的枪时每帧的耗时（中位数），箭头左边不装本 mod，右边装上：

| TaCZ 和设置 | 8 把 | 16 把 | 32 把 |
|---|---|---|---|
| 1.2.0，默认设置 | 2.06 → 2.16 毫秒 | 2.57 → 3.37 毫秒 | 3.98 → 5.64 毫秒 |
| 1.1.8，默认设置 | 2.08 → 2.12 毫秒 | 3.18 → 3.27 毫秒 | 5.23 → 5.57 毫秒 |
| 1.2.0，`GunLodRenderDistance` 为 64 | 2.07 → 5.18 毫秒 | 2.64 → 10.02 毫秒 | 4.21 → 18.64 毫秒 |
| 1.2.0，开 Complementary Reimagined | 6.70 → 6.79 毫秒 | 7.21 → 9.21 毫秒 | 8.22 → 16.03 毫秒 |

测试用的是笔记本电脑：Ryzen 7 5800H、RTX 3050 Laptop、16 GB 内存，游戏分到 2 GB，窗口 1600×900。没上漆的枪和不装本 mod 时画得一样快。

长时间运行也在同一台电脑上测过，用 Forge 和 TaCZ 1.2.0。游戏自动运行四小时：进出世界 22 次，手里的枪换了 8357 次，喷漆罐和喷漆箱共用了 660 次，面前一直有 16 个盔甲架拿着上漆的枪。期间没有崩溃，日志里没有意外的报错。每次离开世界、回到标题画面后读一次内存：

| | 11 分钟后 | 2 小时后 | 4 小时后 |
|---|---|---|---|
| Java 堆内存 | 598 MB | 624 MB | 625 MB |
| 显卡上的贴图 | 110 MB | 162 MB | 161 MB |

在 Forge 上，游戏的“提交大小”（Windows 任务管理器“详细信息”页里的一列）每进一次世界增加约 480 MB。不装本 mod 时也一样。

NeoForge 1.21.1 加 TaCZ 1.2.0 也这样跑过，共两小时十分钟：进出世界 12 次，手里的枪换了 4558 次，喷漆罐和喷漆箱共用了 360 次。同样没有崩溃，日志里没有意外的报错。标题画面的 Java 堆内存从 11 分钟时的 666 MB 增加到结束时的 812 MB，每进一次世界约多 13 MB。其中大部分是游戏自己的：另外各跑了一轮短的，进出世界 8 次，不装本 mod 时每次多 11 MB，装上时每次多 12 MB。

在大型整合包里占多少内存，是用 NRG+ 1.15.3 测的：约一百个 mod、几个枪包，TaCZ 1.1.8，游戏分到 6 GB。面前有 32 个盔甲架拿着枪，把 256 把不同的枪依次拿到手里；不装本 mod、喷漆模式、解锁模式各测三次。表里是三次的中间值，三次之间的堆内存相差不到 15 MB。

| 拿过 256 把不同的枪以后 | 不装本 mod | 喷漆模式 | 解锁模式 |
|---|---|---|---|
| Java 堆内存 | 2357 MB | 2435 MB | 2607 MB |
| 显卡上的贴图 | 1656 MB | 1727 MB | 1536 MB |
| 游戏的提交大小 | 8960 MB | 9543 MB | 9557 MB |

解锁模式下其他枪包的枪也会上漆，多出来的堆内存大部分用来记录这些枪要涂哪些部位。这份记录最多占 256 MB，并且不超过游戏内存上限的八分之一，玩家离开世界或服务器时释放。提交大小是给游戏预留的内存，不一定都在用。装上本 mod 后它多约 600 MB，堆内存和贴图只能说明其中一部分，其余的没有查明来源。

这个整合包也自动运行了两小时：进出世界 11 次，手里的枪换了 4170 次，没有崩溃。每进一次世界，堆内存多约 150 MB；在这个整合包里，不装本 mod 时每次也多约 140 MB。

装有 Accelerated Rendering 1.0.13 时，上漆的枪会多占约 200 MB 显存。同样的测试跑了一小时，前 40 分钟在增加，之后不再增加。

## 其他枪包的枪（实验性）

这一整节只和解锁模式有关。喷漆模式下，只有 TaCZ 自带的枪能上漆。

解锁模式下，本 mod 没有配外观的枪也能显示外观：其他枪包的枪，以及 TaCZ 以后新加的枪。能用在它们上面的只有图案：内置图案，以及服主自定义的、用图案做的外观（没有写 `guns` 的）。手绘外观是给某一把枪画的，不会出现在别的枪上。外观跟着拿枪的玩家，不写在枪上：放在展示框里、挂在挂板上、摆在展示柜里、掉在地上的这些枪显示原样。喷漆罐不能用在这些枪上。

不需要任何设置。第一次用到某把枪时，每个玩家自己的游戏根据枪包的文件算出涂哪些部位，结果会保存下来。算好之前（可能要几秒）枪显示原样。每把枪按下面的顺序，用第一个能用的办法：

1. **`config/taczspray/guns/` 里的文件怎么写**，如果有文件写了这把枪（见下）。
2. **模型里各部件的名字。** 有些图案只涂外壳，也就是枪身、枪托和握把。游戏去掉名字像枪管、弹匣、瞄具、导轨、枪栓、扳机等的部件，剩下的当作外壳。内置图案里涂整把枪的是 `anodized`、`chrome`、`damascus`、`flames`、`gold`、`hazard`、`lava`、`neon`、`sunset`、`titanium`、`violetscale`、`waves`，其余只涂外壳；自定义外观由它的 `finish.json` 里的 `cover` 决定。
3. **整把枪**，部件名字看不出什么的时候。

有些枪涂不了，用什么外观都显示原样：模型格式不是基岩版 1.12 及以后的几何格式的，整把枪的颜色只取自贴图上少数几个像素的（文件里写了这把枪的除外），贴图的长宽比例和模型文件里写的不一致的，以及双手各持一把、整个模型都挂在手上的。玩家的日志会写明是哪把枪和原因，只写一次。如果只有远处模型涂不了，这把枪近处显示外观，远处显示原样，日志里同样会写明。

### 指定涂哪些部位（`guns/*.json`）

某把枪涂错了地方时，用一个文件写明涂哪里。读这个文件的是玩家的游戏，不是服务端，所以整合包要把它放在客户端里。没有整合包时，每个玩家把文件放进自己游戏目录的 `config/taczspray/guns/`；没有放的玩家看到的枪和原来一样。文件名任意，以 `.json` 结尾，一个文件可以写任意多把枪：

```json
{
  "examplepack:rifle": {
    "shell": {"include": ["body", "stock"], "exclude": ["side_rail"]},
    "full": {"exclude": ["scope_glass"]},
    "note": "侧导轨在枪身下面"
  },
  "examplepack:laser_pointer": false
}
```

枪的编号（例如 `examplepack:rifle`）这样查：把枪拿在手里，执行 `/data get entity @s SelectedItem`，结果中 `GunId` 后面的就是。这条指令在单人世界中需要允许作弊，在服务器上需要管理员权限。枪包在游戏目录的 `tacz` 文件夹里，是文件夹或 zip。枪包中，`data/examplepack/index/guns/rifle.json` 的 `display` 写着显示文件的名字，显示文件在 `assets/examplepack/display/guns/` 中，其中的 `model` 写着模型的名字。

每一条是枪的编号，后面写 `false`（这把枪从不上漆），或者写下面的任意几项：

| 字段 | 说明 |
|---|---|
| `shell` | 只涂外壳的图案涂哪里。`include` 列出要涂的部件，必须写；`exclude` 列出这些部件之下不涂的 |
| `full` | 涂整把枪的图案不涂哪里，写在 `exclude` 里 |
| `lod` | 用外壳图案时，远处模型（别人手里的枪，以及第三人称下自己手里的枪）涂错位的枪用。两个模型默认按外形大小对齐，`{"scale": "none"}` 表示按原样对，不缩放。`{"facing": 0.7}` 表示只对朝向一致的面，从 `0`（宽松）到 `1`（完全一致）。两项可以一起写：`"lod": {"scale": "none", "facing": 0.7}` |
| `note` | 写给人看的备注，游戏不读 |

部件就是枪的模型里的骨骼，写它在模型文件里的名字（模型在枪包的 `assets/<枪包>/geo_models/gun/` 里，用 Blockbench 打开能看到骨骼列表）。写一根骨骼，它下面的全部也算在内。手、弹药、枪口火焰和 TaCZ 会点亮的部件从不上漆，不用列。

弹药按骨骼的名字认：以 `bullet`、`shell`、`rocket` 开头的，含有 `ammo`、`cartridge`、`casing` 的，以及 `case`、`round`（后面可以带数字）。弹药用了别的名字时，要写进 `exclude`。名字里有 `ammo`、`cartridge`、`casing`，或者叫 `case`、`round`，而其实不是弹药的部件（例如 `ammo_counter`），写进 `shell` 的 `include` 后，外壳图案会涂它，整把图案仍然不涂。以 `bullet`、`shell`、`rocket` 开头的，写进去也不涂。

修改后按 F3+T，或重启游戏。这些文件在其中某把枪第一次显示外观时读取，每次按 F3+T 之后再读一次。读取之后，写错的地方会记在玩家的日志里，写明文件、枪和原因，只有出错的那把枪不用文件里的写法。写的部件在模型里找不到时，写了它的那一项（`shell` 或 `full`）不起作用，它本来要说明的部位改按部件的名字判断，或者涂整把枪，也就是上面的第 2、3 步。这种情况只在算出涂哪些部位时记一次：结果会保存下来，这一条或枪的文件改动之前不再重算，也不再提示。本 mod 已经配了外观的枪不能用这种文件改。

最多读 64 个文件，每个不超过 256 KiB，一共 4096 把枪，一个列表最多 512 个部件。

### 在整合包里附带算好的枪

整合包作者可以把包里的枪一次全部算好，随整合包一起发布，每个玩家从一开始就能看到外观。不附带也不会缺少什么：每个玩家的游戏会自己算。

1. 按玩家会用到的样子启动游戏：枪包、TaCZ 和本 mod 的版本、资源包、`config/taczspray/guns/` 里的文件都相同。进入任意一个世界，世界是什么模式都可以。
2. 输入 `/taczspray regions bake`。这是玩家自己的游戏里的指令，不需要权限，服务端控制台没有。它在后台进行，进度显示在聊天栏。枪包多时需要几分钟。`/taczspray regions stop` 可以中途停止，之后再输入同一条指令会接着算。
3. 把 `config/taczspray/baked-regions.bin` 放进整合包的客户端；有 `config/taczspray/guns/` 时一起放。文件里没有的枪由玩家的电脑计算；需要完全不在玩家的电脑上计算时，再附带一份写有 `[regions] generate_regions = false` 的 `config/taczspray/client.toml`，这时文件里没有的枪始终显示原样。玩家的游戏在启动时读取这个文件；烘焙它的这个游戏不用重启，从烘焙完起就使用它。
4. 查看游戏目录里的 `taczspray-cache/baked-regions.txt`。它列出漏掉的、无法上漆的、没有显示文件的和这个 TaCZ 版本里没有的枪、原因，以及需要一起发布的文件。`taczspray-cache` 文件夹本身不要放进整合包，烘焙完可以删除。

指令的提示和报告只有英文。指令有以下几种：

| 指令 | 说明 |
|---|---|
| `/taczspray regions bake [threads] [default_guns \| without <命名空间>]` | 算出所有的枪并写入文件。`threads` 是同时算几把，1 到 8；默认按处理器取，最多 4。同时算得越多，占用的内存越多；游戏的内存上限不足 4 GB 时，不论写几，都是一把一把地算。写 `default_guns` 时不包含其他枪包的枪。`without` 排除指定的枪包（见下）。 |
| `/taczspray regions check [default_guns \| without <命名空间>]` | 列出文件里已经过期、已经损坏和没有包含的条目，不写入任何东西。写上烘焙时用的同一组词，排除掉的枪就不会算作缺少；文件是用别的词烘焙的时，会写明。每把枪最多两条：`shell` 用于只涂外壳的图案，`full` 用于涂整把枪的图案。 |
| `/taczspray regions stop` | 停止正在进行的烘焙或检查。 |

TaCZ、枪包或本 mod 更新之后，用 `check` 查看是否需要重新烘焙。文件有变化的枪会在玩家的电脑上重新算，所以过期的文件不会让外观涂错位置。文件残缺，或者由算法不同的 mod 版本生成时，整份不使用；其中单独一条损坏时，只忽略那一条。两种情况玩家的日志都会写明，缺的由玩家的电脑重新算。`/taczspray perf` 显示有多少条取自这个文件。

这个文件的内容是从各个枪包的模型和贴图算出来的。发布它之前，需要各枪包的许可证或作者允许；替换了枪械文件的资源包也一样，报告里列有这些资源包。`default_guns` 只包含 TaCZ 自带的枪。

单独排除某个枪包，写它的命名空间，也就是枪的编号里冒号前面的部分。有多个时用空格隔开：

```
/taczspray regions bake without some_pack another_pack
```

一把枪的编号、显示文件、模型或模型的贴图（包括远处显示的那个模型）属于这些命名空间时，这把枪就不写进文件；其他枪包的枪只借用了其中一张这样的贴图，也一样排除。图标、准星和动画不算，文件里没有取自它们的内容。报告列出排除了哪些枪、分别因为哪个文件。没有枪用到的命名空间会使指令停止，并列出有哪些可写。排除的枪由玩家的电脑自己算。

## 指令

### 发放喷漆罐与喷漆箱

```
/taczspray give <玩家> [数量]                  普通喷漆罐
/taczspray give <玩家> series <系列> [数量]    指定系列的喷漆罐
/taczspray give <玩家> look <图案> [数量]      指定外观的喷漆罐
/taczspray give <玩家> case ...                同上，发放的是喷漆箱
```

例如 `/taczspray give @a case series metal 1` 给所有在线的玩家各一个 `metal` 系列的喷漆箱（`@a` 是所有在线的玩家，`@s` 是执行指令的人）。数量是每人的数量。

- 需要权限等级 2（单人世界要允许作弊）。只能发放给在线的玩家。数量 1 到 1024。系列和图案可以用 Tab 补全
- 商店、开箱、投票奖励、任务等任何能执行指令的插件或 mod 都可以调用
- 玩家背包放不下时，物品掉落在玩家脚下
- 解锁模式下不能发放指定外观的喷漆箱，一个指定外观的喷漆罐就能解锁该外观

### 选择喷漆箱的结果

`/taczspray choose`：重新打开喷漆箱的选择界面。所有玩家都可以使用，执行时需要手持那把枪。喷漆箱给出的十个外观在玩家选择之前保存在枪上，关闭界面不会丢失。解锁模式没有这一步，十款全部解锁；只有换到解锁模式之前打开的喷漆箱，仍用这个指令选择。

### 解锁模式的指令

管理员的指令需要权限等级 2。`<玩家>` 可以写名字、UUID 或选择器，不在线的玩家也可以。

```
/taczspray credits get <玩家>                    查询漆券余额
/taczspray credits add|take|set <玩家> <数量>    增加、扣除或设定漆券
/taczspray pigment ...                           同上，对象是颜料
/taczspray deposit <玩家> <记分项> [比例]        从记分项存入漆券
/taczspray unlock <玩家> <图案>                  解锁一个图案
/taczspray unlock <玩家> all [池]                解锁全部图案，或一个池的全部图案
/taczspray lock <玩家> <图案>                    取消解锁
/taczspray show <玩家>                           余额、已解锁的数量、保底计数
/taczspray odds admin [池]                       返还和定价
/taczspray odds export [池]                      把概率表写入世界文件夹的 taczspray/
/taczspray reroll <玩家>                         重新选取随机外观
```

`take` 的数量超过某名玩家的余额时，整条指令不生效，不会扣除任何人。`show` 的结果中，鼠标停在已解锁的数量上会按等级列出图案。

玩家的指令：

```
/taczspray draw [池]                             抽取 1 次
/taczspray draw ten [池]                         抽取 10 次
/taczspray exchange credits <颜料>               用颜料兑换漆券
/taczspray exchange pattern <图案>               用颜料解锁指定的图案
/taczspray odds [池]                             概率、保底和自己的进度
/taczspray reroll                                重新选取自己的随机外观
```

池写 `plain`（默认池）或系列编号，不写时是默认池。默认池就是普通喷漆罐的抽取范围，由 `[plain_can] series` 和自定义外观的 `plain_cans` 决定。

### 玩家自己的游戏里的指令

这些指令在任何服务器上都可以使用，不需要权限。`/taczspray regions` 见[在整合包里附带算好的枪](#在整合包里附带算好的枪)，`/taczpaint` 见[外观制作说明](making-finishes.zh_cn.md)。`/taczspray perf` 显示这个玩家的游戏绘制外观的各项数字，用来查找卡顿的原因，结果显示在聊天栏，也写入 `logs/latest.log`。最后一行 `render thread` 写着制作和更新外观让多少帧多用了 2、5、16 毫秒以上。游戏卡顿而超过 16 毫秒的帧数为 0 时，原因多半在别处。`/taczspray perf reset` 重新开始统计。

### 喷漆规则

以下是喷漆模式的规则，解锁模式见[解锁模式](#解锁模式)。

- 喷漆罐、喷漆箱、去漆剂拿在主手，枪拿在副手，长按右键使用
- 指定外观的喷漆罐，磨损和图案位置仍是随机的，因此每把枪的结果都不相同。指定外观的喷漆箱给出该外观的十种不同磨损。关闭磨损显示（`[wear] show`）期间，看得出的差别只有图案位置，最小磨损大于 0 的外观还有掉漆的位置；最小磨损为 0 的手绘外观在每把枪上看起来都相同，指定这种外观的喷漆箱给出的十个也看起来相同
- 喷漆罐无法用于副手的枪时，会提示原因，并且不会被消耗。这些情况包括：系列已被删除、系列中没有这把枪的外观、系列中这把枪的外观都属于权重为 0 的等级、这把枪没有指定的外观

### 内置图案

系列的 `looks`、`/taczspray give ... look` 里写的是图案名。内置图案和它们的等级：

| 等级 | 图案名 |
|---|---|
| 1 制式 | `brass`、`carbon`、`celadon`、`dots`、`malachite`、`rust`、`tartan`、`walnut` |
| 2 改型 | `argyle`、`brushed`、`candy`、`fret`、`hexgrid`、`ice`、`marble`、`sakura`、`tiger` |
| 3 定制 | `anodized`、`chrome`、`damascus`、`hazard`、`neon`、`waves` |
| 4 珍藏 | `flames`、`gold`、`lava`、`sunset`、`titanium`、`violetscale` |

每把枪只有其中一部分：

| 枪 | 制式 | 改型 | 定制 | 珍藏 |
|---|---|---|---|---|
| `tacz:aa12` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`neon` | `gold`、`lava`、`titanium` |
| `tacz:ai_awp` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `chrome`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:ak12` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`hazard`、`waves` | `flames`、`gold`、`sunset` |
| `tacz:ak47` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `damascus`、`hazard`、`neon`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:ak74m` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:aug` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `chrome`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:b93r` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`hazard` | `flames`、`gold`、`violetscale` |
| `tacz:cz75` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:db_long` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `chrome`、`damascus`、`hazard`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:db_short` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `damascus`、`hazard`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:deagle` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:deagle_golden` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:fn_evolys` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`neon` | `flames`、`gold`、`sunset` |
| `tacz:fn_fal` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`damascus`、`hazard` | `flames`、`gold`、`sunset` |
| `tacz:g36k` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:glock_17` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`hazard`、`neon` | `flames`、`gold`、`violetscale` |
| `tacz:hcar` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:hk416d` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`neon`、`waves` | `gold`、`titanium`、`violetscale` |
| `tacz:hk_g3` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`damascus`、`hazard` | `flames`、`gold`、`sunset` |
| `tacz:hk_mk23` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:hk_mp5a5` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `damascus`、`hazard`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:hk_mp7a1` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`neon`、`waves` | `flames`、`titanium`、`violetscale` |
| `tacz:hm50b` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:kar98` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:lonetrail` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`hazard` | `flames`、`gold`、`violetscale` |
| `tacz:m1014` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `flames`、`gold`、`titanium` |
| `tacz:m107` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:m16a1` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`damascus`、`hazard` | `flames`、`gold`、`titanium` |
| `tacz:m16a4` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:m1866` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `chrome`、`damascus`、`hazard`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:m1897` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `chrome`、`damascus`、`neon`、`waves` | `gold`、`titanium`、`violetscale` |
| `tacz:m1911` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`hazard`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:m249` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:m320` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `flames`、`titanium`、`violetscale` |
| `tacz:m4a1` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:m700` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`damascus`、`hazard`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:m870` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `flames`、`gold`、`sunset` |
| `tacz:m95` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `flames`、`gold`、`titanium` |
| `tacz:m9a4` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`neon` | `flames`、`gold`、`titanium` |
| `tacz:mcx_spear_lt` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:minigun` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:mk14` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`hazard`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:mk18` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `damascus`、`hazard`、`neon`、`waves` | `gold`、`titanium`、`violetscale` |
| `tacz:mrad` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`hazard`、`neon`、`waves` | `flames`、`gold`、`sunset` |
| `tacz:p320` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:p90` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`damascus`、`neon` | `gold`、`sunset`、`violetscale` |
| `tacz:pkm` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`waves` | `flames`、`titanium`、`violetscale` |
| `tacz:qbz_191` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`neon`、`waves` | `flames`、`sunset`、`violetscale` |
| `tacz:qbz_95` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`damascus`、`neon`、`waves` | `flames`、`gold`、`titanium` |
| `tacz:qr_24` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`neon` | `gold`、`sunset`、`violetscale` |
| `tacz:rhino357` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`hazard`、`neon` | `gold`、`titanium`、`violetscale` |
| `tacz:rpg7` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`neon` | `gold`、`lava`、`titanium` |
| `tacz:rpk` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`lava`、`titanium` |
| `tacz:scar_h` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`damascus`、`hazard`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:scar_l` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `chrome`、`hazard`、`neon`、`waves` | `flames`、`gold`、`sunset` |
| `tacz:scar_mk20` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:sks_tactical` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`hazard`、`neon`、`waves` | `flames`、`gold`、`titanium` |
| `tacz:spas_12` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:spr15hb` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`damascus`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:springfield1873` | `brass`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`fret`、`tiger` | `chrome`、`hazard`、`neon`、`waves` | `flames`、`gold`、`sunset` |
| `tacz:svd` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `damascus`、`hazard`、`neon`、`waves` | `flames`、`titanium`、`violetscale` |
| `tacz:taurus500` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`hexgrid`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `flames`、`titanium`、`violetscale` |
| `tacz:taurus943` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`neon` | `flames`、`titanium`、`violetscale` |
| `tacz:tec_9` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `chrome`、`damascus`、`hazard`、`neon` | `flames`、`gold`、`violetscale` |
| `tacz:timeless50` | `brass`、`carbon`、`malachite`、`tartan`、`walnut` | `argyle`、`candy`、`fret`、`hexgrid`、`tiger` | `anodized`、`chrome`、`damascus`、`hazard` | `gold`、`titanium`、`violetscale` |
| `tacz:type_81` | `brass`、`celadon`、`dots`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`candy`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`hazard`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:ump45` | `brass`、`celadon`、`dots`、`malachite`、`rust`、`tartan` | `brushed`、`candy`、`fret`、`ice`、`marble`、`sakura` | `anodized`、`chrome`、`neon`、`waves` | `flames`、`gold`、`titanium` |
| `tacz:urgi` | `carbon`、`malachite`、`rust`、`tartan`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `chrome`、`hazard`、`neon`、`waves` | `gold`、`sunset`、`violetscale` |
| `tacz:uzi` | `brass`、`carbon`、`malachite`、`rust`、`walnut` | `argyle`、`brushed`、`fret`、`hexgrid`、`tiger` | `anodized`、`damascus`、`hazard`、`neon` | `flames`、`gold`、`titanium` |
| `tacz:vector45` | `brass`、`carbon`、`celadon`、`dots`、`rust`、`tartan` | `brushed`、`candy`、`ice`、`marble`、`sakura`、`tiger` | `anodized`、`chrome`、`neon`、`waves` | `flames`、`gold`、`sunset` |

`malachite` 的磨损最多到 0.45。表里是 TaCZ 1.2.0 自带枪包的全部枪，更早的 TaCZ 没有这么多：1.1.6 上 42 把，1.1.7 上 47 把，1.1.8 上 54 把。

自定义外观的图案名是 `custom_<文件夹名>`。

mod 还自带十四张手绘外观，每张只对应一把枪。九张是矿物：`amethyst`（AKM，编号 `tacz:ak47`）、`diamond`（M4A1）、`emerald`（AWM，编号 `tacz:ai_awp`）、`gilded`（沙漠之鹰）、`redstone`（Vector）、`ancient_debris`（RPG-7）、`lapis_lazuli`（P90）、`quartz`（M107）、`copper`（M870）；五张是甜点：`creme_caramel`（AA12）、`sweet_berries`（DB-2 杜林人，编号 `tacz:db_short`）、`mint_chocolate`（UMP45）、`honey`（M249）、`blueberry_cheesecake`（M1911）。它们是孤品级，也是仅有的孤品级内置外观，普通喷漆罐在那把枪上大约四百次出一次；
把 `[odds] grades` 的第五个权重写成 0，普通喷漆罐就不会喷出它们。在系列里和 `/taczspray give` 里，它们和别的图案一样用，
只是只能喷在各自那把枪上。需要 TaCZ 1.1.7 或更高版本。

## 系列（`series/<编号>.json`）

系列是一组图案及其概率，类似武器箱。下面说的“这把枪”是喷漆模式下要喷的枪；解锁模式的抽取不看枪，从系列的全部图案里抽。文件名就是系列编号，只能使用小写字母、数字和 `_`。新建一个系列：把 `config/taczspray/examples/series/metal.json` 复制到 `config/taczspray/series/`，改个名字（叫 `winter.json` 的系列编号就是 `winter`），改 `name` 和 `looks`，按需要改 `grades` 和 `credits` 或者删掉这两项，执行 `/reload`。示例的 `grades` 把制式和孤品的机会写成 0，调大之前，这两级的图案不会出现。日志里会有一行 `1 series loaded: [winter]`。

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属系列"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0],
  "credits": {"price": 260, "ten_price": 2600}
}
```

- 编号不能是 `plain`、`ten`、`admin`、`export`、`all`，这几个词在指令里另有用途。
- `v`：固定写 `1`，不写这个文件不会加载。
- `name`：系列名，显示在喷漆罐的悬停说明中。可以只写一个名字，也可以按语言分别写。语言使用游戏的语言代码（`en_us`、`zh_cn`、`de_de` 等）。没有写玩家所用语言时，先使用同一语言的其他变体（例如繁体中文玩家看到 `zh_cn` 的名字），再使用英文
- `looks`：系列包含的图案。每把枪只会喷出其中这把枪有的图案。不存在的图案会被跳过，日志中会说明。写进系列的图案仍会从普通喷漆罐中出现；只有自定义外观能用 `"plain_cans": false` 排除。`[plain_can] series` 填了系列时，普通喷漆罐只从该系列里抽
- `grades`（可选）：五个等级权重，写法与设置中的 `[odds] grades` 相同。写了就整个取代设置里的权重，只对这个系列有效；不写时使用设置中的值，设置中也没有写时使用默认值
- `credits`（可选）：解锁模式下用漆券抽 1 次和抽 10 次的价格，见[系列和漆券](#系列和漆券)。不写时该系列只能用系列喷漆罐抽取。喷漆模式忽略这一项

`looks` 和 `grades` 一起决定结果：`looks` 决定有哪些图案，每个图案的等级是它自己的（内置图案见上表，自定义外观看它 `finish.json` 里的 `grade`），`grades` 决定各等级的机会。上面的例子里：

- `brushed` 是改型，`chrome`、`anodized` 是定制，`gold`、`titanium` 是珍藏，`custom_example_copper` 是定制。
- `grades` 把制式和孤品写成 0，改型、定制、珍藏的机会是 50 比 35 比 15。
- 抽到定制时，在这把枪有的定制图案里平均抽一个。
- 某把枪上系列里没有定制级的图案时，定制不参加抽取：改型和珍藏按 50 比 15 分。
- 系列里一个图案都没有的等级，权重写多少都一样，它不参加抽取。

要让系列里稀有的外观更容易出，把 `grades` 里对应等级的权重调大即可，例如 `[0, 0, 50, 50, 0]` 让定制和珍藏各占一半。

## 自定义外观

自定义外观放在 `config/taczspray/finishes/<编号>/`，每个外观一个文件夹。有平铺的图案外观和画在一把枪上的手绘外观两种，做法、全部字段和出错时的排查都在[外观制作说明](making-finishes.zh_cn.md)里。和服务器有关的几点：

- 外观只需要放在服务端，执行 `/reload` 后玩家无需重新进入服务器即可看到，也不需要资源包。
- 自定义外观最多 64 个。手绘外观的图和全部预览图压缩后合计最多 8 MB。
- 手绘外观是玩家用 `/taczpaint` 在自己的电脑上画的，不需要权限；放到服务器上要由服主把外观文件夹复制到服务端。
- 外观的 `finish.json` 里写 `"plain_cans": false`，它就不会从普通喷漆罐和普通喷漆箱里出现，只能通过系列、指定外观的喷漆罐或指令获得。例外是 `[plain_can] series` 填写的系列：这时普通喷漆罐会给出该系列列出的全部外观。

## 抽取记录

服务器记录每一次抽取、兑换、存入和管理员的更改，两种模式都有。一次存入只记一条，包括其中的全部玩家，`log recent` 能看到，`log <玩家>` 看不到。文件在世界文件夹的 `taczspray/drawlog/` 中，每天一个，用制表符分隔。玩家对结果有疑问时，用它核对当时抽到了什么、付了什么、保底有没有触发。

```
/taczspray log <玩家> [行数]     某名玩家最近的记录
/taczspray log recent [行数]     全部玩家最近的记录
/taczspray log stats [天数]      一段时间内的合计
/taczspray history               玩家查询自己最近 3 天的记录，最多 10 条
```

`log` 需要权限等级 2。行数默认 10，最多 100；天数默认 30，最多 366。`history` 所有玩家都可以使用，每 30 秒一次。

指令不能按日期查找。要查某一天，打开那一天的文件 `draws-<年-月-日>.tsv`，日期按服务器的时区。常用的列有：`time`（时间）、`name`（玩家）、`kind`（类型，`draw` 是抽取）、`look`（图案）、`grade`（等级，1 到 5）、`pay`（用什么支付）和 `gun`（枪）。喷漆模式下使用喷漆箱时，十个外观各占一行 `draw`，玩家选中的那一个是 `kind` 为 `pick` 的一行。服务器崩溃后，没有随存档保存下来的抽取仍留在文件里，`log` 指令会注明，文件里没有标记。

文件中 `kind` 为 `pick`、`look` 为空的一行，表示喷漆箱的十个外观一款都没选，枪保持开箱之前的样子。

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[draw_log] enabled` | `true` | 是否写抽取记录，服务器启动时读取 |
| `[draw_log] keep_days` | `180` | 保留多少天，`0` 为全部保留 |
| `[draw_log] max_total_mb` | `1024` | 全部文件合计的上限（MB），超出时删除最旧的，`0` 为不限 |
| `[draw_log] player_history` | `true` | 是否允许玩家使用 `/taczspray history` |

抽取记录在世界文件夹里，恢复备份时会一起回到旧的状态。需要保留时，先把这个文件夹复制到别处。

## 其他

- 喷漆罐、喷漆箱和去漆剂每次使用消耗一个，同一把枪可以反复喷涂。创造模式下不消耗
- 外观只改变枪显示出来的样子，不改动模型文件、动画、枪声和属性。卸载本 mod 后，所有枪恢复原样
- 服务端和所有客户端都需要安装本 mod，且版本一致
- 外观保存在枪这件物品上，随枪转手，也随枪到别的世界和服务器。那里没有枪上的自定义外观时，枪显示原样，记录保留
