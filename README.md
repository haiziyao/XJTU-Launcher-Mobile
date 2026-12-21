# XJTU Launcher Mobile

XJTU Launcher 的移动端，面向西安交通大学同学。让同学在路上看下一节课、在手机上打开校园自建服务、参与 OpenLife 社区。与桌面端共用产品品牌，独立构建和发版。

本分支包括 [Android preview.14](docs/preview-14.md) 和 [iPhone preview.2](docs/ios-preview.md)。两端共用 Rust 校园服务。iPhone 预览包未签名，可先在 Xcode 模拟器中使用离线体验。已有的 Charon 轻量客户端仍由 Olympus 独立维护。

| 想了解什么 | 从哪里开始 |
| --- | --- |
| 新会话接手、已定事项与下一步 | [开发交接](docs/handoff.md) |
| 原生客户端、Rust 核心与校园服务如何协作 | [架构与接口边界](docs/architecture.md) |
| 现有源码在哪里、有哪些不能直接复用的地方 | [源码导读](docs/source-map.md) |
| 第一个可验证的开发任务 | [从本周课表到社区入口](docs/first-slice.md) |

关联仓库包括 [XJTU Launcher 桌面端](https://github.com/haiziyao/XJTU-Launcher) 和 [Olympus](https://github.com/haiziyao/xjtu-olympus)。首次阅读无需安装 Android Studio、Xcode 或下载编译工具链。
