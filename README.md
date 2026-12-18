# 栖读 · Qidu Reader for Android

一款在 Android 8.0 及以上设备上离线阅读 TXT 和 EPUB 的轻量阅读器。无需账号，不申请联网或全盘存储权限。导入后会在应用内保存副本，请自行保留原书。

An offline TXT and EPUB reader for Android 8.0+. No accounts, ads or internet permission. Books and reading progress stay on your device. Keep the original files before uninstalling.

**[下载栖读 Android v0.2.2 · Download APK](https://github.com/George01230123/QiduReader-Android/releases/download/v0.2.2/QiduReader-0.2.2-release.apk)** · [SHA-256 校验文件](https://github.com/George01230123/QiduReader-Android/releases/download/v0.2.2/QiduReader-0.2.2-release.apk.sha256)

Android 8.0+ · 49,791 字节 · 由项目签名发布。请下载扩展名为 .apk 的文件。此版本尚未在 F-Droid 上架。

**旧测试版用户请注意**  此次首次使用正式签名，无法覆盖安装旧测试版。请先保留原书并记下阅读进度。卸载会删除应用内副本和进度，原书文件不会被删除。

Earlier test builds used a different signing key. Keep your original books and record your reading position before uninstalling a test build. Uninstalling removes app data.

APK SHA-256

~~~text
7601f1127b928f9f811cb7acfe0464ccee2ef59703cb7797c6058891c0c6e9e6
~~~

[Windows 版](https://github.com/George01230123/QiduReader) 独立维护。

## 本地开发分支

本分支包含书签预览和可选的在线书源版本。上方链接指向已发布的离线版。详见[两版构建、试读和隐私说明](docs/preview.md)及[示例书源](docs/sample-source.json)。默认构建保持离线，另加 -Pfull 构建独立包名的联网版本。

## 当前功能

- 系统文件选择器导入 TXT / EPUB。应用复制一份到私有目录，仅访问所选文件，不扫描全盘。
- 用原始文件 SHA-256 去重，原书文件移动或改名后，应用副本仍可阅读。
- TXT 支持 UTF-8、GB18030、带 BOM 的 UTF-16LE / UTF-16BE。用 UTF-16 代码单元记录位置，分段写入本地索引。
- 常见可重排、无 DRM EPUB。按 spine 顺序解析正文、标题、段落、图片、粗体/斜体和书内链接。屏蔽脚本、远程链接和外部实体。
- 书架、目录过滤、跳章、返回原位置、连续滚动、夜间配色，以及字号、行距、边距调整。
- 进程切后台和滚动停稳时保存进度。恢复位置时定位到段落内的文字偏移。

## 阅读操作

轻点正文上方或下方翻动，轻点中间或底部「菜单」打开控制面板。底部章节名可直接进入目录。进度按屏幕顶部文字在全书中的位置计算，因此到最后一屏时可能小于 100%。跳章后可在菜单点「回到原处」。调整字号、行距和边距时可连续点按，点面板外收起。阅读 EPUB 时点脚注后可用系统返回键回到引用处。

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

详见测试报告.md。应用安装后离线运行。构建使用 JDK 21、SDK 35。执行 .\gradlew.bat assembleRelease 可构建未签名版本，需另行签名。GitHub 发布的 APK 使用项目专用签名，私钥不包含在仓库中。EPUB 限常见可重排、无 DRM 的书籍，不支持完整 CSS 或手动编码切换。
