# T5 证伪报告（Scenario 9：用例能证伪）

> 原则：**用例不能红就不算覆盖**。每条用例都做了"故意改坏 → 必须变红 → 还原 → 绿"，
> 改坏**只发生在测试侧**（改期望值 / 改传入日期边界 / 调换造数），`src/main` 全程零改动（哈希为证，见 §5）。

日志：`evidence/t5-red-goal.log`、`t5-red-checkin.log`、`t5-red-nudge-a.log`、`t5-red-nudge-b.log`、`t5-green-after-restore.log`

---

## 1. GoalRepositoryTest：3 处变异 → `Tests run: 3, Failures: 3`

RED 汇总行原文：

```
[ERROR] Tests run: 3, Failures: 3, Errors: 0, Skipped: 0, Time elapsed: 3.877 s <<< FAILURE! -- in com.kuajing.backend.goal.GoalRepositoryTest
```

| 编号 | 变异点（测试侧） | tasks T5 手段 | RED 断言差异原文 |
| --- | --- | --- | --- |
| MUT-G1 | `findFirstByCreatedAtAsc_picksEarliestCreatedActiveAndIgnoresArchived`：把期望从"创建**最早**那条 active"换成"创建**最晚**那条 active"（断言里换成另一行的 id，`as()` 标签同步改为 `MUT-G1 取创建最晚那条 active`） | **②** 最早创建换最晚 | `GoalRepositoryTest.findFirstByCreatedAtAsc_picksEarliestCreatedActiveAndIgnoresArchived:74 [MUT-G1 取创建最晚那条 active]`<br>`expected: 9030L`<br>`but was: 9031L` |
| MUT-G2 | `findFirstByCreatedAtAsc_doesNotLeakAcrossUserIds`：把期望取到的行换成**另一个 `user_id`** 那条更早的 active | 改期望值（隔离方向） | `GoalRepositoryTest.findFirstByCreatedAtAsc_doesNotLeakAcrossUserIds:99 [只看到自己的行]`<br>`expected: 9037L`<br>`but was: 9036L` |
| MUT-G3 | `findByArchivedAtDesc_returnsArchivedOnlyInDescendingOrder`：把期望的归档**倒序换成正序** | **④** 归档倒序换正序 | `GoalRepositoryTest.findByArchivedAtDesc_returnsArchivedOnlyInDescendingOrder:129 [按 archived_at 倒序（晚归档的在前）]`<br>`Expecting actual:`<br>`["archived-later", "archived-earlier"]`<br>`to contain exactly (and in same order):`<br>`- element at index 0: expected "archived-earlier" but was "archived-later"`<br>`- element at index 1: expected "archived-later" but was "archived-earlier"` |

**读法**：MUT-G1/G2 的 `but was` 恰好是"另一条候选行"的 id——说明查询确实返回了正确的行，是**期望被改错**才红，不是断言写松了。MUT-G3 直接把顺序钉死。

---

## 2. CheckInRepositoryTest：6 处变异 → `Tests run: 6, Failures: 6`

RED 汇总行原文：

```
[ERROR] Tests run: 6, Failures: 6, Errors: 0, Skipped: 0, Time elapsed: 4.264 s <<< FAILURE! -- in com.kuajing.backend.checkin.CheckInRepositoryTest
```

