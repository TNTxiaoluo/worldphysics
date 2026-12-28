# World Physics 世界物理

让整个 Minecraft 世界都有物理效果的模组：没有支撑的东西会真的倒下、砸下来，太重会断。

作者：**TNTxiaoluo**　当前版本：**1.0.0**

[English below](#english)

![四分之一方块](docs/quarters.png)

## 支持的版本和前置模组

| | 支持范围 | 测试时用的版本 |
|---|---|---|
| Minecraft（Java 版） | 只支持 1.21.1 | 1.21.1 |
| 加载器 NeoForge | 21.1.228 及以上的 21.1.x | 21.1.269 |
| **前置模组 [Sable](https://modrinth.com/mod/sable)（必装）** | 2.0.7 及以上、2.1.0 以下 | 2.0.7 |
| Java | 21 | 21 |

- 不支持 Fabric、Forge，也不支持其他 Minecraft 版本。
- 除了 Sable 不需要别的前置。机械动力（Create）可装可不装。
- 联机时服务器和每个玩家都要安装本模组和 Sable。
- 如果装了 Sodium（钠），Sable 要求它是 0.8.14-beta.3 或更新的版本。

## 有什么效果

- **失去支撑就倒塌**：砍断树、挖掉柱子，上面的部分会变成物理结构倒下。
- **斜着砍**：每次只砍掉四分之一，朝砍的方向倒。其他完整方块也可以这样挖。潜行时一下挖掉整格。
- **四分之一方块**：砍下来的碎块可以放回缺口、单独放成小斜坡，也可以四块合成一个完整方块。
- **太重会断**：每种材料都有承重极限。悬空太长或挂得太重就会断，泥土最弱，原木和金属结实得多。
- **会砸伤人**：倒下来的东西能砸伤甚至砸死玩家和生物。

## 安装

1. 安装 Minecraft 1.21.1 的 NeoForge（21.1.228 或更新的 21.1.x）。
2. 把前置模组 Sable 2.0.7 和本模组的 jar 一起放进 `mods` 文件夹。

**装进已有存档之前请先备份。** 悬空很长的建筑，在附近放置或拆除方块时可能会塌。

## 设置

游戏里打开“选项”，点“世界物理设置…”。可以开关每种效果，也可以调整材料结实程度、砸伤倍率和结构数量上限。

命令：`/worldphysics` 查看状态，`/worldphysics on` 和 `/worldphysics off` 开关，`/worldphysics clear` 删除已经倒塌的结构。

## 自己编译

需要 JDK 21 和 Gradle 8.14。把 `sable-neoforge-1.21.1-2.0.7.jar` 放进 `libs` 文件夹，然后运行：

```
gradle build
gradle runGameTest
```

## 许可证

本模组的代码使用 [MIT 许可证](LICENSE)。Sable 是 ryanhcode 等人的独立作品，有自己的许可证，本仓库不包含它。本模组与 Sable 的作者、Mojang 和 Microsoft 无关。

---

## English

Physics for the whole Minecraft world: whatever loses its support really topples and falls, and overloaded blocks break.

Author: **TNTxiaoluo**. Current version: **1.0.0**.

| | Supported | Tested with |
|---|---|---|
| Minecraft (Java Edition) | 1.21.1 only | 1.21.1 |
| NeoForge | 21.1.228 or a later 21.1.x | 21.1.269 |
| **[Sable](https://modrinth.com/mod/sable) (required)** | 2.0.7 up to, but not including, 2.1.0 | 2.0.7 |
| Java | 21 | 21 |

Fabric, Forge and other Minecraft versions are not supported. Create is optional. In multiplayer, the server and every player need both this mod and Sable. If you use Sodium, Sable requires 0.8.14-beta.3 or later.

- **Collapse**: cut a tree or remove a pillar, and whatever stood on it falls as a physics structure.
- **Slanted chopping**: every hit takes a slanted quarter off a block, and trees fall towards the cut. Sneak to break blocks whole.
- **Quarters**: put them back into a cut, place them as small slopes, or craft four into a full block.
- **Load limits**: every material has a strength. Overhangs that are too long or carry too much break.
- **Crushing**: falling structures hurt players and mobs.

**Installation**: put this mod and Sable 2.0.7 into the `mods` folder. Back up existing worlds first: long overhangs may collapse when blocks near them change.

**Settings**: Options > World Physics. **Commands**: `/worldphysics` shows the status, `/worldphysics on` and `/worldphysics off` switch it, `/worldphysics clear` removes collapsed structures.

**Building**: JDK 21 and Gradle 8.14. Put `sable-neoforge-1.21.1-2.0.7.jar` into `libs`, then run `gradle build`. Run the tests with `gradle runGameTest`.

**Licence**: [MIT](LICENSE). Sable is a separate work with its own licence and is not included here. Not affiliated with the authors of Sable, Mojang or Microsoft.
