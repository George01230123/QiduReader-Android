# 栖读 · Qidu Reader for Android

栖读是一款 Android 阅读器。你可以导入 TXT 和 EPUB，调整排版、做笔记，也可以在 Full 版中搜索网文、按章下载，离线继续阅读。

## 使用前请阅读

**请先阅读[法律免责声明与使用须知](DISCLAIMER.md)。** 请仅在许可或法律允许的范围内使用作品。联网搜索、书源检测及下载会向相应网站发送请求。能在线阅读不代表有权下载整书或对外传播。应用内可在「设置 → 法律免责声明」离线查看全文。

## 下载安装

| 版本 | 适合的阅读方式 | 安装包 | 校验 |
| --- | --- | --- | --- |
| **Full 0.4.2 正式版** | 本地书籍、在线找书、书源管理、章节下载 | [下载 Full APK](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.2/QiduReader-Full-0.4.2.apk) | [SHA-256](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.2/QiduReader-Full-0.4.2.apk.sha256) |
| Lite 0.3.6 | 仅读本地书籍，无联网权限 | [下载 Lite APK](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.2/QiduReader-Lite-0.3.6.apk) | [SHA-256](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.2/QiduReader-Lite-0.3.6.apk.sha256) |

需要 Android 8.0 或更高版本。下载 .apk 安装即可。已安装同签名 Full 预览版的用户可直接覆盖升级，请保留应用数据。Full 和 Lite 可以同时安装，书架与阅读进度各自独立。

