# Tasks: add-ai-planning-chat

> 前置：提案三件套经用户确认后才允许开始 T1 之后的实现（`spec-driven-workflow`）。
> 每个涉及行为的任务走 TDD（RED → GREEN → REFACTOR），RED 必须有真实的失败输出证据，完成并验证后才勾 `- [x]`。
> 后端可执行路径：本机 PATH 无 mvn，须前置 `C:\Users\10549\.m2\wrapper\dists\apache-maven-3.10.2\...\bin`（见项目环境记录）；PowerShell 语句分隔用 `;`。
> 全程零写入：任何任务不得新增/修改 `schema.sql`、`data.sql`，不得写 `goal` / `check_in` / `nudge`；冒烟造数须在冒烟后恢复种子态。

## 规格

- [x] T1 spec delta 落盘：把 design 第 4 节的四份增量写成本变更目录下 `specs/ai-planning-chat/spec.md`、`specs/homepage-shell/spec.md`、`specs/api-type-alignment/spec.md`、`specs/visual-theme/spec.md`（只含本变更新增/修改的 Requirement 与 Scenario，措辞用"系统 SHALL"现在时）。
  验收：四条 delta 齐备（新增 1 份能力 + 修改 3 份既有）；`homepage-shell` 增量只含「底部导航切换面板」「图标底部导航」两条，`visual-theme` 增量只含「形状与阴影」一条 Scenario；无「即将上线」占位恢复、无新色相、无 streak 类数字。

## 后端

- [x] T2 规则单测先行（RED）：新建 `assistant/AssistantServiceTest`（Mockito mock `GoalRepository` / `CheckInRepository`，同 review/U8 先例），覆盖 design 2.4 全部分支与 2.3 裁剪四条：A1 无目标、A2（有/无 mini_action 两种）、A3（`dueDays` 按创建日收窄：目标今天创建 → 1；创建 20 天 → 7；`checkedDays=0` 仍正常回复不报错）、A4（mini+anchor / 仅 mini / 无 mini 三种）、A5 承接（末条 assistant 以追问句结尾才触发；追问句在中间位置不触发；同时命中 A2 关键词时 A2 抢占）、A6 兜底（尾句恰为 A5 触发条件）、优先级（同句命中 A2+A4 取 A2）、切帧（两句 → 2 个 chunk + 1 个 end；单句 → 1 个 chunk + 1 个 end；标点归前段、空段丢弃）、裁剪（传 12 条只用后 10 条 / 非法 role 忽略 / 单条 600 字截到 500 / history 为 null 视为空列表）、空 message 抛 400。另加措辞审计断言：六条模板所有分支文本 SHALL NOT 含「漏」「连续」「坚持」「加油」「失败」「streak」。运行并确认失败原因是功能未实现（非编译/导入错误）。
  验收：测试运行输出为 RED，且失败信息指向缺失的类/方法。
- [x] T3 实现（GREEN）：新增 `assistant` 包 —— `AssistantAskRequest`（内嵌 `AssistantTurn`）、`AssistantFrame`（DTO 按 design 2.1 标注 nullable/REQUIRED）、`AssistantService.ask(...)`（纯规则 + 裁剪 + 切帧，返回 `List<AssistantFrame>`；读既有主目标查询与 `findByGoalIdAndActualDateBetweenAndStatus`，**不改仓储接口**，**不定义任何接口/策略抽象**）。`mvn test -Dtest=AssistantServiceTest` 全绿。
  验收：单测全绿；无新增 Maven 依赖；无 `schema.sql` / `data.sql` 改动。
- [x] T4 流式端点与集成测试（RED→GREEN）：先写 `assistant/AssistantApiTest`（`@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate` 读原始响应文本，同 `ApiDocsTest` 先例，不用 MockMvc），断言：状态 200、`Content-Type` 含 `text/event-stream`、响应体按空行分帧后每帧以 `data:` 开头、帧序列为 N 个 `type:"chunk"` 收尾一个 `type:"end"`（`text` 为 null）、各 chunk 的 `text` 拼接等于单测同一输入下的整句、空 message → 400 且响应体不含堆栈/SQL/内部类名、请求前后 `goal` 与 `check_in` 行数不变（零写入护栏）。再实现 `AssistantController`（`POST /api/home/assistant/reply`，`produces = TEXT_EVENT_STREAM_VALUE`，返回 `ResponseEntity<StreamingResponseBody>`，按 120ms 常量节流并逐帧 flush，`@Operation/@ApiResponse` 声明见 2.6）。
  验收：`AssistantApiTest` 全绿；全量 `mvn test` 绿（既有测试零回归）。
- [x] T5 契约暴露验证（RED→GREEN，R1 落点）：新建（或在 `AssistantApiTest` 内补）契约测试，拉 `/v3/api-docs` 断言：`paths["/api/home/assistant/reply"].post` 存在、其 200 响应 content 含 `text/event-stream` 键、该 schema（解析 `$ref` 后）具备 `type` 与 `text` 属性、`components.schemas` 含 `AssistantAskRequest` / `AssistantTurn` / `AssistantFrame`、`AssistantFrame.text` 表达 null 语义、`AssistantAskRequest.history` 可空。
  验收：测试绿且证据来自真实 `/v3/api-docs` 输出。**若不绿**：停止实现，按 design 2.6 回到本提案修订声明方式并经用户确认，**禁止**改为前端手写类型。

## 类型对齐（与后端同一次变更，硬规则）

- [x] T6 重新生成前端类型：本地起后端（默认 8080）→ `cd frontend; npm run gen:api`，确认 `src/lib/api-schema.d.ts` 新增上述三个 schema 与 1 个 path，且既有 schema 零变化；`npm test` + `npm run build` 绿。同时按并行契约 10.2 重导 `openspec/contracts/openapi.json` 快照（diff 仅含本变更新增）。
  验收：生成物 diff 逐项可指认；`history` 生成为 `AssistantTurn[] | null`、`text` 生成为 `string | null`。

