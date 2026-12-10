# Tasks: add-assistant-rag-knowledge-base

> 前置：提案三件套经用户确认后才允许开始实现（`spec-driven-workflow`）。
> 每个涉及行为的任务走 TDD（RED → GREEN → REFACTOR），RED 必须有真实失败输出证据（失败原因是「功能未实现」而非编译/导入错误），完成并验证后才勾 `- [x]`。
> **密钥安全**：`DASHSCOPE_API_KEY` 只从环境变量读取，**任何任务都不得把密钥写进代码、配置默认值、测试、日志或 git**；自动化测试一律用 mock，**离线、零 token 成本**。
> **零写入**：任何任务不得新增/修改 `schema.sql`、`data.sql`，不得写 `goal`/`check_in`/`nudge`；真机冒烟造数须在冒烟后恢复 DB 种子态并清理向量文件。
> 后端可执行路径：本机 PATH 无 mvn，须前置 `C:\Users\10549\.m2\wrapper\dists\apache-maven-3.10.2\...\bin`（见项目环境记录）；PowerShell 语句分隔用 `;`。

## A. 规格与决策记录

- [x] T1 写 ADR-0004：`docs/adr/0004-引入Spring-AI与RAG知识库.md`，记录**推翻 D3**（就助手范围）、选型（百炼/通义千问 `qwen-plus` + `text-embedding-v3`、`SimpleVectorStore` 本地文件）、**降级方案**（无密钥/异常/护栏/无目标→模板）、版本兼容 plan B（DashScope OpenAI 兼容模式）、上线换独立向量库的路径。
  验收：ADR 含「决策/理由/被否方案/降级/适用与失效条件」；显式写明 D3 仅就助手范围被推翻、目标体检仍不引入。
- [x] T2 spec delta 落盘：把 design 第 9 节写成本变更目录下 `specs/ai-planning-chat/spec.md`——改写「回复生成（RAG 接地 + 模板兜底）」（A1–A6 规则表整体保留并标注为 fallback），新增「知识库灌注与刷新」「检索接地」「输出护栏」「降级」四条 Requirement 及其 Scenario；帧契约、多轮裁剪、逐段呈现、视觉与措辞禁令等既有 Requirement **原样保留**。措辞用「系统 SHALL」现在时。
  验收：delta 只改回答生成相关内容，其余 Requirement 逐条与现 `openspec/specs/ai-planning-chat/spec.md` 一致；无「即将上线」占位、无新色相、无 streak 类数字进入对外文案。

## B. 依赖 spike（先退休 R1/R2，通过前不写 RAG 业务代码）

- [x] T3 加依赖 + 最小配置并验证「无密钥安全启动」：`pom.xml` 加 Spring AI BOM + Spring AI Alibaba BOM + `spring-ai-alibaba-starter-dashscope`；`application.yml` 加 `spring.ai.dashscope.*`（`api-key: ${DASHSCOPE_API_KEY:}`、chat/embedding 型号）。跑 `mvn -o clean test` 与 `mvn spring-boot:run`（**不设密钥**）。
  验收：① `BUILD SUCCESS` 且敲定与 Spring Boot 3.5.0 兼容的确切版本（记进 ADR-0004）；② **无密钥时后端正常启动**、`GET /api/health` 200；③ 既有全量测试零回归（后端 ≈168 例、前端 216 例全绿）；④ 若 Alibaba starter 不兼容或空密钥拒绝启动 → 走 plan B（`spring-ai-starter-model-openai` + DashScope 兼容 base-url，或 `spring.ai.model.chat/embedding=none` + key-gated 手工声明），并在 ADR 记录实测结论。**spike 未过不得进入 C 段。**
  **实测结果（2026-12-08）**：✅ 通过。① 敲定 `spring-ai-alibaba-starter-dashscope:1.1.2.3`（**显式版本**——Alibaba BOM 1.1.2.3 不管理该 starter）+ Spring AI 核心 `1.1.2`（由 starter 传递带入，**未**另引 spring-ai-bom）。② 无密钥启动经 `@SpringBootTest(RANDOM_PORT)` 全上下文加载验证：首轮空密钥致 16 例上下文加载错误，根因＝`DashScopeAgentAutoConfiguration#dashScopeAgent` 启动即抛「API key must be set」；改 `spring.ai.dashscope.api-key: ${DASHSCOPE_API_KEY:sk-not-configured}`（占位）后消除，RAG 门控改判 `DASHSCOPE_API_KEY` env（见 design 2.1/2.2）。③ `mvn -o clean test` **BUILD SUCCESS / 168 例全绿、零回归**（前端 216 例待 T11 核对）。④ plan B 未触发。

