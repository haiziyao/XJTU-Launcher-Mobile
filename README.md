<img src="ios/Assets.xcassets/AppIcon.appiconset/Launcher.png" width="96" height="96" alt="XJTU Launcher Mobile 应用图标">

# XJTU Launcher Mobile

交大 Launcher 让西安交通大学同学在手机上查看课表、查询校园服务、参与 OpenLife 社区。移动端与桌面端共用品牌，独立构建和发版。

## 下载与使用

- **Android** 支持 Android 8 及以上的 ARM64 设备。[下载 Preview 23 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.23-arm64.apk) · [更新与安装说明](docs/android-updates.md)
- **iOS** 支持通过 Xcode 运行 SwiftUI 预览版，详见 [iPhone 构建与测试](docs/ios-preview.md)。

Android 登录成功后会在设备上加密保存登录信息和最近六周课表。重启时先恢复课表，再重新认证。登录会话仅保留在进程内。

## 源码与构建

| 目录 | 内容 | 开发入口 |
| --- | --- | --- |
| [android/](android/) | Kotlin、Jetpack Compose、JNI | [环境配置与测试](docs/android-preview.md) |
| [ios/](ios/) | SwiftUI、UniFFI、Xcode 工程 | [模拟器与打包](docs/ios-preview.md) |
| [rust/](rust/) | 两端共享的校园查询、课表缓存与 Charon 服务 | [课表实现](rust/src/timetable.rs) · [离线测试](rust/src/timetable/tests.rs) |

构建前请将 [xjtu-olympus](https://github.com/haiziyao/xjtu-olympus) 放在本仓库同级目录，供 Rust 引用 Charon 源码。仓库锁定的 Login Core 为 `0.2.0`。公开仓库和 GitHub Actions 构建均不含图书馆地图资源。地图由本地打包时单独提供，部分预约和换座功能还依赖本地 Core 补丁。直接构建与官网下载包的功能可能有差异。详见[构建差异](docs/handoff.md)。

开发和测试请使用合成数据，避免提交凭据、签名文件、真实校园响应或个人信息。新增功能请遵循[错误提示、错误码与授权上报约定](docs/error-reporting.md)。

## 项目资料

| 想了解什么 | 从哪里开始 |
| --- | --- |
| 应用图标 | [iOS 原图（1024 × 1024）](ios/Assets.xcassets/AppIcon.appiconset/Launcher.png) · [Android 自适应图标](android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml)（[前景](android/app/src/main/res/drawable/launcher_mark.xml) / [背景](android/app/src/main/res/drawable/launcher_paper.xml)） |
| 新会话接手、已定事项与下一步 | [开发交接](docs/handoff.md) |
| 原生客户端、Rust 核心与校园服务如何协作 | [架构与接口边界](docs/architecture.md) |
| 评审稿与真实功能对应情况 | [56 个页面与状态核对](docs/mobile-coverage.md) |
| 现有源码在哪里、有哪些不能直接复用的地方 | [源码导读](docs/source-map.md) |
| 首版手机测试与覆盖升级 | [Android 更新要求与验收](docs/android-updates.md) |
| 第一个可验证的开发任务 | [从本周课表到社区入口](docs/first-slice.md) |

关联仓库包括 [XJTU Launcher 桌面端](https://github.com/haiziyao/XJTU-Launcher) 和 [Olympus](https://github.com/haiziyao/xjtu-olympus)。首次阅读无需安装 Android Studio、Xcode 或下载编译工具链。
