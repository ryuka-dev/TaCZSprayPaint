# 发愤涂枪（TaCZ Spray Paint）

[English](README.md) | 中文

[永恒枪械工坊：Zero](https://modrinth.com/mod/timeless-and-classics-zero)（TaCZ）的附属 mod，为枪械添加喷漆外观。

![检视四把喷过漆的枪](docs/media/grid_inspect.gif)

## 物品

- **喷漆罐**：给枪喷一个随机外观。每个外观的图案、等级和磨损分别随机，因此每把枪的结果都不相同。同一把枪可以反复喷涂。
- **喷漆箱**：一次给出十个外观，玩家从中选择一个应用到枪上。
- **去漆剂**：清除枪上的外观。

使用方法：主手持有物品，副手持枪，长按右键，准星外的圆环显示还要按住多久。每次使用消耗一个。喷涂后会显示喷好的枪和磨损；按任意键可以跳过，结果会发送到聊天栏。

以上是默认的喷漆模式。

![喷漆抽到金](docs/media/reveal_gold.gif)

![喷漆箱十选一](docs/media/case_pick.gif)

![同一外观的四种磨损](docs/media/wear_titanium.gif)

外观只改变枪显示出来的样子：颜色，以及手绘外观里哪些部位透明或隐藏。枪包的模型文件、动画、声音和枪械属性都不变。

## 在解锁模式的服务器上

服务器和整合包可以改用解锁模式。这种模式下，喷漆罐和喷漆箱不喷在某一把枪上，而是为玩家解锁外观，使用时不需要手持枪械。按 `U` 打开“我的外观”，把解锁的外观设置给单把枪械、枪械类型或所有枪械；枪显示拿着它的玩家的设置，交给别人后显示那个人的设置。

- 解锁的外观不抽取磨损，按最新的样子显示，同一个图案没有好坏之分。
- 除了喷漆罐，也可以用漆券抽取。用漆券抽到重复的外观会返还颜料，颜料可以换成漆券，或者用来解锁指定的图案。
- 漆券从哪里获得、价格、保底和兑换规则，由服主决定。`/taczspray odds` 显示概率、保底和自己的进度。

## 配置

本 mod 通过 `config/taczspray/` 中的文件进行配置，不需要编写代码。客户端也不需要额外安装任何内容：玩家进入服务器时，服务端会把自定义外观发送给客户端。

- **自定义外观**：一个文件夹，内含可平铺的 `pattern.png` 和简短的 `finish.json`。
- **手绘外观**：手持一把枪执行 `/taczpaint new <名字>`，在 Blockbench 里直接往枪上画，每次保存后游戏里的枪都会随之更新。手绘外观还可以把枪的某些部位做成玻璃、隐藏掉，或者在枪里放一个物品；这些效果只有持枪的人在第一人称下能看到，别的玩家看到的枪仍是实心的。
- **系列**：一组外观及其概率，类似武器箱。
- **指定外观的喷漆罐**，以及用于商店、开箱、奖励的 `/taczspray give` 指令。
- **设置**：合成开关、等级与磨损的概率、普通喷漆罐的抽取范围、是否显示磨损。
- **解锁模式**：价格、保底、返还和兑换、两种货币的名称；从记分项存入漆券；玩家解锁外观时执行指令。每个世界有自己的模式，切换模式不会删除任何东西。
- **抽取记录**：服务端记录每一次抽取，用 `/taczspray log` 查看。
- **其他枪包的枪**：可以显示图案外观。这是实验性功能，本 mod 按模型部件的名称推测哪里上漆，也可以用文件指定。
- **玩家自己的设置**，在这个玩家游戏目录的 `config/taczspray/client.toml` 里：开着光影包时，如果上了漆的枪上的玻璃显示成
  一个洞、一片黑色或者闪烁，把 `see_through_glass` 改成 `false`；`painted_display_guns` 决定 TaCZ 的挂板和展示柜上有几把
  上漆枪显示外观（默认最近的 32 把），`painted_held_guns` 决定其他玩家、生物和盔甲架身上有几把显示外观（默认最近的 38 把）。
  常用的几项也在游戏“模组”列表里本 mod 的设置页中。

怎样做自己的外观，见[外观制作说明](docs/making-finishes.zh_cn.md)（[English](docs/making-finishes.md)），里面是一步一步的做法。设置、系列和指令见[配置说明](docs/server-owners.zh_cn.md)（[English](docs/server-owners.md)）。首次启动时，mod 也会把这两份说明和几个示例写入 `config/taczspray/examples/`。

## 语言

英文和简体中文为人工撰写。其余 18 种是 TaCZ 自带的语言，由机器翻译，再逐条回译检查。「枪」沿用 TaCZ 的译法，「主手」「副手」沿用 Minecraft 的译法，使两个 mod 在同一语言下用词一致。

欢迎指正翻译。每种语言是 `common/src/main/resources/assets/taczspray/lang/` 中的一个文件，游戏内按 F3+T 可重新加载。文件中缺少的条目显示为英文。

## 下载

[GitHub Releases](https://github.com/ryuka-dev/TaCZSprayPaint/releases)。每个 Minecraft 版本各有一个文件：
`taczspray-forge-1.20.1-<版本>.jar` 或 `taczspray-neoforge-1.21.1-<版本>.jar`。

## 运行环境

- Minecraft 1.20.1，Forge 47：永恒枪械工坊：Zero 1.1.6-hotfix、1.1.7-hotfix、1.1.7-hotfix2、1.1.8-hotfix、1.1.8-hotfix2、1.2.0-hotfix 或 1.2.0-hotfix2
- Minecraft 1.21.1，NeoForge 21.1.172 或更新：永恒枪械工坊：Zero 1.2.0-hotfix 或 1.2.0-hotfix2
- 永恒枪械工坊：Zero 须为未经修改的正式版
- 服务端和客户端都需要安装

## 许可证

除下面列出的以外，代码和数据都采用 GPL-3.0，与永恒枪械工坊：Zero 相同。

本 mod 中有两样东西是为 TaCZ 默认枪包制作的。该枪包由 Serene Wave Studio 与 Timeless Squad 制作（美术：NekoCrane、Receke、Pos_2333），采用 [CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/) 许可：

- `common/src/main/resources/assets/taczspray/finishes/layouts.json`：对枪包中本 mod 会喷涂的每把枪，记录其贴图尺寸，以及其模型各个面在贴图上位置的 SHA-256 摘要，由枪包的模型计算得出。本 mod 用它检查手绘外观与已安装的枪是否吻合。
- `common/src/main/resources/assets/taczspray/painted/` 中的手绘外观。它们是本 mod 自己绘制的图，颜色都不取自枪包的贴图，但每一张都是照着枪包中某把枪的贴图布局绘制的，保留了其轮廓。

这两样以该枪包的许可分享，仅限非商业用途；详细说明见 `finishes` 文件夹中的 `NOTICE.txt`。本 mod 不包含枪包的模型文件与贴图文件；说明文档的部分配图中有枪包的枪，这些枪仍归枪包的许可。1.3 及以前，本 mod 还附带由枪包模型生成的区域文件（每把枪哪些面要喷涂、在贴图上的位置）。从 1.4 起，这些改为由游戏根据已安装的枪包计算：在玩家本机上计算，或由整合包作者算好后随整合包附带。外观喷涂到已安装枪包的贴图上。

关于本 mod 当时附带的区域文件、手绘外观以及介绍页上的图片，已在 [MCModderAnchor/TACZ#830](https://github.com/MCModderAnchor/TACZ/issues/830) 询问过 TaCZ 的开发者。一位开发者答复：附属模组在必要时使用默认枪包的资产，或在其基础上制作内容，他们不反对，只要不拿去出售；同时说明这并非正式授权，因为资产由多人完成，无法代表所有作者。如枪包的任何作者希望修改此处的内容，请提交 issue。