## C. 后端（TDD）

- [x] T4 输出护栏（RED→GREEN）：先写 `ForbiddenOutputGuardTest`——含「漏/连续/坚持/加油/失败/streak」任一（大小写无关）或 streak 类连续天数数字 → 判违规；干净文本 → 通过；禁词集与 `ai-planning-chat` 措辞审计**共用同一处常量**（不重复定义）。运行确认 RED。再实现 `ForbiddenOutputGuard`。
  验收：`mvn -o test -Dtest=ForbiddenOutputGuardTest` 全绿；禁词常量单一来源（grep 证明模板审计与护栏引用同一常量）。
  **实测结果（2026-12-08）**：✅ 通过。RED：桩 `isClean` 恒 `true` → `ForbiddenOutputGuardTest` 4/5 失败（`Expecting value to be false but was true`），`acceptsCleanGroundedReply` 通过，`AssistantServiceTest` 27 全绿（失败原因＝功能未实现，非编译错）。GREEN：`isClean` 实现空/空白→false、小写包含任一禁词→false、`STREAK_NUMBER` 正则命中→false；`mvn -o clean test` 全量 **173 例全绿**（168+5）、`BUILD SUCCESS`。grep 证 `FORBIDDEN_WORDS` 仅护栏定义一处、`AssistantServiceTest` 引用之。
- [x] T5 知识库灌注（RED→GREEN）：先写 `KnowledgeBaseServiceTest`（Mockito mock `EmbeddingModel`/`VectorStore` 与既有只读服务）——断言：事实文档由 `GoalService`/`StatsService`/`ProgressService`/`ReviewService`/`RejoinService` 的产出构造（含目标含归档、近况打卡、周度小结、进度、归队），文档数与内容符合预期；**灌注全程只读**（verify 无任何 save/写仓储调用）；数据指纹未变时**不重复** embedding/`add`；指纹变化时才重灌；无密钥（未启用）时不灌注。运行确认 RED。再实现 `KnowledgeBaseService`（含指纹计算、`vectorStore.add`、`save`/`load` 文件持久化）。
  验收：单测全绿；断言含「灌注不写 `goal`/`check_in`」与「指纹未变不重灌」两条护栏。
  **实测结果（2026-12-08）**：✅ 通过。RED：骨架 `ensureFresh` 空实现 → `KnowledgeBaseServiceTest` 5/5 失败（`Wanted but not invoked: vectorStore.add / goalService.list`，即功能未实现）。GREEN：语料由 `GoalService`/`StatsService`/`ProgressService`/`ReviewService`/`RejoinService` 只读产出构造 6 篇事实文档（active+归档目标、当月统计、进度趋势、最新周度小结、归队）；**指纹＝5 个 DTO 的稳定串接**（比 design 草图的仓储 count/max 更 DRY：零额外查询、只 mock 服务），未变跳过、变化重灌、重启从向量文件 `load` 且读回指纹不重复 `add`。`mvn -o clean test` 全量 **178 例全绿**（173+5）。两条护栏断言均落：只读（`verify` goalService 仅 `list`、`never` create/archive、无 CheckIn 协作者）+ 指纹未变不重灌。无密钥不灌注由 T8 bean 门控保证。
- [x] T6 检索 + 生成（RED→GREEN）：先写 `RagReplyGeneratorTest`（mock `VectorStore`/`ChatModel`）——断言：以 `topK`（配置值）调 `similaritySearch`；prompt 含检索到的事实文本 + 裁剪后历史（沿用最后 10 条/单条 ≤500 字口径）+ 本轮提问；system 指令含「≤80 字、2–3 句、禁词、不鸡汤/催促/羞辱」约束；返回模型文本；模型/检索抛异常时**向上抛**（由 `compose` 兜底，不在本层吞）。运行确认 RED。再实现 `RagReplyGenerator`（`.call()` 取全文）。
  验收：单测全绿；历史裁剪复用既有口径（不新写一套）。
  **实测结果（2026-12-08）**：✅ 通过。RED：骨架 `generate` 恒返回 null → `RagReplyGeneratorTest` 6/6 失败（`Wanted but not invoked: vectorStore.similaritySearch / chatModel.call`、`expected … but was null`、`Expecting code to raise a throwable`，即功能未实现，非编译错）。GREEN：`generate(message, history)` 以配置 `topK` 调 `similaritySearch(SearchRequest.builder().query(message).topK(topK).build())`；检索为空→返回 null（compose 据此走 A6）；否则组装 system+user prompt（system 含「中文作答 / 只用事实不编造 / 2 到 3 句且 ≤80 字 / 温和体现『断了不算输』/ 禁词与连续天数 / 不鸡汤催促羞辱」约束，user 含 `【已知事实】` 检索文本 + `【对话历史】` + `【本次提问】`）→ `chatModel.call(prompt).getResult().getOutput().getText()` 取全文；检索 / 模型异常向上抛不吞。**历史裁剪复用既有口径**：`AssistantService.ask()` 已先 `trim(history)`（最后 10 条 / 单条 ≤500 字）再进 `compose`，generator 直接收裁剪后历史、不新写一套（DRY）。`mvn -o clean test` 全量 **184 例全绿**（178+6）、`BUILD SUCCESS`、48 主源 + 23 测试源从零编译、零回归。