## 前端

- [x] T7 `assistantApi`（RED→GREEN）：`assistantApi.test.ts` 先断言——URL 与方法、请求体字段名（`message` / `history`）、每个 `chunk` 帧按序回调 `onChunk`、收到 `end` 后 resolve、未知 `type` 帧被忽略、非 2xx / 网络异常 / 流未收到 `end` 三种情况均抛「发送失败，请重试」、跨边界半帧缓冲正确（把一帧拆两次喂入）。再实现 `assistantApi.ts`（类型仅 `components['schemas'][*]` 别名，不手写字段；`fetch` + `getReader` + `TextDecoder`）。
  验收：单文件测试全绿，且测试通过构造假 `ReadableStream` 完成、不依赖真实后端。
- [x] T8 `AssistantPage`（RED→GREEN）：`AssistantPage.test.tsx` 覆盖——首屏空态引导语且**挂载未发请求**、输入并发送后用户消息立即上屏 + 助手占位「正在想…」、`onChunk` 每次回调后助手行文本变长（断言出现两个不同长度的中间态）、发送在途输入框与按钮禁用、空输入提交显示「请填写要问的内容」且不调 `askAssistant`、失败时显示「发送失败，请重试」+「重试」且点击重发同一句、失败前已收到的半句保留且不重复上屏用户消息、多轮后历史按 `{role,text}` 顺序传给 `askAssistant`（断言第二次调用的 `history` 含第一轮两句）、页面文本不含「漏」字与「连续」。再实现 `AssistantPage.tsx`（复用 `PanelCard` / `Button` / `cn`；消息行只用 `ink / on-ink / pill / card / hairline` 与 `text-body-md` / `text-label-sm`；无新滚动容器、无 `fixed` / `sticky` / `z-`）。
  验收：单文件测试全绿；组件与测试内不出现色板外 token 与越级字号类。
- [x] T9 导航与 App 接线（RED→GREEN）：`App.test.tsx`（及必要时的 `BottomNav.test.tsx`）补断言——导航含 5 个入口且「助手」非弱化、点击「助手」展示对话面板（输入框可见）并 `aria-current=page`、其余入口取消选中、切到进度/目标/复盘时 `askAssistant` 未被调用、默认仍选中「今日」、激活项悬停字色类断言含 `hover:text-on-ink`。再实现 `BottomNav.tsx`（`TabId` 加 `'assistant'`、`items` 加第 5 项，图标取 lucide-react 实际存在的线稿图标：优先 `Bot`，该版本不可用时退 `Sparkles`，以编译通过为准）与 `App.tsx` 分支。
  验收：全量前端测试 + `npm run build` 绿。

## 收尾与验收

- [x] T10 视觉与文案走查：grep `frontend/src` 确认新增文件只用 v2 色板 token 与七级字阶；grep 后端模板确认无「漏」「连续」「坚持」「加油」「失败」；核对 `visual-theme` 的展示禁令与「块级状态三件套」文案口径（失败文案固定句式、空态不留白）。
  验收：三项检查有命令输出为证；发现的问题在本次变更内修完，不留 TODO。
- [x] T11 端到端冒烟（真实前后端，逐场景留证据）：覆盖 ①有目标且填了最小动作+锚点 → 问「从哪开始」；②同一会话连着两句：先兜底追问、再答时间（验证多轮承接真的生效）；③说「今天太累了」；④问「这周做得怎么样」；⑤归档目标后的无目标态（冒烟内操作后须恢复种子态）；⑥停后端后发送 → 行内失败提示 + 重试恢复；⑦**逐段到达**：同一轮回复在不同时间点截到不同长度文本（至少 2 张不同中间态截图，验证 R2 未被代理缓冲吞掉）；⑧移动视口（≤480px）5 入口标签不截断、dock 不遮挡末条消息与输入行。
  验收：截图存入本变更目录 `验收截图/`；数据库回到种子态（`goal` / `check_in` / `user_settings` 行数与冒烟前一致）；R2 若确认被缓冲，按 design 风险条目回到提案修订而非现场绕过。

### T11 冒烟记录（证据与偏差，如实登记）

环境：后端 `mvn -o spring-boot:run`（:8080）+ 前端 `npm run dev`（:5173），数据库为本地 `kuajing` 种子态。

| 场景 | 证据 | 实测回复（逐字） |
| --- | --- | --- |
| ①有目标+最小动作+锚点，问「从哪开始」 | `验收截图/assistant-02-start.png` | 睡前把手机放到门外 就固定挂在「22:30 躺下之后」之后，只做 把手机放到门外。（A4） |
| ②同一会话连着两句（兜底追问→答时间） | `assistant-03-followup.png` → `assistant-04-continue.png` | 第一句落 A6「…你每天大概能留出多少时间？」，第二句说「半小时」后落 A5「按你说的「半小时」…先固定连着22:30 躺下之后做三天再说。」→ 多轮承接确认生效 |
| ③说「今天太累了」 | `assistant-05-tired.png` | A2「今天状态不好就用最小动作顶着：把手机放到门外。…断了不算输，回来接着算。」 |
| ④问「这周做得怎么样」 | `assistant-24-trace.png`（含逐帧文本记录） | A3「睡前把手机放到门外 近 7 天打卡 3 / 7 天。想调一调的话，把每天那一下再降一档比多加天数更管用。」 |
| ⑤归档目标后的无目标态 | `assistant-11-nogoal.png` | A1「现在还没有进行中的目标。先去目标页创建一个，我再帮你把它拆成 15 秒能做完的动作。」 |
| ⑥停后端发送→失败→重试恢复 | `assistant-29-fail.png`（POST 状态码 500）→ `assistant-30-recovered.png`（同页不刷新点「重试」后 POST 200） | 失败屏逐字：`从哪开始` / `正在想…` / `发送失败，请重试` / `重试`；恢复后回复即 A4 文案，用户气泡仍只 1 条，失败提示与「重试」按钮消失，占位被正文替换 |
| ⑦逐段到达 | `assistant-24-trace.png`（页面 rAF 只读采样浮层）+ 探针输出 + 集成测试 `chunksAreSeparatedByPushIntervalSoTextArrivesIncrementally` | 同一条气泡文本随时刻变化：`t=0 无气泡 → t=5619ms「正在想…」 → t=5636ms「…近 7 天打卡 3 / 7 天。」 → t=5753ms 完整两句` |
| ⑧移动视口 420×860 | `assistant-09-mobile-nav.png`、`assistant-10-mobile-full.png` | 5 个入口标签全部完整可见、单行不截断；滚到底时末条消息与输入行未被 dock 遮挡 |

