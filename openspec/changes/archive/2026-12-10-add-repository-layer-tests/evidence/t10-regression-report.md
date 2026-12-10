# T10 全量回归报告（双环境 + 前端）

结论先行：**四处输出全部全绿**。后端双环境各 `Tests run: 359, Failures: 0, Errors: 0, Skipped: 0` / `BUILD SUCCESS`（基线 347 → **359**，正好 +12）；前端 `npm test` 24 文件 / 285 tests 全绿，`npm run build`（含 `tsc`）通过；Spring 上下文 **6 → 7，新增正好 1 个**，满足 design §2.3 的 ≤1；两份 mvn 日志首行均为 `PROBE` 探针，**真钥匙在 15 份日志中出现总次数 = 0**。

---

## 1. 后端全量：带真钥匙（`evidence/t10-mvn-full-with-keys.log`）

命令（在子进程中前置 Maven bin 到 PATH 并设 `JAVA_HOME`，工作目录 `backend`）：

```
mvn -B test
```

日志首两行原文：

```
PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False
# mode=with-keys elapsed=20.5s exit=0
```

汇总行原文：

```
[INFO] Tests run: 359, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  19.642 s
```

- `exit=0`，`BUILD SUCCESS`
- 墙上时钟 20.5s（含 JVM/Maven 启动），Maven 自报 19.642s
- `Tomcat started on port` 出现 **7** 次

三个取数测试类的行原文：

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.629 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.054 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.062 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
```

## 2. 后端全量：子进程临时清钥匙（`evidence/t10-mvn-full-no-keys.log`）

同一命令，但由 `run-full.cjs` 在**子进程环境副本**里 `delete env.DASHSCOPE_API_KEY / BOCHA_API_KEY / AMAP_API_KEY`。**父 shell 与系统环境变量未被永久改动**（用户明令"不要永久删除"）——跑完后 `DASHSCOPE_API_KEY` 仍在环境中，§5 的审计脚本能读到它（`真钥匙个数 = 1`）即为反证。

日志首两行原文：

```
PROBE DASHSCOPE=False BOCHA=False AMAP=False
# mode=no-keys elapsed=19.9s exit=0
```

汇总行原文：

```
[INFO] Tests run: 359, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  19.034 s
```

- `exit=0`，`BUILD SUCCESS`，`Tomcat started on port` **7** 次
- 三个取数类同样全绿（`6 / 3 / 3`）

**两次结果完全一致**（同为 359 绿、同为 7 个上下文、耗时相差 0.6s 属正常抖动）→ 全量测试**不依赖任何真实厂商密钥**，即已归档能力 `backend-test-hermeticity` 的口径在本变更后依然成立。

---

## 3. 用例总数与上下文数核对

### 3.1 用例总数：347 → 359（+12）

| 项 | 数量 |
| --- | --- |
| 前置变更 `fix-backend-test-env-coupling` 归档后的基线 | 347 |
| 本变更新增（`GoalRepositoryTest` 3 + `CheckInRepositoryTest` 6 + `NudgeRepositoryTest` 3） | **+12** |
| 实测总数 | **359** ✅ |

tasks T10 要求"用例总数 = 347 + 本变更新增条数"，**逐字吻合**。

### 3.2 surefire 报告数与 359 的表面矛盾（已结案）

`target/surefire-reports/` 下有 **43** 个 `.txt`，逐类累加 `Tests run` 得 **361**，比全量汇总的 359 多 2。核实结果：

```
surefire .txt 报告总数=43
逐类累加: Tests run=361 Failures=0 Errors=0 Skipped=0
陈旧报告（源文件已删除）: com.kuajing.backend.RepoLayerProbeTest.txt (Tests run=2)
剔除陈旧后: 测试类数=42 Tests run=359
```

根因：`RepoLayerProbeTest` 是 **T1 的临时探针**，tasks T1 验收要求"探针文件已删除"，源文件确已删除（`git status` 中不存在该文件），但它在 `target/surefire-reports/` 留下的报告是**构建产物残留**，surefire 不会清理已删除类的旧报告。

剔除后：**42 个测试类 / 359 条用例**，与全量汇总行逐字一致。且 `42 = 基线 39 + 新增 3`，测试类数也吻合。

> `target/` 是构建输出目录，不纳入版本控制。任何一次 `mvn clean test` 都会让该陈旧报告消失。**359 是唯一权威数字**，43/361 含陈旧产物，不得用于对外声称。

### 3.3 上下文数：6 → 7（新增 1）

以日志中 `Tomcat started on port` 出现次数计数（与基线同一量法）：基线 6 次，两次全量均为 **7** 次 → **新增正好 1 个**，满足 design §2.3 的"新增 ≤ 1 个上下文"。

**归因证据**（按日志行号定位，非推测）：

```
TOMCAT@69      ← 既有上下文 1
TOMCAT@115     ← 既有上下文 2
TOMCAT@240     ← 既有上下文 3
TOMCAT@289     ← 既有上下文 4
TOMCAT@335     ← 既有上下文 5
RUN @404  com.kuajing.backend.checkin.CheckInRepositoryTest
TOMCAT@442     ← ★ 新增的第 7 个上下文，落在 CheckInRepositoryTest 区间内
RUN @477  com.kuajing.backend.goal.GoalRepositoryTest      （442 与 477 之间无 Tomcat 启动）
RUN @523  com.kuajing.backend.nudge.NudgeRepositoryTest    （477 与 523 之间无 Tomcat 启动）
TOMCAT@727     ← 既有上下文 6
```

第 7 个上下文由**第一个跑的取数类** `CheckInRepositoryTest` 启动，`GoalRepositoryTest` 与 `NudgeRepositoryTest` **复用了它**（两类之间没有任何 Tomcat 启动）。这正是 design §2.3 的预期结果，成因是三个类的注解与属性**逐字相同**且都没有 `@MockitoBean`，因此 Spring 测试上下文缓存键一致：

```java
@NoVendorKeysSpringBootTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")
@Transactional
```

旁证：`GoalRepositoryTest` / `NudgeRepositoryTest` 的 `Time elapsed` 只有 `0.054s` / `0.062s`，是纯用例执行时间，**不含任何上下文启动成本**。

### 3.4 耗时变化

| | Maven `Total time` | 墙上时钟 |
| --- | --- | --- |
| with-keys | 19.642 s | 20.5 s |
| no-keys | 19.034 s | 19.9 s |

新增 1 个上下文 + 12 条真库用例，整体耗时**无明显劣化**，未触发 tasks T10 的"回到 T1 把属性对齐某个既有类以复用缓存"这一退路。

---

## 4. 前端（tasks T10 第 3 条）

### 4.1 `npm test`（`evidence/t10-frontend-npm-test.log`）

```
Test Files  24 passed (24)
     Tests  285 passed (285)
  Duration  4.91s
