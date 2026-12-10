# Tasks: add-assistant-experience-search

> 逐条推进，每条行为任务走 TDD（RED → GREEN → REFACTOR），完成并验证后立即勾选。
> 全部自动化测试恒离线：MockRestServiceServer 桩博查 + mock ChatModel，零出网、零配额、零 token。
> 真钥匙只在 T12 冒烟使用（BOCHA_API_KEY + DASHSCOPE_API_KEY 环境变量），绝不入仓库文件。

## T1 规格增量落盘

- [x] 在 `openspec/changes/add-assistant-experience-search/specs/ai-planning-chat/spec.md` 写加性 delta：四个新 Requirement（经验意图识别与优先级 / 搜索接地经验回复 / 内置经验书架备胎 / 经验分支日志脱敏），场景覆盖 design 4–8 全部行为；既有 Requirement 正文不改。
- 验收：delta 与 design 逐条对得上；含双钥匙门控矩阵三行、书架三分派、护栏拦截、Bearer 打码、计划意图优先、先于 A1、帧契约不变断言。
- 证据（2026-12-09）：delta 已落盘（原 492 行基线 + 146 行增量）。逐条对账——design 4 门控矩阵三行 → 「缺博查钥匙不烧配额」/「无对话钥匙时不浓缩」/「双钥匙齐备时搜索接地」；说法清单与模型判定 → 前一个 Requirement 五个 Scenario；异常按否 → 「分类器异常按否」；计划意图优先 → 「计划意图优先于经验意图」；先于 A1 → 「经验意图先于 A1 短路」；design 5 博查契约 → 「请求体与鉴权头」+「摘要截断进 prompt」；design 6 浓缩 prompt 与护栏 → Requirement 正文 + 「浓缩文本未过护栏」；design 7 书架三分派 → 三个分派 Scenario + 措辞审计 + 不声称搜网；design 8 Bearer 打码 → 「Bearer 令牌打码」+「sk- 打码保留」。帧契约不变写入「搜索接地的经验回复」正文与 Scenario；只读不写库 Scenario 已补。既有 16 条 Requirement 正文零改动（仅 Purpose 加一段能力叙述）。

## T2 经验意图分类器（RED → GREEN）

- [x] 先写 `ExperienceIntentClassifierTest`（mock ChatModel）：答「是」/「是。」→ true；答「否」/ 空 → false；镜像 PlanIntentClassifierTest 口径。运行 RED。
- [x] 实现 `ExperienceIntentClassifier`（system 指令：判断是否想看别人的复盘/打卡/自律经验，只答是/否），跑 GREEN。
- 验收：用例全绿；输出留存。
- 证据：RED（`.canvas-tmp/exp-t2-red.log`）`Tests run: 5, Failures: 1, Errors: 4` —— 4 条为 `UnsupportedOperation 经验意图识别尚未实现`（非编译/环境问题）；GREEN（`exp-t2-green.log`）`Tests run: 5, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。

## T3 博查搜索客户端与解析（RED → GREEN）

- [x] 先写 `ExperienceReplyGeneratorTest` 搜索部分（MockRestServiceServer）：200 有结果 → 取 name+summary（缺 summary 退 snippet）、单条截断 300；200 空列表 / code!=200 / 缺字段 → null；钥匙空串 → null 且零请求；桩抛异常 → 向上抛。运行 RED。
- [x] 实现 `ExperienceReplyGenerator` 的博查调用与私有 record 解析，跑 GREEN。
- 验收：用例全绿；请求体断言 count=5、summary=true、Authorization Bearer 头。
- 证据：RED（`exp-t3-red.log`）`Tests run: 9, Failures: 1, Errors: 8` —— 8 条 `UnsupportedOperation 博查搜索尚未实现`、1 条 未发起请求导致期望未满足；GREEN（`exp-t3-green.log`）`Tests run: 9, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。`requestCarriesCountFiveSummaryTrueAndBearerHeader` 逐字断言 `"count":5` / `"summary":true` / `Authorization: Bearer test-bocha-key` / `Content-Type: application/json`；`blankKeyReturnsNullWithoutAnyUpstreamRequest` 用无期望的 Mock server 证明零出网。