R2（Vite 代理是否吞掉流式）实测结论：**未被缓冲**。探针（`fetch` + `getReader()` 记录每块到达时刻，脚本用完已删）输出：

```
[direct-8080]      +172ms chunk1 / +291ms chunk2 / +291ms end
[vite-proxy-5173]   +13ms chunk1 / +136ms chunk2 / +136ms end
```

数据库种子态核对：冒烟前后均为 `goal=4 / check_in=11 / user_settings=1`，`goal 9001` 冒烟内被临时归档后已恢复为 `status=active, archived_at=NULL`；助手端点全程零写入（另有 `AssistantApiTest.assistantReplyReadsWithoutWritingAnyRow` 做自动化护栏）。

**偏差与如实说明（不影响结论，但记录在案）**：
1. 场景⑦没有拿到「两张不同中间态的实拍截图」。原因：整段增长窗口约 250ms（两段 chunk 间隔 120ms），而浏览器截图工具单次耗时 ≈1s，`assistant-06-partial.png` 与 `assistant-07-final.png` 字节数完全相同（59366），证明实拍连拍抓不到中间态。改用同一条气泡的 rAF 逐帧文本采样（上表⑦的三个不同时刻文本）+ 到达时刻探针 + 集成测试耗时断言作为等效证据，且未改动 120ms 常量（改常量属超范围改动）。
2. 场景⑥的第一次尝试由子代理用 `window.fetch` 拦截器伪造 500 得到失败态（`assistant-19-fail.png` / `assistant-20-retry-ok.png`），**方法不合格，不作为验收证据，也未归档**；本记录采信的是随后真实停后端的两轮（`assistant-29-fail.png` → `assistant-30-recovered.png`）。
3. 冒烟中发现三处 spec 未覆盖的观感问题，处置见下方「T12 回归与审查记录」的审查表（#3 失败态气泡、#5 message 截断、附加项文案读感三项待用户裁决；不可达的 `disabled` 已按 YAGNI 规则删除）：
   - 失败态下助手气泡仍显示「正在想…」，与下方「发送失败，请重试」并存，读起来矛盾（spec 只规定"收到首段前显示等待提示"与"已收到文本保留"，未规定零 chunk 失败时该气泡怎么显示）。
   - 「重试」按钮的 `disabled={sending}` 在真实调用链里不可达（`stream()` 在请求开始就把 `failed` 复位，失败块连同按钮一起卸载）。→ T12 审查复核后按 YAGNI 硬规则当场删除该多余属性（行为无变化，前端全量测试与构建重跑绿）。
   - 模板拼接的中文读感：A4「睡前把手机放到门外 就固定挂在「22:30 躺下之后」之后」、A5「先固定连着22:30 躺下之后做三天再说」缺分隔、出现「之后…之后」叠词（与展示禁令规避「连续」一词的取舍有关，改文案要同步改 design 2.4 模板与单测断言）。
- [x] T12 全量回归 + 代码审查：`mvn test` 全绿、前端 `npm test` + `npm run build` 全绿；按 design 第 4 节逐 Scenario 建"场景 → 测试/冒烟项"映射表，指认不出落点的即为遗漏并当场补；对照本提案做越界检查（无 spec 之外的功能、无预留抽象、无未使用的配置项）。
  验收：映射表覆盖 delta 全部 Scenario 且每行有测试名或截图名；全量测试数字有输出为证。
- [x] T13 归档（用户 2026-12-07 验收后下达 `/opsx:archive`；T14–T19 增补已完成并全量回归绿）：合入 `openspec/specs/`（新建 `ai-planning-chat`，替换 `homepage-shell` 两条、`api-type-alignment` 新增一条、`visual-theme` 一条 Scenario）；基线追加 v9、并行契约追加 v1.3（内容见 design 第 5 节）、`openspec/contracts/openapi.json` 定稿（T6 已重导，本次沿用）、`AGENTS.md` 接口组数与已交付清单同步；目录移入 `openspec/changes/archive/2026-12-07-add-ai-planning-chat/`（含 `验收截图/`）；一并清理根目录残留的空 `add-weekly-review-card/` 目录。

## 归档前遗留（写进历史，不遮掩）

用户在下达 `/opsx:archive` 前取消了对 T14–T19 增量的代码复审派发，并直接选择归档。以下是因此**未被验证或未被处理**的三项，均不阻塞已交付行为，但归档后需靠新变更跟进：

