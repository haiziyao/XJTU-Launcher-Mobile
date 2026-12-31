# 首版 Android 测试包更新

首个交给手机测试的 APK 就要能在「我的 → 检查更新」发现下一版，在保留数据的前提下覆盖安装。HTML 只演示操作和反馈，不检查线上版本、不下载安装包。[Android 预览工程](android-preview.md)已实现检查、下载、校验和系统安装请求，当前默认使用官网 /mobile/preview/latest.json。首轮仍需以下验收。

## 首包发出前

- 确定测试渠道的 applicationId、专用签名和备份保管方式。相邻两包保持同一应用 ID 与签名，测试渠道每次严格递增 versionCode，versionName 用于展示。不要借用 Charon 的包名、调试密钥或版本号。参见 [Android 更新条件](https://developer.android.com/google/play/app-updates)。
- 确认最低 Android 版本、测试机 ABI、HTTPS 清单及 APK 托管位置。桌面端的 `src-tauri/src/features/updates.rs` 可参考检查、进度和取消体验。移动端使用独立清单，不能覆盖桌面端的 latest.json。私钥、口令、签名文件不入库。
- 当前测试渠道为 preview。测试包沿用本机测试签名，应用调试已关闭。配置方法见构建说明。

## 发布预览更新

先上传版本化 APK，保留线上旧清单。等待官网同步 OSS，运行 `python3 android/preview/check_mirror.py 本地候选清单路径`，经下载网关完整读取 OSS 文件并核对长度和 SHA-256。只有成功后才原子替换线上 latest.json，随后运行 PublishedUpdateTest。网关返回 302 不能证明 OSS 对象已经可用。手动下载分享 /download/android-preview/ 下的版本链接，清单仍使用 /mobile/preview/ 地址。

## 手机端流程

1. 用户手动检查。清单提供渠道、applicationId、versionCode、versionName、更新说明、minSdk、ABI、APK 地址、字节数和 SHA-256。仅提示同渠道且兼容的更高版本。无网或清单异常时提示重试，保留当前应用可用。
2. 确认后下载完整 APK 到应用私有临时目录。限制 HTTPS 来源及重定向、超时和体积。显示进度，取消即清理。校验大小、摘要、包名、版本及签名证书与当前安装包是否匹配。摘要用于检查内容完整性，签名最终由系统验证。任何不匹配均停止安装。
3. 仅在用户选择安装时检查授权。直装测试构建声明 REQUEST_INSTALL_PACKAGES，Android 8 及以上用 [canRequestPackageInstalls](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()) 检查当前来源，必要时引导用户进入系统设置。拒绝后可继续使用旧版。
4. 通过 [PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller) 提交安装，按系统要求处理用户确认、取消和失败。提交之前记录目标版本，下一次启动比对实际 versionCode 再提示升级成功。下载完、校验完或唤起安装器都不能算成功。

### Preview 43 的下载重试与安装结果（2026 年 12 月 30 日）

下载刚开始就断开或提前结束、且已收到的内容不超过 1 MiB 时，等 500 毫秒后从官网入口重新下载一次。新请求从零开始，重新取得临时地址。主动取消、清单错误、地址不合法、摘要或签名校验失败均不做自动重试。第二次仍中断时可手动重新下载。

安装器回调按安装会话匹配，旧会话的取消不应覆盖新会话。系统取消或失败后，更新页显示结果并提供「重新检查」。离开页面时只保留本地结果类别，下次打开显示一次，不保存或展示系统回传的原始诊断。成功仍按启动时的实际版本确认。回归用例见 `DownloadTest` 与 `UpdateOutcomeUiTest`。

## 首版验收

准备两份连续构建 A 和 B，先用 [apksigner](https://developer.android.com/tools/apksigner) 的 `verify --print-certs` 核对签名。手机安装 A，设置一张测试壁纸和插件开关。将测试清单指向 B，仅在手机端检查、下载、确认安装，重开后核对版本和两项设置，再检查应显示已是最新。记录机型、系统版本、两包版本和实际结果。

另测下载中断、取消、损坏包、异签名、旧版本、拒绝授权和安装器取消。每次验证 A 仍能打开、原设置未变、可重新检查。模拟器、命令行覆盖安装与 HTML 演示均不能替代上述真机升级验收。
