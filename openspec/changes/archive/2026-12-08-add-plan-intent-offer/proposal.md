# Proposal: add-plan-intent-offer

## Why

- 现在进计划流程要用户自己先点「制定计划」按钮；但用户natural 的做法是在聊天框直接说"帮我制定一份每天阅读的计划"。当前这句话会落进 A4 拆解模板或 RAG 问答，得不到计划流程，入口与用户直觉错位。
- 用户提议（2026-12-08  brainstorming 定稿）：去掉按钮，只留发送；系统识别到计划意图就**主动问一句**"要不要做计划"，由用户点选确认，而不是让用户先找入口。
- 价值：入口零学习成本；识别错了也有"不用，就聊聊"一键化解，无副作用；保持有人在环（问而不自动执行）。

## What Changes

1. **意图识别**：填钥匙时每条提问先经一次模型意图判断（"是不是要为某目标制定/安排计划"，只答 是/否）；判断异常按"否"处理走原回复。不填钥匙时退窄口径说法清单（制定计划/做个计划/帮我制定/想养成 等），不碰既有 A4 拆解词表。
2. **主动询问**：识别为计划意图时，回复流只推一句固定问话「看起来你想定个计划，要我帮你做一份吗？」+ 收尾帧带 `planOffer=true` 标记；前端据此在该条回复下画［好，做计划］［不用，就聊聊］。
3. **两条出路**：点"不用"→ 前端带 `skipPlanIntent=true` 重发原话，走原回复管线（不再识别）；点"好"→ 进既有计划流程，原话预填进目标框可修改。询问句保留在对话历史里，按钮选过即消失。
4. **入口收敛**：移除输入行「制定计划」按钮，输入行只剩输入框 + 发送。
5. **契约增量**：`AssistantAskRequest` 增可空 `skipPlanIntent`；`AssistantFrame` 增可空 `planOffer`（仅收尾帧可为 true）；帧顺序契约不变；baseline 升 v12、并行契约升 v1.5、快照重导、前端类型重生成。

## Impact

- **specs**：`ai-planning-chat`（新增「计划意图识别与主动询问」Requirement；流式回复帧契约补 planOffer 字段；多轮携带补 skipPlanIntent 与"不用"重发历史口径；A1 短路让位于意图询问的优先级说明）；`api-type-alignment`（两个新可空字段生成约束）。`homepage-goals-tab` / `visual-theme` 不变（按钮与卡片全用既有 token）。
- **code**：backend `assistant/rag/PlanIntentClassifier`（新）、`RagConfig`（新 bean）、`AssistantService`（意图前置分支 + offer 帧）、`AssistantAskRequest` / `AssistantFrame`（各增一可空字段）；frontend `assistantApi`（返回 planOffer、发送带 skip 标记）、`AssistantPage`（去按钮、offer 按钮组、好/不用编排、预填）。
- **破坏性变更**：无对外破坏——两新字段均加性可空；既有 reply 帧顺序、A1–A6 模板、计划两段确认流程不变。移除「制定计划」按钮属用户明确决策的 UI 收敛。
- **前置依赖**：建立在 `add-case-grounded-plan-flow` 之上（计划流程 UI 与端点）；**归档顺序串行**：该变更须先归档合入 specs，本变更 delta 以合入后的 spec 为基线（baseline 4.3）。该变更验收确认仍待用户给出。