1. **T14–T19 无归档前复审**。T12 那次 code-reviewer 只覆盖到当时的实现；之后的六条模板重写、`quoted()` / `isSentenceEnd()`、逐字排播状态机（`queueRef` / `shownRef` / `timerRef` / `finishedRef`）与失败补齐路径**未经过第 2 人审查**。已知的同类先例是这个组件此前两次“测试全绿但状态不可达 / 同屏矛盾”的缺陷都出在复审阶段。
2. **“卸载即停链”无测试用例**。design 3.4 第 4 条写明了切 tab 卸载时必须 `clearTimeout` 停链，实现里也写了，但 `AssistantPage.test.tsx` 没有一条断言锁住它（可用假时钟断言卸载后无残留定时器）。属测试缺口，不是已知缺陷。
3. **逐拍滚动的副作用未评估、T19 后的异常链路未重跑真机**。`useEffect(..., [turns, failed])` 现在每吐一个字就滚一次到底部（178 字约 178 次），用户在那几秒内往上翻看前文会被持续拽回；此为 design 3.4 已写的“逐字追平”口径的直接结果，但副作用无人评估。同时，零 chunk 失败、重试恢复、无目标态这三条只在 T11 按旧节奏实拍过，T19 把节奏改慢后**只靠组件假时钟用例覆盖，没重跑浏览器演练**。

## T12 回归与审查记录

### 全量测试数字（真实输出）

