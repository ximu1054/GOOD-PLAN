# Proposal: add-case-grounded-plan-flow

## Why

- 现助手 RAG 只接地「用户自己的数据」，回答"你现在怎么样"；但"该怎么办/怎么定计划"仍靠模型通用知识，建议泛泛、不贴合本产品「反放弃」打法（最小动作 / 锚点 / 断了回来接着算）。
- 用户提议：预置一批**计划案例**当"教练手册"，对照用户输入的目标 + 真实数据检索案例，生成案例接地的计划；经**两段确认**后落地执行。
- 价值：计划建议更具体、更贴合产品打法；把 RAG 从"接地问答"扩展为"接地规划"，且执行有人在环确认、不自动驾驶。

## What Changes

1. **案例知识库**：新增自制案例语料（classpath seed，非外部文档），存入**独立案例向量库**（与事实向量库分离），检索配额互不挤占；案例按"一条案例一篇"组织（不切块）。
2. **计划草案端点**（只读 RAG）：`POST /api/home/assistant/plan/draft`，输入目标文本 → 检索案例 top3 + 事实 top2 → 模型生成计划文本 → 过输出护栏；失败退内置简版计划。
3. **提案端点**（只读）：`POST /api/home/assistant/plan/proposal`，把确认后的计划转成**结构化目标字段** `{title, description, miniAction, anchor}` + 「是否需归档当前目标」提示；模型 JSON 解析失败退确定性映射。
4. **两段确认流程**（助手面板内）：输入目标 → 草案 → 用户确认 → 提案（含归档提示）→ 用户再次确认 → 执行。
5. **执行复用现有接口**：第二次确认后，前端编排「归档当前 active 目标（若有）+ 创建新目标」，**不新造写库端点**；尊重单进行中目标约束与断签无损（归档不删打卡）。
6. **全链路降级**：无密钥 / 模型失败 / 护栏拦截时，草案退内置简版计划、提案退确定性字段、执行不依赖 AI，流程仍可走完。

## Impact

- **specs**：`ai-planning-chat`（新增案例库 / 检索配额 / 草案 / 提案 / 两段确认 / 执行复用 / 降级 Requirement）；`api-type-alignment`（新 DTO）；`visual-theme`（确认卡片只用既有 token）；`shared-contract-baseline` 升 v11（新端点 / schema）。`homepage-goals-tab` **不变**（复用 create / archive）。
- **code**：backend `assistant/rag`（案例库服务 + 案例生成器）、`assistant`（plan 两端点）、`RagConfig`（案例 bean）；`resources/rag-cases/cases.json`；frontend `AssistantPage` / `assistantApi`（计划流程 + 确认卡片 + 执行编排）。
- **破坏性变更**：无。既有 `reply` 端点与 goals 端点行为不变；纯新增能力。
- **前置依赖**：建立在 `add-assistant-rag-knowledge-base`（检索 / 灌注 / 护栏 / 降级）之上；该变更已于 2026-12-08 归档，前置已满足。