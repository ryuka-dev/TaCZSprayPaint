# TaCZ Spray Paint 配置说明

本文说明本 mod 的配置文件与指令：合成开关、概率、系列、自定义外观、手绘外观，以及发放喷漆罐。配置全部通过文件完成，不需要编写代码；客户端也不需要额外安装任何内容。

## 配置目录

配置文件放在 `config/taczspray/` 中。专用服务端是服务端目录下的 `config/taczspray/`，单人游戏是游戏目录下的 `config/taczspray/`。

```
config/taczspray/
  settings.toml          设置：合成开关、概率、普通喷漆罐的抽取范围
  series/<编号>.json     系列（类似武器箱）
  finishes/<编号>/       自定义外观，每个外观一个文件夹：pattern.png 与 finish.json
                         （手绘外观则是 paint.png）
  studio/<名字>/         手绘外观的工作文件夹（不会被加载）
  examples/              本说明与示例（不会被加载）
```

玩家进入服务器时，服务端会把系列名、自定义外观的名字和图案发送给客户端。

## 生效方式

修改后执行 `/reload` 或重启即可生效。某个文件有错误时只跳过该文件，日志中会写明文件名和错误原因，其他文件照常加载。

## 示例

首次启动时，mod 会把本说明和几个示例写入 `config/taczspray/examples/`。这个文件夹里的内容不会被加载。要启用某个示例，把它复制到 `examples/` 外的对应位置：

- `examples/series/metal.json` 复制到 `config/taczspray/series/metal.json`
- `examples/finishes/example_copper/` 整个文件夹复制到 `config/taczspray/finishes/example_copper/`

删除 `examples/` 后不会再次生成。

## 设置（`settings.toml`）

该文件在首次启动时生成，文件中附有各项说明。

| 设置 | 默认值 | 说明 |
|---|---|---|
| `[crafting] spray_can` | `true` | 是否允许合成喷漆罐。关闭后配方不存在（配方书和 JEI 中也不显示），喷漆罐只能通过 `/taczspray give` 获得 |
| `[crafting] spray_case` | `true` | 是否允许合成喷漆箱（8 个喷漆罐加 1 颗钻石）。喷漆箱一次给出十个外观，玩家从中选择一个 |
| `[crafting] paint_remover` | `true` | 是否允许合成去漆剂 |
| `[odds] grades` | `[]` | 五档外观等级（制式、改型、定制、珍藏、孤品）的权重。留空时使用默认值 `[79.92, 15.98, 3.2, 0.64, 0.26]`。权重可以为 0，总和不必为 100。权重为 0 的等级不会从普通喷漆罐中出现，也不会从没有设置 `grades` 的系列中出现；指定外观的喷漆罐不受此项影响 |
| `[odds] wear_bands` | `[]` | 五档成色（崭新出厂、略有磨损、久经沙场、破损不堪、战痕累累）的权重。留空时使用默认值 `[3, 24, 33, 24, 16]`。例如 `[3, 24, 33, 0, 0]` 表示不出现最旧的两档。设置了 `wear` 范围的自定义外观，只在该范围内按这些权重取值；范围全部落在权重为 0 的档内时，以范围为准 |
| `[plain_can] series` | `""` | 普通喷漆罐从哪个系列中抽取。普通喷漆罐指合成得到的喷漆罐，以及发放时没有指定系列或外观的喷漆罐。留空时从全部外观中抽取（设置了 `"plain_cans": false` 的自定义外观除外）。填写的系列不存在时，普通喷漆罐无法使用，并会提示原因 |

无效的值（例如负数权重、权重不是五个）不会生效，日志中会写明原因。文件内容保持原样，不会被自动改写。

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

## 指令

### 发放喷漆罐与喷漆箱

```
/taczspray give <玩家> [数量]                  普通喷漆罐
/taczspray give <玩家> series <系列> [数量]    指定系列的喷漆罐
/taczspray give <玩家> look <图案> [数量]      指定外观的喷漆罐
/taczspray give <玩家> case ...                同上，发放的是喷漆箱
```

例如 `/taczspray give @a case series metal 1` 给所有玩家各一个 `metal` 系列的喷漆箱。

- 需要权限等级 2。系列和图案可以用 Tab 补全
- 商店、开箱、投票奖励、任务等任何能执行指令的插件或 mod 都可以调用
- 玩家背包放不下时，物品掉落在玩家脚下

### 选择喷漆箱的结果

`/taczspray choose`：重新打开喷漆箱的选择界面。所有玩家都可以使用，执行时需要手持那把枪。喷漆箱给出的十个外观在玩家选择之前保存在枪上，关闭界面不会丢失。

### 喷漆规则

- 指定外观的喷漆罐，磨损和图案位置仍是随机的，因此每把枪的结果都不相同。指定外观的喷漆箱给出该外观的十种不同磨损
- 喷漆罐无法用于玩家手中的枪时，会提示原因，并且不会被消耗。这些情况包括：系列已被删除、系列中没有这把枪的外观、这把枪没有指定的外观

