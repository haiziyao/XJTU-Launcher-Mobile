# 架构与接口边界

Android 和 iOS 各自维护原生界面，共用仓库内的 Rust 业务代码。先按[源码导读](source-map.md)定位功能，再判断影响范围。

| 层次 | 职责与入口 | 改动后验证 |
| --- | --- | --- |
| Android | [Kotlin 与 Compose](../../android/app/src/main/java/cn/xjtu/launcher/) 通过 [JNI](../../rust/src/jni/) 调用 Rust | [Android 构建和 JNI 测试](../guides/android-build.md) |
| iOS 与 iPadOS | [SwiftUI](../../ios/App/) 通过 [UniFFI 绑定](../../ios/rust/src/lib.rs) 调用 Rust | [Swift 离线检查与模拟器](../guides/ios-build.md) |
| 共享业务 | [请求分发](../../rust/src/dispatch.rs)、[账号会话](../../rust/src/session.rs)、[课表](../../rust/src/timetable.rs)、[校园服务](../../rust/src/campus/)和[社区访问](../../rust/src/charon/) | Rust 单测及两端受影响的调用路径 |
| 外部库 | [Cargo 清单](../../rust/Cargo.toml)引用 Login Core、Charon Core 和 Charon Transport | 按[开发者手册](../../dev-tools/README.md#2-新电脑和首次开发)核对两份锁文件和依赖来源 |

## 怎样选择分支

只改 Android 原生页面时选 Android 分支，只改 SwiftUI 时选 iOS 分支。共享协议、认证、课表逻辑或两端同时接入新依赖时，用一个双端分支统一验证。JNI 专属代码虽然在 Rust 目录中，也可以仅影响 Android。

## 构建差异

公开构建从 crates.io 获取共享库。受保护的发布任务另行校验团队私库的地图资源和发布签名。公开构建缺少地图时可使用原生列表。开发时使用合成数据，失败与重试按[错误处理规范](error-reporting.md)执行。

如需复现历史版本，请查阅[历史归档](../archive/README.md)和对应 Git 提交。