| 编号 | 变异点（测试侧） | tasks T5 手段 | RED 断言差异原文 |
| --- | --- | --- | --- |
| MUT-C1 | `betweenAndStatus_includesBothEndpointsAndExcludesSkipped`：把传入窗口的**起点日内移**（`BASE` → `BASE+1`），终点不动 | **①** 改传入日期边界（内移，理由见 §4） | `:109 [含起点日 2026-03-10 也含终点日 2026-03-13，且不含 skipped 那天]`<br>`Expecting actual:`<br>`[2026-03-12, 2026-03-13]`<br>`to contain exactly in any order:`（少了起点日 `2026-03-10`） |
| MUT-C2 | `queriesAreIsolatedByGoalId`：把 A 目标查询传入的 `goalId` 改成 B 目标的 id | 改传入参数（隔离方向） | `:142 [A 目标只看到自己那一行]`<br>`Expected size: 1 but was: 2 in:`<br>`[CheckIn@484313a6, CheckIn@442612a6]` |
| MUT-C3 | `findByDateAndStatus_matchesOnlyThatDateAndThatStatus`：把期望状态从 `done` 换成 `skipped` | **③** done 换 skipped | `:175 [指定日期的指定状态能取到]`<br>`Expecting Optional to contain a value but it was empty.` |
| MUT-C4 | `findFirstByActualDateDesc_sortsByActualDateNotById`：把期望从"**日期最近**那条"换成"**id 最大**那条" | 改期望值（钉排序键） | `:213 [MUT-C4 取 id 最大那条]`<br>`expected: 9025L`<br>`but was: 9024L` |
| MUT-C5 | `observation5_todayCheckInAtLocalEarlyMorning_isNotJudgedAsBackfill`：把造数的 `actual_date` 从"今天"改成"今天 −1"（日期边界变异），`recorded_at` 仍为今天 01:30 | **①** 改传入日期边界 | `:270 [DATE 列无时区语义，库内字面值就是传入的日期]`<br>`expected: "2026-12-10"`<br>`but was: "2026-12-09"`<br>**且观测行打出 `OBS-T3-5| baseline-1.4 backfill = true`** |
| MUT-C6 | `observation6_sameGoalAndDateTwoRows_...`：把第二行的状态改成与第一行相同（调换造数），使"两行确实存在"的前置事实不成立 | 调换造数 | `:303 [done 那一行确实落库]`<br>`Expected size: 1 but was: 0 in:`<br>`[]` |

**MUT-C5 是本条最有价值的一次证伪**：它证明观测用例 5 **不是恒绿桩**——只要 `actual_date` 与 `recorded_at` 的日期关系一变，`backfill` 判定立刻从 `false` 翻成 `true` 并被打印出来。也就是说"当天凌晨打卡没有被判成补签"这个结论是**真的测出来的**，而不是断言写得永远不会红。

> ⚠️ **读法订正（T11 代码审查后补记）：MUT-C5 的证据链是间接的，`:274` 没有过独立 RED。**
>
> 上表引的 RED 失败行是 `:270`（`assertThat(dbActualDate)` 那条，`expected: "2026-12-10" but was: "2026-12-09"`），
> 而本段用 MUT-C5 论证的是 `:274-276` 的 `assertThat(judgedAsBackfill).isFalse()` 不是恒绿桩。
> AssertJ 是**顺序断言、第一条失败即中止**，所以那次 RED **根本没有执行到 `:274`**。
>
> 结论仍然成立，但依据是**同一次运行打出的观测行**而不是断言本身：
> `t5-red-checkin.log` 里除了 `:270` 的失败，还打出了
> `OBS-T3-5| baseline-1.4 backfill = true`（基线为 `false`）——
> 因为 `System.out.println` 在 `:262-268`，位置**在第一条断言之前**，所以即使断言提前中止，
> 这个布尔已经翻转并被完整记录。它证明 `judgedAsBackfill` 这个变量**确实随造数变化**，
> 因此 `:274` 不可能是恒绿桩。
>
> 请后来人注意差别：这是"同一变异下观测量翻转"的**间接**证据，
> **不是** `:274` 行自己报过一次 RED。若需要 `:274` 的直接 RED，得单独做一次
> 只影响 `judgedAsBackfill` 而不影响 `dbActualDate` 的变异（本轮未做，如实登记）。

**MUT-C6** 同理证明观测用例 6 的前置断言有效：若两行没有真的落库，用例会红，不会拿一个假的"THREW"结论蒙混。

> ⚠️ **行号订正（T11 加固后补记）**：上表 MUT-C6 引的 `:303` 已偏移到 **`:314`**。
> 原因是 **T11 加固 A** 给 `observation6` 的方法 javadoc 补了 11 行「断言性质声明」（现位于 `:290-300`），
> 把该方法体整体下推了 11 行。T5 当时记录的 `:303` 对当时的文件是准确的，详见 §3 开头的行号读法订正。

---

## 3. NudgeRepositoryTest：3 + 1 处变异