- 后端 `mvn -o test`：`Tests run: 167, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（本次变更新增 `AssistantServiceTest` 26 例 + `AssistantApiTest` 8 例）
- 前端 `npm test`：`Test Files 20 passed (20)` / `Tests 211 passed (211)`（新增 `assistantApi.test.ts` 8 例 + `AssistantPage.test.tsx` 13 例 + `App.test.tsx` 2 例 + `BottomNav.test.tsx` 1 例）
- 前端 `npm run build`：`✓ 2255 modules transformed` / `✓ built in 1.18s`

### Scenario → 落点映射表（覆盖 4 份 delta 全部 38 个 Scenario）

| 能力 | Scenario | 落点 |
| --- | --- | --- |
| ai-planning-chat | 进入助手面板 | `App.test.tsx`「点击助手展示对话面板并更新选中态」+ 截图 `assistant-01-empty.png` |
| ai-planning-chat | 首屏为空态 | `AssistantPage.test.tsx`「首屏为空态且挂载未发请求」+ `App.test.tsx`「切到助手面板本身不发对话请求（壳不取数）」+ 截图 `assistant-01-empty.png` |
| ai-planning-chat | 正常流式返回 | `AssistantApiTest.replyStreamsChunkFramesThenEndFrame` |
| ai-planning-chat | 回复按整句切段 | `AssistantServiceTest.twoSentenceReplySplitsIntoTwoChunksPlusEnd` / `halfWidthSentenceMarksAlsoEndASegment` / `chunkTextsConcatenateToFullReply` |
| ai-planning-chat | 空提问 | `AssistantApiTest.blankMessageIsRejectedBeforeStreamStarts` + `AssistantServiceTest.blankMessageIsRejected` |
| ai-planning-chat | 首轮无历史 | `AssistantApiTest.missingOrNullHistoryStillCompletesStream` + `AssistantServiceTest.missingHistoryIsTreatedAsEmpty` |
| ai-planning-chat | 只读不写库 | `AssistantApiTest.assistantReplyReadsWithoutWritingAnyRow` + T11 数据库行数核对 |
| ai-planning-chat | 回复逐段变长 | `AssistantPage.test.tsx`「文字按节拍逐字增长，句间有呼吸，最终等于完整回复」/「第一个字上屏之前只显示等待提示」/「等待提示沿用已有的加载呼吸」+ `AssistantApiTest.chunksAreSeparatedByPushIntervalSoTextArrivesIncrementally` + 截图 `assistant-41…45-typed.png`（23→80→124→155→178）与 `assistant-51…55-slow.png`（9→29→55→159→178） |
| ai-planning-chat | 在途禁用 | `AssistantPage.test.tsx`「发送在途禁用输入框与发送按钮」 |
| ai-planning-chat | 失败保留半句 | `AssistantPage.test.tsx`「失败时行内提示并保留半句，用户消息不重复上屏」/「重试用同一句重发且不新增用户消息」+ 截图 `assistant-29-fail.png` → `assistant-30-recovered.png` |
| ai-planning-chat | 重试从干净文本重新开始 | `AssistantPage.test.tsx`「重试成功后助手气泡只留新的完整回复」/「重试的 history 不带本轮提问」（审查严重项 #1 / 中等项 #2 补测） |
| ai-planning-chat | 超出条数上限 | `AssistantServiceTest.historyLongerThanTenTurnsKeepsOnlyLastTen` + `historyWithinTenTurnsIsKept` |
| ai-planning-chat | 非法角色被忽略 | `AssistantServiceTest.turnsWithUnknownRoleAreIgnored` + `AssistantApiTest.unknownRoleInHistoryIsIgnoredWithoutBreakingReply` |
| ai-planning-chat | 超长文本截断 | `AssistantServiceTest.historyTextLongerThanFiveHundredIsTruncated` |
| ai-planning-chat | 未收到任何文本就失败时不残留等待提示 | `AssistantPage.test.tsx`「一个片段都没收到就失败时不残留等待提示」（T14） |
| ai-planning-chat | 超长提问同样截断 | `AssistantServiceTest.messageLongerThanFiveHundredIsTruncatedInReply`（T16 核对：实现早已存在，本次补进规格而非补代码） |
| ai-planning-chat | 文字未吐完前不能发下一句 | `AssistantPage.test.tsx`「文字未吐完前输入仍禁用，吐完才恢复」（T17，假时钟） |
| ai-planning-chat | 失败时已收到的文本立即补齐 | `AssistantPage.test.tsx`「失败时已收到的文字立即补齐，不再慢慢吐」（T17 护栏用例，当前实现下天然成立，见下方 T17–T18 记录） |
| ai-planning-chat | 刷新后不残留 | `AssistantPage.test.tsx`「首屏为空态且挂载未发请求」（重挂即空态）+ 无 `schema.sql` / 表变更（git status 可证）+ T11 走查实录（页面重挂后对话消失） |
| ai-planning-chat | 想放弃时给降级动作 | `AssistantServiceTest.tiredMessageSuggestsExistingMiniAction` / `tiredMessageWithoutMiniActionAsksToFillOne` + 截图 `assistant-05-tired.png` |
| ai-planning-chat | 问近况时报事实 | `AssistantServiceTest.progressQuestionReportsRecentDays` / `progressQuestionCountsDowngradedDayAsChecked` + 截图 `assistant-24-trace.png`（近 7 天打卡 3 / 7 天） |
| ai-planning-chat | 目标刚创建时收窄分母 | `AssistantServiceTest.progressQuestionNarrowsDueDaysForFreshGoal` |
| ai-planning-chat | 情绪与拆解同时命中时优先情绪 | `AssistantServiceTest.emotionKeywordWinsOverBreakdownKeyword` + `noGoalWinsOverEmotionKeyword` |
| ai-planning-chat | 承接上一问（多轮生效） | `AssistantServiceTest.answersPreviousFollowUpQuestion` + 截图 `assistant-03-followup.png` → `assistant-04-continue.png` |
| ai-planning-chat | 追问句不在末尾时不承接 | `AssistantServiceTest.doesNotContinueWhenFollowUpIsNotLastAssistantTurn` |
| ai-planning-chat | 措辞审计 | `AssistantServiceTest.everyBranchAvoidsForbiddenWords` + `AssistantPage.test.tsx`「页面文本不出现被禁措辞」+ T10 grep 输出 |
| ai-planning-chat | 视觉不越界 | T10 审计（新文件 class 提取逐项对照 `index.css` 的 token 与七级字阶；唯一任意值 `max-w-[86%]` 已改 `max-w-3/4`） |
| ai-planning-chat | （补）分派表其余分支 A1 / A4 / A6 | `AssistantServiceTest.withoutActiveGoalGuidesToCreateOne` / `breakdownQuestionWithAnchorAndMiniAction` 等三例 / `unmatchedMessage*` 两例 + 截图 `assistant-11-nogoal.png`、`assistant-02-start.png`、`assistant-03-followup.png` |
| homepage-shell | 切换到进度 | `App.test.tsx`「点击进度展示进度完整页并更新导航选中态」（既有） |
| homepage-shell | 切换到目标 | `App.test.tsx`「点击目标切换到目标面板并更新导航选中态」/「无目标时点击去创建目标切换到目标 tab」（既有） |
| homepage-shell | 切换到复盘 | `App.test.tsx`「复盘入口展示周报面板并选中」/「切到进度或目标不调 getReview」（既有） |
| homepage-shell | 切换到助手 | `App.test.tsx`「点击助手展示对话面板并更新选中态」/「切到助手面板本身不发对话请求（壳不取数）」 |
| homepage-shell | 查看底部导航 | `App.test.tsx`「底部导航五个入口各带图标」+ `BottomNav.test.tsx`「五个入口含助手，选中时同样为实心胶囊且保留反白悬停色」 |
| homepage-shell | 切换 tab 选中态跟随 | `BottomNav.test.tsx`「激活入口必须显式声明悬停时仍为反白色…」/「未激活入口不铺黑底…」+ `App.test.tsx`「未选中导航入口为弱化色而非透明度弱化」 |
| homepage-shell | 移动视口下入口不挤压 | 截图 `assistant-09-mobile-nav.png`、`assistant-10-mobile-full.png`（420×860） |
| homepage-shell | 不出现占位入口 | `App.test.tsx`「底部导航无同伴入口与即将上线文案」（既有） |
| api-type-alignment | 流式端点的帧类型可生成 | `AssistantApiTest.apiDocsDeclaresStreamFrameSchemaForAssistantEndpoint`（拉真实 `/v3/api-docs`）+ T6 生成物 diff（`api-schema.d.ts` +56 / -0） |
| api-type-alignment | 前端不手写推送体 | `assistantApi.ts` 帧与入参类型均为 `components['schemas'][*]` 别名（grep 可证），无手写 interface / `any` |
| visual-theme | 查看任一内容面板（助手） | `AssistantPage.tsx` 复用 `PanelCard`（`rounded-card border-hairline bg-card shadow-card`）+ 截图 `assistant-08-thread.png`、`assistant-10-mobile-full.png` |

### 越界检查结果

- `git status --porcelain` 文件清单与本变更 tasks 逐项对应：新增 `assistant` 包（4 主 + 2 测）与前端 4 文件，改动 `App.tsx` / `App.test.tsx` / `BottomNav.tsx` / `BottomNav.test.tsx` / `api-schema.d.ts` / `openapi.json` + 变更目录。**无 `schema.sql` / `data.sql` / `pom.xml` / `package.json` 改动**（零新依赖、零库表变更）。
- 无预留抽象：`AssistantService` 无接口/策略类；120ms 为包内 `private static final` 常量而非配置项；无未使用导出与参数。
- 本变更内已做的两处 YAGNI/DRY 收尾：删除「重试」按钮上不可达的 `disabled={sending}`（实跑证实失败块在重发开始时整体卸载）；A4 不复用目标体检的 `ceil(n/5)`（第 2 次出现且语义不同，按规则容忍重复）。

### 代码审查结论与处置

| 级别 | 问题 | 处置 |
| --- | --- | --- |
| 严重 #1 | 部分失败后点重试会把新整条回复追加到旧半句后面 | 已修（TDD：先 RED 后清空末条助手行）+ 已补 spec Scenario |
| 中等 #2 | `retry()` 传的 history 含本轮提问（与 `send()` 口径不一致） | 已修（TDD）+ 已写进 Requirement 正文 |
| 中等 #3 | 零 chunk 失败时助手气泡仍显示「正在想…」与失败提示并存 | 用户裁决“重发前清空” → **T14 已修**（TDD）+ 已补 spec Scenario |
| 轻微 #4 | `split()` 未支持半角 `!?`（design 2.2 明确要求） | 已修（TDD）+ delta 补「回复按整句切段」Scenario |
| 轻微 #5 | `normalizeMessage` 把 `message` 也截到 500（design 只写了 history） | 用户裁决“补进规格保留” → **T16 已入规格**（design 2.3 第 5 条 + Requirement 正文 + Scenario），代码未动 |
| 轻微 #6 | 用户原话含句末标点时，下一段会以逗号开头 | 不改：切帧口径按 design 执行，拼接无损 |
| 轻微 #7 | 用户自填 `mini_action` / `anchor` 含禁词会被回显 | 不改：禁令针对系统措辞；记录在案 |
| 附加 | A4/A5 模板拼接中文读感生硬（「之后」叠词、「连着22:30」缺分隔） | 用户裁决“本轮顺手改通顺” → **T15 已修**（design 2.4 六条模板重写 + 定稿口径入 spec） |

## 验收后增补（用户 2026-12-07 裁决，T13 归档前完成）

三项裁决均已写进 `design.md`（§2.3 第 5 条、§2.4 模板定稿与文案口径、§3.2 两条 bullet）与 `specs/ai-planning-chat/spec.md`（Requirement 正文 + 新 Scenario），以下任务只负责实线与证据。

- [x] T14 失败态不残留等待提示（RED→GREEN）：先在 `AssistantPage.test.tsx` 新增用例——`askAssistant` 未回调任何 chunk 直接 reject，断言失败提示「发送失败，请重试」存在且 `queryByText('正在想…')` 为 null，同时保留既有「收到半句后失败则半句保留」用例不变（验证只影响空行）。运行确认 RED。再在 `AssistantPage.tsx` 的 `turns.map` 里，当本轮助手行为空文本且不在途时不渲染该 `<li>`。验收：新用例绿且旧用例零回归；确认「发送在收到首段前仍显示等待提示」的既有用例依旧绿（不能一刀切去掉占位）。
- [x] T15 回复模板文案改通顺（RED→GREEN）：先按 design 2.4 定稿改 `AssistantServiceTest` 与 `AssistantApiTest` 的相关断言（A2 有 mini：「…顶着：「背 5 个单词」。」结尾为「这个目标断了不算输…」；A3：去目标名后的 ASCII 空格；其余 contains 按新模板校对），运行确认失败原因均为旧模板文案不匹配；再改 `AssistantService` 的 `tired / progress / breakdown / sized / fallback` 五个方法体为新文案。验收：`mvn -o test -Dtest=Assistant*Test` 全绿；`everyBranchAvoidsForbiddenWords` 继续覆盖六条模板全部分支；切帧断言（A2/A3/A6 两句→2 chunk + end；A4 三态各自句数）与新模板实际句数一致。
- [x] T16 message 截断补进规格并核对实现：规格层（design 2.3 第 5 条 + spec Requirement/Scenario）已落盘；本任务只需核对现有实现与测试已覆盖该口径（`normalizeMessage` 空→400、>500 截断；`AssistantServiceTest.messageLongerThanFiveHundredIsTruncatedInReply`），并把该 Scenario 补进 T12 映射表的落点列。若发现无对应断言则补测试；验收：有真实测试运行输出为证，且不新增任何未被测试引用的代码。

- [x] T17 前端逐字排播节奏（RED→GREEN）：先把 `AssistantPage.test.tsx` 改用假时钟（`vi.useFakeTimers()`）锁住节奏，新增/改写断言：① 刚发送完、推进 0ms 时仍只有「正在想…」，无任何字符上屏；② 推进 400ms（低于约定 600ms）仍无首字，推进到 600ms 后出现首字；③ 再推进一个字节拍只多一个字，最终等于整段；④ 后端已 resolve 但文字未吐完时输入框与发送按钮仍禁用，最后一个字上屏后才恢复；⑤ 失败时未排完的已收到文本一次性补齐，页面文本等于收到的全部。运行确认 RED（失败原因指向当前实现是收到即整段上屏）。再按 design 3.4 实现：三个常量 + `queueRef/shownRef/timerRef/finishedRef` 状态机、`appendDelta` 改为 `enqueueSegment`、禁用条件扩为 `sending || typing`、T14 的空行不渲染条件改为 `!sending && !typing`、失败补齐、卸载 `clearTimeout`。**既有用例的口径变化（不得为了变绿而删用例，只改推进方式）**：「一轮结束后恢复可用并清空输入框」「重试的 history 不带本轮提问」「第二轮把上一轮问答作为历史带上」原先用“输入框解禁”当作轮次结束信号，改为先推进假时钟跑到吐字结束再断言；「每段文本到达后助手行逐段变长」改为逐字节拍断言；「一个片段都没收到就失败时不残留等待提示」保持不动并必须继绿。
  验收：`AssistantPage.test.tsx` 全绿且无用例被跳过/删除；不改动后端任何文件（grep 确认 `backend/` 无 diff）；组件内不出现 `animate-` / `blink` / `keyframes` 等循环动画。（本条“零 `animate-`”验收已由 T19 按用户新裁决放宽为“只允许既有的 `animate-pulse` 用于等待提示”，原记录保留不删）
- [x] T18 节奏回归与实拍取证：`npm test` + `npm run build` 全量重跑；在真实页面上用同一句提问拍到“只有等待提示”“局部文字”“完整回复”三个时刻（逐字节奏持续 ≈2s，比 T11 场景⑦ 的 250ms 窗口易拍得多，可直接实拍而不再依赖 rAF 采样）；把 T15/T17 后的新 Scenario 补进映射表。验收：三张截图进 `验收截图/`，全量测试数字有输出为证。

## T14–T16 增补记录（证据）

### TDD 输出（均为真实运行结果）

| 任务 | RED | GREEN |
| --- | --- | --- |
| T14 | `npx vitest run src/components/AssistantPage.test.tsx` → `Tests 1 failed | 13 passed (14)`，失败信息 `expected document not to contain element, found <span class="text-label-sm text-muted">正在想…</span>`（指向渲染未改，非测试自身错误） | 同命令 → `Test Files 1 passed (1)` / `Tests 14 passed (14)`；旧用例「发送后立即上屏用户消息与助手占位」（在途仍显等待提示）与「失败时行内提示并保留半句」均未回归 |
| T15 | `mvn -o test -Dtest=AssistantServiceTest` → `Tests run: 27, Failures: 10`（10 例均为新模板文案断言），`BUILD FAILURE` | 同命令 → `Tests run: 27, Failures: 0` + `BUILD SUCCESS`；`mvn -o test -Dtest=AssistantApiTest` → `Tests run: 8, Failures: 0` + `BUILD SUCCESS` |
| T16 | 不适用（无新代码）：核对确认 `normalizeMessage` 早已空→400 / >500 截断，`AssistantServiceTest.messageLongerThanFiveHundredIsTruncatedInReply` 已在上述 27 例中绿 | — |

### 全量回归（T14–T16 后重跑）

- 后端 `mvn -o test`：`Tests run: 168, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（较 T12 的 167 多 1 例，为 T15 新增的 `breakdownQuestionDoesNotStackTheAnchorTailWord`）
- 前端 `npm test`：`Test Files 20 passed (20)` / `Tests 212 passed (212)`（较 T12 的 211 多 1 例，为 T14 新增用例）
- 前端 `npm run build`：`✓ 2255 modules transformed` / `✓ built in 1.16s`
- `git status --porcelain` 复核：仍无 `schema.sql` / `data.sql` / `pom.xml` / `package.json` 改动；T15 只改模板方法体与断言，不改 DTO，因此 `api-schema.d.ts` 与 `openapi.json` 本轮未重导（契约无变）

