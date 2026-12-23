# Android 手机测试

Android 8 及以上的 ARM64 测试构建，暂用包名 `cn.xjtu.launcher.preview`。用于验证第七版交互、JNI 和更新流程。首次启动请登录校园账号。课表按上海时区取当周，自动选路、校内直连、WebVPN 可选。preview.8 起，登录成功后保留一份本机加密快照，重启后恢复已同步的最近六周课表并尝试自动登录。旧版升级后需先成功登录一次。默认纯色背景。壁纸和头像需确认裁剪后才在本机保存。旧版壁纸 URI 仍可读取。

## 构建

macOS 或 Linux 上使用 JDK 23、Android SDK 35、Build Tools 35.0.0、NDK r27d、Rust 及 Python 3。设置 ANDROID_HOME 和 ANDROID_NDK_HOME，默认使用 ~/Library/Android/sdk 及其中的 ndk-bundle。Rust 需要 aarch64-linux-android 目标。将 xjtu-olympus 工作区放在本仓库同级，包含 charon/core、charon/transport、proto 和工作区 Cargo.toml（已验证 Olympus `df7fbef`）。移动端和 charon-transport 共用 crates.io 的 xjtu-login-core 0.2.0，不读取相邻 Core 源码。两项 Charon 依赖尚未独立发布，当前使用同一套源码以共享 AccountContext。

~~~sh
cd rust
cargo test --locked
cargo build --locked
cd ../android
./gradlew assembleDebug testDebugUnitTest -PhostJni
~~~

APK 生成在 android/app/build/outputs/apk/debug/app-debug.apk。Gradle 的 preparePreview 调用 prepare-preview.sh，交叉编译 JNI 动态库，链接 Charon 和 Login Core。-PhostJni 另外用开发机的 rust/target/debug 动态库执行 JNI 测试，省略时跳过该项。首页布局回归可用 ./gradlew -PcalendarTest testDebugUnitTest --tests "*CalendarLayoutTest" 执行，首次运行需要下载 Robolectric 依赖。

## 当前边界

- 今天和课表使用同一选中日期。横滑切月、切周，点课程查看详情，点周表日期返回日程。按选中日期加载该周，月历仅标记已加载周。接口未返回学期起点，按实际日期选周。
- 课表底部可添加课程，点课次可编辑、隐藏或恢复。修改单独保存在本机，按账号、本研身份隔离，用 Android Keystore 加密，不向学校写入。退出账号清除会话和内存课表，本地修改保留。
- 社区通过内嵌 Charon 的 Atlas 目录及传输模块打开 Welcome、Chat 和 OpenLife。仅对 127.0.0.1 放行 HTTP。切站、离开和注销时撤销本地访问，未发送的草稿可能丢失。若访问过程中需额外 WebVPN 交互验证，请在登录页选择 WebVPN 后重试。
- 校园页提供课表、本科成绩、考试和思源待办。当前服务不支持研究生成绩和考试，失败时提供错误和重试。
- 当前使用测试签名，关闭应用调试。正式版签名方案另定。登录经 Login Core 查询教务学期和课表，因此教务端网络或字段异常也可能影响登录。短信发送必须由用户确认。

## 更新配置

构建参数 -PpreviewCode=4 指定版本。默认清单为 https://xjtu-launcher.cn/mobile/preview/latest.json 。提供非空 -PupdateUrl 可固定到其他测试端点，显式为空时仅在检查成功后记录用户填写的 HTTPS 地址。清单内的 APK 地址必须与清单同源。preview.7 起，官方预览包改由官网签名网关加速，仅接受一次跳转到 dl.xjtu-launcher.cn 同名文件。其他地址仍不跟随跳转。我的 → 检查更新 也支持手动选择更高版本的同签名本地 APK。详见[升级验收](android-updates.md)。

构建后在 android 目录按实际版本生成清单。脚本不会上传或发布。

~~~sh
python3 preview/manifest.py https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.4-arm64.apk '优化离线课表提示' > app/build/latest.json
~~~

## 验证范围

默认测试不连接学校。用 -PhostJni 检查本机 JNI 参数解析和失效会话。发布后可用 VERIFY_PREVIEW=1 执行 PublishedUpdateTest，传入与线上相同的 previewCode 并加 --rerun-tasks。该测试用 HEAD 向下载网关请求签名链接，避免计入官网用户下载。随后用 GET 从 OSS 完整下载并核验 APK，不执行安装。真实登录、短信、设备课表与覆盖安装需另行验证。

## 2026-12-21 测试包

[Preview 3](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.3-arm64.apk) 用于从应用内测试升级，[Preview 4](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.4-arm64.apk) 增加离线时的上次同步时间及刷新失败提示。两个版本均为 ARM64，包名与测试签名一致，官网 HTTP 200 直出，已回下载比对。Preview 1 和 2 没有真实更新地址，需手动安装本次的 APK。

| 版本号 | SHA-256 |
| --- | --- |
| 3 | `b6e76634220be0150ad71f51f294bc3fe98b3555bd847df614c2ebb342d94857` |
| 4 | `330ffdd3f04ec20109cd726b6d849c55846e3568d95ac9375bc547f1d0b75b71` |

