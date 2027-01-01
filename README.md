<img src="ios/Assets.xcassets/AppIcon.appiconset/Launcher.png" width="96" height="96" alt="XJTU Launcher Mobile 应用图标">

# XJTU Launcher Mobile

交大 Launcher 让西安交通大学同学在手机上查看课表、查询校园服务、参与 OpenLife 社区。移动端与桌面端共用品牌，独立构建和发版。

## 参与开发

当前开发分支为 `dev-0.1.0-preview.44`。加入本轮开发请先读 [开发者手册](dev-tools/README.md)（[离线阅读版](dev-tools/README.html)），按第 1 节拉分支，第 4 节安装提交检查。下方下载区展示已发布版本。

每条普通提交和 PR 标题都要写明 **[开发版本] 类型(可选范围): 具体改动**。例如 `[0.1.0-preview.44] fix(android): 修复切换周次后课表未刷新`。新增用 `feat`，修复用 `fix`，文档用 `docs`，完整列表见手册。

功能分支优先合入当期版本分支，再集成到 `dev`。有写权限的成员也可以直推 `dev`。Owner 可快进直推纯文档和指定维护文件到 `main`，同步 `dev`，无需发布新包。应用发版须在集成复测并取得负责人同意后，才从同仓 `dev` 提 PR 到 `main`。Owner 可直接合并，其他成员须获得 Owner 对最新提交的批准。

## 下载与使用