### 定稿文案实跑（真实后端 :8080 + 前端 :5173，浏览器取证实物逐字）

种子目标：title=「睡前把手机放到门外」、mini_action=「把手机放到门外」、anchor=「22:30 躺下之后」（即 T11 冒烟时被投诉的那组数据）。

| 分支 | T11 旧文案（已过期） | T15 定稿文案（截图实测） |
| --- | --- | --- |
| A4 | 睡前把手机放到门外 就固定挂在「22:30 躺下之后」之后，只做 把手机放到门外。 | 睡前把手机放到门外：22:30 躺下之后，只做「把手机放到门外」这一小步。（`assistant-31-copy-a4.png`） |
| A3 | 睡前把手机放到门外 近 7 天打卡 3 / 7 天。想调一调的话，把每天那一下再降一档比多加天数更管用。 | 睡前把手机放到门外近 7 天打卡 3 / 7 天。想调一调的话，把每天那一下再降一档，比多加天数更管用。（`assistant-32-copy-a3.png`） |
| A5 | 按你说的「半小时」，睡前把手机放到门外 就压到 15 秒的那一下：把手机放到门外。先固定连着22:30 躺下之后做三天再说。 | 按你说的「半小时」，睡前把手机放到门外就压到 15 秒的那一下：「把手机放到门外」。接下来三天，都在「22:30 躺下之后」这个时点做一遍。（`assistant-33-copy-a5.png`） |
| A6 | …当前盯的是把手机放到门外。 | 我先按现在的目标答一句：睡前把手机放到门外当前盯的是「把手机放到门外」。你每天大概能留出多少时间？（同 `assistant-33-copy-a5.png`） |

