# Android Full preview11 目录完整性修复

## 复现

AOAOSTAR b778fe6b 仓库在安全规则子集下有三条可导入规则，两条指向同一笔趣阁7站点。该站 50881 目录共 2380 条。第 47 行为第 46 节，第 48 行为无编号求票说明，第 49 行为第 48 节，第 53 行才是第 47 节。88中文此次搜索超时。

preview10 的 Source.java 第 345 至 352 行跳过未匹配标题，遇到编号差大于 1 就抛异常。FullMain.java 第 621 至 622 行中止整个批次。未核对同卷后续编号，导致错位被当作缺章。

## 模块和验证

- Source.java、TocAudit.java、CompleteCatalogTest.java、TocAuditTest.java 处理编号、同卷错位、分页、重叠、链接冲突、异常分级和 6000 条目录。
- FullMain.java、CatalogReview.java、DownloadPanel.java 提供分级确认、复查、部分下载及下载报告。Android 14 模拟器覆盖安装后确认旧缓存、检测和报告入口。
- TocRepair.java、Library.java、BatchDownloadTest.java 验证跨源标题锚点、正文校验、实际来源、同名不同内容、目录持久化和阅读位置保留。
- build.gradle 仅递增 Full 版本号。Debug 和 Release 各 99 项通过。另用真实目录回放，2380 条加入本地队列，再次加入新增 0 条，确认第 47 节使用原链接且位于第 48 节之前。

## 边界

本次真实目录实测有 13 个疑似缺号、8 个重复编号或链接、1 处已纠正错位。未批量下载第三方正文。跨源补章使用受控数据测试，无法保证其他站点存在缺章。分卷和编号检测依赖可见标题；无编号条目保留，未验证的疑似缺号不生成下载任务。目录最多一万条，检测明细最多展示 300 条。