- [x] T7 `compose` 接线 + 降级矩阵（RED→GREEN）：先扩 `AssistantServiceTest`（新增 mock 注入的 `RagReplyGenerator`/`KnowledgeBaseService`，用 `ObjectProvider` 或可选注入模拟「有/无密钥」）——断言 design 第 6 节降级矩阵：无 active 目标→A1 模板（不进 RAG）；启用且生成文本过护栏→返回模型文本；护栏拦截→退回模板；模型/embedding/检索异常→退回模板；检索为空→A6 兜底；无密钥（generator 缺席）→走既有 A2..A6 关键词分派。**既有模板分派/切帧/裁剪全部测试保持绿（一行不删）**。运行确认 RED。再改 `AssistantService.compose`（保留全部模板方法体为 fallback）。
  验收：`mvn -o test -Dtest=AssistantServiceTest` 全绿，含新增降级用例；模板方法体未被删除（git diff 证明只增不改模板逻辑）。
  **实测结果（2026-12-08）**：✅ 通过。注入方式＝**@Nullable 可选注入**（T7 允许「ObjectProvider 或可选注入」）：`AssistantService(goalRepository, checkInRepository, @Nullable KnowledgeBaseService, @Nullable RagReplyGenerator)`，`ragEnabled = 两者皆非 null`；无密钥时对应 bean 不创建（T8 门控）→ 注入 null → ragEnabled=false。RED：先只改构造器/字段（compose 未接线）+ 扩 `AssistantServiceTest`（默认 service 传 null 覆盖无密钥路径；新增 `serviceWithRag()` 注入 mock kb/rag + 5 个降级用例）→ 32 例中 **4 失败**（`Wanted but not invoked: RagReplyGenerator.generate`×2、clean-answer `expected 模型文本 but was 模板`、empty-retrieval 命中进度模板而非 A6），`noActiveGoalShortCircuitsBeforeRag` 与 27 既有测试通过（失败原因＝compose 未接线，非编译错）。GREEN：compose 加 RAG 分支——`ensureFresh()`→`rag.generate(message,history)`；null→`fallback`(A6)；过 `guard.isClean`→返回模型文本；护栏拦截 / `catch RuntimeException`→`templateReply`。**A2..A6 分派抽成 `templateReply` 供三处兜底复用（DRY 第 3 次），tired/progress/breakdown/sized/fallback 五个模板方法体一行未改**（本次仅动 imports/构造器/compose；因 assistant 包尚未纳入 git 跟踪、无 diff 基线，改以逐行读取核对模板方法体与改动前一致为证）。`mvn -o clean test` 全量 **189 例全绿**（184+5）、`BUILD SUCCESS`、`AssistantServiceTest` 32/0/0、`AssistantApiTest` 8/0/0（集成零回归，@Nullable 注入在真实上下文生效）。
