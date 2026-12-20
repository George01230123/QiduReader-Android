# Android Full 0.4.0-preview10 下载系统验证记录

## 改动与验证

| 模块 | 文件 | 已验证行为 |
| --- | --- | --- |
| 目录与选章 | Source.java、ChapterSelection.java、FullMain.java、CompleteCatalogTest.java | 分页合并、倒序修正、重叠链接、缺章与循环拒绝、九种选择模式、正文分页与质量检查 |
| 调度与生命周期 | DownloadApp.java、AndroidManifest.xml、DownloadQueue.java、DownloadQueueTest.java | 五书并发、自动退避、网络中断与恢复、单书暂停、取消后重新加入、重启恢复 |
| 存储 | Library.java、LibraryStoreTest.java、BatchDownloadTest.java | SQLite 升级、重复正文、替换失败保留旧章、空间不足暂停、失败换源和批量重试 |
| 下载管理 | DownloadPanel.java、DownloadManagerUiTest.java | 按书分组、展开章节、选章加入、暂停继续和并发入口 |
| 构建 | build.gradle | Full versionCode 13。Lite 和 Windows 未改动 |

Debug、Release 编译通过，各 89 项测试通过，无跳过。构建命令为 gradlew.bat --offline -Pfull -PreaderUiTests assembleRelease assembleDebug testDebugUnitTest testReleaseUnitTest。签名材料由本地环境提供。

100、1000、5000 章使用本地生成的独立正文，经过实际调度、SQLite、正文校验、Book.build 和文件保存，再次入队新增数为零。每本抽取首、中、末章用 Book.open 和 read 核对内容。另用本地 HTML 测试大目录解析。五本并发采用受控下载器，未向第三方网站批量请求。

Android 14 模拟器从 preview09 覆盖安装。用内置《雨停以后》从搜索结果进入目录，一键完成 3 章。强制结束进程后从书架查看已缓存章节并打开第二章。飞行模式下重新下载单章并重启应用，队列保持 2/3，恢复网络后自动到 3/3。

## 边界

- 未连接用户的 VPN，未验证真实 VPN 切换和设备重启。网络事件测试不能证明所有代理模式都能使用。保留公网 IP 校验。
- Android 可能暂停或终止后台进程，未引入前台常驻服务。进程终止后需要重新打开应用。
- 无分页标记、无总数且连续编号的隐性截断无法可靠识别。复杂分卷重编号、动态目录可能被拒绝。正文检测是启发式判断。
- 备用来源需要已加入书架。缓存身份按书源、书籍及章节链接确定，无法证明不同链接一定对应同一正文。目录删除旧链接时保留旧目录并中止批量操作。