## T4 浓缩生成（RED → GREEN）

- [x] 先写测试（mock ChatModel）：有搜索结果时 prompt 含【网友经验帖摘要】与【用户提问】、system 含禁词与 120 字约束；模型返回文本原样传出（护栏在调用方）；搜索 null 时不调模型。运行 RED。
- [x] 实现浓缩 prompt 组装与 `.call()`，跑 GREEN。
- 验收：用例全绿；prompt 常量过禁词审计。
- 证据：RED（`exp-t4-red.log`）`Tests run: 14, Failures: 1, Errors: 4`，其中 4 条 `UnsupportedOperation 经验浓缩尚未实现`；GREEN（`exp-t4-green.log`）`Tests run: 14, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。`generateDoesNotGuardModelTextItself` 证明护栏不在本层；`generateReturnsNullWithoutCallingModelWhenSearchIsEmpty` / `generateReturnsNullWithoutKeyAndMakesNoRequest` 各自 `verifyNoInteractions(chatModel)`；`system` 断言含「120 字」与禁词。禁词审计见 T9。

## T5 助手管线接线与书架备胎（RED → GREEN）

- [x] 先写 `AssistantServiceTest` 增用例：说法清单命中（无分类器）→ 书架对应条；三分派（复盘/打卡/默认）；有分类器答是 → 经验分支；分类器异常 → 按否走原管线 + 脱敏 warn；搜索 null / 抛异常 / 护栏拦截 → 书架 + 对应 warn（异常消息含 `Bearer fake-bocha-key` 时打码为 `Bearer ***`、无明文）；计划意图优先于经验意图；无 active 目标问经验 → 书架（先于 A1）；书架三文案遍历禁词审计。既有测试构造器调用点补两个 null 保持绿。运行 RED。
- [x] 实现 `AssistantService` 经验分支、书架常量与分派、`redactSecrets` 增 Bearer 正则；构造器增两可空参。跑 GREEN。
- 验收：新增用例全绿且既有 A1–A6 / 计划意图用例零改动保持绿；日志零钥匙明文。
- 证据：RED（`exp-t5-red.log`）`Tests run: 57, Failures: 10`——均为经验分支行为断言不满足（回复落在既有模板），其余 47 条既有用例全绿；GREEN（`exp-t5-green2.log`）`Tests run: 57, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。实现过程中两条用例首跑未绿，核对后确认为测试自身的提问措辞与切段个数预期写错（「别人复盘都怎么做」不含说法清单里的「别人怎么」子串；单句浓缩只切 1 个 chunk），按 design 定稿口径修正用例并同步修正 delta 的「经验意图先于 A1」Scenario，未改实现与词表。

## T6 装配与配置（RED → GREEN）

- [x] 先写 `RagConfigTest` 增用例：无 DASHSCOPE 时 `ExperienceIntentClassifier` / `ExperienceReplyGenerator` bean 不装配；有钥匙时装配。运行 RED。
- [x] `RagConfig` 增两 bean；`application.yml` 增 `bocha.search.key: ${BOCHA_API_KEY:}`。跑 GREEN。
- 验收：用例全绿；仓库内无真钥匙。
- 证据：RED（`exp-t6-red.log`）`Tests run: 8, Failures: 2`（`experienceBeansExistWhenDashScopeKeyIsSet`、`bochaKeyComesFromEnvironmentOnly`）；GREEN（`exp-t6-green.log`）`Tests run: 8, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`。`bochaKeyComesFromEnvironmentOnly` 逐字断言 yml 取值只能是 `${BOCHA_API_KEY:}`；钥匙字面量全仓检索见 T9。

## T7 API 层无钥匙路径与契约零变化（RED → GREEN）