- [x] T8 向量库配置与 bean 门控（RED→GREEN）：先写配置测试断言——设了 `DASHSCOPE_API_KEY` env 时 `VectorStore`/`RagReplyGenerator` bean 存在；未设时**不存在**（`ObjectProvider` 取空），`AssistantService` 因此 `ragEnabled=false`（占位 `spring.ai.dashscope.api-key` 恒非空，**不能**作判据）。运行确认 RED。再实现 `RagConfig`（`@ConditionalOnExpression("!'${DASHSCOPE_API_KEY:}'.isEmpty()")`、`SimpleVectorStore.builder(embeddingModel).build()`、`vector-file`/`top-k` 属性绑定），`backend/.gitignore` 加 `data/`。
  验收：两种密钥状态下 bean 存在性断言均绿；`git status` 确认 `data/` 与向量文件未被跟踪。
  **实测结果（2026-12-08）**：✅ 通过。RED：空 `RagConfig` 骨架 → `RagConfigTest.beansExistWhenDashScopeKeyIsSet` 失败（`Expected size: 1 but was: 0 in: {}`，即 bean 未装配＝功能未实现，非编译错），`beansAbsentWhenDashScopeKeyIsNotSet` 通过。GREEN：`RagConfig` 加 `@ConditionalOnExpression("!'${DASHSCOPE_API_KEY:}'.isEmpty()")` + 3 个 `@Bean`（`SimpleVectorStore.builder(embeddingModel).build()`、`KnowledgeBaseService(...,new File(vectorFile))`、`RagReplyGenerator(vectorStore,chatModel,topK)`，`vector-file`/`top-k` 用 `@Value` 绑定）；`application.yml` 加 `assistant.rag.vector-file: ${ASSISTANT_VECTOR_FILE:./data/assistant-vector-store.json}` + `top-k: 4`；`backend/.gitignore` 加 `data/`。测试用 `ApplicationContextRunner` + mock 协作者离线断言（`getBeansOfType(...).hasSize(1)/isEmpty()`），`run-tests.ps1` 置 `DASHSCOPE_API_KEY=""` 保证自动化恒定无密钥。`RagConfigTest` 2/2 绿；`mvn -o clean test` 全量 **191 例全绿**（189+2）、`BUILD SUCCESS`、49 主源 + 24 测试源从零编译、零回归（`AssistantApiTest` 8/0/0、`AssistantServiceTest` 32/0/0）。`git check-ignore backend/data/assistant-vector-store.json` 命中（`data/` 已忽略）；无密钥故 `backend/data/` 未创建（零 side-effect）。
- [x] T9 集成测试（RED→GREEN，`@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate`，**无密钥**）：断言端点行为在接线后不变——`POST /api/home/assistant/reply` 200 + `Content-Type` 含 `text/event-stream`、帧序列 N×`chunk` 收尾一个 `end`、空 message→400 且响应体不含堆栈/SQL/内部类名、请求前后 `goal`/`check_in` 行数不变；无密钥下回复内容等于模板（现有集成断言口径）。运行确认 RED（若接线破坏了旧行为）或补新断言。再补齐使其 GREEN。
  验收：`AssistantApiTest` 全绿；全量 `mvn -o test` 绿（既有测试零回归）。
  **实测结果（2026-12-08）**：✅ 通过（走 T9 明文「补新断言」分支——接线未破坏旧行为，T8 全量 `AssistantApiTest` 已 8/8 绿，故无 RED）。既有 8 例已覆盖清单 6 项中的 5 项：200+`text/event-stream` 与 N×chunk 收尾 end（`replyStreamsChunkFramesThenEndFrame`）、goal/check_in 行数不变 + `verify never save/delete`（`assistantReplyReadsWithoutWritingAnyRow`）、无密钥回复=模板（同首例断言模板文案「今天状态不好就用最小动作顶着：「背 5 个单词」。」）。唯一缺口＝400 响应体不泄露断言，本次补入 `blankMessageIsRejectedBeforeStreamStarts`：断言 400 不开半个流（Content-Type 非 event-stream）且 body `doesNotContain` 堆栈（`at com.kuajing`/`java.lang.`）、内部类名（`AssistantService`/`ResponseStatusException`）、SQL（`SELECT`）——400 由 `normalizeMessage` 抛 `ResponseStatusException`，Spring 默认 error 属性（include-message/stacktrace/exception 均 never）保证 body 干净，断言作回归护栏（若日后开启 include-stacktrace 即被捕获）。`AssistantApiTest` 8/8 绿；全量 `mvn -o test` **191 例全绿**、`BUILD SUCCESS`、零回归。
- [x] T10 契约不变验证：拉真实 `/v3/api-docs`，断言 `components.schemas` 与 `paths` 相对变更前**无新增/无修改**（`AssistantFrame`/`AssistantAskRequest`/`AssistantTurn` 声明不变，无新 schema、无新 path）。
  验收：以真实 `/v3/api-docs` 输出为证；若出现新增 schema/path → 停下回 design 修订（不得让前端手写类型）。
  **实测结果（2026-12-08）**：✅ 通过。无密钥启动后端（`spring-boot:run -Dspring-boot.run.fork=false`、`DASHSCOPE_API_KEY=""` → RAG 未装配），拉真实 `GET /v3/api-docs` 与变更前基线 `openspec/contracts/openapi.json` 对比：**paths 15=15（`PATH_DIFF: NONE`）、schemas 26=26（`SCHEMA_DIFF: NONE`）**，无新增/删除 schema 或 path。`AssistantFrame`/`AssistantAskRequest`/`AssistantTurn` 三个 schema 名均在，字段级声明由既有 `apiDocsDeclaresStreamFrameSchemaForAssistantEndpoint`（8/8 绿）锁定；全量字段级不变由 T11 `gen:api` 零 diff 进一步证明。核对后 kill 8080 监听进程，端口释放。

