# WikiShot

WikiShot 是一个面向 **Minecraft 1.7.10 / GT New Horizons** 的客户端离屏拍照与 3D 结构导出工具，专为 Wiki 制图设计：在游戏内选中生物实体、建筑选区、GregTech 多方块机器或其他模组多方块结构，实时调整相机与参数后，导出**透明背景 PNG / WebP / 动态 WebP** 或供维基 `{{渲染器}}` 使用的 **Lightning 3D 场景 JSON**。

所有画面均由 **Minecraft 与各模组自身的渲染器**直接绘制到离屏帧缓冲上，WikiShot 不重写任何模型或贴图——导出的图与游戏内看到的是同一套渲染代码。

> 当前版本：**v1.1.0** ｜ 完整变更记录见 [`CHANGELOG.md`](CHANGELOG.md)

---

## 目录

- [运行环境与安装](#运行环境与安装)
- [快速上手](#快速上手)
- [五大核心模块](#五大核心模块)
- [导出格式、动图与 3D 场景](#导出格式动图与-3d-场景)
- [批量队列、确定性与无人值守导出](#批量队列确定性与无人值守导出)
- [常用交互速查](#常用交互速查)
- [已知限制与故障排查](#已知限制与故障排查)
- [从源码构建](#从源码构建)

---

## 运行环境与安装

| 项目 | 说明 |
| --- | --- |
| Minecraft / Forge | 1.7.10 / 10.13.4.1614 |
| 目标整合包 | GT New Horizons 2.9.2（兼容 2.9.x） |
| **必需依赖** | **Angelica 2.2.10+**（纯 Forge 环境不受支持，不做回退） |
| **Java 版本** | 推荐 **Java 11+**（WebP 与动态 WebP 编码依赖 Java 11）；Java 8 下 PNG 导出正常，WebP 会提示不可用 |
| 可选模组 | GregTech / StructureLib / BlockRenderer6343（GT 多方块）；TecTech / GTNH-Intergalactic / KubaTech（原生运行特效）；Thaumcraft 4 / Automagy / Thaumic Bases / Thaumic Horizons / SGCraft / Blood Magic / Ender IO（其他多方块与选区兼容）；[Lightning](https://github.com/Windorain/Lightning)（3D 场景导出）；整合包自带拼音搜索模组（拼音检索）。所有可选模组均为按名反射接入，缺失时自动隐藏或降级，不会崩溃 |

> [!IMPORTANT]
> **光影（Shader Pack）开启时 WikiShot 会主动拒绝渲染并给出提示**，Iris 阴影 Pass 期间同样拒绝——这是有意设计，拍照前请先关闭光影。

### 安装与打开

1. 将发布版 JAR 放入客户端实例的 `mods/` 目录（仅客户端需要安装）。
2. 启动游戏进入任意世界，确认已关闭光影。
3. 快捷键默认未绑定：在 `选项 → 控制` 中为 `WikiShot → 打开 WikiShot` 绑定按键，或直接输入命令打开：

```text
/wiki gui
```

---

## 快速上手

1. 在顶部模块下拉框选择拍摄模块（例如 **实体证件照**、**GT 多方块机器** 或 **其他多方块结构**）。
2. 在左侧搜索框按中文名、英文名、拼音/首字母、注册 ID、模组前缀或类名筛选并点选条目。
3. 右侧实时预览出图后，左键拖动旋转、`Shift + 拖动` 平移、滚轮缩放，或点快捷视角按钮与 `自动取景`。
4. 按需在底部参数栏调整对象参数（如结构变体、信道等级、仓室/开机状态、多方块形态）、背景色与输出尺寸。
5. 选择 **PNG / WebP** 格式，点击 **导出 PNG / 导出 WebP**（方块结构类模块还可点击 **导出 JSON** 导出 3D 场景）。
   - `Shift + 点击` 导出按钮可将当前对象连同参数快照加入批量导出队列。

拖动相机时，预览最多每秒更新 60 次，松开后会按当前视角校准取景。大型方块场景会跳过空位，并在显存中复用静态不透明方块的顶点。含模组方块或方块实体的场景仍逐帧调用原生渲染器，玻璃、水和其他半透明方块会按当前视角重新排序。

拍建筑选区时，切到 **选区拍照** 模块，点 **获得选区棒**（可选拿 **锚点块** 标记空角），在世界内左右键选定 A / B 两点后回到 GUI 点 **导入当前选区** 即可。

---

## 五大核心模块

### 1. 实体证件照（`entity_portrait`）

从实时实体注册表搜索并渲染任意已注册生物，调用其原生 `Render` 绘制，姿态冻结以保证可复现。内置暮色森林（雪女王冰盾、雪怪护甲）与神秘时代 4（污秽孢子、污秽蜂群）实体准备适配，支持多部件生物与透明轮廓自动取景。

### 2. 实体变体（`entity_variant_portrait`）

为同一实体的确定性变体分别出图：
- **村民职业**：覆盖原版与扩展村民职业（含傻子村民 / 职业 5），兼容 Village Names 等替换原版 `RenderVillager` 的模组；
- **骷髅子类变体**：自动为所有已注册的 `EntitySkeleton` 子类提供普通 / 凋灵变体。

### 3. 选区拍照（`region_render`）

将选区棒框选的区域导入为不可变快照，完整保留方块、metadata、光照、红石强度、生物群系、TileEntity NBT 与选区内实体，按原版规则渲染半透明方块、液体与 TESR。
- **选区锚点块**：放在空气角落辅助定界，导入快照后自动变为空气，不会出现在成图中；
- **选区内实体**：默认一同冻结渲染，可通过参数一键关闭得到纯方块画面；不捕获玩家、天气与不可持久化实体；
- **连接与特效恢复**：自动保留 AE2 线缆、BuildCraft 管道、Logistics Pipes 物流管道连接态，支持原版信标光柱开关、Ender IO 传送机、神秘时代符文矩阵/蒸馏器与 SGCraft 星门虹膜状态恢复；
- **五档光照与安全预算**：内置亮顶光 / 柔和日光 / 低曝光 / 高对比 / 原世界光五档光照，超大选区导入前提供软上限二次确认与硬上限拦截。

### 4. GT 多方块机器（`gregtech_multiblock`）

直接读取 GregTech 控制器注册表（同名新旧控制器冲突时自动优先保留非 `Legacy` 的现行控制器），在隔离世界中按 GregTech / StructureLib 公开协议真实搭建并冻结渲染：
- **结构变体与信道**：自动实测每台机器可用的 trigger 堆叠变体与 StructureLib 信道等级（例如超维度等离子锻炉从最低可用的觉醒龙线圈起提供）；
- **仓室参数**（`两张` 默认 / `带仓室` / `无仓室`）：默认一次导出带仓室版（与 NEI 预览一致）和无仓室版（文件名带 `_nohatch`，仅保留只能放仓室的位置如消声仓）；3D 场景始终使用带仓室版；
- **开机状态**（`自动` 默认 / `停机` / `开机`）：自动模式下带仓室版保持停机（同时用作 3D 场景封面），无仓室版按工作态渲染（活跃主机、发热线圈与外域铸造厂发光方块、开启信标、转动转子与已验证原生运行特效）；
- **已验证原生运行特效**：太空电梯、纳米锻炉、神之锻炉、鸿蒙之眼、黑洞压缩机、虫洞发生器、反物质锻炉（未验证机器不显示该开关；其中黑洞为俯视可读性放大一倍，太空电梯动图缩短升降周期）。

### 5. 其他多方块结构（`other_multiblock`）

在隔离世界中按各模组源码与注册表规则搭建非 GT 多方块结构，支持右侧参数切换形态：
- **神秘时代 4 及附属**（10 项）：缸中节点、高级缸中节点（Automagy，默认 3×3×4 未激活态并内置可离屏渲染的六要素灵气节点，可切换已装罐态）、炼金炉、奥术蒸馏器、神秘炼金炉（Thaumic Bases）、荒古炼金炉、炼狱高炉、神秘炼金塔、治愈之缸（Thaumic Horizons）、注魔祭坛（支持「经典水银块祭坛」「仅核心祭坛 (3×3×3)」「核心祭坛 + 周围基座」三档布局）；
- **SGCraft 星门**：支持 5 种形态（已连接开启虫洞 / 已连接 + 控制器 DHD / 已成型待机 / 已成型虹膜关闭 / 未成型搭建态）与独立的 **RF 供电底座** 开关（默认开启：星门底座下方放 RF 星门能量单元，旁侧配 Ender IO 创造电容库）；
- **血魔法（Blood Magic）**：自动读取运行期仪式注册表与祭坛升级表，覆盖全部已启用仪式（含附属仪式）及血之祭坛 2～6 阶。

---

## 导出格式、动图与 3D 场景

### PNG 与 WebP 画质策略

输出区上方的 **PNG / WebP** 按钮决定图片格式（自动记住偏好，对立即导出、入队与批量筛选均生效）。WebP 编码内置 [webp-imageio](https://github.com/usefulness/webp-imageio)（需要 Java 11+）：
- **方块结构（选区、GT 多方块、其他多方块）**：图片与 3D 封面以 2× 超采样抗锯齿渲染后缩回（边长超过 2048 时不超采样）；导出 WebP 时使用质量 90 的有损压缩（透明通道无损），体积大幅缩小且肉眼几乎无损；如需逐像素无损请选择 PNG。
- **快速 WebP** 可用较大的文件换取更快的编码。在结构模块中按住 `Shift` 点击 **PNG / WebP 格式按钮**，即可切换静态结构图和 3D 封面的编码档位。`WebP快` 表示已开启。两档使用相同的起始质量和超限降档规则。命令行批量导出可用 JVM 参数 `-Dwikishot.fastStructureWebp=true` 开启，autorun 的单个导出条目可用 `"fastStructureWebp": true` 或 `false` 覆盖启动设置。
- **实体证件照与变体**：保持硬边无损渲染；WebP 写出后逐像素校验，与 PNG 完全一致。

### 运行态动态 WebP（`_dynamic.webp`）

开机且无仓室的方块结构导出 **WebP** 时，若检测到贴图动画或随时间变化的原生特效，会在旁边生成 `<图片名>_dynamic.webp`。

- 按贴图的换帧时刻试绘，观察到画面变化才写动图。没有贴图、也没有声明周期的特效只探测几个时刻，可能漏掉短暂闪动。探测预算耗尽仍无法判定，或附件写入失败时，保留静图，下次导出会再试。
- 可见贴图按它们的共同周期采样，最多取 100 刻（5 秒）。原生特效可指定周期，未知周期以 60 刻为目标。每次最多输出 60 帧，相邻相同帧自动合并，编码时尽量只写变化区域。
- **体积上限 1,000,000 字节（1 MB）**：优先原尺寸无损 → 有损 → 缩至 512 像素（保留完整帧率）→ 仍超限时再减帧并保持总循环时长不变。

### Lightning 3D 场景导出（`.json` + 封面 `.webp`）

选区拍照、GT 多方块、其他多方块均支持点 **导出 JSON**（`Shift + 点击` 入队），写出维基 `{{渲染器}}` 使用的单帧 3D 场景（`format_version` 2.0）及同名透明 `.webp` 封面，并在场景中写入与封面完全对齐的初始机位 `embed_initial_view`。

- **依赖说明**：需在 `mods/` 中安装支持 `MeshCaptureService.finalizeStructureJson(JsonObject, World)` 的 [Lightning](https://github.com/Windorain/Lightning) 构建（对应 [Windorain/Lightning#1](https://github.com/Windorain/Lightning/pull/1)，该 PR 同时修复了 Angelica 下 OBJ 模型捕获问题）；未安装时仅 JSON 导出不可用。
- **维基对应路径**：场景传至 `Data:Structures/<文件名>.json`，封面传至 `File:<文件名>.webp`（Java 8 无法编码 WebP 时回退为 `Structures-<文件名>.cover.png`）。
- **日志核查**：关注导出日志里的 `placeholders`（占位方块数）与 `lost`（丢失格数），两者非 0 时建议打开结果确认。
- **已知差异**：直接调用 OpenGL 的渲染器（如 SGCraft 星门）无法录到几何；灵气节点在 3D 场景中为固定朝向面片；多方块中仅作占位的不可见部件格记录为空气（`invisibleParts`）；封面与 3D 查看器光照略有明暗差异；2000+ 格大结构捕获约需 1～2 分钟。

### 输出目录与文件命名

```text
<游戏目录>/wikishot/exports/<yyyy-MM-dd>/<模块 ID>/<文件名>[-N].png    （或 .webp）
<游戏目录>/wikishot/exports/<yyyy-MM-dd>/<模块 ID>/<文件名>[-N].json   （3D 场景，旁附同名 .webp 封面）
```

- 方块结构模块统一以 `structure_` 开头；GT 多方块使用 `structure_<控制器注册名>`，仅追加与默认不同的后缀（如 `_v4`、`_length16`、`_nohatch`）。
- 按本地日期分目录，主文件同名时自动追加 `-2`、`-3`。Wiki 模板按场景名查找封面，所以导出场景或从缓存恢复场景时，都会用这次的封面覆盖与最终 JSON 同名的 WebP。

---

## 批量队列、确定性与无人值守导出

### GUI 批量队列

- 进程级串行队列，每渲染帧执行 1 个任务，完成后自动写入不覆盖的 `batch-report.json`。
- **独立参数快照**：加入队列时会冻结当前条目的全部对象参数，并在队列行标题中显示对应预设名；同一条目的多个预设依次入队后可各自按入队时状态独立渲染和命名，互不串味。
- 选区任务使用入队时的方块、实体和光照设置。可以把选区 A 加入队列，再导入 B，两次拍摄各自使用对应的选区。
- 一个批量命令或 autorun 条目展开出的格式与变体会一起入队。任一对象的参数无效，或剩余队列容量不足时，该次提交整组拒绝。

### 命令行批量导出

```text
/wiki batch export <模块ID> <png|webp|json|png+json|webp+json|both> <all | mod <模组ID> | id <对象ID...> | search <关键词...>>
/wiki batch run
```

`both` 为 `png+json` 简写；GT 多方块的图片格式会按仓室参数展开（默认每台两张）。

### 无人值守导出（`-Dwikishot.autorun`）

启动游戏时添加 JVM 参数 `-Dwikishot.autorun=<任务文件绝对路径>`。进入主菜单后会自动载入（不存在则新建超平坦创造）指定世界，按任务文件排队导出并在结束后可选自动退出（队列上限 2048 个任务）：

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

- `parameters` 按参数 ID 指定对象参数，非法参数名或取值会整条拒绝并计入 `rejectedEntries`；未写项取默认值。
- `catalogs` 将模块对象清单（GT 多方块附带控制器物品 key）输出到 `<游戏目录>/wikishot/catalogs/`。

### 确定性时钟与渲染缓存

- **可复现导出（`RenderClock`）**：导出期间锁定动画贴图帧、GT/CCC 动画计数器、世界时间、插值分数、`Math.random()`、渲染器观察方向及随机/递增提示文本；每次构建均使用独立的 BlockRenderer6343 物品源并对多选槽位取固定物品（如数据库用 EV 数据访问仓、工业蜂箱用橡木），保证相同输入在任意导出顺序下得到一致输出。
- **渲染缓存**用于队列与无人值守导出的 GT 多方块和其他多方块。结果保存在 `<游戏目录>/wikishot/cache/`，命中时日志记为 `Export PASS (cached)`。缓存键包括对象、参数、相机、尺寸、格式、当前语言、模组环境及 WikiShot/Lightning JAR 内容。每次资源重载都会按实际挂载顺序记录目录包和 ZIP 包的内容。模组自动注入的虚拟资源包按模组环境、包身份和优先级识别。只改了这类包的生成配置时，可在任务文件中设 `"cache": false` 或清空缓存目录强制重导。界面立即导出始终重绘。

---

## 常用交互速查

| 操作 | 效果 |
| --- | --- |
| 左键拖动预览区 | 旋转相机视角 |
| **Shift + 左键拖动** | 屏幕空间平移画面 |
| 鼠标滚轮 | 缩放取景 |
| 快捷视角按钮 | 前 / 后 / 左 / 右 / 顶 / 底 + 4 个等轴角视角 |
| `自动取景` / `重置` | 按轮廓重新居中贴合 / 恢复默认相机 |
| 背景按钮 | 透明 / 黑 / 白 / 自定义（输入 6 位十六进制色号回车保存） |
| 相机预设 | 保存 / 更新 / 删除预设，持久化至 `config/wikishot/camera-presets.json` |
| 参数区滚轮 | 参数较多时上下翻页 |
| `Shift + 点击` 导出按钮 | 冻结当前对象参数加入批量队列 |
| `Debug` | 打开只读调试抽屉（注册 ID、实现类、Renderer、相机参数、耗时与渲染统计） |

---

## 已知限制与故障排查

### 已知限制

1. **不支持光影**：开启光影或处于 Iris 阴影 Pass 时主动拒绝渲染，无回退路径。
2. **隔离渲染边界**：隔离世界无真实区块、无能源网、无服务端且不 tick；强依赖实时 tick、真实 `WorldClient` 或脏 GL 状态的第三方渲染器可能异常。单个渲染器失败仅跳过自身并记日志，不影响其余画面。
3. **运行特效白名单**：仅对逐台验证过的 GT 多方块开放原生运行特效。
4. **不完整选区安全退化**：依赖完整多方块邻接关系的结构（如 Ender IO 传送机 3×3）仅在选区本体完整包含全部成员时重建，缺格时保持未组装外观。
5. **GT 参数边界**：结构变体与信道由 StructureLib / GregTech 实测得出，不枚举 trigger 的 damage / NBT 维度。
6. **输出尺寸上限**：受 GPU `GL_MAX_TEXTURE_SIZE` 与显存限制，建议从 `1024×1024` 起步。
7. **Ender IO 传送机兼容**：重建时会调用模组原生组网逻辑，向客户端旅行表做一次幂等登记（仅面向离线拍照环境）。

### 常见故障

| 现象 | 排查方式 |
| --- | --- |
| **所有预览均失败** | 检查是否误开光影，或查看日志中的门禁原因（`Disable the active shader pack...` / `Angelica is required...` / `Angelica framebuffer support is unavailable...`） |
| **WebP 导出报错** | 确认游戏运行在 **Java 11+**；Java 8 请改用 PNG 导出 |
| **单个对象渲染缺失** | 打开 `Debug` 抽屉并查看 `logs/fml-client-latest.log` 中的 `wikishot` 行（`Region TileEntity render skipped` 等会指明具体类） |
| **导入选区提示确认或被拒** | 超出软预算需再点一次确认，超出硬上限需缩小选区范围 |
| **3D 导出提示不可用或有占位块** | 确认已安装带 `finalizeStructureJson` 的 Lightning 构建；检查日志中的 `placeholders` 与 `lost` 计数 |
| **怀疑导出为空图或透明度异常** | 空图导出会被自动拦截并报错；若怀疑内容看不清，请先把透明图叠到黑底上确认是否属于 alpha 通道问题 |

> 提示：日志里 `Region block renderer returned no geometry` 若对应 `renderType=0` 且六面均被相邻方块遮挡，属于正常的内部面剔除，并非故障。

---

## 从源码构建

本仓库基于 [GTNewHorizons ExampleMod1.7.10](https://github.com/GTNewHorizons/ExampleMod1.7.10) 脚手架，使用仓库自带 Gradle Wrapper（请勿使用系统全局 Gradle）：

```powershell
.\gradlew.bat spotlessApply build --no-daemon
```

- Java 源码通过 Jabel 使用现代语法并编译为 Java 8 兼容字节码（`webp-imageio` 按 Java 11 目标打包进发布 JAR）；
- 首次搭建开发工作区可执行 `.\gradlew.bat setupDecompWorkspace`；
- `.\gradlew.bat test` 可单独运行选区快照、批量队列、导出文件和多方块渲染规则的回归测试，`build` 也会运行这些测试。
- 如本机禁用自动检测 JDK，可通过环境变量 `JAVA_HOME` / `JAVA25_HOME` / `JAVA21_HOME` / `JAVA17_HOME` / `JAVA8_HOME` 指定本机 JDK 路径；
- 构建产物输出至 `build/libs/`（开发期游戏目录为 `run/`，均已列入 `.gitignore`）。
