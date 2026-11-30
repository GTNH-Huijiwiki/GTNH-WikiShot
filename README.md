# WikiShot

WikiShot 是一个 **Minecraft 1.7.10 / GT New Horizons 客户端工具**，用来给 Wiki 拍图：
在游戏里选中一个实体、一片方块选区或一台 GregTech 多方块机器，实时预览，然后导出**透明背景 PNG**。

画面由 **Minecraft 和各模组自己的渲染器**绘制到一块离屏帧缓冲上，WikiShot 不重写任何模型或贴图 ——
截出来的图和游戏里看到的是同一套渲染代码。

> 当前版本：**v1.0**（功能冻结，后续以修 bug 为主）。
> 变更记录见 [`CHANGELOG.md`](CHANGELOG.md)。

---

## 目标环境

| 项 | 值 |
| --- | --- |
| Minecraft | 1.7.10 |
| Forge | 10.13.4.1614 |
| 整合包 | GT New Horizons 2.9.0-beta-1（开发与验收环境）|
| **必需依赖** | **Angelica 2.2.10+**（纯 Forge 环境**不受支持**，也不做回退）|
| 可选依赖 | GregTech / StructureLib / BlockRenderer6343（GT 多方块模块）、TecTech / GTNH-Intergalactic / KubaTech（运行特效）、Ender IO（传送机兼容）—— 缺失时对应功能自动隐藏或降级，不会崩溃 |
| 仅开发期 | Angelica dev artifact（编译期引用，不随 JAR 发布）|

**光影（shader pack）开启时 WikiShot 会拒绝渲染**并给出提示，这是有意为之，不是 bug。

## 安装

把 JAR 放进整合包实例的 `mods/` 目录，确保 Angelica 已安装且**未启用光影**。仅客户端需要安装。

## 打开 GUI

快捷键**默认未绑定**。在 `选项 → 控制` 里给 `WikiShot → Open WikiShot` 指定一个按键即可。

开发/调试期也可以用命令：

```text
/wiki gui
```

---

## 五类能力

### 1. 实体证件照

从实时实体注册表里搜索并渲染任意已注册实体，用该实体**原生的 Renderer** 绘制。
支持按本地化名、注册 ID、模组前缀、实现类和分类标签搜索。姿态被冻结，所以每一帧都一样。

### 2. 实体变体

同一个实体的确定性变体各出一张图，目前是原版村民的五种职业。
变体只是在实体构造之后插入一次确定性初始化，不改动渲染链。

### 3. 方块 / 结构选区截图

用**选区棒**在世界里点两个角，把这片区域导入成不可变快照，然后当成普通拍摄对象预览和导出。
快照包含方块、完整 metadata、亮度、红石强度、生物群系和 TileEntity 的 NBT，
半透明方块、液体和 TESR 都按原版规则渲染。

**选区锚点**：放在空的角落上、用选区棒点一下，它会界定选区范围，但**不会出现在导出的图里**。

### 4. 选区内实体

导入选区时可以连同范围内的实体一起冻结并渲染，得到「方块 + TESR + 实体」的完整场景。
参数「包含实体」默认开启，关掉就是纯方块画面。玩家、天气和不可持久化的实体不会被捕获。

### 5. GT 多方块机器

从 GregTech 的注册表读取机器目录，在隔离世界里按 GT / StructureLib 的公开协议**真的把结构搭出来**，
再冻结成场景渲染。可调：

- **结构变体**：同一台机器的不同结构（trigger 堆叠数）；
- **StructureLib 信道**：按信道测量出的不同结构；
- **运行状态**：部分机器可以单独切换停机 / 运行画面 —— 发热线圈（含外域铸造厂会发光的机械方块）、信标光柱、
  转子，以及少数经过验证的**原生运行特效**（太空电梯、纳米锻炉、神之锻炉、鸿蒙之眼）。

运行特效只对**已验证过的机器**开放，其余机器不显示这个参数。鸿蒙之眼环绕的行星由它自带的渲染器随机挑选，
两次导出不一定相同。

另有一个每台机器都有的 **仓室** 参数，决定导出哪几张图：

- **两张**（默认）：一张带仓室（与 NEI 预览一致），一张无仓室（仓室位换成该处本来可放的机械方块，
  文件名带 `_nohatch`）。预览显示带仓室版；
- **带仓室** / **无仓室**：只导出那一张。

