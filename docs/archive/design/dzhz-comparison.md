# 岱宗盒子的跨平台架构与 Launcher 的取舍

> 历史记录，保留当时的版本和操作方式。当前流程见[文档索引](../../README.md)。

研究基线为本地 `dzhz-charon`，对应 xjtu-dzhz/dzhz 的 `f70f3ce`。以下是静态源码分析与设计建议，未构建、运行或验证真机行为。链接固定到该提交。

## 共享范围由模块的编译目标决定

岱宗盒子把“同一屏怎么工作”和“当前平台怎样拿到数据”分开处理。[KmpConventions.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/build-logic/src/main/kotlin/KmpConventions.kt) 定义 Android、JVM、可选浏览器 Wasm 三个目标。[KmpLibraryConventionPlugin.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/build-logic/src/main/kotlin/KmpLibraryConventionPlugin.kt) 开启 Wasm，而 [shared/data/build.gradle.kts](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/build.gradle.kts) 选择只有 JVM 和 Android 的插件。后者的 commonMain 可以使用 OkHttp 和 jsoup。这两个模块中的同名目录覆盖的平台不同。这里没有 Kotlin/Native iOS 目标，不能用桌面 JVM 的编译结果推断 Apple 移动端成本。

| 层 | 依赖关系和用途 |
| --- | --- |
| app、desktop、web | 装配会话、导航、平台动作和数据实现。[core/build.gradle.kts](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/core/build.gradle.kts) 汇集功能与应用外壳。 |
| feature 下的 15 个模块 | 共享 Compose 页面与状态。以 [feature/schedule/build.gradle.kts](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/feature/schedule/build.gradle.kts) 为例，只依赖 model、navigation、designsystem、network。没有直接依赖其他功能或 shared/data。 |
| shared/model、navigation | 放置数据接口、业务模型与 [AppRoute.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/navigation/src/commonMain/kotlin/com/xjtu/toolbox/nav/AppRoute.kt) 等导航意图。页面可以请求跳转，平台决定怎样打开。 |
| shared/designsystem、network | 跨端组件、平台函数与公共网络能力。简单系统动作如 [KeepScreenOn.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/designsystem/src/commonMain/kotlin/com/xjtu/toolbox/platform/KeepScreenOn.kt) 用 expect 声明，由各目标的 actual 实现。 |
| shared/data、data | Android 和桌面直接调用。serve 模式下在 JVM 服务进程运行，通过 HTTP 提供给浏览器。浏览器还可选择 campus-api 后端，详见 [docs/api-contract.md](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/docs/api-contract.md) 。 |

### 有多少代码放在共享目录

按该提交中 Git 跟踪的 Kotlin 文件计物理行，含注释和空行，只取下表模块的 main、commonMain、androidMain、jvmMain、wasmJsMain。排除测试、构建脚本和 thirdparty。统计表示源码放置位置，不能证明各端实际启用或执行了多少代码。

| 范围 | commonMain | Android 专属 | JVM 专属 | Wasm 专属 |
| --- | ---: | ---: | ---: | ---: |
| feature 合计 | 103,266 | 268 | 300 | 74 |
| 其中 schedule | 10,797 | 0 | 0 | 0 |
| shared/designsystem | 16,432 | 17,814 | 724 | 797 |
| shared/data | 24,887 | 305 | 1,366 | 无此目标 |
| app、desktop、web 各自入口工程 | — | 53,986 | 7,526 | 6,994 |

功能目录约 99.4% 的行在 commonMain。Android 的系统集成和视觉效果仍有大量专用实现，例如 designsystem 的 ui/glass/coui。只统计 feature 会低估平台工作量。复核命令如下，在岱宗盒子仓库执行。

```sh
git ls-files '*.kt' | awk -F'/src/' '$1 ~ /^(feature\/[a-z]+|shared\/(designsystem|data)|app|web|desktop)$/ && $2 ~ /^(main|commonMain|androidMain|jvmMain|wasmJsMain)\// {print}' |
while IFS= read -r file; do awk 'END {print NR, FILENAME}' "$file"; done |
awk '{split($2,a,"/src/"); split(a[2],b,"/"); n[a[1],b[1]]+=$1; if(a[1] ~ /^feature\//) n["feature",b[1]]+=$1} END {for(k in n){label=k; gsub(SUBSEP," ",label); print label,n[k]}}'
```

## 课表如何在三端共用

