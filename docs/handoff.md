# 移动端开发交接

## 已确认的方向

独立仓库，Android 优先，iPhone 与 iPad 共用这份仓库。沿用 Launcher 品牌与官网。移动端承担日常校园使用和社区入口，OpenLife 能否在手机上顺利打开是早期验证目标。桌面端继续正常迭代，现有 Charon 独立保留。移动端不依赖其他客户端的插件市场。

技术方向为 Kotlin + Jetpack Compose、SwiftUI、共享 Rust 业务逻辑。按功能逐步提取桌面端可复用逻辑。UniFFI 是候选方案。共享核心的最终仓库、包名、最低系统版本、签名、授权协议与发布渠道都未定。当前没有创建独立 Core 仓库。

## 当前进度

本次只初始化仓库和技术文档。未搭应用工程、安装 SDK、改桌面代码或发布安装包。Launcher Mobile 尚无获批界面。旧 Charon 的 APK、版本号、签名、设计稿及测试结果均不属于本项目。

新会话从本仓库打开。相邻目录按以下方式只读核对，远端代码可能不含本地改动。

~~~sh
git status --short --branch
git -C ../XJTU-Launcher status --short --branch
git -C ../xjtu-olympus status --short --branch
~~~

[源码导读](source-map.md) 记录了交接时的版本和路径。若找不到相邻仓库，先用合成数据验证业务边界。Android 和 Apple 工具链状态需重新检查，不沿用 Charon 的构建假设。

## 建议下一步

先做[课表离线验证](first-slice.md)，确认跨端数据结构，再用一个最小 Android 调用验证 Rust 桥接。尽早验证 OpenLife 只读访问，避免等所有教务功能移植完成才测试社区。若用户先要看界面，则先做项目外设计评审。

可直接发给新会话的开场白如下。

> 继续 XJTU-Launcher-Mobile。先读 AGENTS.md、README.md 和 docs/handoff.md，核对相邻仓库。先用合成数据验证本周课表的 Rust 数据模型与测试，不动桌面端，不写正式界面。给我看结果和桥接建议。
