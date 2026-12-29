# Rimlight

为舞萌DX 玩家打造的曲目与成绩工具，由 [PaperPig/MaimaiData](https://github.com/PaperPig/MaimaiData) 重写而来。

基于 **Compose Multiplatform** 与 **[MiuiX](https://github.com/compose-miuix-ui/miuix)**，一套代码同时运行在 **Android** 与 **iOS** 上。

## 功能

- **主页**：照国服机台做的上屏，各个页面的颜色跟着背景板走；B50 总分，接下来打哪几首，和其他玩家比的强弱，完成度，新曲和收藏；下拉同步成绩
- **机台上屏**：背景板、姓名框、头像、Rating 框、段位、阶级和称号都按机台的位置摆放。落雪账号自动用游戏里的那套，水鱼账号自动带上姓名框和段位，其余的可以从游戏的所有收藏品里挑
- **曲库**：按标题 / 假名 / 别名 / 曲师 / 谱师 / ID 搜索；按流派、版本、谱面类型、难度与定数区间筛选；多种排序；收藏与搜索历史
- **乐曲详情**：定数与旧定数变化、拟合定数、谱面配置、物量分布、水鱼统计（平均达成率、评级分布）、达成率 → 单曲 Rating 对照、个人成绩；长按复制、封面大图
- **成绩**：登录水鱼查分器或落雪查分器，B35 + B15 一览，也可以只看 AP 过的 AP50；按在线数据重新计算 Rating；多账号切换
- **成绩变化**：每次同步都和上次比较，按天列出刷新了哪些成绩、总分涨了多少；记录存在本机，每个账号一份。切回应用时，成绩超过 10 分钟没更新就自动同步
- **成绩图片**：把 B50 或 AP50 生成一张图，保存到相册或分享
- **随机选曲**：在指定的难度、等级和流派里抽一首，也能只抽没玩过、没到 SSS、还没 FC 的；完成度里还差的谱面可以直接从里面抽
- **推分建议**：参考个人在相近拟合定数的成绩，列出最值得打的谱面、目标评级与总分涨幅
- **弱点分析**：和同一张谱的其他玩家比，看你在各等级、各种配置上的强弱，列出没打出平时水平的谱面
- **工具**：单曲 Rating 计算、目标 Rating 反推、FiNALE → DX 达成率换算
- **音画对齐**（Android）：选一段手元视频和同一首歌的干净音频，自动找出音乐在视频里的准确位置，合成一个声音干净的视频存进相册。画面不重新压缩；可以试听、微调 ±500 ms、分别调音量；拿不准时会说明原因，不瞎猜。切到后台也会继续
- **比赛**：给店内比赛用。选手报名、按轮次的成绩排名；刷分赛，单败、双败、小组循环、瑞士轮，附带季军赛和初级组；可以建多个曲池，每个赛段用哪个自己定；现场抽歌、选手各选一首；判定可以撤销。成绩可以手动填，也可以拍下机台的比赛成绩页或从相册选，在手机上识别后核对录入
- **完成度**：每个版本的极 / 将 / 神 / 舞舞和霸者，按游戏的条件从 BASIC 算到 MASTER，打了多少牌子就亮多少；点进一块只看还差哪些谱面，差得最少的在前。也可以按等级看，曲绘上叠加评级、FC / AP 或 FS / FDX
- **数据**：内置一份曲目数据，离线可用；启动时检查数据更新；谱面统计每 5 天、配置标签每 14 天自动刷新

> 传分（公众号成绩上传）将在后续版本中迁移。

## 技术栈

| 领域 | 选型 |
| --- | --- |
| UI | Compose Multiplatform 1.12 · MiuiX 0.9（ui / preference / icons / nav / squircle） |
| 导航 | miuix-nav（连续栈动画、预测性返回、边缘滑动返回） |
| 网络 | Ktor 3（Android: OkHttp，iOS: Darwin） |
| 序列化 | kotlinx.serialization |
| 图片 | Coil 3 |
| 存储 | 应用私有目录下的 JSON 缓存（Okio，原子写入） |

## 项目结构

```
shared/       KMP 模块：数据层、业务逻辑与全部界面（commonMain），平台实现（androidMain / iosMain）
align/        KMP 模块：音画对齐，许可证和其余部分不同
androidApp/   Android 应用壳
iosApp/       iOS 应用壳（Xcode 工程）
```

## 构建

需要 JDK 21。

**Android**

```bash
./gradlew :androidApp:assembleDebug
```

**iOS**

用 Xcode 打开 `iosApp/iosApp.xcodeproj` 直接运行。若 Xcode 找不到 JDK，复制 `iosApp/Configuration/env.sh.example` 为 `env.sh` 并填写 `JAVA_HOME`。真机运行需要在 `iosApp/Configuration/Config.xcconfig` 中填写 `TEAM_ID`。

## 感谢

- [PaperPig/MaimaiData](https://github.com/PaperPig/MaimaiData) —— 原版应用
- [Diving-Fish](https://github.com/Diving-Fish/maimaidx-prober) —— 谱面数据与查分器
- [落雪咖啡屋 maimai DX 查分器](https://maimai.lxns.net) —— 成绩数据、机台上屏的收藏品、牌子的条件和图片；段位和阶级图标来自其[前端仓库](https://github.com/Lxns-Network/maimai-prober-frontend)
- [HoshinoStarry/maicard](https://github.com/HoshinoStarry/maicard) —— 机台上屏的布局
- [bakapiano/maimai-b50-video-template](https://github.com/bakapiano/maimai-b50-video-template) —— Rating 框图片
- [DXRating](https://dxrating.net) —— 谱面配置标签（Data from DXRating）
- [Yuri-YuzuChaN/maimaiDX](https://github.com/Yuri-YuzuChaN/maimaiDX) —— 别名库
- [bakapiano](https://github.com/bakapiano/maimaidx-prober-updater-android) —— 传分方案
- [Daozhu1007/RhythmAlign](https://github.com/Daozhu1007/RhythmAlign) —— 音画对齐的算法
- [PaddlePaddle/PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) —— 识别成绩页曲名的 PP-OCRv6 模型（Apache License 2.0），这里压缩为 8 位权重并裁剪了字表
- [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) —— UI 组件库
- [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) —— 底栏的液态玻璃效果，经 MiuiX 的示例改写

## 许可证

本项目基于 Apache License 2.0 开源许可证发布，**`align/` 目录除外**：它改写自 RhythmAlign，沿用 [PolyForm Noncommercial License 1.0.0](align/LICENSE)。因此包含音画对齐的安装包只能用于非商业用途。