```

`TEST_EXIT=0`。24 个测试文件全绿，无 skip、无 fail。

### 4.2 `npm run build`（`evidence/t10-frontend-npm-build.log`）

`package.json` 中 `build` 脚本为 **`tsc && vite build`**，因此这一步同时完成了**类型校验**与**构建**：

```
dist/assets/index-DKZZ1ytp.css    47.30 kB │ gzip: 17.69 kB
dist/assets/index-DYha8Swv.js    220.06 kB │ gzip: 69.87 kB
✓ built in 1.18s
```

`BUILD_EXIT=0`。`tsc` 无任何输出即无类型错误。

### 4.3 `npm run gen:api` 未跑——依据与举证

tasks T10 原文：

> `npm run gen:api` **本轮不跑**：后端 `src/main` 零改动已用哈希快照举证，接口与 DTO 不可能变，类型生成物因此无需重生成（若哈希举证不成立，则必须补跑并要求产物零 diff）。

哈希举证**成立**：

```
files=68 TREE_SHA256=f9550ea1b03bbf5dd3784512ea408e1509b50d63b064f8c36bc643bdd460d0a7
```

`backend/src/main` 全树 + `pom.xml` 共 68 个文件的 SHA256 清单，基线（`src-main-sha256-00-baseline.txt`）与终态（`src-main-sha256-99-final.txt`）**TREE_SHA256 完全相同**。交叉验证：

```
$ git diff --exit-code -- backend/src/main/resources/application.yml backend/src/main/resources/schema.sql backend/src/main/resources/data.sql backend/pom.xml
exit=0
$ git diff --stat -- backend/src/main backend/pom.xml backend/src/main/resources
（输出为空）
```

因此 OpenAPI 文档与 DTO 不可能变化，`src/lib/api-schema.d.ts` 无需重生成。**该豁免条件成立，未走"必须补跑"的分支。**

---

## 5. 日志安全自查（tasks T10 第 2 条 + 用户"绝不记密钥值"要求）

审计输出：`evidence/t10-log-security-audit.txt`；编码有效性对照：`evidence/t10-log-encoding-positive-control.txt`

### 5.1 PROBE 首行

| 日志 | 首行原文 | 首行以 `PROBE` 开头 |
| --- | --- | --- |
| `t10-mvn-full-with-keys.log` | `PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False` | ✅ YES |
| `t10-mvn-full-no-keys.log` | `PROBE DASHSCOPE=False BOCHA=False AMAP=False` | ✅ YES |

探针**只记有无与长度**（`True(len=35)` / `False`），不记任何密钥值。

### 5.2 密钥泄漏自查：15 份日志，真钥匙出现 **0** 次

```
环境变量中长度>=8 的真钥匙个数 = 1
真钥匙名称 = DASHSCOPE_API_KEY
...
日志总数=15（其中 UTF-16LE=11，UTF-8=4）
全部日志真钥匙出现总次数（双解码取最大）= 0  ✅ 无泄漏
```

### 5.3 一处审计方法的自我纠正（必须说明，否则 0 次是假绿）

**第一版审计脚本有缺陷**：它把每份日志按 UTF-8 解码后搜索真钥匙。但早期 11 份日志是 PowerShell `*>` 重定向写的 **UTF-16LE**，按 UTF-8 解码得到的是乱码——**即使密钥真的泄漏在里面也搜不到**。也就是说第一版报告的"0 次"不具备证明力。

修正后的脚本对每份日志**同时按 UTF-8 与 UTF-16LE 解码各搜一次，取最大值**，并做一次**阳性对照**：用必然存在于 mvn 日志中的普通串 `Tests run:` 验证解码路径是否有效（**绝不对真钥匙做阳性写入**）。对照结果：

```
t1-probe-run1.log          UTF-16LE utf8命中=  0 utf16le命中=  2  utf8分支漏检/utf16分支命中 → 双解码必要且有效 ✅
...（11 份 UTF-16LE 日志全部同此形态）
t10-mvn-full-no-keys.log   UTF-8    utf8命中= 43 utf16le命中=  0  utf8分支命中 ✅
t10-mvn-full-with-keys.log UTF-8    utf8命中= 43 utf16le命中=  0  utf8分支命中 ✅

