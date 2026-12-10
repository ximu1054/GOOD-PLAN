# 偏离、缺口与自我纠正清单

用户指令要求回报"任何未按 tasks 执行的地方与原因"。以下 **5 处偏离 / 1 处缺口 / 3 次自我纠正**，全部如实列出，未做任何掩饰或事后合理化。

---

## 一、偏离（5 处）

### 偏离 1：造数用了第二个 `user_id`（`repo-test-user-other`）

| 项 | 内容 |
| --- | --- |
| 冲突双方 | tasks T2 用例 2 要求"**另一 `user_id`** 有一条更早的 active，断言不串味" ↔ 用户指令第 4 条硬性边界"造数**一律**用 `user_id = "repo-test-user"`" |
| 我的处置 | 在 `RepoTestFixtures` 中定义 `OTHER_USER_ID = "repo-test-user-other"`，仅 T2 用例 2 使用 |
| 理由 | 两条要求字面冲突，无法同时满足。用例 2 的**验证目标**就是"WHERE 里带了 `user_id`"，若两行同 `user_id` 则该用例失去意义（变成恒绿）。因此保留 tasks 的用例意图，取同前缀 `repo-test-user-` 使 T7 的残留核对能用 `LIKE 'repo-test-user%'` 一网打尽 |
| 风险 | 极低。两个 user 都是测试专属、库里原本都不存在；均在类级 `@Transactional` 内回滚。T7 终态实测 `goal_repo_test_user_prefix = 0`（含前缀匹配），**零残留已证** |
| 需控制方裁定 | 是否修订用户指令第 4 条的措辞为"造数一律用 `repo-test-user` 前缀的专属 user_id"，以消除字面冲突 |

### 偏离 2：补写了 tasks.md 未列的观测用例 6（`findByGoalIdAndActualDate`）

| 项 | 内容 |
| --- | --- |
| 冲突双方 | tasks T3 只列了 5 条用例，**完全没有** `findByGoalIdAndActualDate` 的用例 ↔ design §6 Scenario 7 要求"**7 个**自定义查询方法每个都有至少一条真库用例" |
| 我的处置 | 按 design §4.2 补写 `observation6_sameGoalAndDateTwoRows_behaviourOfFindByGoalIdAndActualDateIsRecorded`，因此 CheckInRepositoryTest 是 **6** 条而非 5 条 |
| 理由 | Scenario 7 是验收规格，tasks 是用例清单；两者不一致时若只按 tasks 写，Scenario 7 就有 1/7 的方法**零覆盖**。design §3 表格明确列了这个查询（"单行时能取到；同日两行时的真实行为需先观测再定契约"），§4.2 还给了观测方案 |
| 收获 | **正是这条补写的用例发现了缺陷 2**（`IncorrectResultSizeDataAccessException`，打卡主路径可 500）。若不补，Scenario 7 不达标且该缺陷继续潜伏 |
| 需控制方裁定 | tasks.md T3 是否补列用例 6（建议补，使 tasks 与 spec 一致） |

### 偏离 3：T4 第 3 条没有对 `user_settings(id=1)` 做写入

| 项 | 内容 |
| --- | --- |
| 冲突双方 | tasks T4 第 3 条"顺带断言 `user_settings(id=1)` 的 `nudge_enabled` **能写入并读回**" ↔ 用户指令第 4 条硬性边界"**禁止 UPDATE / DELETE 任何既有行**" |
| 我的处置 | `id=1` **只读**验证映射读向；可写性改用 `SELECT COALESCE(MAX(id),0)+1` 现算 id 后 **INSERT 一条自己的新行**验证，同样在事务内回滚 |
| 理由 | `user_settings` 是**单行表**，`id=1` 是 `data.sql` 用 `INSERT IGNORE` 种下的既有业务行。对它"写入"**只能是 UPDATE**，与硬性边界直接冲突；且 `INSERT IGNORE` 无法把被改的值恢复回来（行已存在，IGNORE 会跳过），一旦改脏就**不可自动修复** |
| 目的是否达成 | **达成**。tasks 括注的真实意图是"该列映射目前无任何测试经过"。实测已证明 `nudgeEnabled` ↔ `nudge_enabled` 双向映射成立：写入 `false` → 库内 `0` → JPA 读回 `false`；同时 `id=1` 读回 `true`。列名若漂移，`validate` 与这条用例都会红 |
| 额外加固 | 用例末尾反向断言 `id=1` 的值**未被改动**（`NudgeRepositoryTest.java:234-235`，`.as("既有行 id=1 未被本用例改动")`），把纪律变成红绿条件 |
| 需控制方裁定 | tasks.md T4 第 3 条措辞是否改为"验证 `user_settings.nudge_enabled` 列映射可读写（**不得 UPDATE 既有行**，可写性用自己 INSERT 的新行验证）" |

