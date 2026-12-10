# `t3-alter-exec.log` 的补注（说明这份日志为什么薄）

> T10 代码审查建议项 S6 的处置。**不重跑、不改写原日志**——原始执行输出保持原样，本文件只解释它为什么读不出 SQL。

## 原日志里有什么

`evidence/t3-alter-exec.log` 全文 10 行，内容是 `mysql.exe` 的 stderr 噪声：

```
mysql.exe : mysql: [Warning] Using a password on the command line interface can be insecure.
...
+    + FullyQualifiedErrorId : NativeCommandError
```

PowerShell 把 mysql 写到 stderr 的「Using a password on the command line interface can be insecure」警告当成 `NativeCommandError` 抬了出来。**命令本身执行成功（exit=0）**，这一点由紧随其后的 `db-snapshot-01-after-ddl.txt` 证实。

## 为什么没有 SQL 回显

执行时是用管道把语句喂给 mysql 客户端、未开 `-v`，所以客户端不回显语句与结果。因此这份日志**只能证明「命令跑过、没报错」**，证明不了「跑的是哪三条语句、约束有没有重述」。

## 证据在哪

| 要证明的事 | 去哪看 |
| --- | --- |
| **语句原文**（含 `MODIFY COLUMN` 必须重述的 `NOT NULL` / 可空约束） | 本变更 `design.md` §3.2 |
| **四列精度已生效** | `evidence/db-snapshot-01-after-ddl.txt`：`DATETIME_PRECISION = 6` × 4 |
| **约束被正确重述、没被写漏** | 同上：`IS_NULLABLE` 依次为 `check_in.recorded_at NO` / `goal.archived_at YES` / `goal.created_at NO` / `nudge.triggered_at NO`，与 `schema.sql` 的 `NOT NULL` / 可空**逐列一致** |
| **存量行逐字保留** | 同上：3 条目标的时间值逐字保留并补 `.000000` |
| **行数未变** | 同上：`goal` 3 / `check_in` 0 / `nudge` 0 / `user_settings` 1 |
| **索引未受影响** | 同上：索引清单与 `db-snapshot-00-before.txt` 一致 |

## 结论

`design.md` §3.2 强调的「`MODIFY COLUMN` 必须重述约束，写漏会把列改成可空」这一风险，**由 `db-snapshot-01-after-ddl.txt` 的 `IS_NULLABLE` 读数实证排除**，不依赖这份薄日志。日志薄不影响结论成立。