真机验收时先在 3 中切换壁纸，进「我的 → 检查更新」下载 4，按系统提示确认，仅在需要时允许本应用安装更新。回到应用后核对版本、壁纸和再次检查结果。会话随进程结束，需要重新登录。不要上传密码、短信验证码、完整学号或校园响应。

本次通过 11 项 Rust 测试、11 项 Kotlin 本地测试和 1 项公网更新测试。PublishedUpdateTest 用客户端解析及下载代码确认版本 3 可发现 4，版本 4 不重复提示，并核对线上包字节数与 SHA-256。未在手机上提交真实登录或运行系统安装器。

## Preview 5

[官网测试包](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.5-arm64.apk) 使用 A 版清透自适应图标，默认纯色，包内移除校园壁纸和离线社区网页。SHA-256 为 `e18b90088ae7883699fa9bf691c570055073f5582f2d282cbf10156b58c1c433`。

本机通过 15 项 Rust 测试、14 项常规 Kotlin 测试及 3 项 Robolectric Compose 测试。320 dp 宽度下覆盖五行与六行月份、星期栏位置及 1.5 倍字号。另用合成成绩验证列表，使用按钮语义动作进入编辑并修改课名。模拟环境点击坐标未能触发编辑，待真机复核。尚未验证真机密钥存储、学校真实响应、社区登录会话和覆盖安装。

## Preview 6

[官网测试包](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.6-arm64.apk) 的 SHA-256 为 `939e3d277287b1551b8a91c90a21b7392b9695a98d1987e93703cb566ded5fe3`。

OpenLife 的加载器按域名选择资源格式。手机通过回环地址打开，原先会请求普通脚本。本地 Chrome 使用原站模板和合成的空文章列表，模拟 WebVPN 改写入口脚本时复现白屏，使用站点提供的 .bin 资源后正常显示首页和“暂无文章”。移动端在 Charon 鉴权后为已知资源请求 .bin，校验路径中的 SHA-256 后按原类型返回。WebView 等待可见文本，关键资源请求失败或加载超时可重试、返回。

通过 16 项 Rust 测试和 14 项 Android 本地测试。仍需真机分别在校园网和校外网络从社区点击 OpenLife，确认栏目、文章详情及返回，未使用真实账号验证。

## Preview 7

应用名统一为 XJTU Launcher。版本码 7，沿用 preview.6 的包名和签名。[官网 OSS 下载](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.7-arm64.apk)，18,958,193 字节，SHA-256 为 `30359b76fb345ee8e8c9b47f8aa040abd087713bc763758b7b5dece96f4351a5`。

旧版仍从清单原地址下载。新版只把官网 mobile/preview 路径下符合命名规则的 APK 请求转到官网网关。网关或 OSS 返回 404 时才回退原地址。拒绝其他跳转、限流绕过、协议降级、异名文件。保留安装前的包名、版本、长度、SHA-256 和签名检查。19 项本地测试和 1 项公开 HTTPS 下载测试通过，未进行真机覆盖安装。登录会话及同步课表仍只保留在内存里。

## Preview 8

[官网下载](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.8-arm64.apk)，SHA-256 为 `34050c6769d4d0a1925ba09a4eb97e3930dfac224b08464c9eff11a7bc393f86`。延续 preview.7 的包名和测试签名。

登录成功后，LocalProfileStore 用 Android Keystore 管理的独立 AES-GCM 密钥加密最后一个账号的登录名、密码、身份、线路、课表及同步时间，文件存于应用的 noBackupFilesDir。会话句柄、验证码和登录挑战不会写入文件。离线时可以查看已缓存的周，刷新可重试登录。学校要求二次验证时仍需用户操作。账号密码自动认证被拒时清除已保存的密码，保留课表。退出当前账号会删除登录快照及其密钥，保留按账号和身份隔离的手动改课以及壁纸设置。

本地测试使用合成账号、测试密钥和模拟校园响应。真机验收应覆盖首次登录、断网冷启动、切换学周、恢复联网、覆盖安装后自动登录及退出后重启。不能从旧版本恢复从未持久化的密码或仅存在进程内的课表。

## Preview 9

版本码 9，包名和签名与 Preview 8 一致。ARM64，Android 8 起。APK 大小 19,361,504 字节，SHA-256 为 `b9aadd09e1df87188281f9094da2616252bde63526bbd2d2f45f64a9a1c3c4a6`。

「我的」新增壁纸显示、字体美化和个人头像。首页图片按钮同样打开壁纸显示，旧版壁纸 URI 沿用。Android 12 起使用原生模糊，旧系统通过缩小再放大近似。标题与正文可分别选择系统字体或导入 TTF、OTF（单文件最多 32 MB）。日历、课表网格等紧凑区域保留专用字号，网页由站点控制。字体保存在应用私有目录，恢复系统字体仅切换设置。头像按账号及身份分开，未登录时使用独立的本机头像。应用私有目录保存缩小后的头像图片及裁剪参数，退出登录不会删除外观设置或头像。

真机回归重点包括从 8 覆盖安装、保留已有壁纸、换图与恢复纯色、大字号下日历布局、切换身份后头像隔离和重启后恢复。网页及系统字体的中文字形依赖设备。
