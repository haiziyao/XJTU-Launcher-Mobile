# 移动端开发交接

## 从这里开始

1. 在[仓库首页](../README.md#参与开发)确认开发版本。开发、提交、审批和发版步骤统一维护在[开发者手册](../dev-tools/README.md)。
2. 按[文档索引](README.md)进入 Android 或 iOS 构建指南。用合成数据做离线测试，真实登录、设备安装和线上验证单独记录。
3. 新增服务先核对[错误提示与上报](reference/error-reporting.md)。界面评审使用原 App 的运行截图和测试设备，遵循[项目约定](../AGENTS.md)。

## 当前工作

本轮同时调整 Android 和 iOS 的 Rust 依赖。公开构建只需要移动端仓库。构建号和更新说明见[版本清单](../dev-tools/release.json)，线上下载见[下载与使用](../README.md#下载与使用)。可从 dev 自建任意分支，用 `./dev-tools/build.sh` 选择测试平台。

## 当前 Rust 依赖与旧版本复现

三个注册表包来自同一份 [Olympus 源码](https://github.com/haiziyao/xjtu-olympus/commit/92965d069d74348a630bae68ddaacc551bea3f86)。[Login Core 0.3.1](https://crates.io/crates/xjtu-login-core/0.3.1) 保留 0.3.0 接口并合入三项补丁。[Charon Core 0.1.0](https://crates.io/crates/xjtu-charon-core/0.1.0) 不再依赖工作区 proto。[Charon Transport 0.1.0](https://crates.io/crates/xjtu-charon-transport/0.1.0) 包含 OpenLife 目录超时处理。

按[开发者手册第 2 节](../dev-tools/README.md#2-新电脑和首次开发)核对两端依赖。Login Core 负责认证和校园服务，Charon Core 负责目录与选路，Charon Transport 负责请求转发。公开构建通过 crates.io 解析这三个库。升级时核对图书馆 L06、校园卡扫码消费、跨学期校历及 OpenLife 目录超时的行为。

历史记录中的相邻 Olympus 检出、版本号、临时 Cargo 清单和手工补丁仅用于复现旧版本。复现时使用对应提交的 README 和构建脚本，避免将旧补丁应用到当前工作区。

## 查阅历史

[2026 年 12 月交接](archive/handoff-2026-12.md)记录了历次评审、测试范围、当时的依赖和待验证项。历史材料按平台和主题收在[归档目录](archive/README.md)。