## D. 类型对齐与前端（零改动，仅核对/回归）

- [x] T11 前端类型与构建零改动核对：本地起后端（无密钥）→ `cd frontend; npm run gen:api`，确认 `src/lib/api-schema.d.ts` 与 `openspec/contracts/openapi.json` **零 diff**（无 DTO/端点变化）；`npm test`（20 文件）+ `npm run build` 全绿。
  验收：`git diff --stat` 对 `api-schema.d.ts`/`openapi.json` 为空；前端测试与构建数字有输出为证；`frontend/src` 无业务代码改动。
  **实测结果（2026-12-08）**：✅ 通过（含一处 git 现状说明）。无密钥启动后端跑 `npm run gen:api`（openapi-typescript 7.13.0、`GEN_EXIT=0`）：`api-schema.d.ts` 生成前后 **SHA256 完全一致**（`FE786A67…5944`、`SCHEMA_DELTA=NONE`）→ RAG 对前端类型零 delta。`npm test` **20 文件 / 216 例全绿**（`TEST_EXIT=0`）；`npm run build`（`tsc && vite build`）**成功**（vite 5.4.21、2255 modules、dist 产物齐全、`BUILD_EXIT=0`）。`openapi.json` 与真实 `/v3/api-docs` 一致（见 T10：15/15 paths、26/26 schemas、无 diff）。
  **git 现状说明（非 RAG 引入）**：`api-schema.d.ts`（+56 行）与 `openapi.json`、以及 `frontend/src` 下 `App.tsx`/`BottomNav.tsx`/`AssistantPage.tsx`/`assistantApi.ts` 等，均为**上一变更 ai-planning-chat 实现后未提交**的工作树改动（HEAD `2d8ed1b` 停在 weekly-review-card、尚无 assistant 契约；assistant 源码在 git 中为未跟踪 `??`）。故 `git diff --stat` 对这两个文件相对 HEAD 非空，但其内容全部属 ai-planning-chat；**RAG 的净增量为零**（gen:api 哈希不变即证）。RAG 未触碰任何 frontend 业务代码。

## E. 真机端到端冒烟（需真实密钥，用户在环境变量提供）

- [x] T12 RAG 真机冒烟（**密钥由用户在自己环境的 `DASHSCOPE_API_KEY` 提供，绝不在聊天/仓库/截图里出现**）：真实前后端逐场景留证据——① 有目标 + 最小动作 + 锚点，问「我该从哪开始」→ 回答**接地**（引用真实目标/动作）、无禁词；② 问「这周做得怎么样、为什么」→ 综合近况打卡事实与最新周度小结；③ **护栏**：诱导其说「连续/漏」类 → 页面不出现禁词（违规则可见退回模板）；④ **降级-无密钥**：临时清空 `DASHSCOPE_API_KEY` 重启 → 回复=模板，端点仍正常出帧；⑤ **降级-出网失败**：设错误密钥 → 退回模板、不卡死、错误不外泄；⑥ 逐段到达仍在（多时间点不同长度）；⑦ 移动视口（≤480px）末条消息与输入行不被遮挡。
  验收：截图存本变更目录 `验收截图/`；冒烟后 DB 回到种子态（`goal`/`check_in`/`user_settings` 行数与冒烟前一致）且向量文件已清理/重建；密钥全程未出现在任何留痕里。
  **实测结果（2026-12-08）**：✅ 通过。①–⑦ 全过，证据见 `验收截图/T12-真机证据.md` + `验收截图/rag-smoke-mobile.png`。主路径真机返回**模型接地回答**（引用真实目标/锚点 22:30/打卡天数/归队日期，非模板）；诱导禁词可见回复无禁词；无密钥 :8081 真机退模板、出帧正常；出网/鉴权失败退模板不卡死不外泄；node 探针证逐段 ~133ms 间隔；移动 431×635 输入行不被底栏遮挡。DB 零写入、向量文件已清理。桌面视口本浏览器环境锁定无法实拍，属上一变更已验收范围（RAG 零前端改动）。期间发现并处置密钥入日志事件（见 T16 补记）。

## F. 收尾