UTF-16LE 日志数=11，其中「utf8漏检+utf16命中」得证数=11
结论：双解码搜索对全部 UTF-16LE 日志均被证明有效；主审计中「真钥匙出现次数=0」是可信的阴性结果，而非解码错位导致的假绿。 ✅
```

**11/11 份 UTF-16LE 日志都证明了"UTF-8 分支确实漏检、UTF-16 分支确实命中"**，因此"真钥匙 0 次"是有效阴性结果。
（两份前端日志 `Tests run:` 命中 0 属预期——它们是 vitest/vite 输出，本就不含 mvn 汇总行。）

这与 T1 探针"JPA 一级缓存假读数"、T7"`information_schema` 缓存假读数"是同一类教训：**在拿一个阴性/零值当证据之前，必须先证明测量手段有能力测出阳性。**

---

## 6. T10 验收对照

| tasks T10 验收项 | 结果 |
| --- | --- |
| `mvn test` 全绿，用例总数 = 347 + 新增条数 | ✅ 359 = 347 + 12 |
| 记录新增 Spring 上下文数量 | ✅ 6 → 7，新增 **1**（≤1，归因见 §3.3） |
| 记录总耗时变化 | ✅ 19.642s / 19.034s，无明显劣化 |
| 跑两次全量：带真钥匙 + 子进程临时清钥匙 | ✅ 两份日志，均 359 绿 |
| 两份日志首行各带一行 `PROBE`（只记有无与长度） | ✅ 见 §5.1 |
| 绝不记密钥值 | ✅ 15 份日志真钥匙出现 0 次（经编码有效性对照验证，§5.3） |
| 前端 `npm test` + `npm run build` 全绿 | ✅ 285 tests / `tsc` + vite 均 exit 0 |
| `npm run gen:api` 本轮不跑（以 `src/main` 哈希举证为前提） | ✅ 哈希举证成立（TREE_SHA256 前后相同），豁免条件满足 |
| 四次输出留档 | ✅ `t10-mvn-full-with-keys.log`、`t10-mvn-full-no-keys.log`、`t10-frontend-npm-test.log`、`t10-frontend-npm-build.log` |
| 若上下文数或耗时明显超预期 → 回 T1 对齐属性 | — 未触发（新增正好 1，耗时正常） |

---

## 7. T11 加固后的全量重跑（2026-12-10，本节为当前权威读数）

> ⚠️ **本节存在的理由**：T11 代码审查的两项代码加固完成后重跑了双环境全量，
> **两份 mvn 日志已被覆盖重写**。因此 §1–§6 里引用的日志字节数、`Total time`、
> 逐类耗时、以及 §5.2 的“日志总数=15”均为**覆盖前的读数**；它们是 T10 当时的事实，不回改。
> **覆盖后的读数以本节为准。**

### 7.1 本轮代码改动（只改测试侧）

| 加固 | 内容 |
| --- | --- |
| A | `CheckInRepositoryTest.observation6_…` 方法 javadoc 补 11 行「断言性质声明」（声明它刻画的是“无 `(goal_id, actual_date)` 唯一约束”的现状，加约束的那次变更必须同步下线或改写它）。**零断言 / 零方法名 / 零逻辑改动** |
| B | 三处 `@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=validate")` 字串重复（DRY 第三次）提炼为 `RepoTestFixtures.DDL_VALIDATE` 常量，三处改为引用它 |