### 偏离 4：T5 手段 ①「外移一天」在 CheckIn 用例 1 上改成了「内移」

| 项 | 内容 |
| --- | --- |
| tasks 原文 | ① 把 `Between` 的起点/终点**各外移一天**，断言行集必须变 |
| 问题 | 外移窗口只有在**窗口外存在行**时才会改变结果集。而 tasks T3 用例 1 规定的 fixture 只有窗口内 4 行（三天 done + 一天 skipped），窗口外**一行都没有**；此时外移一天，结果集**不变，用例不会红** |
| 我的处置 | 把字面「外移」变异落在 **Nudge 用例 1**（该类 fixture 在窗口外两侧各有一行）：MUT-N1a 两端各外移一天 → 红；MUT-N1b **只外移终点**一天 → 红（`expected: 24L but was: 25L`，25 正是次日那行）。CheckIn 用例 1 改用**内移起点**（MUT-C1）→ 红（结果集少了起点日 `2026-03-10`） |
| 理由 | 内移同样属于 tasks 允许的"改传入的日期边界"，且对本用例**更有效**：它直接证明"含起点日"。若机械照字面外移，会得到一次"改不红"，而 tasks T5 验收明令"任何一条改不红，视为无效覆盖" |
| 净结果 | `BETWEEN` 的**起点含端点**（C1 内移）与**终点含端点**（N1b 外移）各有一次独立 RED 证据，覆盖面**优于**只做外移 |
| 详见 | `t5-falsification-report.md` §4 |

### 偏离 5：临时脚本目录 `tmp-repo-tests/` 曾存在于工作区

| 项 | 内容 |
| --- | --- |
| 说明 | T1/T5/T6/T7/T10 需要的快照、哈希、双环境跑测、日志审计脚本用 node `.cjs` 写成（用户指令：含中文字面量的临时脚本改用 node，因 PowerShell 5.1 会把 UTF-8 无 BOM 的 .ps1 按 ANSI 解码致中文乱码） |
| 处置 | 用户指令要求"临时脚本用完删掉"——已在收尾阶段**整目录删除**，并核对 `git status` 不含该目录 |
| 备份文件 | T5/T6 的 `.java` 备份也放在该目录，随目录一并删除（还原已用 SHA256 举证，备份不再需要） |

---

## 二、缺口（1 处，未覆盖且未用其它用例冒充）

### 缺口 1：`archived_at` 为 NULL 时 `OrderByArchivedAtDesc` 的排序落点

| 项 | 内容 |
| --- | --- |
| 出处 | proposal「What Changes」第 2 条列了这一项 |
| 为什么没覆盖 | ① tasks.md T2 的三条用例**未列**该项，而用户指令明确"验收标准以 tasks.md 原文为准"；② `GoalService.archive()` **总是同时**设置 `status` 与 `archived_at`，"archived 但 archived_at 为 NULL"在生产路径**不可达**；③ 按 YAGNI 不为不可达形状造数 |
| 现状 | **无覆盖**。MySQL 对 `ORDER BY col DESC` 中 NULL 的默认处理是"NULL 排最后"，但这属数据库通用行为、**不是本项目已确认的契约**，未经实测我不写成断言 |
| 建议 | 交控制方裁定：若认为该形状值得保护（例如未来允许"归档但无归档时间"的数据），应先在 spec 里定契约，再补用例；否则建议从 proposal 第 2 条中删去，避免留下"声称覆盖实际没有"的隐患 |

---

## 三、自我纠正（3 次，均为"读数陷阱"，非用户指出）

这三次都属同一类错误：**在没确认测量手段有效之前，就把一个看起来合理的读数当成事实**。全部由我自己发现并修正，修正过程留档。

### 纠正 1：T1 探针首轮的"时间往返一致"是**假读数**（JPA 一级缓存）

| 项 | 内容 |
| --- | --- |
| 症状 | run1 显示 `readBackJPA = 2026-12-10T14:46:51.130451400`，纳秒部分与写入值**完全相同** |
| 我的判断 | `created_at` 列是 `DATETIME(0)`，**不可能存纳秒**。读数带纳秒 → 说明 `findById` 命中的是 **JPA 一级缓存**里那个受管实例，根本没发 SQL 查库 |
| 修正 | 读回前加 `entityManager.flush(); entityManager.clear();`，并另用 `JdbcTemplate` 直读库内字面值作**对照**。run2/run3 的读数才可信（`written=…:35.572828200` → `dbLiteral=…:36` → `readBackJPA=…:36`，纳秒消失） |
| 连带影响 | 这条修正**直接决定了 T3 用例 5 与 T4 用例 2 的写法**——两个观测点的"JPA 读回值"都必须先 `em.clear()`，否则整个观测结论都会是假的 |
| 留档 | `evidence/t1-probe-report.md`（含 run1/run2/run3 三份日志与"为何跑三次"的说明） |

