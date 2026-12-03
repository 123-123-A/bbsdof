# BBS dof Addon

为 [BBS FS](https://www.curseforge.com/minecraft/mc-mods/bbs-mod)（Minecraft 视频制作模组）开发的**景深（Depth of Field）附加组件**。纯客户端 addon，不修改 BBS 本体。

A client-side depth-of-field addon for the BBS FS Minecraft mod. It does not patch or replace BBS itself — it plugs into BBS's film editor as an addon.

## 功能

- **景深开关与参数**：虚化倍数、对焦距离、对焦速度、采样数均可调节，并支持像 BBS 原生参数一样打轨道 / 关键帧。
- **对焦模式**
  - 手动：直接调节对焦距离。
  - 中心 / 区域：按预览画面中心自动合焦。
  - 最近 / 最远 / 平均：按画面深度自动选择对焦平面。
  - 点选：在预览画面上点击方块或实体即可对焦，对焦框为矩形取景框，颜色与界面主题同步。
- **目标追踪**
  - 点选对焦后可勾选「追踪」，镜头或目标移动时焦点始终锁定在该方块 / 实体上。
  - 实体追踪：仅针对玩家手动添加的人形模型（回放编辑器中的模型），勾选后对焦框随模型动作实时跟随。
  - 目标出画时参数区底部以红字提示「目标丢失」，对焦框停在预览画面内并停止跟踪。
- **移轴（Tilt-Shift）**
  - 以开关形式启用，打开后在参数区展开详细设置，并在预览画面上显示一个可拖动的四边形。
  - 四种模式：清晰带、焦轴、反向、矩形辅助框。
  - 预览内可直接拖动四个角改变形状；鼠标在框内按住即可整体平移，不必逐个拖角。
  - 支持偏移量、Tilt 旋转、Lens 偏移（横向 / 纵向）、对焦与显示开关。
  - 矩形辅助框为傻瓜模式：只需要拖动框，框内始终清晰，框外向四周逐渐虚化，没有多余参数。
- **画质与性能**
  - 采样数量可实时调节，用于平衡虚化的像素感与边缘羽化平滑度。
  - 针对与光影（shader）同时使用时的 GPU 占用做了优化。
- **界面适配**：在回放编辑器中隐藏对焦框，避免占用鼠标。

## 更新记录

### 1.2.2

- 新增移轴（Tilt-Shift）功能，包含清晰带 / 焦轴 / 反向 / 矩形辅助框四种模式。
- 矩形辅助框支持框内直接拖动平移，框内清晰、框外从边缘向外逐渐虚化。
- 修复：对焦模式被旧关键帧轨道静默覆盖，导致选择「点选」后点击预览仍然整屏虚化的问题。
- 修复：移轴纵向与预览上下方向相反的问题。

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

   产物位于 `build/libs/bbsdof-1.2.2-<minecraft>.jar`。

3. 将 jar 放入 `mods` 目录，并确保已安装对应版本的 BBS FS 与 Fabric API。

> 依赖项：Fabric Loader >= 0.16.0、Fabric API、BBS FS >= 2.7（对应 Minecraft 版本）。

## 许可

本项目基于 [MIT License](LICENSE) 开源。