- **Android** 支持 Android 8 及以上的 ARM64 设备。[下载 Preview 43 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.43-arm64.apk) · [更新与安装说明](docs/android-updates.md)
- **iPhone 和 iPad** 支持 iOS / iPadOS 16 及以上。[下载 Preview 10 未签名 IPA](https://xjtu-launcher.cn/download/ios-preview/Launcher-0.1.0-preview.10-unsigned.ipa) · [应用源](https://xjtu-launcher.cn/mobile/ios/source.json) · [自签安装说明](https://xjtu-launcher.cn/ios/)。需自行签名后安装。

Android 登录成功后会在设备上加密保存登录信息和最近六周课表。重启时先恢复课表，再重新认证。登录会话仅保留在进程内。

### Android Preview 43 和 iOS Preview 10

「我的课程」可按开课状态筛选，点进课程查看作业和资料，无需输入课程号。选课可按分类浏览，教材可从课表选课名查询。优化小屏布局和加载失败后的重试操作。

### Android 使用教程与教室地图

首次打开有新操作的页面时，手绘圈和箭头会指向相关控件。看过的提示保存在这台设备上，覆盖升级后只显示未读的新提示。在「我的 → 应用 → 使用教程」可搜索操作说明、查看已读状态，或选一个功能安排下次重看。

「空闲教室」沿用兴庆校区原二维图，补上西二楼、东二楼等教学楼。点楼名查看房间和连续空闲时间，点房间看分节详情。楼上标的是教务系统列出的空闲教室间数，图书馆预约座位另查。

## Android 首页与课表

首页日历会短暂显示今天的安排，手动点日期可保持展开。在「我的 → 外观与壁纸」切换跟随系统、浅色和深色。想看纯黑底时关闭壁纸。

Android 课表轻点空白时段默认按周添加，选「仅本次」可添加单日安排。长按进入多选，连续时段会并为一段。向下滚动可选第 11 节。在「本地修改」展开一组，可编辑组内的课程名称和地点或整组撤销。点周次里的「切换学期」查看校历已公布的其他学期，校历尚未同步时可按日期查看。

## 找自习室

进入「校园 → 空闲教室」查看当前可用的教室。Android 默认打开校区平面图，楼名从红到绿表示同一时段可用教室从少到多。点楼名，地图旁会列出该楼可用房号、起止时间和时长，点某个房号查看详情。点「校区概览」可直接回到全校区。先看五大节全部空闲的房间，再看连续可用时长。点「自习推荐」切换本楼和本校区，选择至少 2 小时、至少 4 小时或只看全天。本机课表有后续课程时，还能选「到下节课」。同等条件优先你选择的楼宇。

房号详情展示五大节状态。兴庆校区分别标注中一楼、中二楼和中三楼，教务未注明属于哪一栋的共用目录记录保留在「教室列表」。目录缺失、正在查、查询失败和无空闲分别显示。时长按教务排课估算，只有前后大节都空闲才计入课间和午休。遇到待查的节次就停止累计。Android 不展示推测的室内位置。是否实际开放请以现场为准。

## 选课与预排

本科生登录后打开「校园 → 教务 → 选课」，也可在首页添加「选课」快捷方式。按课名、教师、课程号或拼音搜索，点「还缺的」查看培养方案中尚未完成的课。切换学期可查看历年教学班，选择「完整课程库」可查课程资料。清单先显示，第一轮预选人数按需更新。

**预排只保存在本机。** 日历按每门课的第一志愿检查上课时间冲突。正式选退课仍需在学校系统操作。详见[选课使用说明与数据范围](docs/course-selection.md)。

## 源码与构建

| 目录 | 内容 | 开发入口 |
| --- | --- | --- |
| [android/](android/) | Kotlin、Jetpack Compose、JNI | [环境配置与测试](docs/android-preview.md) |
| [ios/](ios/) | SwiftUI、UniFFI、Xcode 工程 | [模拟器与打包](docs/ios-preview.md) |
| [rust/](rust/) | 两端共享的校园查询、课表缓存与 Charon 服务 | [课表实现](rust/src/timetable.rs) · [离线测试](rust/src/timetable/tests.rs) |

空闲教室的地图为可选的本地资源。Android 构建和 iOS 的 `prepare-map.py` 会检查同级 `XJTU-Launcher-Private/target/room-assets/room-plugin/index.html`，也可将环境变量 `LAUNCHER_ROOM_PLUGIN` 指向含 `index.html` 的可信目录。资源缺失时仍可用原生列表查询教室。两端均通过已登录的校园会话读取教务排课，无法获取实时在场人数。

构建前请将 [xjtu-olympus](https://github.com/haiziyao/xjtu-olympus) 放在本仓库同级目录，供 Rust 引用 Charon 源码。仓库锁定的 Login Core 为 `0.3.0`。公开仓库和普通 CI 均不含图书馆和空闲教室地图。授权的本地打包与受保护的发布任务从团队私有仓库单独取得核验过的资源包。移动端使用同级 Olympus 的 Login Core 源码，包含图书馆 L06、校园卡扫码消费、跨学期校历和社区目录超时修复。全新检出 Olympus 提交 `1e466541bf452833587a37e8be8381ff109df4ad` 后，在移动端仓库运行以下命令。已有本地修改的工作区先检查差异，只应用尚未包含的补丁。

```sh
git -C ../xjtu-olympus apply "$PWD/rust/login-core-l06.patch"
git -C ../xjtu-olympus apply "$PWD/rust/login-core-wallet.patch"
git -C ../xjtu-olympus apply "$PWD/rust/login-core-calendar.patch"
git -C ../xjtu-olympus apply "$PWD/rust/charon-transport/openlife-catalog.patch"
```

直接构建与官网下载包的功能可能有差异。详见[构建差异](docs/handoff.md)。

开发和测试请使用合成数据，避免提交凭据、签名文件、真实校园响应或个人信息。新增功能请遵循[错误提示、错误码与授权上报约定](docs/error-reporting.md)。

## 项目资料

### 开发与测试

| 要做什么 | 阅读入口 |
| --- | --- |
| 加入当前版本、提交代码、发版 | [开发者手册](dev-tools/README.md) · [PR 模板](.github/pull_request_template.md) · [版本清单](dev-tools/release.json) |
| 接手开发、定位代码 | [开发交接](docs/handoff.md) · [源码导读](docs/source-map.md) · [架构与接口边界](docs/architecture.md) |
| 验证 Android | [环境与测试](docs/android-preview.md) · [覆盖升级验收](docs/android-updates.md) |
| 验证 iPhone 和 iPad | [模拟器与自签安装](docs/ios-preview.md) · [双端体验对照](docs/ios-android-parity.md) |
| 接入校园服务 | [错误提示与授权上报](docs/error-reporting.md) · [选课数据范围](docs/course-selection.md) |
| 核对页面和交互 | [页面与数据接入](docs/mobile-coverage.md) · [视觉与动效](docs/mobile-design-review.md) · [查找课程的操作路径](docs/mobile-service-review.md) |
| 查找应用图标 | [iOS 原图](ios/Assets.xcassets/AppIcon.appiconset/Launcher.png) · [Android 自适应图标](android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml)（[前景](android/app/src/main/res/drawable/launcher_mark.xml) · [背景](android/app/src/main/res/drawable/launcher_paper.xml)） |

### 历史方案与验收记录

以下资料保留当时的方案和测试结果。当前开发分支见[参与开发](#参与开发)，发布版本见[下载与使用](#下载与使用)。

- 早期方案包括[从本周课表到社区入口](docs/first-slice.md)和[跨平台架构调研](docs/dzhz-architecture.md)。
- Android 验收记录包括 [Preview 14](docs/preview-14.md)、[15](docs/preview-15.md)、[16](docs/preview-16.md) 和 [19](docs/preview-19.md)。
- [Preview 29 的 25 条反馈与改进计划](docs/preview-29-feedback-plan.md)另有[离线阅读版](docs/preview-29-feedback-plan.html)。

关联仓库包括 [XJTU Launcher 桌面端](https://github.com/haiziyao/XJTU-Launcher) 和 [Olympus](https://github.com/haiziyao/xjtu-olympus)。首次阅读无需安装 Android Studio、Xcode 或下载编译工具链。