### 纠正 2：探针断言会 flaky（误以为 `DATETIME(0)` 是截断）

| 项 | 内容 |
| --- | --- |
| 症状 | 原写 `assertThat(readBack).isEqualTo(written.truncatedTo(SECONDS))` |
| 我的判断 | 本机实测 `CAST('2026-12-10 23:59:59.600000' AS DATETIME)` = `2026-12-11 00:00:00`，证明 MySQL 8.4.9 是**四舍五入不是截断**。写入值小数秒 `.5728` 会**进位到 +1 秒**，`truncatedTo` 的期望必然错 |
| 修正 | 改成 `Duration.between(written, readBack).abs()` ≤ 1 秒的容差断言。**这不是放宽断言**——1 秒容差正好对应 `DATETIME(0)` 的精度上限 |
| 连带收获 | 这个"舍入而非截断"的事实**正是缺陷 1 的根因**，纠正 2 顺带把缺陷 1 测了出来 |

> ⚠️ **订正（T11 代码审查后补记，2026-12-10）**：本行原先还接着一句
> "且 T3/T4 的观测用例对**具体字面值**做了精确断言（如 `2026-12-09 17:30:00`），精度并未丢失"
> ——**这句与代码不符，已删去**。逐条核对结果：
>
> | 被引用的读数 | 代码位置 | 实际处置 |
> | --- | --- | --- |
> | `dbRecordedAt`（`CAST(recorded_at AS CHAR)`） | 取值 `CheckInRepositoryTest.java:249-250` | **只在 `:265` 打印，从未 assert** |
> | `dbLiteral`（`CAST(triggered_at AS CHAR)`） | 取值 `NudgeRepositoryTest.java:156-157` | 只在 `:181` 被断言 `isNotBlank()`，**未断言字面值** |
> | `jdbcRead`（`triggered_at`） | 取值 `NudgeRepositoryTest.java:158-159` | **只在 `:171` 打印，从未 assert** |
> | `dbActualDate`（`CAST(actual_date AS CHAR)`） | `CheckInRepositoryTest.java:270` | **确实被精确断言**，但它是 **DATE** 列（无时区语义），**不是**被引用的那个 DATETIME 字面值 |
>
> 即：**时间类库内字面值中，被精确断言的只有 DATE 列那一个；两个 DATETIME 字面值均只打印不断言。**
> （另有一处非时间列的精确断言：`NudgeRepositoryTest.java:230` 把 `CAST(nudge_enabled AS CHAR)`
> 断言为 `"0"`，与 DATETIME 精度无关，不能用来支撑原句。）
>
> **为什么正确处置是订正文字、而不是补上精确断言**：这些 DATETIME 字面值**本就不该硬断言**。
> `2026-12-09 17:30:00` 这个值隐含"JVM 时区 = UTC+8"——它是 `今天 01:30` 经连接串
> `serverTimezone=UTC` 换算后的结果，硬写进断言就把用例绑死在本机时区上，换一台 UTC 或
> UTC+9 的机器立刻假红，与已归档能力 `backend-test-hermeticity`（结果只由代码决定）直接冲突。
> 若将来确需钉住该字面值，正确写法是用 `ZoneId.systemDefault()` **现算期望值**
> （例如 `today.atTime(1,30).atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)`），
> 而不是把某一台机器上读到的字符串抄进断言。
>
> **另需澄清"1 秒容差不算放宽"这个论证的落点**：那条容差断言位于 **T1 的临时探针类**
> （`RepoLayerProbeTest.java`），而探针按 tasks.md T1 验收要求**已在跑通后删除**，
> 仓库里已不存在该断言。所以"改成容差断言"这件事**在现存库代码里没有造成任何精度损失**
> ——不是因为另有精确断言兜底（原句的错误理由），而是因为那段代码根本不在仓库里。
> T1 探针的三次读数原文见 `t1-probe-report.md` 与 `t1-probe-run1/2/3.log`。

### 纠正 3：两处"零值/不变"读数**不具证明力**

