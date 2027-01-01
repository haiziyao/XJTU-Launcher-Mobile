# 移动端视觉与动效评审要点

> 历史记录，保留当时的版本和操作方式。当前流程见[文档索引](../../README.md)。

用户指定参考 iPhone 与 FlClash，反例为岱宗盒子的彩色磁贴首页、日程与周课表。不得保存含个人信息的反例截图。以下保留首轮评审建议。当前 Android 按第七版评审稿开发。正式界面开发前，在仓库外用合成数据做独立 HTML 交互原型、浏览器截图，等待用户确认具体稿件并同意开始实现。

## 首轮看三件事

1. **上课途中能否一眼找到教室。** 延续桌面端 HomeView 的今日课程与无课分支。首屏优先课名、教室和节次。今天无课时把最近一项安排提上来，不用空卡占位。未核实作息前只显示节次。常用工具收成一行，低频入口放进服务列表。
2. **能否扫读整周。** 课程文字与教室分行，长课名点开看全称。用弱底色、日期标记和字重区分层次。远期考试不常驻占用课表上方空间。验证满课、无课、长课名和大字号。避免每个模块单独染色、放大图标水印或叠加描边。
3. **操作能否随时接手。** 按下立即反馈，松手或取消时自然复位。左右拖动跟手，箭头切相邻周沿相同方向移动，跨多周直接定位并短暂淡入。连续操作从当前位置接续。刷新只更新发生变化的行，保留滚动位置。支持减少动态效果。系统返回和手势沿用各平台习惯。

## 源码参考

- [Apple 动效指南](https://developer.apple.com/design/human-interface-guidelines/motion)与[列表指南](https://developer.apple.com/design/human-interface-guidelines/lists-and-tables)用于评审层级、状态反馈和可访问性。
- FlClash 使用 Flutter 的 [prism_ui](https://github.com/chen08209/prism_ui/blob/c661c8040033daac613f12e8bedae0f4d061e69f/lib/surface.dart)。参考[明度层级](https://github.com/chen08209/FlClash/blob/d488ab617865816df06690b39a98f5a14c9b7f46/.agents/surfaces.md)、[列表对齐](https://github.com/chen08209/FlClash/blob/d488ab617865816df06690b39a98f5a14c9b7f46/lib/ui/list_item.dart)与[搜索展开和收起的弹簧参数](https://github.com/chen08209/FlClash/blob/d488ab617865816df06690b39a98f5a14c9b7f46/lib/ui/scaffold/scaffold_search_motion.dart)。保留 Compose 和 SwiftUI。
- 岱宗盒子 [HomeCardTint](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce/feature/home/src/commonMain/kotlin/com/xjtu/toolbox/home/HomeCardTint.kt#L128) 绘制渐变和水印。[HomeTileBoard](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce/feature/home/src/commonMain/kotlin/com/xjtu/toolbox/home/HomeTileBoard.kt#L589) 有拖拽动画。[ScheduleScreen](https://github.com/xjtu-dzhz/dzhz/blob/f70f3ce/feature/schedule/src/commonMain/kotlin/com/xjtu/toolbox/schedule/ScheduleScreen.kt#L1493) 用 HorizontalPager 处理手滑，箭头和选周菜单使用 scrollToPage。此处只能解释跳页感。截图版本未核对，掉帧原因未测量。

## 流畅度验收

原型用于检查动效方向和交互节奏。Android 可运行后用接近发布配置的真机分别录制首页快滚、连续翻周、拖动中反向、刷新中切页。记录设备、刷新率、慢帧占比和帧耗时 P95，分开看首次与重复操作。若遇掉帧，对比关闭模糊与阴影后的相同路径，检查主线程读盘、布局与绘制耗时。无真机数据前不声称已达标。