[MainScreen.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/app/src/main/java/com/xjtu/toolbox/main/MainScreen.kt#L1372) 、[ToolboxDesktopApp.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/desktop/src/main/kotlin/com/xjtu/toolbox/desktop/ToolboxDesktopApp.kt#L1077) 和 [ToolboxWebApp.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/web/src/wasmJsMain/kotlin/com/xjtu/toolbox/web/ToolboxWebApp.kt#L579) 都调用 [ScheduleScreen.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/feature/schedule/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleScreen.kt#L123) 。页面创建同一份 ViewModel，各端传入不同的 [ScheduleHost.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/model/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleHost.kt) 。

- Android 的 [AppScheduleHost.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/app/src/main/java/com/xjtu/toolbox/schedule/AppScheduleHost.kt) 提供系统日历、缓存、分享和同步后的刷新动作。壁纸编辑器由调用者另行传入。
- 桌面的 [DesktopScheduleHost.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/desktop/src/main/kotlin/com/xjtu/toolbox/desktop/DesktopScheduleHost.kt) 提供按账号分文件的缓存和首页刷新信号，浏览器跳转交给桌面处理。
- 浏览器的 [WebScheduleHost.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/web/src/wasmJsMain/kotlin/com/xjtu/toolbox/web/WebScheduleHost.kt) 将登录交给后端，[WebScheduleSource.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/web/src/wasmJsMain/kotlin/com/xjtu/toolbox/web/WebScheduleSource.kt) 把后端返回的数据转为公用课程模型。Web 复用了课表交互，却无需在浏览器运行 JVM 的校园登录代码。

宿主用 ScheduleCapability 表示可用的动作。编辑、导出、课表同步后刷新小组件可以分别支持。不必在每个页面穷举平台。Launcher 如继续采用原生双端，可以直接在各端装配系统动作，仅将课程查询结果和错误跨语言传递，无需把整个宿主接口搬进 FFI。

### 课表来源与缓存

[ScheduleDataPorts.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleDataPorts.kt) 把查询交给 [ScheduleSourceRouter.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleSourceRouter.kt) ，并连同实际来源返回。默认源为教务。查询历史学期时，其他来源若不能确认目标学期，就用教务，避免把本学期结果冒充历史数据。Launcher 首期只有一个按日期查询的来源，先固定校园日期和区间，后续引入多源时再增加来源校验。不要从单周结果反推整学期周次。

[ScheduleViewModel.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/feature/schedule/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleViewModel.kt#L637) 先捕获账号、缓存对象、会话状态和请求序号，再读缓存并刷新。命中缓存可以先展示，联网失败再标旧数据。取消与会话失效走单独路径。对 Launcher 最重要的两种竞态是 A → B → A 后最早的 A 返回，以及同一账号同一周连续刷新、旧请求最后返回。前者靠会话代次，后者靠同一查询键的请求序号。Rust 在提交缓存前校验，原生端在更新当前页面前再核对选中的周和请求。

## 登录如何收敛并发

- [SessionManager.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/auth/SessionManager.kt#L471) 管理用户验证请求，以互斥锁控制交互并通过 StateFlow 暴露当前请求。原生端可借鉴统一入口，验证码和身份选择由应用层承接，切换账号时取消旧挑战。
- [SiteSession.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/auth/SiteSession.kt#L520) 记录发请求时的登录代次。若别的请求已完成续期，迟到的失效响应无需再发起一次登录。[CasSiteSession.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/auth/CasSiteSession.kt) 将站点入口、身份与成功后的补充处理留给具体站点。
- [CasGate.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/data/src/commonMain/kotlin/com/xjtu/toolbox/auth/CasGate.kt) 对携带凭据的提交做串行化、间隔控制、失败退避和已拒凭据拦截。它与站点续期解决不同问题。Launcher 应先验证 Login Core 已经覆盖哪些行为，避免在 Kotlin 和 Rust 各加一层自动重试。只在明确认证失效后对只读查询重试一次，网络故障和写操作不自动重放。

## 第一阶段建议

| 验证 | 实现边界 | 通过条件 |
| --- | --- | --- |
| 离线课表 | 借鉴 [DemoScheduleHost.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/shared/model/src/commonMain/kotlin/com/xjtu/toolbox/demo/DemoScheduleHost.kt) 的可控时钟和独立存储。Rust 测试注入合成数据和内存缓存。 | 无课、无学期、解析错误可区分。离线仅使用本账号同区间的上次成功结果，附成功时间。 |
| 异步顺序 | 参考 [ScheduleTermSwitchTest.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/feature/schedule/src/jvmTest/kotlin/com/xjtu/toolbox/schedule/ScheduleTermSwitchTest.kt) ，人为控制响应顺序，不依赖固定延时。 | 切周、切账号、同周重复刷新和取消都不会覆盖当前结果或污染缓存。 |
| 原生桥接 | Kotlin 先调用一个异步周查询。缓存读取与联网刷新可拆成两个调用，避免首次验证就引入跨语言事件流。 | 验证中文、错误、取消释放。Swift 使用同一查询契约做独立验证。 |
| 社区入口 | 借鉴 [FakeCampusProxy.kt](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce55a5e994a3d52d42367eb3756ff50a49d/testkit/src/main/kotlin/com/xjtu/toolbox/FakeCampusProxy.kt) 将模拟服务放在测试目标的做法。独立提供受控目录和站点。 | 目录停机不影响课表。未授权跳转被拒绝，退出后旧站点失效。真实 WebVPN 另验。 |

建议先保留原生 UI 与 Rust 业务层。若希望共享交互，单独评估 Android 和 iOS 上同一份 Compose 页面能否调用现有 Rust 绑定、处理取消与系统导航。只有实际减少重复工作，才值得引入 KMP。首期不铺开 15 个功能模块，也不把已达 1,360 行的课表 ViewModel 当作职责划分模板。