| 处 | 症状 | 修正 |
| --- | --- | --- |
| **T10 日志安全审计** | 第一版脚本把日志按 UTF-8 解码后搜真钥匙，报"0 次"。但 11 份早期日志是 PowerShell `*>` 写的 **UTF-16LE**，按 UTF-8 解码是乱码——**密钥真在里面也搜不到**，0 次是假绿 | 改为对每份日志**同时按 UTF-8 与 UTF-16LE 解码各搜一次取最大值**，并做**阳性对照**：用必然存在的普通串 `Tests run:` 验证解码路径有效（11/11 份 UTF-16LE 日志均为"utf8 命中 0 / utf16le 命中 >0"）。**绝不对真钥匙做阳性写入。** 修正后 0 次才是可信阴性。见 `t10-log-security-audit.txt` 与 `t10-log-encoding-positive-control.txt` |
| **T7 快照的 `AUTO_INCREMENT`** | 前后快照该列**完全相同**（goal 9007 / check_in 9008 / nudge 10），看似"连自增计数器都没动"。但测试期间明明分配过 id 9015/9024/9030… | 用 `SET SESSION information_schema_stats_expiry = 0` 取**实时**值：goal **9126** / check_in **9104** / nudge **52** —— 计数器**确实前进了**。原因是 MySQL 8.0+ 的 `information_schema_stats_expiry` 默认 86400s，该列返回**缓存统计值**。故快照里这一列**不能当证据**；零残留的真正证据是显式 `COUNT(*)` 全为 0 + `MAX(id)` 仍是 9006/0/0 + 全字段逐字一致。见 `t7-no-pollution-report.md` §2/§5 |

**副产物（如实披露）**：实时 `AUTO_INCREMENT` 说明反复跑取数测试会**持续推进业务库的自增计数器**（回滚掉的 INSERT 也消耗自增值，InnoDB 不退回）。这**不是数据污染**（无任何行被增/改/删，Scenario 8 完全满足），但属应当知会的副作用：将来用户新建目标拿到的 id 会比"没跑过测试"时更大。本项目 id 是不透明主键，API 与前端都不对其连续性做假设，故无功能影响。若在意 id 观感，需另立方案（见 `findings-for-followup.md` / design §9 第 1 条）。

---

## 四、边界遵守自查（用户指令「边界重申」逐项）

| 禁止项 | 结果 | 证据 |
| --- | --- | --- |
| 只允许新增/修改 `backend/src/test/java/` 下文件 | ✅ 仅新增 4 个文件：`RepoTestFixtures.java`、`GoalRepositoryTest.java`、`CheckInRepositoryTest.java`、`NudgeRepositoryTest.java` | `git status --short` |
| T6 瞬时实体注解须立即还原并举证 | ✅ SHA256 逐字节相同 `E14824FC…FCD605C` | `t6-validate-report.md` §1② |
| 不改 `openspec/` 三份 md | ✅ 未改。`git status` 显示 `tasks.md` 为 `M`，但 `git diff` 证实全部是**控制方自己的 T5–T10 修订**（含 T8 的 `[x]`），与我读到的权威版本逐字一致 | `git diff -- openspec/.../tasks.md` |
| 不改 `AGENTS.md`、`.qoder/` | ✅ 未改。`.qoder/rules/backend.md` 的 `M` 是控制方 T8 所为（`1 file changed, 1 insertion(+), 1 deletion(-)`） | `git diff --stat` |
| 不改 `frontend/` | ✅ 未改（`git status` 无 frontend 条目）；只跑了 `npm test` / `npm run build` | `git status --short` |
| 不改 `pom.xml`、`application.yml`、`schema.sql`、`data.sql` | ✅ `git diff --exit-code` = 0；`src/main` + `pom.xml` 68 文件 TREE_SHA256 前后相同 | `t6-validate-report.md` §3、`t10-regression-report.md` §4.3 |
| 禁止任何 git 提交操作 | ✅ 全程只跑只读 git 命令（`status` / `diff`），**零 commit、零 add、零 checkout** | 会话命令记录 |
| 禁止为变绿而删除/放宽/跳过断言 | ✅ `@Disabled`/`@Ignore`/`assumeTrue`/`@EnabledIf` 抽查 **0 处**；12 条用例 13 次变异全部按预期变红；唯一的容差断言（纠正 2）有明确的精度依据，**且它位于已删除的 T1 探针类中，现存库代码里不存在该容差断言**（见纠正 2 的订正框） | `t7-no-pollution-report.md` §3.5、`t5-falsification-report.md` §6 |
| T1 探针跑通后删除 | ✅ `RepoLayerProbeTest.java` 已删，`git status` 中不存在（仅 `target/surefire-reports/` 留有陈旧报告，已在 T10 §3.2 结案说明） | `git status --short`、`t10-regression-report.md` §3.2 |
| 临时脚本用完删掉 | ✅ `tmp-repo-tests/` 已整目录删除 | `git status --short` |
| 只写证据文件到变更目录 | ✅ `evidence/` 下全部为新增文件，三份 md 未被触碰 | `git status --short` |