[正式版说明](https://github.com/George01230123/QiduReader-Android/releases/tag/v0.4.2) · [全部版本](https://github.com/George01230123/QiduReader-Android/releases) · [Windows 版](https://github.com/George01230123/QiduReader)

## 本次更新

- 阅读页书签左侧新增返回箭头，退出时保存阅读位置。Full 和 Lite 均可在设置中离线查看法律声明。
- Full 增加全书核对、目录编号复核和更多书源规则支持。批量下载前请确认有权保存所选内容。
- 支持部分 JS 字符串处理、动态搜索表单和嵌套 JSON。需要任意脚本、跨域调用或浏览器验证的书源仍可能无法使用。[兼容范围与验收记录](docs/v0.4.2-acceptance.md)

## 从哪里开始读

- **导入本地书**　点首页「导入 TXT / EPUB」选择文件。原书会复制到应用私有目录，请保留原文件。
- **找下载好的书**　Full 首页点「本地阅读」，即可看到导入的书和已缓存的网文。点书名接着读，点「目录」查看本机已有的章节。比如「本地 7 / 2367 章」表示手机里有 7 章。
- **在线找书**　Full 首页点「找书」，输入书名或作者并选择来源。打开书籍目录后，可选择章节下载。在「下载管理」查看进度。
- **批量检测书源**　在「书源 → 批量检测书源」输入准确书名，还可填写章节和正文关键词。检测会依次检查搜索、目录与正文，按阶段列出失败原因。检测完成后点「仅启用可用源」，核对数量后确认，其余书源（包括未检测的）将停用。某一章通过不保证整本书完整。
- **自动换源与补章**　在在线书架打开目录，点「换源与补章」。原站停用或正文加载失败时，可从已启用的备用站点匹配同章。可检测目录缺号，或按目录位置下载缺少的正文。[换源与补章说明](docs/source-recovery-041.md)
- **快速滚动**　长目录和书源列表右侧有灰色滑块，按住拖动或轻点轨道即可跳转。

## 书源与隐私

Full 支持本地 JSON 和在线书源仓库。一次导入超过 50 条时，新书源默认关闭，已有启停选择保留。请只使用可信且有权访问的书源。选中的网站会收到搜索词和阅读请求，批量检测范围若包含停用书源，也会向其发出请求。栖读不托管书源，网站收录、连通性和目录质量可能变化。

Full 自动检查更新默认关闭，可在首页设置中开启。应用不会静默安装。Lite 无联网权限。

[本地阅读与滚动条](docs/local-reading-preview31.md) · [批量检测实测](docs/batch-preview30.md) · [书源兼容范围](docs/lcfyn-preview29.md) · [离线下载](docs/download-offline-preview26.md) · [排版与字体](docs/reader-preview12.md)

## 本地阅读功能

- 系统文件选择器导入 TXT / EPUB。应用复制一份到私有目录，仅访问所选文件，不扫描全盘。
- 用原始文件 SHA-256 去重，原书文件移动或改名后，应用副本仍可阅读。
- TXT 支持 UTF-8、GB18030、带 BOM 的 UTF-16LE / UTF-16BE。用 UTF-16 代码单元记录位置，分段写入本地索引。
- 常见可重排、无 DRM EPUB。按 spine 顺序解析正文、标题、段落、图片、粗体/斜体和书内链接。屏蔽脚本、远程链接和外部实体。
- 书架、目录过滤、跳章、返回原位置、连续滚动、夜间配色，以及字号、行距、边距调整。
- 进程切后台和滚动停稳时保存进度。恢复位置时定位到段落内的文字偏移。

## 阅读操作

上下滚动时轻点正文上方或下方翻动，轻点中间或底部「菜单」打开控制面板。左右翻页模式下左滑向后读，右滑返回上一页，点屏幕两侧也可以翻页。屏幕方向跟随系统。可在首页设置或阅读菜单的「翻页」里切换。底部章节名可直接进入目录。进度按屏幕顶部文字在全书中的位置计算，因此到最后一屏时可能小于 100%。跳章后可在菜单点「回到原处」。调整字号、行距和边距时可连续点按，点面板外收起。阅读 EPUB 时点脚注后可用系统返回键回到引用处。

## 构建

需要 JDK 17 或更新版本与 Android SDK Platform 35。设置 JAVA_HOME、ANDROID_HOME 后，可在 Windows PowerShell 中构建。以下命令默认构建 Lite，构建 Full 时给 Gradle 命令加上 -Pfull。

```powershell
.\build.ps1
```

此命令先运行 JVM 回归测试，再构建调试 APK。也可单独运行以下命令。

```powershell
.\gradlew.bat test assembleDebug
```

APK 位于 build\outputs\apk\debug\QiduReader-debug.apk，脚本也会复制一份到工程根目录。首次运行 Gradle Wrapper 需联网下载固定版本的 Gradle；Android Gradle Plugin、JUnit 等构建依赖也会按版本从官方 Maven 仓库解析。Android Studio 可直接打开本目录。

local.properties、Gradle 缓存和调试签名密钥不包含在交付包中。Android Studio 可生成本机 SDK 设置。若要让本机模拟器通过相同密钥覆盖安装，可将 -DebugKeystore 指向之前使用的调试密钥。不要把调试 APK 当作发布包。

未提供发布签名环境变量时，release 包未签名。需要签名时，当前进程设置 QIDU_RELEASE_KEYSTORE、QIDU_RELEASE_KEY_ALIAS 和 QIDU_RELEASE_KEY_PASSWORD，再运行以下命令。密钥和密码不要提交到仓库。

~~~sh
./gradlew test assembleRelease
~~~

## 许可证

栖读 Android 项目代码采用 [GNU GPL 第 3 版](LICENSE)（SPDX 标识为 GPL-3.0-only）。Gradle Wrapper 沿用其 [Apache License 2.0](gradle/wrapper/LICENSE)。

## 验证与限制

Full 0.4.2 的验收记录见[正式发布页](https://github.com/George01230123/QiduReader-Android/releases/tag/v0.4.2)。Lite 离线运行，Full 构建命令增加 -Pfull。构建使用 JDK 21、SDK 35。执行 .\gradlew.bat assembleRelease 可构建未签名版本，需另行签名。GitHub 发布的 APK 使用项目专用签名，私钥不包含在仓库中。EPUB 限常见可重排、无 DRM 的书籍，不支持完整 CSS 或手动编码切换。
