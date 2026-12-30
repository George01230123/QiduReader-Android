# 栖读 · Qidu Reader for Android

**[下载 Full 书源版 · 0.4.0-preview31](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.0-preview31/QiduReader-Full-0.4.0-preview31.apk)**

[preview31 本地阅读与滚动条](docs/local-reading-preview31.md) · [preview30 批量检测与《蛊真人》实测](docs/batch-preview30.md) · [preview29 小说书源兼容性与真机验收](docs/lcfyn-preview29.md) · [preview28 Lcfyn完整仓库更新](docs/lcfyn-repository-preview28.md) · [preview27 仓库更新与精选移除](docs/repositories-preview27.md) · [preview26 下载与离线验收](docs/download-offline-preview26.md) · [preview25 原生搜索与真机验收](docs/native-search-preview25.md) · [TLS审计、真实测试与未完成项](docs/tls-audit-preview23.md) · [搜索修复与未解决的连接故障](docs/search-fix-2026-12-27.md) · [在线找书能力与限制](docs/online-preview21.md) · [VPN / Wi-Fi 网络修复与实测范围](docs/network-preview19.md) · 长按正文可选字、高亮和记笔记，点击底部百分比可查看进度与历史。

[阅读排版与字体说明](docs/reader-preview12.md) · 网络故障定位与实测范围见 [网络专项报告](docs/network-preview16.md) · 阅读时点「菜单 → 排版」即可调整当前页面。

Full 首页进入「在线找书 · 原生与官网来源」，输入书名或作者后点「书海阁 · 原生在线搜索」。搜索结果在应用内打开目录和正文；来源在首次成功搜索后保存，可继续参与单源及多源搜索。preview25 已在 Mate50 的 Wi-Fi 上完成《蛊真人》的搜索、目录、第一章和第二章验收，详见[原生搜索与真机记录](docs/native-search-preview25.md)。笔趣阁7候选仍未证明恢复，起点、番茄仍为浏览器入口；preview27 已移除原装的21本免费精选及其入口。网站可用性以当次请求为准。支持本地 TXT、EPUB、导入书源及现有下载管理。[下载说明](docs/preview.md)

preview31 在首页「导入 TXT / EPUB」下方新增「本地阅读」，可继续阅读已下载章节。长页面右侧的灰色滑块支持拖动和点击轨道跳转。

preview30 在「书源 → 批量检测书源」按书名逐条检查搜索、目录与正文。可填写章节和正文关键词，排除同名书、错误目录和无关内容。检测结果仅适用于当次网络和指定作品。

preview29 对同一份 Lcfyn 快照可导入 557 个去重小说书源。批量导入超过 50 条时，新书源默认关闭，请在书源管理中按需开启。兼容规则数不代表在线可用站点数。

preview28 为大仓库单独提供最长10分钟传输预算与字节进度。Mate50 Wi-Fi 已完整读取Lcfyn的6667条记录、保存31条兼容书源；冷启动后导出逐项核对一致。请在该仓库中选择「从 GitHub 官方 API 读取」。[完整验收记录](docs/lcfyn-repository-preview28.md)

preview27 为 GitHub Raw / jsDelivr 中可识别的 GitHub 仓库增加「从 GitHub 官方 API 读取」，保留原地址，预览确认后才导入。Mate50 Wi-Fi 已验证 aoaostar 读取并保存18条兼容规则、tickmao 官方 API 读取并保存1条兼容规则。原 Raw/CDN 地址仍可能握手重置，导入成功也不代表网站已验证可用。[验收与限制](docs/repositories-preview27.md)

preview26 修复手动选章加入队列后不启动的问题。Mate50 已验证第三至第七章下载、关闭 Wi-Fi 与移动数据后的离线前后翻章，以及结束进程重启后45.01%进度恢复。[验证记录](docs/download-offline-preview26.md)

**[下载 Lite 离线版 · 0.3.5（49 KB）](https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.5/QiduReader-Lite-0.3.5.apk)**

只读本地 TXT 和 EPUB，选 Lite。无联网权限。首页「书源」可打开已安装的 Full，设置里也可以直接下载 Full。

两个版本需要 Android 8.0 及以上，可同时安装。书架、书签和进度互相独立。保留原书和原应用，避免丢失进度。只安装 .apk 文件，.sha256 文件用于校验。

[Full 校验值](https://github.com/George01230123/QiduReader-Android/releases/download/v0.4.0-preview31/QiduReader-Full-0.4.0-preview31.apk.sha256) · [Lite 校验值](https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.5/QiduReader-Lite-0.3.5.apk.sha256) · [全部版本](https://github.com/George01230123/QiduReader-Android/releases)
阅读页顶部有小书签标签，点击后会显示较大的成功提示。阅读方式和更新选项位于主页面右下角设置。Full 自动更新默认关闭。用户开启后，仅在书架显示且满 24 小时检查一次，不在后台定时运行；只显示下载页，由用户决定是否安装。Lite 始终离线。

![书架右下角的设置入口](docs/home-settings.png)

![阅读方式与自动更新选项，自动检查默认关闭](docs/settings.png)

![阅读页顶部的小书签标签](docs/bookmark-control.png)

![点击后显示的成功提示](docs/bookmark-confirmation.png)



## Full

点书架底部绿色「书源」进入管理。Lite 会尝试打开已安装的 Full，尚未安装时提供下载按钮。两个版本的书架独立。Full 可试读离线示例《雨停以后》。只导入可信且获授权的书源，网站会收到访问及搜索请求。栖读不托管书源，也不代你验证网站授权。Full 支持 Legado JSON 的有限安全子集，包括数组批量导入、HTTPS 地址导入、手动书源仓库、规则 JSON 导出、SQLite 本地保存、同域多书源、基础 CSS 选择器和最多 50 个来源并行搜索。书源总量上限 5000，每次导入上限 2000 条、文件上限 2 MiB。XPath、复杂 JSONPath、正则规则、动态页面、脚本、登录和自定义请求头暂不支持。详见[使用说明](docs/preview.md)及[示例 JSON](docs/sample-source.json)。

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

未提供发布签名环境变量时，release 包未签名。需要签名时，当前进程设置 QIDU_RELEASE_KEYSTORE、QIDU_RELEASE_KEY_ALIAS 和 QIDU_RELEASE_KEY_PASSWORD，再运行以下命令。密钥和密码不要提交到仓库。

~~~sh
./gradlew test assembleRelease
~~~

## 许可证

栖读 Android 项目代码采用 [GNU GPL 第 3 版](LICENSE)（SPDX 标识为 GPL-3.0-only）。Gradle Wrapper 沿用其 [Apache License 2.0](gradle/wrapper/LICENSE)。

## 验证与限制

新版验证详见 [测试记录](docs/preview.md)。Lite 离线运行，Full 构建命令增加 -Pfull。构建使用 JDK 21、SDK 35。执行 .\gradlew.bat assembleRelease 可构建未签名版本，需另行签名。GitHub 发布的 APK 使用项目专用签名，私钥不包含在仓库中。EPUB 限常见可重排、无 DRM 的书籍，不支持完整 CSS 或手动编码切换。