- [x] 先写 `AssistantApiTest` 增用例：无钥匙发「有没有自律经验」→ 200 流式帧 chunk+end、拼接等于书架默认条；发「帮我制定计划」仍 offer 帧（优先级回归）；调用前后 goal/check_in 行数不变；api-docs paths/schemas 与变更前完全一致（零新增）。运行 RED。
- [x] 如有接线缺口补齐实现，跑 GREEN。
- 验收：用例全绿；契约零变化断言通过。
- 证据（如实说明）：本条三条用例首跑即绿（`exp-t7.log`：`Tests run: 11, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`），未发现接线缺口，因此没拿到属于本条自身的 RED 输出。为证明用例非假绿，做了一次变异检查（`exp-t7-mutation.log`）：临时把 `ask()` 里的经验分支短路为 `if (false && ...)` 后重跑，`experienceQuestionWithoutKeysStreamsShelfCopyWithoutWriting` 如期失败（1 条 Failures，其余 10 条仍绿），随即恢复实现并重跑全绿（`exp-t7-green.log`：`Tests run: 11, Failures: 0` + `BUILD SUCCESS`）。契约零变化：api-docs 无 experience/search/bocha 路径与 schema，`AssistantAskRequest` 仍为 message/history/skipPlanIntent、`AssistantFrame` 仍为 type/text/planOffer；前端生成物 diff 见 T8。

## T8 前端零改动回归

- [x] 后端在线执行 `npm run gen:api`，断言 `api-schema.d.ts` 与快照 diff 为空；`npm test` 全绿 + `npm run build` 通过。
- 验收：diff 为空；测试与构建输出留存。
- 证据：本机 8080 被用户旧后端实例占用（不干扰它），改用当前构建起 8081 无钥匙新实例（`exp-start-8081.ps1` → `exp-boot-8081.log`，health 200）。① 从 8081 拉 `/v3/api-docs` 与已提交契约快照 `openspec/contracts/openapi.json` 逐字节比对：`apiDocsIdentical=True`；② `npx openapi-typescript http://localhost:8081/v3/api-docs -o .canvas-tmp/exp-api-schema-8081.d.ts`（openapi-typescript 7.13.0）产物与提交的 `frontend/src/lib/api-schema.d.ts` 跑 `git diff --no-index`：无差异行、`genApiDiffExit=0`（仅 LF/CRLF 的 git 标准化提醒，非内容差异）；③ 前端 `npm test`：`Test Files 24 passed (24)` / `Tests 277 passed (277)`（`exp-t8-frontend-test.log`）；`npm run build`：`✓ 2257 modules transformed` / `✓ built in 1.19s`、`buildExit=0`（`exp-t8-frontend-build.log`）。本次未触碰 `frontend/` 下任何文件，零代码改动。

## T9 文案审计

- [x] 遍历书架三文案、浓缩 system/user prompt 常量、说法清单：无禁词（漏/连续/坚持/加油/失败/streak）、无 streak 类数字、事实陈述；检索新增后端代码无硬编码钥匙。
- 验收：审计清单逐项通过留存；违规零。
- 证据：`node .canvas-tmp/exp-t9-audit.cjs`（输出存本条）六节均 `ok`、`AUDIT RESULT: PASS (0 违规)`——① 书架三条与 design 第 7 节逐字一致，禁词 0 / streak 0 / 不声称搜网（JVM 侧同源断言 `experienceShelfCopiesPassDisplayBan` 已绿）；② 经验说法清单七项齐全、无禁词、与 A4 拆解词表零重叠，计划说法清单未被改动；③ 浓缩 system 含「120 字 / 3–4 句 / 只依据摘要 / 事实陈述 / 不催促不鸡汤」与六词禁令，user 为【网友经验帖摘要】+【用户提问】；④ 分类器指令二选一、禁词 0；⑤ 新增代码与配置零钥匙明文（`sk-` / `Bearer` / 32 位十六进制正则命中 0），取值仅 `${BOCHA_API_KEY:}`。
- 口径说明：浓缩 system 指令本身逐字列出了六个禁词（作为“不得出现”的禁令），它只送模型、永不渲染上屏，不计入对外文案；对外只可能出现书架文案或经 `ForbiddenOutputGuard` 过滤后的浓缩文本。