**如实说明两点**：
1. 本表左列是 T11 当时写下的实测逐字回复，拍摄于 T15 改文案之前，所以上方「T11 冒烟记录」里的①②③④行与截图 `assistant-02/03/04/05/24` 展示的是旧文案；场景结论（哪条规则命中、流式到达、零写入、失败恢复）仍然成立，仅措辞已被 T15 替换，新文案以上表与 `assistant-31/32/33` 为准。
2. A6/A3 的定稿模板把目标名后紧跟中文（不加空格），在种子数据这类“目标名本身就是一个句子”时读起来仍偏紧（如“睡前把手机放到门外当前盯的是…”）。这是 design 2.4 “目标名直接连写”口径的直接结果，属文案层可再优化的点，本次按已确认口径实现，未自行改成「」包裹（那会推翻刚定的定稿口径）。

## T17–T18 逐字节奏记录（证据）

背景：T11 已完成后用户验收反馈“句子出现得太快，不像在有思考地回答”，根因是后端只切 2 段、段间 120ms，整轮 ≈250ms 内全部到达并上屏。用户选定方案 A（前端排播，不改后端）。

### TDD 输出（真实运行结果）

- RED：`npx vitest run src/components/AssistantPage.test.tsx` → `Tests 3 failed | 14 passed (17)`，三条失败分别是 `Unable to find an element with the text: 正在想…`（首拍前占位已被整段替换）、`Unable to find an element with the text: 第`（无逐字中间态）、`expected false to be true`（resolve 后立即解禁）。失败原因均指向“收到即整段上屏”的旧实现，非测试自身错误。
- GREEN：同命令 → `Test Files 1 passed (1)` / `Tests 17 passed (17)`。
- 全量：前端 `npm test` → `Test Files 20 passed (20)` / `Tests 215 passed (215)`（较 T15 后的 212 多 3 例，全部为节奏用例）；`npm run build` → `✓ 2255 modules transformed` / `✓ built in 1.19s`。
- 本轮未碰后端：`AssistantService.java` / `AssistantController.java` / 帧 DTO / 120ms 常量零改动，因此不重跑 `mvn -o test`（上一轮 168 例全绿仍为有效结果），也不重导类型与契约快照。
- **如实说明**：17 例中“失败时已收到的文字立即补齐”一条在旧实现下也已成立（旧行为本来就是收到即全部显示），因此它不是 RED→GREEN 驱动的断言，而是防止新排播把“失败”变成“继续慢慢吐”的回归护栏，在此登记而不是掩盖。
- 旧用例口径按 T17 约定调整（未删除、未 `skip` 任何用例）：三条以“输入框解禁”当轮次结束信号的用例，改为先推进假时钟跑到吐字结束再断言。
- 组件内无循环动画：grep `animate-|blink|keyframes` 零命中（仅保留输入框既有的 `transition-colors` 单次边框过渡，为上一轮已存在的样式）。