### 7.2 双环境全量重跑结果

命令：`mvn -o test`（工作目录 `backend`，`JAVA_HOME` = JDK 21.0.13，Maven 3.10.2）；
清钥匙跑在**子进程**里完成，父 shell 与系统环境变量未被永久改动
（反证：跑完后 §7.4 的审计脚本仍读到 `DASHSCOPE_API_KEY`，真钥匙个数 = 1）。

| 项 | with-keys | no-keys |
| --- | --- | --- |
| 日志首行 | `PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False` ✅ | `PROBE DASHSCOPE=False BOCHA=False AMAP=False` ✅ |
| 汇总行 | `[INFO] Tests run: 359, Failures: 0, Errors: 0, Skipped: 0` | 同左 |
| 结果 | `[INFO] BUILD SUCCESS`（mvn 退出码 0） | `[INFO] BUILD SUCCESS`（mvn 退出码 0） |
| `Tomcat started on port` | **7 次** | **7 次** |
| 测试类数（`-- in` 行） | 42 | 42 |
| `[ERROR]` 行数 | 0 | 0 |
| `Total time` | 16.178 s | 16.039 s |
| 日志字节数 | 97642（覆盖前 97557） | 97312（覆盖前 97550） |

三个取数类的逐类行（两份日志一致，仅耗时微差）：

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.388 s -- in com.kuajing.backend.checkin.CheckInRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.035 s -- in com.kuajing.backend.goal.GoalRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.034 s -- in com.kuajing.backend.nudge.NudgeRepositoryTest
```

**格式差异（如实记）**：旧 runner 在日志第二行多写了一行 `# mode=… elapsed=… exit=…` 元信息，
本轮 runner 未写，第二行直接是 `[INFO] Scanning for projects...`。tasks T10 只要求“**首行**各带一行
`PROBE` 探针（只记密钥有无与长度）”，该要求仍满足；退出码改在本报告里记录（两份均 0）。

### 7.3 `Tomcat started on port` = 7 是加固 B 的判据，不是副产物

上下文缓存被拆分时**测试也会全绿**，所以“359 绿”证明不了加固 B 无害；唯一能证伪的量是
全上下文启动数。实测仍为 **7**（与加固前相同）→ `DDL_VALIDATE` 常量解析出的属性值逐字不变，
`MergedContextConfiguration` 缓存键未变，上下文未被拆分。

