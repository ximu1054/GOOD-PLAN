# 证据索引：add-repository-layer-tests（T1–T7 + T10 + T11 加固）

执行日期 2026-12-10。**本目录只含证据文件；`proposal.md` / `design.md` / `tasks.md` 三份文件未被本次执行触碰**（`git diff` 对 proposal/design 无输出；tasks.md 的 `M` 是控制方自己的 T5–T10 修订）。

## 一句话结论

后端双环境全量各 **359 绿**（基线 347 + 新增 12）、前端 **285 绿** + `tsc && vite build` 通过、Spring 上下文 **6 → 7（新增正好 1）**、业务数据**零污染**、`src/main` 树哈希**前后逐字相同**、15 份日志**真钥匙出现 0 次**（经编码有效性对照验证）。发现 **2 个真实缺陷**（未修，已回报）+ **1 个可疑点已排除**。

> ⚠️ **T11 加固后重跑过，部分读数以新章节为准**：两项代码加固（见下表）完成后，
> `t10-mvn-full-with-keys.log` 与 `t10-mvn-full-no-keys.log` 被**覆盖重写**，并重跑了双环境全量。
> 因此 `t10-regression-report.md` §1–§6 里的日志字节数 / `Total time` / 逐类耗时 / “日志总数=15”
> 均为覆盖前的读数（T10 当时的事实，不回改）。**当前权威读数见 `t10-regression-report.md` §7
> 与 `t7-no-pollution-report.md` §7**；密钥自查重做后覆盖 34 份文件（`t11-log-security-audit.txt`），
> 真钥匙仍 **0** 命中。加固后复验结果不变：359/0/0 ×2、`BUILD SUCCESS` ×2、`Tomcat started on port` 仍为 **7**、业务库零污染。

## 先读这三份

| 文件 | 内容 |
| --- | --- |
| **`findings-for-followup.md`** | 2 个确认缺陷 + 1 个已排除可疑点，含实测原文、用户可见后果、候选修法与优先级。**交控制方另立变更。** |
| **`deviations-and-gaps.md`** | 5 处偏离、1 处缺口、3 次自我纠正，以及「边界重申」逐项自查表。**需要控制方裁定的 3 处 tasks.md 措辞都在这。** |
| **`t10-regression-report.md`** | 双环境全量、前端、上下文计数归因、`gen:api` 豁免依据、日志安全自查（含编码假绿的修正）。 |

## 按任务分

| 任务 | 报告 | 原始日志 / 数据 |
| --- | --- | --- |
| T1 探针 | `t1-probe-report.md`（含"为何跑了三次"与假读数纠正） | `t1-probe-run1.log`、`run2.log`、`run3.log` |
| T2–T4 三类用例 | `t2-t4-scenario-coverage.md`（Scenario 7 覆盖映射 7/7 + 两个观测点结论） | `t2-t4-first-run.log`（`OBS-*` 段是全部观测原文） |
| T5 证伪 | `t5-falsification-report.md`（13 次变异清单 + RED 原文 + 还原哈希） | `t5-red-goal.log`、`t5-red-checkin.log`、`t5-red-nudge-a.log`、`t5-red-nudge-b.log`、`t5-green-after-restore.log` |
| T6 映射校验 | `t6-validate-report.md`（Scenario 10 + `validate` 能力边界） | `t6-red-validate.log`、`t6-green-after-restore.log` |
| T7 零污染 | `t7-no-pollution-report.md`（Scenario 8 + `AUTO_INCREMENT` 缓存陷阱；**§7 = T11 加固后的复跑**） | `db-snapshot-00-baseline.txt`、`-01-t7-before.txt`、`-02-t7-after.txt`、`-03-final-residue-check.txt`、**`-04-post-hardening.txt`** |
| T10 全量回归 | `t10-regression-report.md`（**§7 = T11 加固后的重跑，当前权威读数**） | `t10-mvn-full-with-keys.log`、`t10-mvn-full-no-keys.log`（**两份已被加固后重跑覆盖**）、`t10-frontend-npm-test.log`、`t10-frontend-npm-build.log`、`t10-log-security-audit.txt`、`t10-log-encoding-positive-control.txt` |
| **T11 加固** | 加固 A / B 的内容与判据见 `t10-regression-report.md` §7.1 / §7.3；三处证据文档订正见 `deviations-and-gaps.md` 纠正 2 下的 ⚠️ 订正框、`t5-falsification-report.md` §2 / §3 的 ⚠️ 订正框 | **`t11-hardening-3classes.log`**（三类单跑 12 绿 + `Tomcat started on port` = **1**）、**`t11-log-security-audit.txt`**（34 份文件，真钥匙 0 命中，含内存内阳性对照）、**`db-snapshot-04-post-hardening.txt`** |
| 零业务代码改动 | 见 `t6-validate-report.md` §1② / `t10-regression-report.md` §4.3 | `src-main-sha256-00-baseline.txt`、`src-main-sha256-99-final.txt`（同一 `TREE_SHA256=f9550ea1…d0a7`，68 文件） |

## 交付的代码（4 个新文件，均在 `backend/src/test/java/com/kuajing/backend/`）

| 文件 | 用例数 | 说明 |
| --- | --- | --- |
| `RepoTestFixtures.java` | — | 共用造数工厂（DRY：第 3 次同形造数出现时按 design §8 提炼）。**T11 加固 B 新增 `DDL_VALIDATE` 常量**，作为三处 `@TestPropertySource` 属性字串的单一来源 |
| `goal/GoalRepositoryTest.java` | 3 | 主目标与归档列表口径 |
| `checkin/CheckInRepositoryTest.java` | 6 | 完成率/热力图取数地基（含观测用例 5、6）。**T11 加固 A 给 observation6 补了 11 行「断言性质声明」 javadoc**（现 `:290-300`），声明它刻画的是“无 `(goal_id, actual_date)` 唯一约束”的现状 |
| `nudge/NudgeRepositoryTest.java` | 3 | 提醒去重窗口（含观测用例 2）+ `user_settings.nudge_enabled` 列映射 |

三类注解逐字相同（加固 B 后均引用 `RepoTestFixtures.DDL_VALIDATE`）、无 `@MockitoBean`，故共享同一个 Spring 上下文（实测新增 1 个；三类单跑时 `Tomcat started on port` = 1）。

> ⚠️ **加固 A 造成 `CheckInRepositoryTest.java` 内部行号偏移**（333 → 343 行）：`:249-250 / :265 / :270 / :274-276` 均在插入点之前，**未变**；
> `:303` → **`:314`**（MUT-C6 那条 `assertThat(bothRows)…hasSize(1)`）、`:305` → **`:316`**。
> 早期报告（`t5-falsification-report.md` §3、`t7-no-pollution-report.md` §3.2 / §4）里的旧行号是当时的事实，不回改；
> 订正说明已分别写在那两份文件里。

## 未做（按指令不在本次范围）

T8（控制方已完成）、T9 文档同步、T12 归档。T11 代码审查由控制方完成（结论“修完再看”，两个阻塞项——规格增量文件缺失、“时区已排除”过度推广——已由控制方自行处理），**本轮只执行了审查剩下的代码侧加固 2 项 + 证据文档订正 3 项 + 重跑验证**。tasks.md 的勾选与证据栏回填由控制方处理——**本次执行未勾选任何复选框**。
