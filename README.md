# World Physics 世界物理

让整个 Minecraft 世界都有物理效果的模组：没有支撑的东西会真的倒下、砸下来，太重会断。

作者：**TNTxiaoluo**　当前版本：**2.0.0-beta7（测试版）**

[English below](#english)

2.0.0 使用自己写的物理引擎，**不再需要 Sable**。

## 支持的版本和前置模组

| Minecraft（Java 版） | 加载器 | 还需要 | Java |
|---|---|---|---|
| 1.12.2 | Forge 14.23.5.2860 | 无 | 8 |
| 1.21.1 | NeoForge 21.1.228 及以上的 21.1.x | 无 | 21 |
| 1.21.2 到 1.21.11 | Fabric Loader 0.20.1 及以上 | Fabric API | 21 |
| 26.1 到 26.4.1 | Fabric Loader 0.20.1 及以上 | Fabric API | 25 |

- 每个文件只能用于文件名里写的 Minecraft 版本，放错版本时 Fabric 会提示需要哪个版本。
- 每个版本只支持上表里写的那一种加载器。
- 联机时服务器和每个玩家都要安装。
- 光影：用 Complementary Unbound r5.5.1 在 1.12.2（OptiFine G5）、1.21.8 和 26.4.1（都是 Iris 加 Sodium）上试过，正常。其他版本和其他光影包没有试过。

## 有什么效果

- **失去支撑就倒塌**：砍断树、挖掉柱子，上面的部分会倒下、滑动、滚动、摔碎。
- **斜着砍**：每次只砍掉四分之一，朝砍的方向倒。其他完整方块也可以这样挖。潜行时一下挖掉整格。
- **四分之一方块**：砍下来的碎块可以放回缺口、单独放成小斜坡，也可以四块合成一个完整方块。
- **太重会断**：每种材料都有承重极限。悬空太长或挂得太重就会断。
- **一栋撞塌另一栋**：大型倒塌物会撞坏碰到的墙，旁边的楼也可能跟着塌。小东西只会弹开。这个效果可以单独关掉。
- **会砸伤人**：倒下来的东西能砸伤甚至砸死玩家和生物。
- **倒塌物还能用**：可以站上去、继续挖、往上放方块；门、拉杆、按钮、箱子、熔炉、活塞和红石都能用。
- **和周围的世界相连**：倒塌物上的活塞能推动地面上的方块和别的倒塌物，红石线能隔着缝隙接上，漏斗能从倒塌物的箱子里抽东西，倒在上面的水会留在上面流动。
- **火和岩浆**：倒塌物会着火；木头会浮在岩浆上烧掉。

## 下载 / Download

| Minecraft | 加载器 / Loader | 文件 / File |
|---|---|---|
| 1.12.2 | Forge | [worldphysics-forge-1.12.2-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-forge-1.12.2-2.0.0-beta7.jar) |
| 1.21.1 | NeoForge | [worldphysics-1.21.1-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-1.21.1-2.0.0-beta7.jar) |
| 1.21.2 | Fabric | [worldphysics-fabric-1.21.2-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.2-2.0.0-beta7.jar) |
| 1.21.3 | Fabric | [worldphysics-fabric-1.21.3-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.3-2.0.0-beta7.jar) |
| 1.21.4 | Fabric | [worldphysics-fabric-1.21.4-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.4-2.0.0-beta7.jar) |
| 1.21.5 | Fabric | [worldphysics-fabric-1.21.5-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.5-2.0.0-beta7.jar) |
| 1.21.6 - 1.21.8 | Fabric | [worldphysics-fabric-1.21.6-1.21.8-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.6-1.21.8-2.0.0-beta7.jar) |
| 1.21.9 | Fabric | [worldphysics-fabric-1.21.9-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.9-2.0.0-beta7.jar) |
| 1.21.10 | Fabric | [worldphysics-fabric-1.21.10-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.10-2.0.0-beta7.jar) |
| 1.21.11 | Fabric | [worldphysics-fabric-1.21.11-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-1.21.11-2.0.0-beta7.jar) |
| 26.1 - 26.1.1 | Fabric | [worldphysics-fabric-26.1-26.1.1-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-26.1-26.1.1-2.0.0-beta7.jar) |
| 26.1.2 | Fabric | [worldphysics-fabric-26.1.2-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-26.1.2-2.0.0-beta7.jar) |
| 26.2 | Fabric | [worldphysics-fabric-26.2-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-26.2-2.0.0-beta7.jar) |
| 26.3 | Fabric | [worldphysics-fabric-26.3-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-26.3-2.0.0-beta7.jar) |
| 26.4 - 26.4.1 | Fabric | [worldphysics-fabric-26.4-26.4.1-2.0.0-beta7.jar](https://github.com/TNTxiaoluo/worldphysics/raw/main/downloads/worldphysics-fabric-26.4-26.4.1-2.0.0-beta7.jar) |

## 安装

1. 安装上表里对应的加载器；Fabric 版还要放入对应版本的 Fabric API。
2. 把对应版本的 World Physics 文件放进 `mods` 文件夹，只放一个。

**装进已有存档之前请先备份。** 悬空很长的建筑，在附近放置或拆除方块时可能会塌。

## 需要知道的规则

- 倒塌物倾斜超过大约 45 度，上面的水会洒光。岩浆不能倒在倒塌物上。
- 倒塌物上的活塞要大致对准东南西北或上下，才能推动地面上的方块。推不动时，倒塌物自己会被顶开。
- 其他大型模组大多没有一起试过。

## 设置

游戏里打开“选项”，点“世界物理设置…”。可以开关每种效果，也可以调整材料结实程度、砸伤倍率和结构数量上限。1.12.2 也是同样的位置。

命令：`/worldphysics` 查看状态，`/worldphysics on` 和 `/worldphysics off` 开关，`/worldphysics clear` 删除已经倒塌的结构。

## 自己编译

- **NeoForge 1.21.1**（仓库主目录）：JDK 21 和 Gradle 8.14，运行 `gradle build`，测试用 `gradle runGameTest`。
- **Fabric**（`fabric` 文件夹）：JDK 25 和 Gradle 9.8，在该文件夹里运行 `gradle build -Pmc=1.21.5`，`-Pmc` 后面写 `fabric/versions` 里的任意一个版本。

- **Forge 1.12.2**（`forge-1.12.2` 文件夹）：这里只有源码（Java 8）。发布的文件是用另外的脚本打包的，文件夹里的 Gradle 配置还没有编译成功过。

物理引擎在 `src/main/java/dev/worldphysics/engine`，NeoForge 和 Fabric 共用，所以请下载整个仓库。1.12.2 有自己的一份。

## 旧版 1.0.0

1.0.0 是基于 [Sable](https://modrinth.com/mod/sable) 的 1.21.1 NeoForge 版，[源码在这里](https://github.com/TNTxiaoluo/worldphysics/tree/49deb7b)。

## 许可证

[MIT 许可证](LICENSE)。1.12.2 的文件里还包含 [JOML](https://github.com/JOML-CI/JOML)，同样是 MIT 许可证。本模组与 Mojang 和 Microsoft 无关。

---

## English

Physics for the whole Minecraft world: whatever loses its support really topples and falls, and overloaded blocks break.

Author: **TNTxiaoluo**. Current version: **2.0.0-beta7 (beta)**. Version 2 has its own physics engine and **no longer needs Sable**.

| Minecraft (Java Edition) | Loader | Also needed | Java |
|---|---|---|---|
| 1.12.2 | Forge 14.23.5.2860 | nothing | 8 |
| 1.21.1 | NeoForge 21.1.228 or a later 21.1.x | nothing | 21 |
| 1.21.2 to 1.21.11 | Fabric Loader 0.20.1 or later | Fabric API | 21 |
| 26.1 to 26.4.1 | Fabric Loader 0.20.1 or later | Fabric API | 25 |

Each file only works with the Minecraft versions in its name. In multiplayer, the server and every player need the mod. Shaders were tried with Complementary Unbound r5.5.1 on 1.12.2 (OptiFine G5), 1.21.8 and 26.4.1 (both Iris with Sodium) and work; other versions and packs are untested, and so are most other mods.

- **Collapse**: cut a tree or remove a pillar, and whatever stood on it falls, slides, rolls and breaks.
- **Slanted chopping**: every hit takes a slanted quarter off a block, and trees fall towards the cut. Sneak to break blocks whole.
- **Quarters**: put them back into a cut, place them as small slopes, or craft four into a full block.
- **Load limits**: every material has a strength. Overhangs that are too long or carry too much break.
- **Chain collapse**: a large falling structure smashes the walls it hits and can bring down the building next to it. This has its own switch.
- **Crushing**: falling structures hurt players and mobs.
- **Fallen structures keep working**: stand on them, mine them, build on them, use their doors, levers, buttons, chests, furnaces, pistons and redstone.
- **Joined to the world around them**: pistons on structures push terrain and other structures, redstone wire connects across the gap, hoppers of the world pull from chests on structures, and water poured on a structure stays and flows there.
- **Fire and lava**: structures catch fire, and wood floats on lava and burns away.

**Installation**: put the one file for your version into the `mods` folder, for Fabric together with Fabric API. Back up existing worlds first: long overhangs may collapse when blocks near them change.

**Good to know**: water runs out of a structure that is tilted by more than about 45 degrees, and lava cannot be poured onto one. A piston on a structure pushes terrain only while it points roughly along the axes of the world; if it cannot push, the structure pushes itself away.

**Settings**: Options > World Physics. **Commands**: `/worldphysics` shows the status, `/worldphysics on` and `/worldphysics off` switch it, `/worldphysics clear` removes collapsed structures.

**Building**: NeoForge 1.21.1 is in the main folder (JDK 21, Gradle 8.14, `gradle build`, tests with `gradle runGameTest`). Fabric is in `fabric` (JDK 25, Gradle 9.8, `gradle build -Pmc=1.21.5` with any version from `fabric/versions`). The source for Forge 1.12.2 is in `forge-1.12.2` (Java 8) with its own copy of the engine; the published file was packed with separate scripts, and the Gradle files there have not been made to work yet. The other two share the engine in `src/main/java/dev/worldphysics/engine`, so get the whole repository.

**Version 1.0.0**, the add-on for Sable: [source](https://github.com/TNTxiaoluo/worldphysics/tree/49deb7b).

**Licence**: [MIT](LICENSE). Not affiliated with Mojang or Microsoft.