- [x] T13 全量回归 + 代码审查：`mvn -o test` 全绿、前端 `npm test` + `npm run build` 全绿；按 design 第 9 节逐 Scenario 建「场景 → 测试/冒烟项」映射表，指认不出落点的即为遗漏并当场补；越界检查（无 spec 之外的功能、无预留抽象、无未使用配置项、密钥未入 git、向量文件已 gitignore、模板 fallback 未被删）。派 code-reviewer 审查。
  验收：映射表覆盖 delta 全部 Scenario 且每行有测试名或截图名；全量测试数字有输出为证；审查发现的严重/中等项在本变更内 TDD 修完。
  **实测结果（2026-12-08）**：✅ 通过（审查发现的 2 Critical + 4 Major + pt8 已全部 TDD 修复）。
  **全量回归**：`mvn -o clean test` **196 例全绿**（0 fail / 0 error）、`BUILD SUCCESS`；较 T11 的 191 增 5（`KnowledgeBaseServiceTest` 5→9、`AssistantServiceTest` 32→33），全部为本次审查修复新增。前端 216 例 + build 绿、RAG 零 delta（T11）。
  **场景 → 测试映射（RAG delta 全部 Scenario）**：

  | Requirement / Scenario | 落点（测试名 / 证据） |
  | --- | --- |
  | 灌注只读不写库 | `ingestIsReadOnlyAndNeverWritesGoalsOrCheckIns` + `assistantReplyReadsWithoutWritingAnyRow` |
  | 指纹未变不重复灌注 | `sameFingerprintDoesNotReIngest` |
  | 指纹变化才重灌 | `changedFingerprintReIngests` |
  | 无密钥时不灌注 | `beansAbsentWhenDashScopeKeyIsNotSet`（bean 门控） |
  | 重启从文件加载不重复 embedding | `restartWithPersistedFingerprintLoadsInsteadOfReEmbedding` |
  | 向量 SHALL 持久化 | `reIngestPersistsVectorFileAndFingerprint`（**M4 新增**） |
  | 无 active 目标短路 | `noActiveGoalShortCircuitsBeforeRag` |
  | 检索为空短路 | `emptyRetrievalReturnsNullAndSkipsModel` + `emptyRetrievalFallsBackToA6NotKeywordDispatch` |
  | 回答引用真实事实 | `buildsFactDocumentsFromReadOnlyServices` + `buildsPromptWithFactsHistoryAndMessage`（端到端接地留 T12 真机） |
  | 模型吐禁词退回模板 | `guardRejectsForbiddenAnswerAndFallsBackToTemplate` + `rejectsEachForbiddenWord` |
  | 干净文本放行 | `acceptsCleanGroundedReply` + `ragEnabledAndCleanAnswerIsReturned` |
  | 降级②出网失败（generate/检索/模型） | `modelExceptionFallsBackToTemplateWithoutLeaking` + `modelExceptionPropagates` / `retrievalExceptionPropagates` |
  | 降级②出网失败（embedding/ensureFresh） | `embeddingFailureInEnsureFreshFallsBackToTemplateWithoutLeaking`（**pt8 新增**） |
  | 降级①无密钥等价纯模板 | 默认 service（null 注入）全部 A1–A6 用例 + `beansAbsentWhenDashScopeKeyIsNotSet` |
  | 措辞审计 | `everyBranchAvoidsForbiddenWords` + `rejectsEachForbiddenWord` |
  | A1–A6 兜底六规则（模板一行未删） | `withoutActiveGoal…` / `tired…` / `progress…` / `breakdown…` / `answersPreviousFollowUp…` / `unmatched…` |
  | 流式端点 / 切段 / 空提问 / 首轮无历史 / 多轮裁剪 | `AssistantApiTest` 8 例 + `AssistantServiceTest` 切帧与裁剪用例（RAG 零改动，T10 契约 + T11 类型不变为证） |
  | 视觉不越界 / 逐段呈现 / 刷新不残留 / 助手入口 | 既有 ai-planning-chat 前端能力，RAG 零前端改动（T11 `gen:api` 哈希不变）；T12 真机复核截图 |

  **越界审计**：无 spec 外功能、无预留抽象；配置项全被消费——`assistant.rag.{vector-file,top-k}`（`@Value`）、`spring.ai.dashscope.{api-key,chat.options.model,embedding.options.model}`、`spring.ai.retry.*`、`spring.http.client.*`（javap 核实绑定链路，非 no-op）；密钥仅 `${DASHSCOPE_API_KEY:sk-not-configured}` 占位，全仓 grep 无真 `sk-` 密钥、测试恒置空；`data/` 已 gitignore，无密钥故 `backend/data/` 未创建；模板 fallback 五方法体一行未删。
  **代码审查（code-reviewer 子代理）结论与修复**：初审判「2 Critical + 4 Major 必须修完再复审」。逐条经 `receiving-code-review` 核实为真且属本 spec SHALL 范围（实现缺陷、非新需求，无需回提案修订），已全部 TDD 修复并 RED→GREEN 留证：
    - **C1**（模型调用无超时 / 重试上限，最坏阻塞约 19 分钟、降级②「超时」路径不可达）→ `application.yml` 补 `spring.http.client.{connect-timeout:3s,read-timeout:20s}` + `spring.ai.retry.{max-attempts:2,backoff…}`；javap 证 `HttpClientAutoConfiguration→RestClientAutoConfiguration→DashScopeApi` 链路 + `spring-ai-autoconfigure-retry` 为传递依赖，确认非静默 no-op（纯配置，名取自 jar `spring-configuration-metadata.json`，上下文加载绿）。
    - **C2**（向量文件损坏→构造器抛→整站起不来，违反降级「对前端透明」）→ `loadPersisted` 包 try/catch，损坏按缓存无效重灌；测试 `corruptVectorFileDoesNotBreakStartupAndReIngests`（RED：构造器抛 `Runtime corrupt vector json`）。
    - **M1**（向量文件删、指纹残留→RAG 静默永久失效）→ 向量文件缺失即 `lastFingerprint=null`；测试 `deletedVectorFileWithStaleFingerprintReIngests`（RED：`Wanted 2 times But was 1`）。
    - **M2**（review 文档 id 绑 `weekStart`→旧周滞留污染检索）→ 稳定 id `review-latest`；测试 `reviewDocumentUsesStableIdNotWeekBound`（RED：`was "review-2026-11-30"`）。
    - **M3**（`qwen-plus`/`text-embedding-v3` 未落盘，design 2.2 要求随 T8 落盘）→ `application.yml` 补 `chat/embedding.options.model`。
    - **M4**（持久化 SHALL 零测试、删 `save` 仍全绿）→ 补 `reIngestPersistsVectorFileAndFingerprint`（verify `save` + 指纹文件写出）。
    - **pt8**（spec:255 embedding 异常降级路径无测试）→ 补 `embeddingFailureInEnsureFreshFallsBackToTemplateWithoutLeaking`。
  **minor 处置**：m1（`save` 失败致重复 embedding）现行为安全（compose catch 退模板），彻底修需引入日志设施超 spec 范围（YAGNI）→ 记为已知次要项；m2（`.call()` 同步阻塞）design「关键取舍」已接受（单用户 + 前端在途禁用 + C1 超时后最坏约 41s 有界）；m3（streak 正则广度）T4 已批准口径 → 标记待用户复核；m4（catch 的 `e` 未用）已有降级注释，加日志同 m1 归 YAGNI；m5（prompt 禁词与护栏重复，仅第 2 次出现）→ 项目 DRY「三次才抽象」暂不抽；m6（长度软约束）design R6 已接受；m7（design.md「声明为 VectorStore bean」措辞 vs 代码 `SimpleVectorStore`）→ T14 对齐文档。
