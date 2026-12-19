# 栖读 · Qidu Reader for Android

轻量的 TXT 和 EPUB 阅读器，支持书签和左右翻页和上下滚动。Android 8.0 及以上，无广告、无需账号。导入时保存本地副本，请保留原书。

| 版本 | 下载 | 网络与安装 |
| --- | --- | --- |
| Lite 0.3.3 · 离线版 | [APK · 57 KB](https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.3/QiduReader-Lite-0.3.3.apk) · [SHA-256](https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.3/QiduReader-Lite-0.3.3.apk.sha256) | 无联网权限，设置页提供手动检查入口 |
| Full 0.4.0-preview06 · 书源预览版 | [APK · 1.22 MiB](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.0-preview06/QiduReader-Full-0.4.0-preview06.apk) · [SHA-256](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.0-preview06/QiduReader-Full-0.4.0-preview06.apk.sha256) | 联网权限，首页底部「书源」直接管理规则，可与 Lite 并存 |

阅读页顶部有小书签标签，点击后会显示较大的成功提示。阅读方式和更新选项位于主页面右下角设置。Full 自动更新默认关闭。用户开启后，仅在书架显示且满 24 小时检查一次，不在后台定时运行；只显示下载页，由用户决定是否安装。Lite 始终离线。

![书架右下角的设置入口](docs/home-settings.png)

![阅读方式与自动更新选项，自动检查默认关闭](docs/settings.png)

![阅读页顶部的小书签标签](docs/bookmark-control.png)

![点击后显示的成功提示](docs/bookmark-confirmation.png)



## Full

点书架底部绿色「书源」进入管理。Lite 会尝试打开已安装的 Full，尚未安装时提供下载说明。两个版本的书架独立。Full 可试读离线示例《雨停以后》。只导入可信且获授权的书源，网站会收到访问及搜索请求。当前仅支持部分简单 CSS 规则，真实书源兼容性有限。详见[使用说明](docs/preview.md)及[示例 JSON](docs/sample-source.json)。

[Windows 版](https://github.com/George01230123/QiduReader)独立维护。旧调试签名包无法直接覆盖正式版。尚未在 F-Droid 上架。

## 当前功能

- 系统文件选择器导入 TXT / EPUB。应用复制一份到私有目录，仅访问所选文件，不扫描全盘。
- 用原始文件 SHA-256 去重，原书文件移动或改名后，应用副本仍可阅读。
- TXT 支持 UTF-8、GB18030、带 BOM 的 UTF-16LE / UTF-16BE。用 UTF-16 代码单元记录位置，分段写入本地索引。
- 常见可重排、无 DRM EPUB。按 spine 顺序解析正文、标题、段落、图片、粗体/斜体和书内链接。屏蔽脚本、远程链接和外部实体。
- 书架、目录过滤、跳章、返回原位置、连续滚动、夜间配色，以及字号、行距、边距调整。
- 进程切后台和滚动停稳时保存进度。恢复位置时定位到段落内的文字偏移。

## 阅读操作

上下滚动时轻点正文上方或下方翻动，轻点中间或底部「菜单」打开控制面板。左右翻页模式下左滑向后读，右滑返回上一页，点屏幕两侧也可以翻页。屏幕方向跟随系统。可在首页设置或阅读菜单的「翻页」里切换。底部章节名可直接进入目录。进度按屏幕顶部文字在全书中的位置计算，因此到最后一屏时可能小于 100%。跳章后可在菜单点「回到原处」。调整字号、行距和边距时可连续点按，点面板外收起。阅读 EPUB 时点脚注后可用系统返回键回到引用处。

## 构建

需要 JDK 17 或更新版本与 Android SDK Platform 35。设置 JAVA_HOME、ANDROID_HOME 后，在 Windows PowerShell 运行：

```powershell
.\build.ps1
```

此命令先运行 JVM 回归测试，再构建调试 APK。独立命令为：

```powershell
.\gradlew.bat test assembleDebug
```

APK 位于 build\outputs\apk\debug\QiduReader-debug.apk，脚本也会复制一份到工程根目录。首次运行 Gradle Wrapper 需联网下载固定版本的 Gradle；Android Gradle Plugin、JUnit 等构建依赖也会按版本从官方 Maven 仓库解析。Android Studio 可直接打开本目录。

local.properties、Gradle 缓存和调试签名密钥不包含在交付包中。Android Studio 可生成本机 SDK 设置。若要让本机模拟器通过相同密钥覆盖安装，可将 -DebugKeystore 指向之前使用的调试密钥。不要把调试 APK 当作发布包。

Linux 和 macOS 可运行以下命令生成未签名的 release 包。

~~~sh
./gradlew test assembleRelease
~~~

## 许可证

栖读 Android 项目代码采用 [GNU GPL 第 3 版](LICENSE)（SPDX 标识为 GPL-3.0-only）。Gradle Wrapper 沿用其 [Apache License 2.0](gradle/wrapper/LICENSE)。

## 验证与限制

新版验证详见 [测试记录](docs/preview.md)。Lite 离线运行，Full 构建命令增加 -Pfull。构建使用 JDK 21、SDK 35。执行 .\gradlew.bat assembleRelease 可构建未签名版本，需另行签名。GitHub 发布的 APK 使用项目专用签名，私钥不包含在仓库中。EPUB 限常见可重排、无 DRM 的书籍，不支持完整 CSS 或手动编码切换。