> ⚠️ **行号读法订正（T11 代码审查后补记）：本节的 `:127 / :190 / :233` 是变异后文件的行号，不是当前文件的。**
>
> 三次变异都是往测试文件里**加了说明性注释行**（标注 `MUT-N1a` / `MUT-N2` / `MUT-N3`），
> 所以 surefire 报出的行号比还原后的文件**各大了 1–2 行**。
> 还原后（即当前仓库里的）`NudgeRepositoryTest.java` 对应断言实际在：
>
> | 本节写的行号（变异后） | 当前文件里的实际行号（还原后） | 断言 |
> | --- | --- | --- |
> | `:127` | **`:126`** | `.isEqualTo(sameDay1200BiggestIdOfDay.getId())` |
> | `:190` | **`:188`** | `.isEmpty()`（现有窗口 MISS） |
> | `:233` | **`:231`** | `assertThat(readBack).…isFalse()` |
>
> 按 `:127` 去当前文件核对会读到**另一条断言**（`:127` 是 `assertThat(found.get().getTriggeredAt())`），
> 容易误判成"证据与代码对不上 / 造假"。实际只是变异添加了注释导致的行号偏移。
>
> **Goal 与 CheckIn 的 9 处行号：逐条复核后是「8 处精确对上 + 1 处因 T11 加固而偏移」。**
>
> - §1 的 `:74`（`as("取创建最早那条 active")`）、`:99`（`as("只看到自己的行")`）、
>   `:129`（`containsExactly("archived-later", "archived-earlier")`）——**全部对上**。
> - §2 的 `:109`、`:142`、`:175`、`:213`、`:270` ——**全部对上**。
> - §2 的 **`:303`（MUT-C6）已不再对上**：那条
>   `assertThat(bothRows).as("done 那一行确实落库").hasSize(1)` 现在在 **`:314`**。
>   原因是 **T11 加固 A** 给 `observation6` 的方法 javadoc 补了 11 行「断言性质声明」（现 `:290-300`），
>   把它整体下推了 11 行——**不是变异造成的，也不是证据与代码对不上**；
>   T5 当时记录的 `:303` 对当时的文件是准确的。
>
> 那 8 处之所以不受影响：它们全在 `:290` 之前，且那几次变异改的是断言内部的期望值 / `as()` 标签，
> 没有增减行数。

### 3.1 nudge-a：3 处变异 → `Tests run: 3, Failures: 3`