- [x] T14 契约与项目文档同步：baseline 追加 **v10**（并在第 3 节标注 D3 就助手范围被推翻）、`project.md` 第 20/25 行修订、`AGENTS.md` 技术栈与后端接口说明同步（ADR-0004 已在 T1 落地）。
  验收：四处文档一致，无相互矛盾；baseline 第 6 节版本号递增并追加记录行。
  **实测结果（2026-12-08）**：✅ 通过。① `shared-contract-baseline.md`：文头版本 v9→**v10 · 2026-12-08**；§3.1 D3 行后增「**D3 范围澄清**」引语（Spring AI 就助手回复生成引入、就目标体检仍不引入，指向 ADR-0004）；§1.8 补 `DASHSCOPE_API_KEY` 运行环境事实（RAG 门控 + 占位默认 + 测试恒无密钥）；§6 追加 v10 记录行（明记契约零变化：26/26 schemas、5/15 paths 无 diff）。② `project.md`：第 20 行「Spring AI 不引入」→「助手回复生成已引入（ADR-0004）、目标体检仍不引入」；第 25 行范围外补注（助手 RAG 接地问答 ≠「AI 自由聊天」、云端 LLM API ≠「ML 模型训练」）。③ `AGENTS.md`：后端技术栈行增 Spring AI Alibaba（`qwen-plus`/`text-embedding-v3` + 模板兜底）、ADR 链增 0004、目录地图 `backend/` 行标注助手为 RAG 接地 + A1–A6 兜底、本地运行增 `DASHSCOPE_API_KEY`（可选）说明。④ **m7 文档对齐**：`design.md` 第 3 节把「声明为 `VectorStore` bean」改为如实描述（bean 返回 `SimpleVectorStore` 以供 `KnowledgeBaseService` 调 `save`/`load`；`RagReplyGenerator` 仍只依赖 `VectorStore` 接口）。四处文档口径一致（均：助手引 Spring AI + 目标体检不引 + 密钥仅环境变量 + A1–A6 降级 + ADR-0004），无矛盾。