### 内置图案

`sakura`、`celadon`、`ice`、`rust`、`lava`、`neon`、`hazard`、`candy`、`marble`、`brass`、`dots`、
`sunset`、`waves`、`tartan`、`brushed`、`chrome`、`anodized`、`gold`、`titanium`。自定义外观的图案名是 `custom_<文件夹名>`。

## 系列（`series/<编号>.json`）

系列是一组图案及其概率，类似武器箱。文件名就是系列编号，只能使用小写字母、数字和 `_`。

```json
{
  "v": 1,
  "name": {"en_us": "Metal Collection", "zh_cn": "金属收藏"},
  "looks": ["brushed", "chrome", "anodized", "gold", "titanium", "custom_example_copper"],
  "grades": [0, 50, 35, 15, 0]
}
```

- `name`：系列名，显示在喷漆罐的悬停说明中。可以只写一个名字，也可以按语言分别写。语言使用游戏的语言代码（`en_us`、`zh_cn`、`de_de` 等）。没有写玩家所用语言时，先使用同一语言的其他变体（例如繁体中文玩家看到 `zh_cn` 的名字），再使用英文
- `looks`：系列包含的图案。每把枪只会喷出其中这把枪有的图案。不存在的图案会被跳过，日志中会说明
- `grades`（可选）：五个等级权重，写法与设置中的 `[odds] grades` 相同。不写时使用设置中的值；设置中也没有写时使用默认值

## 自定义外观（`finishes/<编号>/`）

每个外观一个文件夹，内含 `pattern.png` 和 `finish.json` 两个文件。文件夹名只能使用小写字母、数字和 `_`，最多 40 个字符。外观的图案名是 `custom_<文件夹名>`，在系列、指定外观的喷漆罐和指令中都使用这个名字。

**`pattern.png`**：可以无缝平铺的正方形图片，边长 8 到 128 像素，会像内置图案一样在枪上重复铺开。透明度无效。枪原有的明暗、磨损和脏污会叠加在图案上，因此纯色图案也有不错的效果。

**`finish.json`**：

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

`v` 和 `grade` 为必填项，其余均可省略：

| 字段 | 默认值 | 说明 |
|---|---|---|
| `name` | 文件夹名 | 外观名。可以只写一个，也可以按语言分别写 |
| `grade` | （必填） | 等级：1 制式、2 改型、3 定制、4 珍藏、5 孤品。决定名字的颜色和出现概率 |
| `cover` | `"shell"` | 喷涂范围。`"shell"` 只喷枪的外壳，与低等级外观相同；`"full"` 喷整把枪 |
| `wear` | `[0, 1]` | 磨损的最小值和最大值 |
| `guns` | 所有枪 | 适用的 TaCZ 枪械编号。只支持有内置外观的枪（即默认枪包中的枪）；其他枪会被跳过，日志中会说明 |
| `projection` | `"box"` | 图案的铺法。`"side"` 从枪的侧面整体投射，条纹、波浪等图案方向一致；`"box"` 每个面按各自的方向铺 |
| `pixel` | `0.25` | 图案中一个像素在枪上的大小，单位是模型单位（1/16 方块），范围 0.05 到 2 |
| `anim` | 无 | 动态效果，最多 8 个，见下文 |
| `material` | 普通漆面 | 在支持 LabPBR 的光影包下的材质：`smoothness` 为光滑度（0 到 1），`metal` 表示是否为金属。不使用这类光影包时没有影响 |
| `plain_cans` | `true` | 设为 `false` 时，普通喷漆罐不会喷出这个外观，只能通过系列、指定外观的喷漆罐或指令获得 |

`anim` 中每一项的 `type` 可以是：

| `type` | 效果 | 参数 |
|---|---|---|
| `sweep` | 沿枪身扫过的亮带，适合金属 | `period` 周期（秒）；`width` 宽度（模型单位，最大 64）；`strength` 强度（0 到 1） |
| `pulse` | 周期性发光 | `period`；`amount` 亮度（0 到 2） |
| `hue` | 颜色来回变化 | `period`；`degrees` 色相变化幅度（-180 到 180） |
| `flow` | 图案流动 | `speed` 速度（每秒移动的图案像素数，-64 到 64） |

`period` 必须大于 0，最大 3600。

自定义外观最多 64 个（含手绘外观）；超过 1 MB 的 `pattern.png` 不会被读取。执行 `/reload` 后，玩家无需重新进入服务器即可看到新外观，也不需要资源包。

## 手绘外观

