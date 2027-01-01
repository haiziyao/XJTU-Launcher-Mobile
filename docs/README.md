# 移动端文档索引

首次加入项目请读[开发者手册](../dev-tools/README.md)，接手现有工作请读[当前交接](handoff.md)。[仓库首页](../README.md#参与开发)标明开发版本。

## 构建与验收

| 要做什么 | 入口 |
| --- | --- |
| 编译 APK、运行 JNI 和日历测试 | [Android 构建与测试](guides/android-build.md) |
| 验证下载、签名、覆盖安装与失败恢复 | [Android 更新验收](guides/android-updates.md) |
| 运行 Swift 测试、启动模拟器、打包或自签 | [iOS 与 iPadOS 构建](guides/ios-build.md) |

## 技术参考

| 要了解什么 | 入口 |
| --- | --- |
| 两端怎样调用共享 Rust 服务 | [架构与接口边界](reference/architecture.md) |
| 在哪里找对应模块 | [源码导读](reference/source-map.md) |
| 怎样提示错误、请求授权和记录反馈 | [错误处理与上报](reference/error-reporting.md) |
| 选课数据、预排和冲突判断 | [选课说明](reference/course-selection.md) · [离线阅读版](reference/course-selection.html) |

## 维护约定

- 可重复执行的操作放入 `guides/`，架构、接口和业务规则放入 `reference/`。修改现行流程时更新原文。
- 版本验收、旧方案和已完成的评审进入[历史归档](archive/README.md)。交接只记录当前决策、待验证项和相关入口。
- 文件名用小写英文和短横线。平台指南用 `平台-主题.md`，版本记录用 `平台目录/preview-编号-主题.md`，月度交接用 `handoff-YYYY-MM.md`。同一文档的 Markdown 与 HTML 同目录、同名。
- 新增或移动文件时更新对应索引、仓库首页和开发手册中的引用。历史结论以记录当时的版本为准。
