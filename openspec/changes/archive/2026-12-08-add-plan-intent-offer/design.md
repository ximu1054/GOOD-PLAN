# Design: add-plan-intent-offer

## 0. 前置与依赖
- 建立在 `add-case-grounded-plan-flow` 之上（计划流程 UI、plan 两端点、案例库）；**归档串行**：前一变更先合入 specs，本变更 delta 以合入后 spec 为基线（baseline 4.3）。
- 复用既有 reply 端点与帧写出胶水（`AssistantController.writeFrames`）、既有排播链与计划流程状态机；不新造端点。
- 用户在 brainstorming 已拍板三件事：① 填钥匙每条问 AI、不填钥匙认说法；② 只问不答（选"不用"才正常回答）；③ 去掉「制定计划」按钮。

## 1. 意图识别（后端）
- 新类 `assistant/rag/PlanIntentClassifier`：构造器收 `ChatModel`；`isPlanIntent(message)` 组 system+user prompt 调 `.call()`，system＝「你是『归队』打卡助手的意图判断器。判断用户这句话是不是想为某个目标制定或安排一份可执行计划（含"制定计划""帮我安排""想养成…习惯"这类说法）。只回答一个字：是 或 否。」；返回文本 trim 后以「是」开头即为 true。异常向上抛（同 RagReplyGenerator 先例），由 AssistantService catch 按 false 处理。
- `RagConfig` 增 `planIntentClassifier(ChatModel)` bean，同一 `@ConditionalOnExpression` 密钥门控。
- `AssistantService` 增 `@Nullable PlanIntentClassifier` 注入；`ask()` 在 normalize/trim 之后、**A1 无目标短路之前**插入意图分支：`skipPlanIntent != true` 且识别为真 → 返回 offer 帧；否则走既有 compose。识别＝有 classifier 时调模型（catch RuntimeException → false + warn 脱敏），无 classifier 时命中说法清单。
- 说法清单（窄口径，不碰 A4 拆解词表）：`制定计划 / 做个计划 / 做一份计划 / 帮我制定 / 帮我计划 / 帮我安排 / 想养成 / 出个计划`。
- offer 帧＝`chunk(OFFER_TEXT)` + `offerEnd()`；`OFFER_TEXT`＝「看起来你想定个计划，要我帮你做一份吗？」（固定模板，过展示禁令）。意图询问优先于 A1：无 active 目标时计划流程仍可用（草案照常、willArchive=null）。

## 2. 契约增量（加性、可空）
- `AssistantAskRequest` 增 `Boolean skipPlanIntent`，`@Schema(nullable = true, requiredMode = REQUIRED)`；null/false＝正常识别，true＝跳过识别直接走原回复管线。
- `AssistantFrame` 增 `Boolean planOffer`，同可空写法；`chunk()`/`end()` 工厂该字段为 null；新工厂 `offerEnd()`＝`{type:end, text:null, planOffer:true}`。**帧顺序契约不变**（0 至多 chunk 后恰一个 end）；planOffer=true 只出现在 offer 回复的收尾帧。
- baseline 升 v12（1.5 两 schema 结构行更新、1.7 不变、修订记录）；并行契约升 v1.5（5.1/5.2/8.1/9.1/附录 A 均无新增——offer 非错误分支、无新枚举、无新端点/函数名；13 节登记）；`openspec/contracts/openapi.json` 重导；前端 `gen:api` 重生成。
- 前端 `askAssistant` 签名增第四参 `skipPlanIntent = false`、返回 `Promise<{ planOffer: boolean }>`（函数名不变，9.1 冻结不破坏）；`planOffer` 取自生成物帧字段，不手写后端结构。

## 3. 前端行为与界面
- 输入行移除「制定计划」按钮，只剩输入框 + 发送（用户拍板）。
- `stream()` 成功且 `planOffer=true` → `offerPending=true`：thread 卡片末条助手行（询问句）下渲染按钮组［好，做计划］(pill/pill-sm)［不用，就聊聊］(pill-outline/pill-sm)，busy 时禁用；选过即 `offerPending=false` 按钮消失，询问句留在历史。
- 好 → `planGoal=lastQuestion`（原话预填可修改）、`planStage='input'`，进入既有两段确认流程，零额外请求。
- 不用 → 问话行保留在屏上（留历史），追加一条空助手行承接新回复；`stream(lastQuestion, turns.slice(0,-2) 过滤空行, skip=true)` 重发：用户消息不重复上屏，发送历史不含 offer 行与本轮提问（同 retry 口径）；回复正常逐字上屏。
- offer 轮失败走既有失败/重试口径；重试不带 skip（可能再次 offer，属预期）。
- 视觉：按钮与行全用既有 v2 token / 七级字阶 / 既有胶囊变体，不新增色相与动效。

## 4. 降级矩阵
| 情形 | 行为 |
| --- | --- |
| 无钥匙 + 说法命中 | offer（固定问话 + 按钮） |
| 无钥匙 + 说法未命中 | 既有 A1–A6 原样 |
| 有钥匙 + 分类器「是」 | offer |
| 有钥匙 + 分类器「否」 | 既有回复管线（RAG/模板）原样 |
| 有钥匙 + 分类器异常/超时 | 按「否」走原管线 + warn 脱敏日志 |
| `skipPlanIntent=true` | 跳过识别，原管线 |
降级不泄堆栈/SQL/类名/密钥；offer 文案过展示禁令；既有 reply 降级矩阵整体不变。

## 5. 取舍与被否方案
- 被否：新增 `plan-offer` 帧类型 → 改帧顺序契约；改用收尾帧加性标记。
- 被否：前端按问话文案匹配猜 offer → 隐式耦合；改用显式 `planOffer` 字段。
- 被否：一次模型调用同时返回意图+回复 → 动回复生成与护栏链路；改用独立小调用。
- 被否：保留按钮当备胎 → 用户明确拍板去掉。
- YAGNI：不做意图缓存、不做多意图分类、不做置信度阈值、不做说法清单配置化。
- 代价（已告知用户）：有钥匙每条消息多一次模型调用（复用既有 3s/20s 超时与 retry=2），回复慢几秒；误识别由「不用」一键化解。

## 6. 契约对照（baseline 自检）
- 复用 1.2 主目标口径 / 1.6 可空写法 / 1.7 端点惯例：是；新 DTO 名：无新增类名（仅既有两 record 加字段），不撞 1.5。
- 不改主目标口径、不改已固化 spec 的他方 Scenario；ai-planning-chat delta 只动本能力范围（帧契约字段、多轮携带、A1 优先级说明 + 新 Requirement）。
- 前端类型由 gen:api 生成、零手写：是。交叉评审：无其他在途提案（前一变更待归档，串行顺序已声明）。

## 7. spec delta 指引
- `ai-planning-chat`：新增 Requirement「计划意图识别与主动询问」（识别双路、offer 帧、好/不用两出路、按钮收敛、降级矩阵、优先级）；「流式回复端点与请求契约」补 skipPlanIntent 与 planOffer 字段语义；「多轮上下文的携带与裁剪」补"不用"重发历史口径；「回复生成」补意图询问先于 A1 的说明。
- `api-type-alignment`：补两新可空字段的生成 Scenario。