- [x] T15 归档（**待用户验收后才可执行，未获明确确认前保持未勾选**）：合入 `openspec/specs/ai-planning-chat/spec.md`，将变更目录移入 `openspec/changes/archive/<YYYY-MM-DD>-add-assistant-rag-knowledge-base/`（含 `验收截图/`），契约文档定稿。
  验收：用户明确「已验收、可归档」后方可执行；先合入 specs、后移动目录，顺序不可颠倒。
  **实测结果（2026-12-08）**：✅ 用户明确指示「先帮我把上一个 RAG 的变更进行归档」＝验收确认。已先合入 `openspec/specs/ai-planning-chat/spec.md`（RAG 全量 delta + T16 降级日志脱敏增量），后整体移入 `archive/2026-12-08-add-assistant-rag-knowledge-base/`。

## G. 真机冒烟发现的补充修复（2026-12-08 真机发现 RAG 模型回答路径静默降级，经用户确认「好」后补充）

- [x] T16 降级可观测性（RED→GREEN）：真机冒烟发现 embedding/灌注/落盘成功但模型回答路径每次静默退模板，compose 的 catch 无日志致根因不可见（原 Minor-1/m4 升级为本变更内必修）。给 compose 三个降级分支（catch 异常 / 护栏拦截 / 检索为空）补 warn 日志：**只记分支 + 异常类名与消息，不记堆栈、不记密钥**。先扩 `AssistantServiceTest` 断言三分支各产生一条 WARN 且 `throwableProxy==null`（RED），再实现。
  验收：三分支日志断言绿；全量回归绿；日志不含堆栈/密钥；模板方法体仍一行未改。
  **实测结果（2026-12-08）**：✅ 通过。RED：`AssistantServiceTest` 36 例中 **3 失败**＝`degradationOnExceptionLogsWarnWithoutStackTrace` / `degradationOnGuardBlockLogsWarn` / `degradationOnEmptyRetrievalLogsWarn`（断言处 appender 无 WARN＝尚未打日志，功能未实现，非编译错），其余 33 绿。GREEN：compose 三分支各加一条 `log.warn`（检索为空 / 护栏拦截 / 生成检索异常记 `e.getClass().getSimpleName()+e.getMessage()`，**不传 throwable 故无堆栈**、不引用密钥）；`AssistantServiceTest` **36/36**、全量 `mvn -o clean test` **199 例全绿**（196+3）、`BUILD SUCCESS`。模板五方法体未动。
  **补记（密钥安全）**：定位根因时发现异常消息回声 Authorization 头致密钥入本地日志（gitignore 未入 git）；已删泄露日志、compose warn 加 `redactSecrets`（sk- 令牌→sk-***；TDD：RED 1 失败＝日志含假密钥 → GREEN 全量 199 绿）、application.yml 关 `SpringAiRetryAutoConfiguration` 日志（框架会回声密钥）、启动脚本换新日志文件 backend-smoke2.log。复验日志仅脱敏消息、无密钥。
- [x] T17 真机复验定位并修根因：启动脚本加 `LOGGING_FILE_NAME` 把日志落 `.canvas-tmp/backend-smoke.log`（gitignore）；用户重跑启动脚本后重打接口，读日志定位模型调用失败根因（鉴权/模型名/响应解析等），TDD 修复后复验看到**模型接地回答**（非模板），回填 T12 证据。
  验收：真机回复为模型接地文本或根因明确修复并复验；密钥全程未入留痕。
  **实测结果（2026-12-08）**：✅ 通过。读脱敏 warn 定位两层根因（均账户侧、非代码缺陷）：① 用户误用 Coding Plan 键（sk-ws-）且串含隐藏字符→invalid header；② 改正普通 sk- 键后 qwen-plus 免费额度耗尽+「用完即停」开关→403 FreeTierOnly。用户在控制台关闭开关后主路径走通，真机返回模型接地回答（见 T12 证据）。代码侧净增＝T16 可观测性+脱敏（已 TDD）。
