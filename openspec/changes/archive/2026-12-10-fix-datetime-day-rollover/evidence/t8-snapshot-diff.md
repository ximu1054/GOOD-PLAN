# T8 跑后业务行快照比对（后端）

结论先行：**跑前 / 跑后快照逐字节一致（SHA256 相同），全量回归两跑对业务库零写入、零残留**；与 T1 改前基线相比，**唯一差异是四个时间列的 `DATETIME_PRECISION` 由 0 变为 6（T3 的 ALTER）**，存量行内容只是在字面值上补了 `.000000`，不是内容变化。

## 0. 快照文件

| 文件 | 用途 | 字节数 | SHA256 |
| --- | --- | --- | --- |
| `db-snapshot-00-before.txt` | T1 改前基线（已有，未改动） | 7297 | `D13C0809559DA80633DD4C90A39506ADEB98C7E62496D1BBF8CDDDFECF762A8C` |
| `db-snapshot-01b-pre-fulltest.txt` | 本任务追加：**两跑之前**的快照（用于归因） | 16101 | `45B7DAF150D08E994EBE7B919CC4A6ABF16A1813E167872A7F03AF8E9E5BB8F5` |
| `db-snapshot-02-after-fulltest.txt` | 本任务交付：**两跑之后**的快照 | 16101 | `45B7DAF150D08E994EBE7B919CC4A6ABF16A1813E167872A7F03AF8E9E5BB8F5` |

`db-snapshot-01b-pre-fulltest.txt` 与 `db-snapshot-02-after-fulltest.txt` 由同一个脚本、同一组查询导出，两者 SHA256 完全相同，204 行内容逐行一致。

## 1. 跑前 vs 跑后：逐字节一致

- `Compare-Object`（204 行 vs 204 行）：**无任何差异行**。
- 覆盖范围：四张表全字段行数据、四表行数、`information_schema.COLUMNS` 全部 datetime/timestamp 列、`information_schema.STATISTICS` 全库索引、`SHOW INDEX FROM` 四张表、零残留查询、`goal` 的 `MAX(id)` 与四表 `AUTO_INCREMENT`、以及 `users` / `conversations` / `messages` / `documents` / `document_chunks` / `flyway_schema_history` 的总行数。
- 结论：Run A（清钥匙）+ Run B（占位假钥匙）共 728 条用例执行前后，**业务库没有任何可观测变化**。

## 2. 与 T1 基线（`db-snapshot-00-before.txt`）逐项比对

### 2.1 `goal` 行数据 —— 逐行写明

T1 基线与跑后快照都是 **3 行**，`id` / `user_id` / `title` / `description` / `mini_action` / `anchor` / `status` 七个非时间列**逐字一致**；两列时间值的差异**仅为补上 `.000000` 小数位**（T3 把列改成 `DATETIME(6)` 之后，MySQL 对存量整秒值的显示补零），**不是内容变化**：

| id | user_id | title | status | T1 `created_at` | 跑后 `created_at` | T1 `archived_at` | 跑后 `archived_at` | 判定 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | dev-user | 每天背单词 | archived | `2026-12-08 17:58:31` | `2026-12-08 17:58:31.000000` | `2026-12-08 10:49:48` | `2026-12-08 10:49:48.000000` | 仅补 `.000000`，时刻未变 |
| 9005 | dev-user | 早上复盘 | archived | `2026-12-08 10:49:48` | `2026-12-08 10:49:48.000000` | `2026-12-09 04:58:58` | `2026-12-09 04:58:58.000000` | 仅补 `.000000`，时刻未变 |
| 9006 | dev-user | 每天喝一口水 | active | `2026-12-09 04:58:58` | `2026-12-09 04:58:58.000000` | `NULL` | `NULL` | 仅补 `.000000`，可空语义未变 |

机械核验：把两边 `goal` 段落的行去掉 `.000000` 并折叠空白后 `Compare-Object` → **无差异**；不去掉时，原始差异行**只有**上述 `.000000` 后缀与由此引起的列宽填充。

### 2.2 `check_in` / `nudge` / `user_settings`

| 表 | T1 基线 | 跑后 | 判定 |
| --- | --- | --- | --- |
| `check_in` | 0 行 | 0 行 | 一致（两边都只有表头，无数据行） |
| `nudge` | 0 行 | 0 行 | 一致 |
| `user_settings` | 1 行：`id=1, nudge_enabled=1` | 1 行：`id=1, nudge_enabled=1` | 逐字一致（原始行完全相同） |

### 2.3 行数

| 指标 | T1 基线 | 跑后 | 判定 |
| --- | --- | --- | --- |
| `goal_total` | 3 | 3 | 一致 |
| `check_in_total` | 0 | 0 | 一致 |
| `nudge_total` | 0 | 0 | 一致 |
| `settings_total` | 1 | 1 | 一致 |

### 2.4 四个时间列精度 —— 本变更唯一预期的结构差异