除了平铺的图案，外观也可以像画皮肤一样直接画在某一把枪上。绘制在 [Blockbench](https://www.blockbench.net/) 里完成，游戏保持运行，每次保存后手里的枪都会随之更新。任何玩家都可以使用，单人游戏和任意服务器上都行：下面的指令在玩家自己的电脑上执行，不需要权限。能手绘的是本 mod 有外观的枪，也就是 TaCZ 自带枪包里的枪。

### 绘制

1. 在游戏里手持想画的枪，执行 `/taczpaint new <名字>`。名字只能使用小写字母、数字和 `_`，最多 40 个字符。mod 会写出工作文件夹 `config/taczspray/studio/<名字>/`，聊天栏的提示里有一个链接，点击会打开模型所在的文件夹。
2. 在 Blockbench 中打开工作文件夹里的 `models/gun.geo.json`（文件 > 打开模型，或直接把文件拖进去），枪会带着贴图显示出来。需要使用桌面版：网页版无法把贴图保存回文件。
3. 切换到绘画模式，直接在枪上画，按 Ctrl+S 保存。约一秒后，游戏里手持的枪以及视野内所有同型号的枪都会显示画上去的内容。
4. `/taczpaint wear <0 到 1>` 按指定的磨损度预览，例如 `/taczpaint wear 0.6`。
5. `/taczpaint stop` 关闭手绘，枪恢复原来的样子；退出世界时也会关闭。之后可以用 `/taczpaint open <名字>` 接着画。

只有画过的地方会成为外观，其余部分保持枪原本的样子。没有磨损时，游戏里的效果与 Blockbench 中一致，每个面都是画上去的样子；磨损和脏污与其他外观一样叠加。想让某处恢复成枪原来的样子，把那里擦除即可：保存的贴图里透明的位置视为没有画。想整体重来，把工作文件夹里的 `original.png` 复制并覆盖 `textures/entity/gun.png`。全部擦掉以后，外观文件夹里的 `paint.png` 也会被移除。

需要更精细的细节时，可以把贴图放大到 2 倍或 4 倍：右键点击纹理 > 调整纹理大小...，**模式**选**缩放**，宽高都乘以 2 或 4。最长边不能超过 1024 像素，所以贴图本身是 512 像素的枪只能放大到 2 倍。此外，一张图压缩后不能超过 1 MB，否则无法发给玩家；在大尺寸贴图上大面积使用噪点或细腻渐变可能会超出，游戏里会给出提示，改用更平整的颜色或更小的尺寸即可。

工作文件夹里是枪包自带的模型和贴图，因此只留在自己的电脑上。其中的 `original.png` 和 `studio.json` 不要改动。

### 外观文件夹

每次保存时，外观也会写入 `config/taczspray/finishes/<名字>/`：

- `paint.png`：只包含画上去的部分，其余位置透明。每次保存都会重写。
- `finish.json`：只在第一次写出，等级默认为最高，之后可以自行修改。手绘打开期间，修改会直接反映在游戏里。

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

`gun` 和 `layout` 表示这张图是为哪把枪、按哪种贴图排布画的，由 mod 填写，不要改动。`name`、`grade`、`wear`、`anim`、`material`、`plain_cans` 的用法与其他自定义外观相同。`cover`、`projection`、`pixel`、`guns` 和 `flow` 效果只属于图案：手绘外观里出现其中任何一项都会被拒绝。手绘打开期间，游戏会提示 `finish.json` 哪里有误，并先不采用它继续预览；在服务器上则是日志里说明原因，这个外观不会加载。

同一文件夹里如果有 `pattern.png`，它会作为揭晓界面上的小色块。它必须和其他图案图片一样合乎要求（正方形，边长 8 到 128 像素），否则整个外观不会加载。没有的话，色块由画上去的颜色生成。

### 使用

- 单人游戏中文件夹已经在正确的位置：重新进入世界或执行 `/reload` 后，这个外观就会和其他外观一样从喷漆罐中出现。`/taczspray give @s look custom_<名字>` 可以直接获得指定这个外观的喷漆罐。这两条指令都需要世界允许作弊。
- 服务器上，把 `config/taczspray/finishes/<名字>/`（不是工作文件夹）复制到服务端的 `config/taczspray/finishes/` 中，然后执行 `/reload`。玩家不需要任何额外文件，服务端会把图发送给客户端。图是分批发送的，所以在手绘外观又多又大的服务器上，最后几个会在进服几秒后才显示出来。

手绘外观只属于一把枪。不同版本的 TaCZ 有时会调整某把枪的贴图排布；在排布不同的版本上，为这把枪画的外观不会加载，日志里会说明原因。超过 4 MB 的 `paint.png` 不会被读取；压缩后单张图最多 1 MB，所有手绘外观合计最多 8 MB。

## 其他

- 喷漆罐、喷漆箱和去漆剂每次使用消耗一个，同一把枪可以反复喷涂。创造模式下不消耗
- 外观只改变颜色，不改变模型、动画和枪声。卸载本 mod 后，所有枪恢复原样
- 服务端和所有客户端都需要安装本 mod，且版本一致