### 真实页面实拍取证（两个回合，如实记录）

第一回合（同一句短提问，失败）：`assistant-4x` 之前的 `type-1…4.png` 拍到“全文 + 发送按钮仍禁用”。原因：浏览器截图工具单次往返就 ≈1–2s，而短回复整轮只约 2.3s，镜头始终落在那个窗口之外。该组图**不作为节奏证据**，但“文字已全而按钮仍禁用”这个状态组合只可能出现在新实现（`typing` 未完）里，反证新代码已生效。

第二回合（不改代码，改用长提问把回复拉到 178 字，整轮≈ 5.5s）：真实页面连拍，同一条助手气泡的可见字符数随时刻增长：

| 截图 | 可见字符数 | 状态 |
| --- | --- | --- |
| `assistant-41-typed.png` | 23 | 首句刚开头 |
| `assistant-42-typed.png` | 80 | 逐字途中 |
| `assistant-43-typed.png` | 124 | 逐字途中 |
| `assistant-44-typed.png` | 155 | 接近段末 |
| `assistant-45-typed.png` | 178 | 已完整 |
| `assistant-46-typed.png` | 178 | 与上一张同一终态（字节数相同 77087，不构成中间态） |

序列 23 → 80 → 124 → 155 → 178 为四个互不相同的中间态 + 一个终态，全程走真实前后端（`POST /api/home/assistant/reply` 两次 200），未注入脚本、未伪造响应。这同时补上了 T11 场景⑦ 当时只拿到 rAF 采样、没拿到两张实拍中间态的那个偏差。

## T19 二次节奏调整（用户 2026-12-07 二次验收裁决）

用户反馈两点：① 思考停顿仍不够明显（举例“转圈显示一秒”）；② 每秒 38 字的吐字还是有点快。经查 `.qoder/rules/styling-conventions.md` 第 42 行禁止新增循环动效，已向用户说明并改选“等待提示用全站已有的 `animate-pulse` 呼吸”（用户二选一中选该项），吐字取每秒约 18 字。

- [x] T19 思考期拉长 + 吐字放慢 + 等待呼吸（RED→GREEN）：先把 `AssistantPage.test.tsx` 的节奏常量改为 `FIRST = 1100` / `CHAR = 55` / `PAUSE = 260`（逐字时间轴按新值重算），并新增一条断言：在途时等待提示节点的 class 包含 `animate-pulse`；运行确认 RED（失败原因指向旧常量与新 class 缺失）。再改 `AssistantPage.tsx`：`FIRST_BEAT_DELAY = 1100`、`CHAR_INTERVAL = 55`（`SENTENCE_PAUSE` 不变），等待提示 `<span>` 加 `animate-pulse`。**不得新增 `@keyframes`、不得引入 spinner、不得改 `.qoder/rules/` 下的硬规则**。验收：`AssistantPage.test.tsx` 全绿且无用例被跳过/删除；`index.css` 零 diff；全量 `npm test` + `npm run build` 绿；真实页面实拍至少两个不同中间态并核算整轮时长。

### T19 证据

- RED：`npx vitest run src/components/AssistantPage.test.tsx` → `Tests 4 failed | 14 passed (18)`，四条失败分别为 `expected 'text-label-sm text-muted' to match /animate-pulse/`（无呼吸）、两次 `Unable to find an element with the text: 第`（旧常量下该时刻早已多吐若干字）、`expected false to be true`（旧节奏先跑完、输入框提前解禁）。
- GREEN：同命令 → `Tests 18 passed (18)`。
- 全量：`npm test` → `Test Files 20 passed (20)` / **`Tests 216 passed (216)`**（较 T18 后的 215 多 1 例，即呼吸外观断言）；`npm run build` → `✓ 2255 modules transformed` / `✓ built in 1.16s`。
- 硬规则核对：`git status --porcelain frontend/src/index.css` 输出为空（**零改动、未新增 `@keyframes`、未引入 spinner**）；`AssistantPage.tsx` 内 grep `animate-` 仅 1 处命中（等待提示的 `animate-pulse`）；`.qoder/rules/` 未动。
- 来源更正：本变更此前把动效约束写成“visual-theme 动效禁令”，实际条文在 `.qoder/rules/styling-conventions.md` 第 42 行；design 3.4 与 proposal 的引用已改对，spec 的「助手文案与视觉约束」同步写明“除已特许的 `animate-pulse` 外不得循环动效、不得新增 keyframes”，消除了旧文本与骨架呼吸并存表面的矛盾。
- 实拍（真实前后端，同一段 178 字长提问，未注入脚本）：`assistant-51-slow.png` … `assistant-55-slow.png`，同一条气泡可见字符数 **9 → 29 → 55 → 159 → 178**，单调递增无回退；吐字期间发送按钮与输入框持续禁用，到第 6 张（14s 后）才恢复可用——与设计值 `1100 + 178×55 + 260 ≈ 11.2s` 吻合。
- **如实说明两点**：① 六张图都没拍到“只有等待提示、尚无正文”的那一帧，原因是截图工具单次往返就大于 1.1s 的思考期（DOM 快照确认「正在想…」确实渲染过）；该窗口的硬证据是组件用例「等待提示沿用已有的加载呼吸」与「第一个字上屏之前只显示等待提示」（假时钟断言 1100ms 内无字符）。② slow-3→slow-4 跨了 104 字，说明该次截图往返约 5–6s，工具耗时不稳定，不拿它当节奏度量，只用作“存在多个不同中间态”的定性证据。
