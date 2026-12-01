# BBS dof Addon

为 [BBS FS](https://www.curseforge.com/minecraft/mc-mods/bbs-mod)（Minecraft 视频制作模组）开发的**景深（Depth of Field）附加组件**。纯客户端 addon，不修改 BBS 本体。

A client-side depth-of-field addon for the BBS FS Minecraft mod. It does not patch or replace BBS itself — it plugs into BBS's film editor as an addon.

## 功能

- **景深开关与参数**：虚化倍数、焦距、对焦速度等均可调节，并支持像 BBS 原生参数一样打轨道 / 关键帧。
- **对焦模式**
  - 自动对焦：按预览画面中心自动合焦。
  - 手动对焦：直接调节焦距。
  - 半自动点选对焦：在预览画面上点击方块或实体即可对焦，对焦框为矩形取景框，颜色与界面主题同步。
- **目标追踪**
  - 点选对焦后可勾选「追踪」，镜头或目标移动时焦点始终锁定在该方块 / 实体上。
  - 实体追踪：仅针对玩家手动添加的人形模型（回放编辑器中的模型），勾选后对焦框随模型动作实时跟随。
  - 目标出画时参数区底部以红字提示「目标丢失」，对焦框停在预览画面内并停止跟踪。
- **画质与性能**
  - TAP 采样数量可实时调节，用于平衡虚化的像素感与边缘羽化平滑度。
  - 针对与光影（shader）同时使用时的 GPU 占用做了优化。
- **界面适配**：在回放编辑器中隐藏对焦框，避免占用鼠标。

## 版本目录

| 目录 | Minecraft | BBS FS | 说明 |
| --- | --- | --- | --- |
| `bbs-dof-1.21.11` | 1.21.11 | 2.7-1.21.11 | 主开发版本 |
| `bbs-dof-1.21.1` | 1.21.1 | 2.7-1.21.1 | 同步版本 |
| `bbs-dof-1.20.1` | 1.20.1 | 2.7-1.20.1 | 同步版本 |

三个工程结构一致，仅 Minecraft / Yarn / Fabric API / BBS 版本号不同。

## 构建

环境要求：JDK 21。

1. 先构建并发布 BBS FS 到本地 Maven 仓库（在 BBS 源码目录执行）：

   ```bash
   ./gradlew publishToMavenLocal
   ```

2. 进入对应版本目录构建：

   ```bash
   cd bbs-dof-1.21.11
   ./gradlew build
   ```

   产物位于 `build/libs/bbsdof-1.0.0-<minecraft>.jar`。

3. 将 jar 放入 `mods` 目录，并确保已安装对应版本的 BBS FS 与 Fabric API。

> 依赖项：Fabric Loader >= 0.16.0、Fabric API、BBS FS >= 2.7（对应 Minecraft 版本）。

## 许可

本项目基于 [MIT License](LICENSE) 开源。