| 列 | T1 `DATA_TYPE` / `DATETIME_PRECISION` / `IS_NULLABLE` | 跑后 `DATA_TYPE` / `DATETIME_PRECISION` / `IS_NULLABLE` | 判定 |
| --- | --- | --- | --- |
| `goal.created_at` | `datetime` / **0** / `NO` | `datetime` / **6** / `NO` | 精度 0→6，可空性未变 |
| `goal.archived_at` | `datetime` / **0** / `YES` | `datetime` / **6** / `YES` | 精度 0→6，可空性未变 |
| `check_in.recorded_at` | `datetime` / **0** / `NO` | `datetime` / **6** / `NO` | 精度 0→6，可空性未变 |
| `nudge.triggered_at` | `datetime` / **0** / `NO` | `datetime` / **6** / `NO` | 精度 0→6，可空性未变 |

**显式声明：四个时间列精度 0 → 6 是本变更（`fix-datetime-day-rollover` T3）唯一预期的结构差异。** 除这四列的 `DATETIME_PRECISION` 之外，跑后快照与 T1 基线之间没有观察到任何其它结构差异。

### 2.5 索引

- T1 基线 `== indexes ==` 段 22 行；跑后 `== indexes (information_schema.STATISTICS) ==` 段 22 行。
- 折叠空白后 `Compare-Object` → **22 行完全一致**（`check_in` 的 `PRIMARY` + `idx_check_in_goal_date(goal_id, actual_date)`、`goal` 的 `PRIMARY`、`nudge` 的 `PRIMARY` + `idx_nudge_goal_triggered(goal_id, triggered_at)`、`user_settings` 的 `PRIMARY`，以及 `users` / `conversations` / `messages` / `documents` / `document_chunks` / `flyway_schema_history` 的既有索引全部未变）。
- 跑后快照另附 `SHOW INDEX FROM check_in` / `goal` / `nudge` / `user_settings` 四段原始输出，与上面 `information_schema.STATISTICS` 的读数互相印证。

## 3. 零残留核对

| 查询 | 跑后结果 | 判定 |
| --- | --- | --- |
| `SELECT * FROM goal WHERE user_id LIKE 'repo-test-user%'` | **0 行**（结果集为空） | 无残留 |
| `COUNT(*) FROM goal WHERE user_id LIKE 'repo-test-user%'` | `goal_repo_test_rows = 0` | 无残留 |
| `COUNT(*) FROM check_in` | `check_in_rows = 0` | 无任何测试遗留行 |
| `COUNT(*) FROM nudge` | `nudge_rows = 0` | 无任何测试遗留行 |
| `check_in` LEFT JOIN `goal`（列出全部行及其 goal 属主） | 结果集为空 | 无遗留 |
| `nudge` LEFT JOIN `goal`（列出全部行及其 goal 属主） | 结果集为空 | 无遗留 |
| `repo-test-user` 前缀在其它带用户标识的表里 | `goal.user_id=0` / `conversations.user_id=0` / `documents.user_id=0` / `users.id=0` / `users.email=0` | 无残留 |
| 其它表总行数 | `users=3` / `conversations=11` / `messages=31` / `documents=1` / `document_chunks=1` / `flyway_schema_history=3` | 与跑前快照完全相同 |
| `SELECT MAX(id) FROM goal` | `9006` | 与跑前、T1 一致（既有的 3 条业务行） |

**没有任何污染需要报告。**

## 4. 需要如实说明的两处读数口径事项（不是数据变化）

1. **`flyway_schema_history.installed_on` 出现在本次 datetime 列清单里，而 T1 基线没有这一行。** 本次查询是「全库所有 `DATA_TYPE IN ('datetime','timestamp')` 的列」，T1 基线那份清单是 9 行、不含它；T1 的索引清单里却**已经**包含 `flyway_schema_history` 的两条索引，说明该表在 T1 时已存在。因此这是**两次查询范围不同**造成的清单差异，不是列新增、也不是本变更造成的。该列精度为 0，不属于本变更的四个目标列。
2. **`information_schema.TABLES.AUTO_INCREMENT` 读数（`goal=9007` / `check_in=9008` / `nudge=10` / `user_settings=NULL`）跑前跑后相同，但它不能当作污染判据。** MySQL 8.0 的 `information_schema_stats_expiry` 默认 86400 秒，该读数是缓存值，回滚事务推进的自增计数器不会反映出来。真正可靠的判据是上面第 2、3 节的行数据 / 行数 / `MAX(id)`，这些全部一致。

## 5. 结论

- 行数据：与 T1 基线相比**逐字一致**（时间列仅补 `.000000`，已逐行写明不是内容变化）。
- 行数：仍为 `goal` 3 / `check_in` 0 / `nudge` 0 / `user_settings` 1。
- 四列精度：全为 6；**列精度 6 是本变更唯一预期的结构差异**。
- 零残留：`goal` 中 `user_id LIKE 'repo-test-user%'` 为 **0 行**；`check_in` / `nudge` 中无任何测试遗留行。