```
[ERROR] Tests run: 3, Failures: 3, Errors: 0, Skipped: 0, Time elapsed: 4.094 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR] Tests run: 3, Failures: 3, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

| 编号 | 变异点（测试侧） | tasks T5 手段 | RED 断言差异原文 |
| --- | --- | --- | --- |
| MUT-N1a | `findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow`：把 `Between` 的**起点与终点各外移一天** | **①** 起止各外移一天（字面执行） | `:127 [取同日 id 最大那条（OrderByIdDesc），不是同日 triggered_at 最晚那条]`<br>`expected: 18L`<br>`but was: 20L`（取到了窗口外 id 更大的行） |
| MUT-N2 | `observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow`：把窗口终点从 `23:59:59` 改成能覆盖到次日零点的值 | 改传入日期边界 | `:190 [实测：现有窗口 [今天 00:00:00, 今天 23:59:59] 查不到这条提醒]`<br>`Expecting an empty Optional but was containing value: com.kuajing.backend.nudge.Nudge@2b284acc` |
| MUT-N3 | `userSettingsNudgeEnabled_columnMappingReadsAndWrites`：把期望读回值从 `false` 改成 `true` | 改期望值 | `:233 [MUT-N3 nudge_enabled 写入 false 后读回]`<br>`Expecting value to be true but was false` |

**MUT-N2 的意义**：观测用例 2 断言的是"现有窗口 **MISS**"。这个断言天生容易被怀疑成"反正查不到，怎么写都绿"。把窗口一改就变红（Optional 里出现了值），证明 **MISS 是真实测量结果**，而不是断言方向写反导致的假绿。这正是 tasks T11 审查重点 ②（观测类用例是否被偷偷写成固化现状）所需的反证。

### 3.2 nudge-b：单独外移终点 → `Tests run: 3, Failures: 1`

MUT-N1a 同时动了起点和终点，无法区分是哪一端在起作用，因此补做一次**只外移终点一天**的独立变异：

```
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 4.060 s <<< FAILURE! -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[ERROR]   NudgeRepositoryTest.findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow:127 [取同日 id 最大那条（OrderByIdDesc），不是同日 triggered_at 最晚那条]
        expected: 24L
        but was: 25L
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0
[ERROR] BUILD FAILURE
```

`but was: 25L` 正是造在**次日**的那条 nudge 的 id。**BETWEEN 的终点边界被单独钉死**：终点外移一天，次日的行就会被误取进来。

> 这次变异只有 1 条用例红（另两条未被触碰），也反证了变异是**精准局部**的，不是"把整个类改崩所以全红"。

---

## 4. 一处对 tasks T5 手段 ① 的执行偏离（如实说明）

tasks T5 ① 的字面要求是"把 `Between` 的起点/终点**各外移一天**，断言行集必须变"。

- 在 **Nudge 用例 1** 上按字面执行（MUT-N1a），并额外补做只外移终点的 MUT-N1b → 两次都红。该类 fixture 在窗口**外两侧各有一行**，所以外移会改变结果集。
- 在 **CheckIn 用例 1** 上改用**内移**边界（MUT-C1）。原因：tasks T3 用例 1 规定的 fixture 只有窗口内 4 行（三天 done + 一天 skipped），窗口外**没有任何行**；此时把窗口外移一天，结果集**不会变**，用例不会红——那是变异手段与该 fixture 形状不匹配，不是断言写松。内移起点会让起点日那行掉出结果集，**更直接地证明"含起点日"**，且同样属于 tasks 允许的"改传入的日期边界"。

两处变异合起来，`BETWEEN` 的**起点含端点**（C1 内移）与**终点含端点**（N1b 外移）各有一次独立的 RED 证据。

---

## 5. 还原举证

### 5.1 测试文件逐字节还原（SHA256）

变异前备份 → 变异 → 还原后重新计算哈希，三者逐字一致：

| 文件 | 备份 / 还原后 SHA256（相同） |
| --- | --- |
| `goal/GoalRepositoryTest.java` | `D55789C09139479F48197726F37FBBE7C1B453E7764279ADA572C8FDE34FD29B` |
| `checkin/CheckInRepositoryTest.java` | `D5925B8164F2DF26421F940D200D20009D1AFD55B7E34DBCF06B2AD8AE85E3AD` |
| `nudge/NudgeRepositoryTest.java` | `810C9330626B5540CB37E9808E812AEDE8460D280488D4F5D856E1BDC2A19BE4` |

（本文件写入前再次复核，当前工作区哈希与上表一致。）

### 5.2 还原后重跑为绿

`evidence/t5-green-after-restore.log`：

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.176 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.066 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.064 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

注意 `GoalRepositoryTest` 与 `NudgeRepositoryTest` 的耗时是 `0.066s` / `0.064s`——**远低于** `CheckInRepositoryTest` 的 `4.176s`，说明这两个类**复用了已缓存的 Spring 上下文**，只有第一个跑的类付了启动成本。这与 design §2.3 的"新增 ≤ 1 个上下文"预期一致，全量实测见 `t10-regression-report.md`。

### 5.3 `src/main` 在 T5 全程零改动

```
files=68 TREE_SHA256=f9550ea1b03bbf5dd3784512ea408e1509b50d63b064f8c36bc643bdd460d0a7
```

对 `backend/src/main` 全树 + `pom.xml` 的 68 个文件做 SHA256 清单，与 T1 之前的基线（`evidence/src-main-sha256-00-baseline.txt`）**逐字相同**；终态复核见 `evidence/src-main-sha256-99-final.txt`（同一 TREE_SHA256）。
另：`git diff --stat -- backend/src/main backend/pom.xml backend/src/main/resources` 输出为空。

---

## 6. 变异清单汇总

| 类 | 变异数 | RED 结果 | tasks T5 手段覆盖 |
| --- | --- | --- | --- |
| `GoalRepositoryTest` | 3 | `Failures: 3` | ②（G1）④（G3）+ 改期望值（G2） |
| `CheckInRepositoryTest` | 6 | `Failures: 6` | ①内移（C1）③（C3）+ 改参数/期望/造数（C2、C4、C5、C6） |
| `NudgeRepositoryTest` | 3 | `Failures: 3` | ①外移（N1a）+ 改边界（N2）+ 改期望值（N3） |
| `NudgeRepositoryTest`（补） | 1 | `Failures: 1` | ①只外移终点（N1b） |
| **合计** | **13** | 全部按预期变红 | ①②③④ 四种手段**全部覆盖** |

**12 条用例，13 次变异，无一条改不红。** 未删除、未放宽、未跳过任何断言，未使用 `@Disabled` / `@Ignore`。
