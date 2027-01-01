# Android 构建与测试

最低支持 Android 8 和 ARM64。换机准备见[开发者手册](../../dev-tools/README.md)，历史包和实测结果见[发布记录](../archive/android/preview-history.md)。

## 构建

macOS 或 Linux 上使用 JDK 23、Android SDK 35、Build Tools 35.0.0、NDK r27d、Rust 及 Python 3。设置 ANDROID_HOME 和 ANDROID_NDK_HOME，默认使用 ~/Library/Android/sdk 及其中的 ndk-bundle。Rust 需要 aarch64-linux-android 目标。Cargo 依据 [rust/Cargo.lock](../../rust/Cargo.lock) 从 crates.io 获取 Login Core 和两个 Charon 库。首次联网准备方法见[开发者手册](../../dev-tools/README.md#2-新电脑和首次开发)。

~~~sh
cd rust
cargo test --locked
cargo build --locked
cd ../android
./gradlew :app:testDebugUnitTest :app:assembleDebug
~~~

APK 生成在 android/app/build/outputs/apk/debug/app-debug.apk。Gradle 的 preparePreview 调用 prepare-preview.sh，交叉编译 JNI 动态库，链接 Charon 和 Login Core。-PhostJni 另外用开发机的 rust/target/debug 动态库执行 JNI 测试，省略时跳过该项。首页布局回归可用 ./gradlew -PcalendarTest testDebugUnitTest --tests "*CalendarLayoutTest" 执行，首次运行需要下载 Robolectric 依赖。

要覆盖 JNI 和界面回归，分别执行 `./gradlew -PhostJni :app:testDebugUnitTest` 与 `./gradlew -PcalendarTest :app:testDebugUnitTest`，避免两个类加载器在同一 JVM 重复加载本机动态库。日程卡测试会触发弹窗的实际绘制，再检查任务内容是否仍然可见。

## 更新配置

默认版本码取自 [release.json](../../dev-tools/release.json)，可用 `-PpreviewCode` 覆盖做本地测试。团队发布遵循[开发者手册](../../dev-tools/README.md)。默认清单为 https://xjtu-launcher.cn/mobile/preview/latest.json 。提供非空 -PupdateUrl 可固定到其他测试端点，显式为空时仅在检查成功后记录用户填写的 HTTPS 地址。清单内的 APK 地址必须与清单同源。preview.7 起，官方预览包改由官网签名网关加速，仅接受一次跳转到 dl.xjtu-launcher.cn 同名文件。其他地址仍不跟随跳转。我的 → 检查更新 也支持手动选择更高版本的同签名本地 APK。详见[升级验收](android-updates.md)。

## 验证范围

默认测试不连接学校。用 -PhostJni 检查本机 JNI 参数解析和失效会话。发布后可用 VERIFY_PREVIEW=1 执行 PublishedUpdateTest，传入与线上相同的 previewCode 并加 --rerun-tasks。该测试用 HEAD 向下载网关请求签名链接，避免计入官网用户下载。随后用 GET 从 OSS 完整下载并核验 APK，不执行安装。真实登录、短信、设备课表与覆盖安装需另行验证。