补做的直接证据：单跑三个取数类（`evidence/t11-hardening-3classes.log`）
`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，`Tomcat started on port` = **1 次**
→ 三类确实共享同一个上下文，而不是“各自一个但总数碰巧也是 7”。

### 7.4 “只有预期文件被改”的双重举证

**① 哈希：`backend/src/main` 全树 + `pom.xml`（68 文件）TREE_SHA256 加固前后相同**

```
files=68 TREE_SHA256=f9550ea1b03bbf5dd3784512ea408e1509b50d63b064f8c36bc643bdd460d0a7
```

与 `src-main-sha256-00-baseline.txt` / `-99-final.txt` 记录的同一值逐字相同（口径已复现验证：
按 hex 排序的 `<sha256>  <relpath>` 行拼接后取 SHA256）。

**② git：受保护且从未被改的路径 diff 为空**

```
$ git diff --exit-code -- backend/src/main backend/pom.xml frontend openspec/changes/add-repository-layer-tests/specs
exit=0（无任何输出）
```

`application.yml` / `schema.sql` / `data.sql` 均在 `backend/src/main/resources` 下，已被上句覆盖；
另单独跑一次包含三者的 `git diff --exit-code` 同样为 0。

**③ 本轮实际改动的 4 个测试文件（SHA256 加固前 → 加固后）**

| 文件 | 加固前 | 加固后 |
| --- | --- | --- |
| `RepoTestFixtures.java` | `97C46EEE…A46EC` | `D8064E59…2EB4A` |
| `goal/GoalRepositoryTest.java` | `D55789C0…4FD29B` | `8233480E…903CAA` |
| `checkin/CheckInRepositoryTest.java` | `D5925B81…85E3AD` | `0816E40E…D56821` |
| `nudge/NudgeRepositoryTest.java` | `810C9330…A19BE4` | `95C6CE89…C149F4` |

加固前的三个测试类哈希与 `t5-falsification-report.md` §5.1 表格逐字相同，
证明本轮开工前文件确实处于“还原后”状态。

**④ 本轮碰过的证据文件（按 mtime 客观界定，均 ≥ 16:32）**

| 文件 | 动作 |
| --- | --- |
| `t10-mvn-full-with-keys.log`、`t10-mvn-full-no-keys.log` | 覆盖重写 |
| `t11-hardening-3classes.log`、`db-snapshot-04-post-hardening.txt`、`t11-log-security-audit.txt` | 新增 |
| `deviations-and-gaps.md`（订正 1）、`t5-falsification-report.md`（订正 2 + 3）、`t7-no-pollution-report.md`（追加 §7）、本文件（追加 §7）、`INDEX.md`（补新增文件索引） | 修改 |

`findings-for-followup.md` 及其余全部证据文件 mtime 均 ≤ 16:22，**本轮未触碰**。
`git status --porcelain` 与本轮开工前逐条相同（同样 5 个 `M` + 6 个 `??`）；
那 5 个 `M`（`.qoder/rules/backend.md`、`AGENTS.md`、proposal / design / tasks）是**控制方 T8/T9/T11 阻塞项所为**，
本轮未动——它们的 mtime 均 ≤ 16:26:31，早于本轮首次编辑。

### 7.5 密钥自查（覆盖后重做，口径更严）

审计输出：`evidence/t11-log-security-audit.txt`（覆盖 evidence 目录全部 34 份 `.log/.txt/.md`）。

```
被检查的真钥匙个数 = 1（DASHSCOPE_API_KEY，len=35，值不打印）
内存内阳性对照（不落盘）: 合成串命中=1 / 期望=1 ✅ 搜索函数对真钥匙值有效
文件总数=34 | 无法验证（阳性对照 0 命中）=0
全部文件真钥匙出现总次数（双解码取最大）= 0  ✅ 无泄漏
```

相对 §5.3 的两点改进：

1. **阳性对照改用“连续 ≥4 个 ASCII 字母的词个数”**，而不是单一候选串。原因：单字节对照串（如 `#`）
   在把 UTF-16LE 误读成 UTF-8 时**仍会命中**（`g\0o\0` 里的单字符不受影响），会得出错误的编码判定
   ——本轮实测中 `t6-red-validate.log` 就是这样被误判为 UTF-8 的，改用词计数后正确识别为 UTF-16LE
   （词数 13904 vs 0，NUL utf8=211678）。
2. **新增内存内阳性对照**：把真钥匙拼进一个临时字符串验证 `countOf` 对它确实能命中（**绝不落盘**），
   确保“0 次”不是搜索函数本身无效造成的假绿。

两份覆盖后的 mvn 日志首行仍为 `PROBE`（只记有无与长度）且真钥匙 0 命中；
本轮新增的 `t11-hardening-3classes.log` 同样 0 命中。

### 7.6 业务库零污染

见 `t7-no-pollution-report.md` §7：`goal` 仍 3 行（id 1 / 9005 / 9006）且全字段区块与基线
**字节级相同**（SHA256 `22e64834…4c1b52`），`check_in` / `nudge` 各 0 行，`user_settings` 仅 id=1，
`repo-test-user%` 前缀 0 行，孤儿行 0 / 0。自增计数器继续前进（属 §已备案的非污染副作用）。

### 7.7 本节结论

加固 A / B 后：**双环境全量各 359/0/0 + `BUILD SUCCESS`，`Tomcat started on port` 仍为 7（未拆分），
`src/main` 零改动（哈希 + git 双重举证），业务库零污染，真钥匙 0 泄漏。**
§6 的 T10 验收对照在本轮重跑后仍全部成立。