## T10 全量回归

- [x] 后端 `mvn test` 全绿（置空 DASHSCOPE/BOCHA 环境钥匙）；前端 `npm test` + `npm run build` 全绿；确认零真实出网。
- 验收：输出留存；无跳过/放宽断言。
- 证据：后端（`exp-t10-full2.log`，跑前脚本已 `Remove-Item` DASHSCOPE/BOCHA/AMAP 三个环境变量）：`Tests run: 346, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（Skipped 0 → 无跳过）。首跑曾出 2 条红（`exp-t10-full.log`：`PlanIntentOfferRagApiTest.skipPlanIntentNeverCallsClassifier` / `classifierNoKeepsOriginalPipeline`），根因真实：同门控下新增的经验意图小调用进入了这两个只考计划意图的用例的 `chatModel` 计数。按已确认的 design 第 4 节管线顺序（计划 > 经验，`skipPlanIntent` 只跳过计划意图）处理：在该测试类加一个 `@MockitoBean ExperienceIntentClassifier`（默认答否）把新协作者隔离，**原有断言一字未改未放宽**，单跑该类 `Tests run: 4, Failures: 0`（`exp-t10-fix.log`）后全量重跑至 346 全绿。前端沿用 T8 实测：`Tests 277 passed (277)` + `✓ built in 1.19s`。
- 零真实出网核对：全量日志里 `bocha` 命中 0（博查路径全由 MockRestServiceServer / 空钥匙拦截）、`dashscope|aliyuncs` 命中 0；唯一的上游失败记录来自既有用例 `WeatherService : amap call failed: ResourceAccessExc...`（假高德钥匙，与本变更无关）。脱敏实证：`WARN ... 经验回复降级（搜索/浓缩异常）：IllegalStateException 博查出网失败 Authorization: Bearer ***`，全日志 `fake-bocha-key` 明文命中 0。

## T11 代码审查

- [x] 对本次变更做高信号审查（逻辑/安全/规格偏离/硬规则），发现问题回 TDD 修复。
- 验收：审查结论留存；阻塞项清零。
- 审查结论（code-reviewer 子 Agent，已独立复跑 99 条相关用例）：**无阻塞项**。逐条确认：管线优先级、门控矩阵三行、书架分派、浓缩 prompt、契约零变化均与 design 第 4–9 节对得上；既有 Requirement 正文未改；YAGNI 干净（无缓存/无多源互备/无第三向量库/无扩展点）；DRY 合规（两分类器仅第二次出现，未提前抽基类）；无硬编码钥匙。
- 已修（均走 TDD，未放宽任何既有断言）：
  - 审查项 3（密钥红线）：`redactSecrets` 的 Bearer 字符类 `[A-Za-z0-9._-]+` → `\S+`。RED：`exp-t11-red2.log` `Tests run: 58, Failures: 1`（新用例 `bearerTokenWithBase64CharsIsFullyRedacted` 抓到 Base64/JWT 形态尾段明文）；GREEN：见 `exp-t11-full.log`（修后全量重跑 `Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`；全日志 `Bearer ` 后紧跟令牌字符命中 0，三条降级 warn 均为干净的 `Bearer ***`）。design 第 8 节已同步修订并记录原因。
  - 审查项 4（恒离线不受 ambient 钥匙影响）：`AssistantApiTest` 钉上 `DASHSCOPE_API_KEY=` + `BOCHA_API_KEY=` 与 `spring.ai.dashscope.api-key=not-configured-placeholder`。实测过程如实记录：只钉前两个时 DashScope 自动配置会因 api-key 为空而拒绝启动上下文（11 Errors，`exp-t11-keyed-before.log`：`DashScope API key must be set`），补上占位钥匙后修复。验证方式：故意向环境注入三把假钥匙再跑该类 → `Tests run: 11, Failures: 0, Errors: 0` + `BUILD SUCCESS`，日志假钥匙命中 0（`exp-t11-keyed-after.log`）；而同类钉属性前的其他无钥匙类仍靠跑前清环境（属存量敞口，本次未扩 scope）。
- 未修、待用户拍板（属 tasks.md 之外的行为新增，按规则不擅自实现）：
  - 审查项 1：博查真实成功响应的字段形状从未被证据证实（探针只拿到过 401）——已作为 T12 硬前置写入清单。
  - 审查项 2：浓缩文本只过禁词，无“长度上限 / URL 形态”确定性兜底（现仅靠 prompt 约束）。
  - 审查项 5：`name` / `summary`+`snippet` 双缺时会把字面量 `null` 塞进 prompt；循环未按 `count=5` 封顶；`substring(0,300)` 可能劈开代理对。
  - 审查项 6：`search()` 用同一个 null 表达四种失败，真机上区分不出「配额耗尽」（`msg` 字段解析了但未读）。
  - 存量（只标注）：Tomcat 会把端点异常连同 root cause 打进服务器日志（响应体已由用例锁定不泄露，全仓无 `@ControllerAdvice`）；`AssistantService` 构造器参数增至 7 个。

## T12 真机冒烟（需用户两把钥匙并配合启动后端）

- [x] 前置：用户注册博查（open.bochaai.com，注册送 1000 次）领 Web Search Key；冒烟脚本两次 Read-Host（BOCHA + DASHSCOPE）起后端 + 前端 dev。
- [x] 【T11 审查项 1，归档前硬前置】把一次真实博查成功响应的原始 JSON 落盘到本变更目录，逐字核对 `code / data.webPages.value / name / summary / snippet` 字段名与解析假设一致；若不符，按真实形态修正解析并补一条「真实形态响应 → 正确解析出 N 条」的用例（否则线上会每次静默退书架而测试仍全绿）。
  - 本条以**端到端实证替代原始报文落盘**结清（用户 2026-12-09 验收时未要求补采），不是按原写法交件，差异已写在下一条。
  - 现状（已于 2026-12-09 经用户验收拍板结清）：字段形状已被**端到端实证**——带钥匙实例上「有没有复盘经验」「有没有打卡经验」都返回了引用真实网文内容的浓缩短段（若 `code` 或 `data.webPages.value[].name/summary` 与假设不符，这两条会直接落书架而不可能出网文内容），同时那轮日志记了一条「经验回复降级（搜索无结果）」，证明空结果判定也走的是真实响应。原始 JSON 文件**未落盘**（需用户再输一次钥匙跑采集脚本），用户选择直接验收归档；也未新增一条拿真实报文做桩的用例——凭空自造「真实形态」反而不如现有证据诚实。
- [x] 双钥匙走查截图：①问「别人复盘都怎么做」→ 回复为浓缩短段（≤120 字、含"翻了几篇大家的经验帖"类口径、无禁词）→ ②问「有没有打卡经验」→ 同类回复 → ③问「这周做得怎么样」→ 仍走既有近况回复（不误伤）→ ④问「帮我制定计划」→ 仍 offer 两按钮。
- [x] 缺钥匙走查：仅 DASHSCOPE 无 BOCHA → 问经验得书架文案；双无 → 说法清单得书架文案（截图）。
- [x] 日志审计：扫描冒烟日志，两把钥匙明文命中 0。
- [x] 清理：临时实例停掉、localStorage/DB 零残留核对。

### T12 证据（2026-12-09 带钥匙真机）

**环境**：用户终端跑 `exp-smoke-keyed.ps1`（两次隐藏输入钥匙→仅进环境变量），带钥匙后端起在 8080（PID 32288，`Tomcat started on port 8080`），我起前端 dev 在 5174（5173 是用户今早起的旧实例，未动）。截图与探针原文存本变更目录 `验收截图/`。

**① 搜索接地成功（探针 `exp-probe-replies.txt` + 浏览器走查）**
- 「有没有复盘经验」→ 4123ms，3 个 chunk，95 字：「翻了几篇大家的经验帖，有人提到复盘关键是回溯事件、分析思维与行为的影响……」
- 「有没有打卡经验」→ 2843ms，2 个 chunk，97 字：「翻了几篇大家的经验帖：有人通过打卡记录生活小确幸……」
- 两轮都是真博查 + 真模型，禁词 0、页面内无任何 `<a>` 元素、无 http/www 字样、无原帖标题与来源展示。

**② 真实空结果自动退书架（降级路径真机命中）**
- 「别人复盘都怎么做」→ 1307ms，46 字，逐字等于内置书架复盘条；后端日志同步出现一条 `经验回复降级（搜索无结果）`（`exp-smoke-key.log` L72，时刻 11:43:06.990）。这就是备胎机制在真实故障下的表现：不谎称搜过网。

**③ 优先级与不误伤（浏览器实测 + 探针）**
- 「这周做得怎么样」→ 56 字，说用户自己这周的情况（含锚点事实），未进经验分支。
- 「帮我制定计划」→ 19 字询问句 + 收尾帧 planOffer=true，页面上「好，做计划」「不用，就聊聊」两按钮可见可点。
- 点「不用，就聊聊」→ 带 skip 重发，91 字正常回答，询问按钮消失、用户消息不重复上屏。

**④ 缺钥匙真机（双无实例，8081）**
- 另起一个已清空三把环境钥匙的实例（同一构建）：「有没有复盘经验」208ms → 书架复盘条；「有没有打卡经验」139ms → 书架打卡条；「这周做得怎么样」155ms → A3 近况模板；「帮我制定计划」19ms → offer；skip 重发 → A4 拆解模板。毫秒级返回即零出网零 token 的直接体现（`exp-probe-replies-nokey.txt`）。
- 「别人复盘都怎么做」在双无实例上走 A6 兜底——这是说法清单窄口径的既定行为（该句不含清单内任何连续子串），有钥匙时由模型判定命中（见 ②）；与 delta「未启用时退窄口径说法清单」一致。
- 「仅 DASHSCOPE 无 BOCHA」那一行未做真机（需用户再跑一次）：已由 `ExperienceReplyGeneratorTest.blankKeyReturnsNullWithoutAnyUpstreamRequest`（无期望的 Mock server 证明零请求）+ `AssistantServiceTest.experienceIntentWithoutBochaKeyUsesShelfAndSkipsSearch` 覆盖。

**⑤ 日志审计**：`exp-smoke-key.log`（75 行）—— `Bearer` 后紧跟令牌字符命中 0；`sk-[A-Za-z0-9]{8,}` 命中 0；28+ 位长串 4 条经逐条核对均为 Spring 启动日志里的类名（RepositoryConfigurationDelegate 等），非钥匙。降级 warn 只记分支名与异常类名。

**⑥ 零残留**：走查后查库——`goal` 仅 1 条 active（id 9005「早上复盘」，created_at 12-08 10:49）+ 1 条 archived，`check_in` 行数 0、`nudge` 行数 0，与走查前一致（本端点只读）；前端 localStorage 未新增项。临时实例：8081 已停（PID 2472）；5174 前端 dev 仍开着供用户自己试，用户带钥匙的 8080 由用户自行 Ctrl+C。

**真机跑出的两个新问题（不属本变更已定口径，待用户拍板）**
1. 模型偶尔超字数：第一轮 HTTP 探针里「有没有复盘经验」回了 **124 字**（超出定死的 120 字上限），浏览器那轮是 95/97 字——护栏只查禁词不查长度，所以拦不住。这就是 T11 审查项 2 从「理论风险」变成「实测出现过」。
2. 消息列表不自动滚到底：第 5 条回复时 `main` 的 scrollTop 停在 3，最新回复下半段被底部导航遮住、输入框掉出可视区，需手动滚。前端本次零改动，属 `add-ai-planning-chat` 走查时已披露过的既有取舍（面板随内容区滚动、不做吸底），不是本变更引入。
3. 顺带一句：模型把归档目标说成「两个活跃目标」（库里实际 1 active + 1 archived）——既有 RAG 措辞准确性问题，与本变更无关。
- 验收：截图存本变更目录；浓缩回复与博查结果抽查一致；日志零泄露；DB 零写入。

## T14 口径修订：浓缩字数上限 120 → 200（用户 2026-12-09 验收时拍板）

- [x] 先改口径文档：proposal 修订记录 + design 第 1/6 节（含修订说明）+ delta 的「搜索接地的经验回复」正文与 Scenario，均把 ≤120 字 改为 ≤200 字；句数（3–4 句）、禁词与连续天数禁令、书架备胎、门控矩阵不变；既有「计划草案端点」Requirement 的 ≤120 字不动。
- [x] TDD 改实现：先把 `ExperienceReplyGeneratorTest` 的 system 断言改为含「200 字」并运行 RED，再把浓缩指令里的「不超过 120 字」改为「不超过 200 字」跑 GREEN；同步更新 T9 审计脚本的期望值并重跑。
- 验收：目标用例全绿且全量回归无新红；审计仍 0 违规。
- 证据：RED（`exp-t14-red.log`）`Tests run: 14, Failures: 1`（`generateConcentratesSearchDigestIntoPromptAndPassesModelTextThrough:202`，断言含「200 字」而实现仍为 120）；GREEN（`exp-t14-full.log`）全量 `Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`，其中 `ExperienceReplyGeneratorTest` 14/14、`AssistantServiceTest` 58/58、`AssistantApiTest` 11/11 均未改动即绿（契约与帧流不受提示词影响）；`node .canvas-tmp/exp-t9-audit.cjs` 第三节改报「system 含 200 字（T14 已放宽）」、`AUDIT RESULT: PASS (0 违规)`。
- 如实说明：带钥匙的真机实例跑的是改提示词之前的构建，本轮**没有**再拉一次真机验证 200 字上限的实际效果（要重跑得请用户再输一次钥匙）；改动面只是一个送模型的字符串常量与规格口径，单元层已钉死。
- 用户同批拍板的另两事：① 消息列表不自动滚到底 → **另开变更**修（不在本清单内，本次未动前端）；② 审查项 2 的“按长度/URL 硬拦”方案被否决，改为放宽上限（即本条）；审查项 5（缺字段时 prompt 里出现字面 null / 循环未按 count 封顶 / substring 可能劈开代理对）与审查项 6（四种失败共用一个 null）仍未做，待将来提案。

## T13 归档（⚠️ 待用户验收确认后才可执行）

- [x] 用户明确验收通过后：delta 合入 `openspec/specs/ai-planning-chat/spec.md`；基线 1.8 补 BOCHA_API_KEY 门控与博查免费档事实 + 修订记录（1.5/1.7 不动）；变更目录移至 `openspec/changes/archive/<YYYY-MM-DD>-add-assistant-experience-search/`；AGENTS.md 助手描述补「经验搜索接地」。
- 验收：归档前必须拿到用户肯定答复；未确认前本条保持未勾选。
- 执行记录（2026-12-09）：用户已明确回答「验收通过，可以归档」（同批拍板：浓缩上限改 200 字——即 T14，已先完成并全量回归绿；滚动问题另开变更）。已按顺序做完：① 先合规格——delta 整体合入 `openspec/specs/ai-planning-chat/spec.md`（637 行 / 41622 字节，与 delta 哈希相同，Requirement 由 17 条增至 21 条，既有 17 条正文未改）；② 基线 1.8 补 `BOCHA_API_KEY` 双钥匙门控与博查免费档事实 + 第 6 节增 v14 修订记录（1.5/1.7 因零新 schema / 零新端点而不动）；③ AGENTS.md 三处同步（已交付清单增「经验搜索接地」、backend 行补经验分支口径、本地运行增双钥匙说明）；④ 最后整目录移入 `archive/2026-12-09-add-assistant-experience-search/`（含 `验收截图/` 6 张图 + 探针原文）。