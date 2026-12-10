# T8 业务库快照比对（跑前 / 跑后 / T1 基线）

## 快照清单与读数

五张快照由**同一个脚本**（`.canvas-tmp/uniq-t8-snapshot.ps1`）读**同一份 SQL**（`.canvas-tmp/uniq-t1-snapshot.sql`）生成，内容口径逐字相同（8 个 section：查重 / 行数 / 四张表全字段 / 列定义 / 实时索引清单）。密码经 `MYSQL_PWD` 环境变量传入、`stderr` 丢弃，**快照内不含任何命令行回显**。

| 文件 | 时点 | SHA256 | 字节 |
| --- | --- | --- | --- |
| `db-snapshot-00-before.txt` | T1 改前（ALTER 之前） | `1AE6BF30E037EB4E6C40E200EE176ADBCDEE36F0913F1A5BCDF2656C327D8899` | 7672 |
| `db-snapshot-01-after-ddl.txt` | T3 ALTER 之后 | `43935F4B35B6A1D08DB5EE629BB499877EAB4581AE0BD597507EC3E75F02D6EB` | 7672 |
| `db-snapshot-02-pre-fulltest.txt` | T8 两跑之前 | `43935F4B35B6A1D08DB5EE629BB499877EAB4581AE0BD597507EC3E75F02D6EB` | 7672 |
| `db-snapshot-03-after-fulltest.txt` | T8 两跑之后（732 条用例跑完） | `43935F4B35B6A1D08DB5EE629BB499877EAB4581AE0BD597507EC3E75F02D6EB` | 7672 |
| `db-snapshot-04-after-genapi.txt` | 起后端 + `gen:api` 之后 | `43935F4B35B6A1D08DB5EE629BB499877EAB4581AE0BD597507EC3E75F02D6EB` | 7672 |

## 结论一：全量回归对业务库零可观测变化

`01` / `02` / `03` / `04` 四张快照 **SHA256 逐字相同**（`43935F4B…2D6EB`，各 7672 B、100 行）。

- `02` → `03`：两跑共 **732 条**用例（366 × 2）对业务库**零可观测变化**。
- `03` → `04`：起后端（`mvn spring-boot:run`，`ddl-auto: none`）+ 跑 `npm run gen:api` 同样**零可观测变化**。
- `01` 与 `02/03/04` 相同：T3 落地的结构形态在整轮回归中**未被任何测试改动**。

## 结论二：与 T1 基线的唯一差异是索引（本变更唯一预期的结构差异）

`Compare-Object db-snapshot-00-before.txt db-snapshot-03-after-fulltest.txt` → **diff 恰 4 行，全部是 `check_in` 的索引**：

```
=> | check_in | uk_check_in_goal_date  | goal_id     | 1 | 0 |   （新增，唯一）
=> | check_in | uk_check_in_goal_date  | actual_date | 2 | 0 |   （新增，唯一）
<= | check_in | idx_check_in_goal_date | goal_id     | 1 | 1 |   （删除，原普通索引）
<= | check_in | idx_check_in_goal_date | actual_date | 2 | 1 |   （删除，原普通索引）
```

**这是本变更唯一预期的结构差异**（T3 把普通索引换成唯一索引）。除这 4 行外，四张表的行数据、列定义、行数**逐字一致**。

## 跑后实时读数（取自 `db-snapshot-03-after-fulltest.txt`）

- **查重段（`T1-1`）**：**无任何数据行**——`GROUP BY goal_id, actual_date HAVING COUNT(*) > 1` 返回空，与 T1 基线一致。
- **行数（`T1-2`）**：`goal` 3 / `check_in` **0** / `nudge` 0 / `user_settings` 1，与 T1 基线逐字一致。
- **索引清单（`T1-8`，实时读数）**：`check_in` = `PRIMARY (id) NON_UNIQUE=0` + `uk_check_in_goal_date (goal_id, actual_date) NON_UNIQUE=0`；`nudge` = `idx_nudge_goal_triggered` + `PRIMARY`；`goal` / `user_settings` 仅 `PRIMARY`。旧 `idx_check_in_goal_date` **已不存在**。

## 测试造数零残留

```sql
SELECT 'goal_repo_test', COUNT(*) FROM goal WHERE user_id LIKE 'repo-test-user%'
UNION ALL SELECT 'check_in_all', COUNT(*) FROM check_in
UNION ALL SELECT 'nudge_all', COUNT(*) FROM nudge
UNION ALL SELECT 'user_settings_all', COUNT(*) FROM user_settings;
```

| tbl | n |
| --- | --- |
| goal_repo_test | **0** |
| check_in_all | **0** |
| nudge_all | **0** |
| user_settings_all | 1（业务行，非测试造数） |

## RAG 向量文件未被触碰（无出网、无配额消耗的旁证）

`backend/data/` 四个文件的 mtime 在两跑 + 起后端前后**均为 2026-12-09**（`assistant-case-store.json` 12:58:05 / `assistant-vector-store.json` 14:05:00），未被重建或改写。

## 一处读数口径更正

`user_settings` 表**没有 `user_id` 列**（只有 `id` + `nudge_enabled`，单用户定位），因此残留检查对它只能做全表计数，不能按 `repo-test-user%` 过滤。首次写的 SQL 因 `Unknown column 'user_id'` 报错（exit=1），已改为全表计数后重跑（exit=0）。这不影响结论：该表始终 1 行，且两跑前后逐字相同。

## 一处读数口径说明（`T1-7` 的 `COLUMN_KEY` 读的是缓存）

`uniq-t1-snapshot.sql` 里 `SET SESSION information_schema_stats_expiry = 0;` 位于 **`T1-7`（列定义）之后、`T1-8`（索引清单）之前**。因此 `T1-7` 段的 `information_schema.COLUMNS.COLUMN_KEY` 读的是 MySQL 的**默认缓存统计信息**，而 `T1-8` 段才是实时读数。

可观察到的后果：ALTER 之后的四张快照（`01` / `02` / `03` / `04`）里，`T1-7` 段的 `check_in.goal_id` 仍显示 `COLUMN_KEY = MUL`，而同一张快照的 `T1-8` 段已显示 `uk_check_in_goal_date … NON_UNIQUE = 0`。**同一张快照内两段看起来自相矛盾**，原因就是前者读缓存、后者读实时。

**结论不受影响**：约束是否生效由三条独立证据共同钉住——① `T1-8` 实时索引读数（`NON_UNIQUE = 0`、旧 `idx_check_in_goal_date` 已不存在）；② `t3-alter-exec.log` 的 ALTER 后实时读数；③ 三次运行时唯一冲突日志（`t2-red.log` / `t6-green.log` 的 `Duplicate entry … for key 'check_in.uk_check_in_goal_date'`）。`T1-7` 段除 `COLUMN_KEY` 外的列（类型、`DATETIME_PRECISION`、`IS_NULLABLE`）不依赖统计信息缓存，与 T1 基线逐字一致。

**处置**：按变更三 S6 的口径**不改写原始快照**（原始执行输出不应被事后编辑），改为在本文件说明读数口径。
