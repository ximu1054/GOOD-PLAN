# Tasks: fix-backend-test-env-coupling

排序原则：先验证机制可用（T1），再逐类铺开（T2–T3），再双环境回归（T4），最后把关与归档（T5–T8）。每条附验收标准；除 T1 的机制探针外，全部**不新增实现代码**，故 TDD 的对象是测试套件自身——RED 证据来自今天已有的 4 条红。

## T1 建统一注解，并拿今天已红的那个类先验证

- [x] 新增 `backend/src/test/java/com/kuajing/backend/NoVendorKeysSpringBootTest.java`：组合注解，内部声明 `@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {...})`，属性为 design 第 3 节列出的**四件**（`DASHSCOPE_API_KEY=` / `spring.ai.dashscope.api-key=not-configured-placeholder` / `BOCHA_API_KEY=` / `AMAP_API_KEY=`）——**漏掉第二件会让上下文根本起不来**（`AssistantApiTest.java:40-46` 已实测踩过）。
- [x] 只把它先用在 `assistant/PlanIntentOfferApiTest` 上（该类今天是红的），跑该类。
- 验收：**断言一字未改**的前提下该类转绿；且 `planPhraseStreamsOfferWithPlanOfferEndFrame` 回来的是"看起来你想定个计划，要我帮你做一份吗？"而不是本机目标文案。若组合注解在 Boot 3.5 的 TestContext 下不生效（属性未被合并），或上下文因缺占位钥匙而起不来，**停手**，按 design 第 3 节候选 B 的退路把结论写回本条并回报，不得擅自改成"每类内联四行"继续往下做。
- 证据栏（已执行，2026-12-10）：
  - RED：`Tests run: 5, Failures: 1` — `expected: "看起来你想定个计划，要我帮你做一份吗？" but was: "每天喝一口水：吃完早饭之后，只做「拿起水杯喝一口」这一小步。"`（日志 `t1-red-before-annotation.log`）。
  - GREEN：`Tests run: 5, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（`t1-green-after-annotation.log`）。断言一字未改。
  - **组合注解在 Boot 3.5 TestContext 下确实生效**（递归属性合并成立），无需走候选 B 的退路；占位钥匙那件也确实必需。

## T2 RagConfigTest 三条无钥匙用例显式置空

- [x] 给 `beansAbsentWhenDashScopeKeyIsNotSet`、`caseBeansAbsentWhenDashScopeKeyIsNotSet`、`experienceBeansAbsentWhenDashScopeKeyIsNotSet` 三条用例的 `runner.run(...)` 前加上空值属性（该类三条"有钥匙"用例已有非空属性，不动）。注：按 T7 审查建议 1，最终只钉 `DASHSCOPE_API_KEY=` 一把——该 runner 不加载 `application.yml`，`BOCHA_API_KEY` / `AMAP_API_KEY` 的映射都写在 yml 里，在本 runner 内无人读取（YAGNI：不留无人读取的配置项），判据与注释见 proposal What Changes 第 2 条。
- [x] 跑 `RagConfigTest` 全类。
- 验收：`Tests run: 8, Failures: 0`；三条无钥匙用例与三条有钥匙用例**同时**成立（证明属性覆盖真的生效，而不是把两边都关掉了）；`caseVectorFileDefaultsToDataDir`、`bochaKeyComesFromEnvironmentOnly` 两条读 `application.yml` 的用例不受影响。
- 证据栏（已执行）：RED `Tests run: 8, Failures: 3`（`beansAbsent…` 报 `Expecting empty but was: {"caseVectorStore"=…, "vectorStore"=…}`，日志 `t2-red-before.log`）→ GREEN `Tests run: 8, Failures: 0, Errors: 0` + `BUILD SUCCESS`（`t2-green-after.log`）。8 条同时成立 = 有钥匙与无钥匙两套断言并存，证明属性覆盖生效而非两边都关掉。

## T3 先拿一条断言把漏洞钉住，再把 5 个类改用统一注解

- [x] 第一步（RED）：先在 `ApiDocsTest` 加**一条**断言——该全量上下文里 `KnowledgeBaseService`、`CaseLibraryService`、`PlanDraftGenerator`、`PlanIntentClassifier`、`ExperienceReplyGenerator` 五个 bean 均不存在；**不动任何注解**，跑一次。本机环境有真钥匙，该断言必须红——这就是“测试被环境翻转”的直接证据，也是本变更要消灭的东西。全仓库只在这一处验“门控确实关掉”，不给每个类各抄一份。
- [x] 第二步（GREEN）：把 `ApiDocsTest`、`PlanDraftApiTest`、`PlanProposalApiTest`、`AssistantApiTest`、`ReviewApiTest` 五个类的 `@SpringBootTest(...)` 换成 `@NoVendorKeysSpringBootTest`（`AssistantApiTest` 是把已有的内联四行换成注解，行为不变），重跑至绿。
  - `ReviewApiTest` 是执行阶段补上的：提案初稿把全上下文类数错为 8 个，实际 9 个，该类被归进了“不加载上下文”那一档（见 design 第 2 节行“全上下文类共 9 个”与文末修订记录）。它的 6 条周报断言与密钥分支无关，但同样会把 11 个 RAG bean 建起来。
- [x] 逐类跑，五个类全绿。
- 验收：第一步有真实 RED 输出（不是推测）；第二步后该断言转绿；`AssistantApiTest` 的 11 条既有断言与 `ReviewApiTest` 的 6 条既有断言全部保留且仍绿（内联换成统一注解属**行为等价交换**，不是重写用例）；两个"有钥匙"类与 `WeatherApiTest` 的注解**未被改动**。
- 证据栏（已执行）：
  - 第一步 RED：`Tests run: 2, Failures: 1` — `[RagConfig 门控应关闭，KnowledgeBaseService 不应装配] Expecting empty but was: ["knowledgeBaseService"]`（`t3-red-new-assertion.log`），此时未动任何注解。
  - 第二步 GREEN：`Tests run: 27, Failures: 0, Errors: 0` + `BUILD SUCCESS`（ApiDocs 2 / Assistant 11 / PlanDraft 4 / PlanIntentOffer 5 / PlanProposal 5，`t3-green-after-annotation.log`）。
  - 补钉 `ReviewApiTest`：先临时探针双向验证（注解态绿 `Tests run: 7, Failures: 0`；仅把注解换回裸 `@SpringBootTest` 则红 `Expecting empty but was: ["knowledgeBaseService"]`）→ 删探针后清洁复跑 `Tests run: 6, Failures: 0`（`t3-reviewapitest-green.log`）；探针零残留（`getBeanNamesForType` 在该文件内 0 命中）。
  - 未改动证明：`PlanIntentOfferRagApiTest` / `PlanRagDegradationApiTest` / `WeatherApiTest` 三处注解原文已在回报中贴出并核为未动（它们不在 `t5-sha-*` 的变动行里）。

## T4 双环境全量回归

- [x] 在**保留真密钥**的 shell（本机 `DASHSCOPE_API_KEY` 长度 35，原样不清理）跑 `mvn test`，日志存本变更目录。
- [x] 在**清掉三把钥匙**的子进程 shell 再跑一次全量，日志同样存本变更目录（跑完已确认父进程与 Machine 级环境变量长度仍为 35，未被永久修改）。
- 验收：两次都是 `Failures: 0, Errors: 0` 且 `Tests run` 总数相同（仍为 347：T3 是在既有用例里加一条断言，不新增用例）；两次执行都**没有**对环境变量做过临时清理动作以外的手工准备（第二次是刻意验证用的独立 shell，不写进任何脚本；全仓扫 `*.ps1/*.cmd/*.bat/*.sh` 中的 `Remove-Item Env` / `del Env:` → 0 命中）；后端零业务代码改动，因此 `frontend/src/lib/api-schema.d.ts` 无需重生成，以 `git status` 改动清单只含测试目录 + 文档为证。
- 证据栏（已执行；此为 T7 审查后带环境探针的**终版重跑**，早期无探针的两份日志已被覆盖）：
  - `t4-run-with-real-key.log`：**首行** `PROBE DASHSCOPE=True(len=35) BOCHA=False AMAP=False`；`[INFO] Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `[INFO] BUILD SUCCESS`，`Total time: 19.598 s`。
  - `t4-run-no-key.log`：**首行** `PROBE DASHSCOPE=False(len=0) BOCHA=False AMAP=False`；同汇总行 + `BUILD SUCCESS`，`Total time: 18.958 s`。跑完实测父进程与 Machine 级 `DASHSCOPE_API_KEY` 长度仍为 35（环境未被永久改）。
  - 探针行是本变更证据链的关键：因为本变更的目标就是让两种环境输出**一致**，不带探针的两份日志除了时间戳无法区分（T7 审查 BLOCKER-3）。探针**只打有无与长度、不打值**；已校验四份日志中真钥匙出现次数均为 **0**（密钥入档是红线）。
  - 两跑均 39 个测试类、分项计数逐类一致（`Compare-Object` 无差异）；全上下文启动数由补钉前的 7 降为 **6**（`Tomcat started on port` 计数，两跑相同）——`ReviewApiTest` 与 `AssistantApiTest` 的 mock 集合与属性完全相同，合并为同一缓存上下文，该类 surefire 耗时由 0.457s 降至约 0.07s。
  - 两份日志已统一用 `Tee-Object` 写出（同一 cmdlet、同一编码）；早期两跑编码不一致的问题已消除。
  - 清钥匙用的是子进程 `-EncodedCommand` 一次性内联命令，**仓库内无任何执行 `del Env:` / `Remove-Item Env:` 的脚本文件**（全仓 38 个 `*.ps1/*.cmd/*.bat/*.sh` 扫描 0 命中）。
  - ⚠️ 证据等级限制（如实记）：本轮日志是**覆盖写入**，上一轮日志已不存在，因此"39 类分项与上一轮逐行相同"无法用逐行 diff 证；实际比对口径是：tasks 里记录过的每个分项数（ApiDocs 2 / Assistant 11 / PlanDraft 4 / PlanIntentOffer 5 / PlanProposal 5 / ReviewApi 6 / RagConfig 8）与本轮逐个吻合，聚合量（347 / 39 类 / Tomcat 6）与上一轮记录一致。下次如需强证据，先备份旧日志再覆盖。

## T5 断言强度审查（禁止"改断言过关"）

- [x] 逐条审查 8 个涉及文件（7 个改动的测试类 + 1 个新增注解）：确认没有任何既有断言被删除、放宽、替换或跳过；`@Disabled` / `@Tag("exclude")` 等屏蔽手段零出现。
- 验收：diff 里只出现「注解替换 + T3 一条新增断言 + T2 的属性补齐 + 1 个新增注解文件」四类改动；用例总数不减。
- 证据栏（已执行，含一项强度限制如实记）：
  - **本轮（补钉 `ReviewApiTest`）用 SHA256 全量快照**：改前改后各对 `backend/src/test` 下 41 个 java 文件取哈希（`t5-sha-before.txt` / `t5-sha-after.txt`），`Compare-Object` 只有两行且是同一文件的新旧哈希 → **本轮 40 个文件字节级零改动**。
  - `git diff` 可见部分：`ApiDocsTest.java` 与 `ReviewApiTest.java` 共 4 处（import + 注解替换 + 一段新增断言），删除行仅 import 与注解，不含任何断言；`ApiDocsTest` 断言数 11 → 12（+1）。
  - 屏蔽手段全仓扫（`@Disabled|@Ignore|@Tag("exclude")|Assumptions.assume|disabled=`）→ **0 命中**；用例总数 347 前后不变。
  - ⚠️ **强度限制（不得当作已用 diff 证过）**：`backend/src/test` 下 41 个文件里只有 18 个入版库，`assistant/` 与 `weather/` 整个目录（含本变更改过的 5 个类）**未跟踪**，`git diff` 对它们恒为空——空 diff 在这里表示"未跟踪"而不是"未改动"。因此上一轮那 5 个类的"断言未放宽"只有 SHA 快照覆盖不到的历史窗口（当时基线文件被覆盖），现存证据是 `t1/t2/t3` 的 RED→GREEN 日志链 + 人工阅读。T7 已按三重口径补做人工复核（见 T7 证据栏）。
  - ⚠️ **快照时间错位（如实记）**：`t5-assertion-audit.txt`（10:28:25）早于本变更文档与测试文件那次整体重写（10:53:00–10:53:01），且其 [1] 段成文于补钉 `ReviewApiTest` 之前、[6]/[7] 段把它误称为"唯一被 git 跟踪的改动测试文件"。T7 已按同口径复算当前值，与该审计**逐项一致**（12/2、46/11、20/4、16/5、20/5、22/8），结论不受影响；`t5-sha-before/after.txt`（11:00 / 11:16）覆盖的是 10:53 之后的状态，可靠。

## T6 文档同步

- [x] `AGENTS.md`「本地运行」段把"跑测试前需清空密钥环境变量"这类隐含要求改掉，写明：测试自带密钥门控，设不设密钥都全绿；真机冒烟需要密钥时另行设置，不影响自动化测试结论。
- 验收：文档描述与 T4 实测一致，不留"手工清环境"的指引。
- 证据栏（已执行）：在「数据库」条目后新增一条，写明跑前无需准备任何环境变量、统一注解的四件属性、双环境实测结果与出处，并明写**禁止**把"跑前先清环境变量"当通过条件；同时修正"9 个全上下文类会加载真实数据源"的事实（原文未记）。

## T7 代码审查（归档前把关）

- [x] 交 code-reviewer 审查本次改动，重点四条：① 统一注解是否真的对全部 6 个无钥匙全上下文类都关掉了门控（而不是靠运气）；② 有没有用放宽断言换取通过，尤其要**人工复核** T5 标记的那个历史窗口（5 个未跟踪类的断言是否被动过，因 git diff 对它们恒为空）；③ T3 新增断言的落点是否唯一、会不会随 `RagConfig` 演进而静默失效；④ 统一注解与 `ReviewApiTest` 共享上下文缓存这一隐式耦合是否值得在注解注释里写明。
- 验收：阻塞项清零；发现阻塞项回到对应 T 条重做并重跑 T4，不得只改验收口径。
- 证据栏（已执行，2026-12-10）：审查结论**"修完再看"：3 个阻塞项 + 8 条建议项，无一要求返工测试代码**（全在文档/规格文本/证据留档层）。逐条处置：
  - **BLOCKER-1**（`AGENTS.md` 误写"所有全上下文类都用统一注解"，实为 6/9，会误导后来人把两个有钥匙类钉空）→ 已改为事实口径，并明写那 3 个类**不得**换成统一注解及理由。
  - **BLOCKER-2**（design Scenario 3 禁止"任何临时清理"，与证明 Scenario 2 的手段直接矛盾，而该文本会被 T8 原样落成规格）→ 已把约束对象改为"默认命令不需要任何前置动作"，并显式给"为验证 S2 而刻意构造的无钥匙子进程"开口子（但不得进脚本/流水线）。
  - **BLOCKER-3**（两份 T4 日志里没有当次环境探针，而本变更目标就是让两种环境输出一致→归档后无人能复核）→ 已重跑双环境，两份日志**首行**均为 `PROBE`（只打有无与长度，不打值；四份日志真钥匙出现次数均为 0），详见 T4 证据栏。
  - 建议 1（`RagConfigTest` 的 `BOCHA_API_KEY=` 在该 runner 内同样无绑定点，注释口径不一致）→ 已删该属性、只留 `DASHSCOPE_API_KEY=`，注释改为统一判据"该属性在本 runner 内有无绑定点"（不再写 AMAP 特殊豁免）；重跑 `Tests run: 8, Failures: 0`。
  - 建议 2 + 4（注解 Javadoc 应分两档说明四件属性 + 应写明上下文缓存共享）→ 已补；**注解四件属性一字未动**。
  - 建议 3（集中断言只钉了今天这 5 个类名，`RagConfig` 内新增 bean 会静默逃出覆盖）→ 已在同一处补 `assertThat(getBeanNamesForType(RagConfig.class)).isEmpty()`（钉住门控配置类本身，自动覆盖它内部将来新增的任何 bean，仍是全仓唯一一处、零新抽象）；RED 反向验证：仅把注解换回裸 `@SpringBootTest` 则该断言红（`Expecting empty but was: ["ragConfig"]`，日志 `t7-hardening-red-bare-annotation.log`），还原后绿（SHA256 与基线逐字节相同）。因此 `ApiDocsTest` 断言数由 12 再增至 **13**，用例总数仍 **347**（仍写在既有方法内）。
  - 建议 3 的 MINOR（该断言挂在 `apiDocsExposesAllRestPaths` 里，失败时报告名会带偏排查方向）→ **不拆**：拆成独立 `@Test` 会让总数变 348，需连带改 tasks 与 `AGENTS.md` 两处数字；类内注释已说明为何写在既有方法里，代价可接受。
  - 建议 5（S6 不能拿 `git diff` 作证 + 未跟踪文件应入库）→ design 第 4 节映射表已改为三重口径（归档日志逐类用例数 + RED 行号锚点 + 断言强度普查）；**入库需用户授权，本轮未执行任何 `git add` / `commit`**，已列为待用户拍板项。
  - 建议 6（`t5-assertion-audit.txt` 与被审对象有 25 分钟错位、两处过期表述）→ 已记入 T5 证据栏；审查者按同口径复算与审计逐项一致，结论不受影响。
  - 建议 7（design 第 1 节"不再碰 `backend/data/`"对 `WeatherApiTest` 不成立）→ 已改为只声明 6 个无钥匙类，并如实记下那 3 个类仍会装配 RAG bean 但只读不写、不影响断言。
  - 建议 8（近 4 个归档都带 `specs/` 增量文件，本变更把新能力正文放在 design 里）→ 已补落 `specs/backend-test-hermeticity/spec.md` 增量文件，与近例一致。
  - 加固后回归：`mvn -o test -Dtest=RagConfigTest,ApiDocsTest` → `Tests run: 10, Failures: 0` + `BUILD SUCCESS`（`t7-hardening-targeted-green.log`）；随后双环境全量重跑仍 347/0/0（见 T4）。零改动举证升级为 SHA256：本轮前后对 `backend/src/main` 全递归 + `pom.xml` + `frontend/src` 全递归 + `AGENTS.md` 共 **124 个文件**取哈希，全部相同。
  - 审查者未复跑全量（理由：两份 T4 日志的 testCompile 均为 `Nothing to compile - all classes are up to date`，证明跑的就是当前字节码）；它自己跑了 `mvn -o -q test-compile` 退出码 0。
  - 未闭环（已如实登记，不在本变更内自行处理）：① 23 个未跟踪测试文件与 `src/main` 的 `assistant/`、`weather/`、`rag-cases/` 未入版库（需用户授权提交；风险：一次 `git clean -fdx` 就会连这些一起删掉）；② `WeatherApiTest` 与两个有钥匙类在带钥匙机器上仍会装配 RAG bean（已评估无影响，是否一并钉死待后续变更定）。

## T8 归档（⚠️ 待用户验收确认后才可执行）

- [x] 用户明确验收通过后：把 `backend-test-hermeticity` 能力规格（design 第 4 节正文）落为 `openspec/specs/backend-test-hermeticity/spec.md`；基线 1.5 / 1.7 / 1.8 不动（零新端点、零新 schema、零口径变化，理由记在归档行）；变更目录整体移入 `openspec/changes/archive/<YYYY-MM-DD>-fix-backend-test-env-coupling/`。
- 验收：必须先拿到用户肯定答复；未确认前本条保持未勾选。
- 执行记录（2026-12-10）：用户答复「验收通过」后，按「先合规格、后移目录」顺序做完：① 新建 `openspec/specs/backend-test-hermeticity/spec.md`（2 条 Requirement / 9 个 Scenario；在 design 第 4 节 6 个 Scenario 基础上补入执行阶段固化下来的三条：四件属性缺一不可、有钥匙类保持内联、上下文缓存共享属隐式耦合）；② `shared-contract-baseline.md` 第 6 节新增 v16 行（1.5 / 1.7 / 1.8 因零契约变化不动，已在行内写明理由与遗留事实）；③ `AGENTS.md` 已于 T6 同步（本轮又按 BLOCKER-1 修正为 6/9 的事实口径）；④ 整目录（含 12 份证据日志 / 审计文件与 `specs/` 增量）移入 `archive/2026-12-10-fix-backend-test-env-coupling/`。
- 归档时遗留的已知缺口（已写进基线 v16 与本条，不粉饰）：① 9 个全上下文类仍连开发库 `kuajing`（用户已定口径：取数测试允许碰业务库，边界由 `add-repository-layer-tests` 落地）；② `WeatherApiTest` 与两个有钥匙类在带钥匙机器上仍会装配 RAG bean（已评估为只读不写、不影响断言）；③ T3 那条集中断言挂在 `apiDocsExposesAllRestPaths` 方法内，失败时报告名会带偏排查方向（为守 347 总数不拆，类内已注释说明）。
- 备注：本条不做"既有 `@SpringBootTest` 类迁离开发库"这件事——用户 2026-12-10 已定取数测试允许碰业务库，不再需要迁移。

## 修订记录

- 2026-12-10（T7 审查后）：按审查意见改了 5 处，均为文档 / 规格文本 / 证据层，测试代码只动了三处加固（`RagConfigTest` 删一个无绑定点属性、`ApiDocsTest` 补一条 `RagConfig` 门控类断言、注解 Javadoc 补说明）：① `AGENTS.md` 把"所有全上下文类都用统一注解"改为事实口径 6/9 并写明另 3 个不得改；② design Scenario 3 重写成"默认命令不需前置动作"并给验证用子进程开口子；③ design 第 1 节附带收益收窄到 6 个无钥匙类；④ design 第 4 节 S6 映射改为三重口径（不再单靠 `git diff`）；⑤ 补落 `specs/backend-test-hermeticity/spec.md` 增量文件（与近 4 个归档的做法一致）。同时 T4 双环境重跑，两份日志首行均带 `PROBE` 环境探针。
- 2026-12-10（执行中）：补上提案阶段的两处事实误差，经用户“请继续”后实施。① 全上下文测试类从 8 个误计为实为 9 个，`ReviewApiTest` 当时被归入"不加载上下文"那一档→ 已纳入 T3 钉门控范围，Impact 从 7 个文件增至 8 个；② `RagConfigTest` 的 runner 不加载 `application.yml`，`BOCHA_API_KEY` / `AMAP_API_KEY` 在其中均无绑定点，按 YAGNI 只钉 `DASHSCOPE_API_KEY=` 一把，proposal 第 2 条已改为统一判据口径（不按厂商分档）。
- 2026-12-10（提案阶段）：按用户"取数检查允许碰业务库"的拍板，配套变更 `add-repository-layer-tests` 从"新建 `kuajing_test` 独立库"改为"直连现有库 + 事务回滚"，本变更 design 第 7 节同步修正。
