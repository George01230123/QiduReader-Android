# 栖读 Full 0.4.0-preview12 阅读设置

打开一本书，点「菜单 → 排版」。上方预览可以滚动，调整会即时保存。需要只修改当前小说时，先进入「方案」打开「仅应用于本书」。在线小说各章共用该书的方案。

- 「字体」可选择系统字体或内置站酷小薇，收藏、导入、删除本地字体。TTF、OTF 每个文件最多 48 MiB，合计最多 256 MiB。删除字体后引用该字体的方案回退到系统默认。Android 8 只提供常规与粗体。其他版本的实际字重取决于字库。
- 「排版」调整段距、首行缩进、整体缩进、标题大小和对齐。首行已有空白时保留原文，避免再次缩进。行距是相对字号的目标行高，过小值受字体度量限制。
- 「页面」可调边距及可用区域的宽度百分比。屏幕很窄或字号很大时会限制留白。
- 「主题」提供七套配色和自定义，支持跟随系统或按小时切换。长按正文可打开选字面板。主题导出为 JSON，包含选用的背景图片，分享前请确认图片适合公开。图片会在本地采样和压缩。
- 「方案」可保存并复用整套排版。恢复默认只对当前设置范围生效。

## 实现与回归记录

| 模块 | 文件 | 验证 |
| --- | --- | --- |
| 旧设置迁移与单书方案 | ReaderStyle、ReaderSettings、ReaderSettingsTest | 保留旧字号、行距数值、边距和日夜偏好，进度及书签键不变。新引擎按实际字体度量计算行距，旧版换行可能变化。 |
| 字体 | ReaderFonts、ReaderFontsTest、res/font、res/raw、test/resources/qidu-test.otf | TTF 与 OTF 复制、重复导入、损坏文件、删除及回退。内置站酷小薇附 SIL OFL 1.1 许可。OTF 样本仅用于测试。 |
| 排版与位置 | Main、Book、Bookmarks、Pages、ReaderTypography、ReaderSelection、ReaderUiTest | TXT 长章、EPUB 富文本、长按选字、左右翻页及竖向滚动、连续 35 次调整、重排后字符位置。 |
| 主题和设置 | ReaderThemes、ReaderStylePanel、两个 AndroidManifest、ReaderThemesTest、ReaderStylePanelTest | 八种主题、自动切换、背景图采样、主题导入导出、面板预览、个人方案和恢复默认。 |
| 缓存 | ReaderLayoutCache、NearbyChapters、FullMain、BatchDownloadTest | 分页位置和文本按容量淘汰。异步预排普通文本块，插图与复杂富文本保留原有渲染。在线相邻章节仅打开已缓存文件，未缓存章节不发请求。 |

Full versionCode 15。使用 Gradle 离线编译，Full Debug 和 Release 各 118 项测试通过。Lite Debug 编译通过，38 项测试通过，未发布 Lite。测试启用 readerUiTests。Android 14 模拟器验证了从 preview11 覆盖安装、横竖屏布局、阅读时切换字体与主题、文件选择器导入两种字体和断网重启。

Windows 0.4.8 工程只读，对照了 web/library.js 默认字段和阅读定位逻辑，原有 12 项 Node 测试通过。Android 解码支持 Windows 基础字号、行距及明暗主题字段映射。桌面固定像素宽度不直接套到手机，未实现两端文件或配置自动同步，未执行 Windows 图形界面联调。

未做多品牌设备、老版本 Android 实机及帧率、峰值内存基准测试。长按选字限当前文本块。字体实际覆盖范围及字重表现依赖字库。