只能放仓室的位置（例如工业高炉顶部的消声仓）两张图里都保留。无仓室版就是不向 StructureLib
请求仓室（不带 `gt_hatch` 信道）时搭出的结构；日志里的 `Structure hatches` 行记录各版本实际放了哪些仓室，
如果无仓室版出现空缺，会另记一条 `Hatch-free build leaves positions empty` 警告。
3D 场景总是带仓室版，与这个参数无关。

**开机状态** 参数决定机器是否按工作中的样子拍：

- **自动**（默认）：带仓室版停机、不带任何特效（它同时是 3D 场景的封面）；无仓室版开机 ——
  主机换成工作中的外观，线圈发光，信标开启，转子转动，有已验证运行特效的机器画出特效
  （该档位没有特效的除外，例如纳米锻炉 4 级以下）。转子是动画，两次导出可能停在不同的帧；
- **停机** / **开机**：两种仓室版本都按所选状态拍。

---

## 结构 3D 导出（Lightning 场景）

选区截图、GT 多方块、其他多方块三个模块除了图片，还能把同一个结构导出为 **3D 场景 JSON**，
也就是维基 `{{渲染器}}` 读取的结构数据。点参数区的 **导出 JSON**（Shift+点击加入队列）。

场景由 [Lightning](https://github.com/Windorain/Lightning) 生成：WikiShot 把预览用的隔离世界交给它，
扫描和几何捕获都是 Lightning 自己的实现。WikiShot 只在最后把它的单结构文档改装成查看器的单帧格式
（`format_version` 2.0，方块与贴图数据原样搬进去），原因见下面的“封面与初始视角”。因此需要在 `mods/` 里放一个支持
`MeshCaptureService.finalizeStructureJson(JsonObject, World)` 的 Lightning 构建；没有时只有 JSON 导出不可用。
这个入口目前在 [Windorain/Lightning#1](https://github.com/Windorain/Lightning/pull/1)，官方发布版还没有，
需要从该 PR 的分支构建（`web/` 下先 `corepack pnpm install`，再在 `mod/gtnh` 下 `gradlew assemble`）。
同一个 PR 还修复了 Angelica 下 OBJ 模型（例如血之祭坛）捕获不到几何的问题。

导出日志与批次结果里带有 Lightning 的捕获计数：`placeholders` 是只能用占位方块代替的格数，
`lost` 非 0 表示有格子没有被记录。两者不为 0 时请打开结果检查。

实体类模块导出的是生物而不是方块结构，不支持 3D 场景。

### 封面与初始视角

每次导出 3D 场景，旁边会写出一张与场景同名的 `.webp`：它就是同一结构的带仓室图片（同样的尺寸和机位，
背景固定透明）。同一次导出里如果也导了图片，两者是同一个文件。场景里同时写入初始机位 `embed_initial_view`，
让加载后的第一个画面与这张图对齐。查看器只在单帧格式里读这个机位（读单结构文档时它自己拼元数据，
会丢掉），所以场景用单帧格式写出。

维基侧：场景传到 `Data:Structures/<文件名>.json`，图片传为 `File:<文件名>.webp`。`{{渲染器}}` 对
`structure_` 开头的结构默认取同名 WebP 作封面，并把整张图按高度放进框里（需要对应版本的
`零件:StructureViewerBootstrap.js`）；框比图片窄时两者无法严丝合缝。Java 8 无法编码 WebP，
这时封面按旧约定写成 `Structures-<文件名>.cover.png`。

3D 场景与截图的已知差别：

- 直接调用 OpenGL 绘制的渲染器（例如 SGCraft 星门）录不到几何：整个结构都录不到时导出报失败，
  部分录不到时这些格子是占位方块；
- 灵气节点是一张固定朝向的面片，不会跟着查看器的视角转动；
- 神秘时代等多方块里本身不绘制、由别的格子代画的部件格，在场景里记为空气（日志里的 `invisibleParts`）；
- 封面是 WikiShot 渲染的，查看器的光照与它不完全一样，点开时明暗会有变化；
- 大结构较慢，两千多格的机器需要一到两分钟，期间游戏画面停住。

## 批量与无人值守导出

```text
/wiki batch export <模块ID> <png|webp|json|png+json|webp+json> <all | mod <模组ID> | id <对象ID...> | search <关键词...>>
/wiki batch run
```

`both` 是 `png+json` 的简写。GT 多方块的图片格式按上面的仓室参数展开，默认每台两张。

无人值守时给游戏加 JVM 参数 `-Dwikishot.autorun=<任务文件绝对路径>`。游戏到达主菜单后会打开
（没有则创建一个超平坦创造模式的）指定存档，按任务文件排队导出，结果写入常规的批次报告：

```json
{
  "world": "wikishot-autorun",
  "quit": true,
  "catalogs": ["gregtech_multiblock", "other_multiblock"],
  "exports": [
    { "module": "other_multiblock", "format": "webp+json", "select": ["mod", "AWWayofTime"] },
    { "module": "other_multiblock", "format": "png", "select": ["search", "altar"],
      "azimuth": 0, "elevation": 85, "size": 2048, "suffix": "-top" },
    { "module": "gregtech_multiblock", "format": "webp+json", "select": ["id", "multimachine.assemblyline"],
      "parameters": { "channel.length": "16" } }
  ]
}
```

`parameters` 按参数 ID 设置对象参数（与界面里的参数相同）；写了不存在的参数或取值，这一条整个被拒绝，
并计入结束日志里的 `rejectedEntries`。没写的参数取默认值。

`catalogs` 把模块的对象清单（含 ID）写到 `<游戏目录>/wikishot/catalogs/`。
队列上限 2048 个任务；超出的条目会被拒绝并记日志。

## 最短上手流程

1. 进入世界，确认光影已关闭；
2. 按你绑定的快捷键打开 WikiShot；
3. 顶部下拉选模块（例如 **Entity Portrait**）；
4. 左侧搜索框输入名字，点一行；
5. 右侧预览出图后，拖动调角度、滚轮缩放；
6. 选背景（透明 / 黑 / 白 / 自定义色）与输出尺寸；
7. 点 **Export PNG**。

拍选区则先点 **Get wand** 拿选区棒，在世界里左右键点两个角，回到 GUI 点 **Import region**。

## 导出位置

```text
<游戏目录>/wikishot/exports/<yyyy-MM-dd>/<模块 ID>/<文件名>[-N].png    （或 .webp）
<游戏目录>/wikishot/exports/<yyyy-MM-dd>/<模块 ID>/<文件名>[-N].json   （3D 场景，旁边有同名 .webp 封面）
```

方块结构（选区截图、GT 多方块、其他多方块）的文件名以 `structure_` 开头。GT 多方块是
`structure_<控制器注册名>`，后面按需接上与默认结构不同的部分：结构变体（`_v4`）、信道取值
（`_length16`）、`_nohatch`。默认结构的带仓室版就是 `structure_<注册名>`。其他模块用它们自己的对象名。

## 图片格式

输出区上方的 **PNG / WebP** 按钮选择图片格式，导出、加入队列和“加入筛选结果”都按它来，选择会记住。
WebP 是**无损**的：写出后逐像素读回比对，和 PNG 画面完全相同，只是文件更小。
编码用 [webp-imageio](https://github.com/usefulness/webp-imageio)（与 GTNH-Dumper 相同，已打进本模组 jar），
它需要 Java 11 以上的游戏；Java 8 上 WebP 导出会报错，PNG 不受影响。

按本地日期分目录，同名文件依次加 `-2`、`-3`，**绝不覆盖**已有文件。

## 常用交互

| 操作 | 效果 |
| --- | --- |
| 左键拖动预览 | 旋转视角 |
| **Shift + 左键拖动** | 平移画面（屏幕空间）|
| 滚轮 | 缩放 |
| 快捷视角按钮 | 前 / 后 / 左 / 右 / 顶 / 底 + 四个角视角 |
| `Auto fit` / `Reset` | 自动取景 / 复位相机 |
| 背景按钮 | 透明 / 黑 / 白 / 自定义；左侧输入六位十六进制色号回车即可保存 |
| 相机预设 | 存 / 改 / 删自定义预设，保存在 `config/wikishot/camera-presets.json` |
| `Debug` | 只读调试抽屉：注册 ID、实现类、Renderer、解析后相机、预览耗时、渲染统计 |
| Shift + 点 `导出 PNG` / `导出 WebP` | 冻结当前参数加入批量队列，而不是立即导出 |

---

## 已知限制

1. **不支持光影**，开着光影时主动拒绝渲染，且没有回退路径 —— 这是设计决定，不计划改变。
   Iris 阴影 pass 期间同样拒绝。
2. **第三方渲染器不保证全部兼容**。WikiShot 调用各模组自己的渲染器，但运行在一个隔离环境里：
   没有真实区块、没有能源网、没有服务端、**从不 tick**、GL 状态被归一化。
   依赖 tick、真实 `WorldClient` 或「上一个渲染器留下的 GL 状态」的渲染器可能画得不对。
   单个渲染器失败只会跳过它自己并记录日志，不会毁掉整张图。
3. **运行特效只覆盖逐台验证过的机器**（太空电梯、纳米锻炉、神之锻炉）。其余机器不显示该参数。
4. **动画默认冻结**，以保证预览与导出逐像素一致、同一对象可复现。
   已接入的原生运行特效由机器自己的渲染器绘制，相位在场景初始化时确定：
   旋转/缩放/平移不会推进动画，但重建 session（改参数、换对象、重开 GUI）可能落到不同相位。
5. **不完整选区会安全退化**。依赖完整邻接关系的结构（如 Ender IO 传送机的 3×3）
   只在选区本体里凑齐全部成员时才重建，缺一格就保持未组装外观。
   halo 只用于边界面剔除，不参与「结构是否完整」的判断。
6. **GT 参数发现受限于上游**。结构变体与信道是实测的，只有 StructureLib / GregTech
   能表达的参数才会出现；trigger 的 damage / NBT 维度不参与枚举。
7. **输出尺寸上限需自行把握**。受 GPU `GL_MAX_TEXTURE_SIZE` 与显存约束，
   建议从 1024×1024 起步。超大选区另有独立的软/硬预算。
8. **Ender IO 传送机兼容**会调用模组自己的组网逻辑，其中会向客户端旅行目的地表做一次
   **幂等**登记（坐标与维度都与实机相同）。WikiShot 是拍照工具、不面向实际游玩环境，
   这是明确接受的取舍。

## 故障排查

| 现象 | 原因与处理 |
| --- | --- |
| **所有预览都失败** | 多半是环境门禁拒绝。日志会给出确切原因：`Disable the active shader pack before running WikiShot`（**关光影**）/ `Angelica is required by the WikiShot render pipeline` / `Angelica framebuffer support is unavailable or disabled` / `Rendering cannot run during the Iris shadow pass` |
| **单个对象失败，别的正常** | 该渲染器在隔离世界里跑不起来。打开 GUI 的 `Debug` 抽屉，并查 `logs/fml-client-latest.log` 里的 `wikishot` 行；`Region TileEntity render skipped` / `Region entity render failed` 会点名是谁 |
| **导入选区被要求确认或被拒绝** | 超过软/硬预算。软上限**再点一次**确认即可，不点则不产生任何快照；硬上限必须缩小选区 |
| **动画是静止的** | 正常行为，见已知限制第 4 条 |
| **只截到结构的一部分，显示成未组装** | 正常的安全退化，见已知限制第 5 条 |
| **导出的图和预览不一样** | 正常差异只有分辨率；若构图也不同则是 bug，请附预览截图、导出 PNG、`Debug` 内容与日志 |

> `Region block renderer returned no geometry` 有一类**正常**情况：`renderType=0` 且方块六面
> 被邻居全部剔除（选区内部被包住的方块）。每个 session 每种方块只报一次，不是故障。

报 bug 时请附：模块名 + 对象注册 ID、`Debug` 抽屉内容、对应时间段的日志、预览截图 / 导出 PNG、
整合包与 Angelica 版本。**透明度问题请先把 PNG 叠到不透明底色上看一眼** ——
若黑底上内容正常，那是 alpha 通道问题，和「没画出来」是两回事。

---

## 从源码构建

本仓库基于 [GTNewHorizons ExampleMod1.7.10](https://github.com/GTNewHorizons/ExampleMod1.7.10) 脚手架。

```powershell
.\gradlew.bat build --offline
```

- 使用**仓库自带的 Gradle Wrapper**，不要用系统 Gradle；
- Java 源码用 Jabel 写现代语法、产出 Java 8 兼容字节码；
- 首次初始化开发工作区才需要 `.\gradlew.bat setupDecompWorkspace`；
- 换机器时用 `JAVA_HOME` / `JAVA25_HOME` / `JAVA21_HOME` / `JAVA17_HOME` / `JAVA8_HOME`
  指向本机 JDK，仓库内不写死任何机器专用路径。

构建产物在 `build/libs/`，开发期游戏文件在 `run/`（均被 Git 忽略）。
