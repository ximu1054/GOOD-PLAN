# Design: add-ai-planning-chat

## 方案总述

新增 `assistant` 包提供**只读流式端点** `POST /api/home/assistant/reply`：请求体带本轮问题与浏览器持有的最近若干轮历史；服务端按固定规则模板组装一句回复（读主目标与近 7 天打卡事实，纯函数、无外部调用），再用 Spring MVC 自带的异步流式输出（`StreamingResponseBody`）把回复按句切成多帧、以 SSE 帧格式逐段推送，末帧标记结束。前端新增 `assistantApi.ts`（`fetch` + 流读取 + SSE 子集解析）与 `AssistantPage.tsx`（消息流 + 输入行，渲染在 `main` 内容流内），底部导航加入第 5 个真实入口「助手」。

无表结构变更、无 `data.sql` 变更、无新增 Maven / npm 依赖、零写入。真模型接入随下一变更，替换点只有 `AssistantService` 内部那一个生成回复的私有方法。

## 1. 契约对照

### 1.1 对 baseline 第 1 节（已固化事实）

| 条目 | 结论 | 说明 |
| --- | --- | --- |
| 1.1 目标数据模型 | **遵循** | 只读既有字段 `title` / `mini_action` / `anchor` / `created_at` / `status`；不新增、不修改。`anchor` 本次确需读取（拆解建议要引用用户自己填的锚点，见 2.4 A4），属只读，不构成契约扩张（`anchor` 早已在 `GoalResponse` 中对外）。 |
| 1.2 主目标选取口径 | **遵循** | 复用 `findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`；不改口径，无 4.2 连带修订清单。 |
| 1.3 统计口径 | **遵循（并刻意避开措辞冲突）** | 本轮回复只说「近 {dueDays} 天打卡 {checkedDays} / {dueDays} 天」，**不出现「完成率」字样**：1.3 的完成率分母锚定「目标创建日起算的应打卡天数」，而本能力用的是滚动近 7 天窗口，若沿用"完成率"三字会与已固化口径打架。`dueDays = min(7, today − goal.created_at.toLocalDate() + 1)`，与 1.3「起点为目标创建日」同源，不产生第二套应打卡日定义。 |
| 1.4 打卡记录 | **遵循** | 已打卡 = `status=done` 按 `actual_date` 去重（含降级）；**不新增仓储查询**——直接复用 `CheckInRepository.findByGoalIdAndActualDateBetweenAndStatus(goalId, today−6, today, "done")`（基线：新增查询前先确认能否复用）；不区分是否补签（补签只在展示层区分，本能力纯文本，无格子）。 |
| 1.5 已占用 schema 名 | **遵循** | 新名 `AssistantAskRequest` / `AssistantTurn`（内嵌 record）/ `AssistantFrame` 逐一对照 baseline 1.5 + api-conventions §5 + 并行契约附录 A 全量名单查重，均不撞名。 |
| 1.6 可空字段约定 | **遵循** | `AssistantFrame.text` 在末帧为 null → 标 `@Schema(nullable = true, requiredMode = REQUIRED)`，由 `OpenApiNullabilityConfig` 自动规范化为 `anyOf[string, {type:"null"}]`（该配置通用遍历，新 DTO 自动适用）→ 前端得 `text: string \| null`；其余字段一律 `requiredMode = REQUIRED`。 |
| 1.7 端点命名惯例 | **遵循** | `POST /api/home/assistant/reply`——挂 `/api/home/**`，`assistant` 为资源组、`reply` 为动作子路径（先例：`POST /api/home/goals/checkup`）；路径不带 userId、无版本前缀、非动词资源名。 |
| 1.8 运行环境事实 | **遵循** | 不改端口 / 数据源 / 初始化配置 / springdoc 版本；无新表。流式测试沿用随机端口，不占 8080。 |
| 1.9 日期与时区 | **遵循** | 窗口语义全用 `LocalDate`，按服务端"今天"推导（与 review / nudge 同法）；不读取、不比较任何 DATETIME 字段（本轮不涉及补签判定），不引入新时区处理。 |
| 1.10 展示禁令 | **遵循（沿用周报的措辞收敛先例）** | 不出现 streak / 连续天数；**不出现「漏」字与漏卡计数**（全站唯一例外仍是断签横幅），A3 只报已打卡天数与分母；不标红、不叉号、不羞辱、不鸡汤、不催促；不新增例外条款。 |
| C1 / C2 / C3 | **遵循** | 目标 DTO 与主目标口径、应打卡日起点全部沿用已定稿值，不重定义。 |
| C4（区间参数风格） | **不适用 → 沿用精神** | 本端点为 POST + 请求体，无 query 参数；不混用路径参数与 query（与 C4 的"一次定死、不混用"一致）。 |
| C5 / C6 | **遵循** | `LocalDate` 语义；`/api/home/**`。 |
| C7（delta 拆分） | **遵循** | 见第 4 节，只动本能力涉及的三条 Requirement / 一条新增，串行归档无并发冲突（当前 `openspec/changes/` 无其他在途提案）。 |

### 1.2 对 parallel-dev-contract 第 1–10 节

| 条款 | 结论 | 说明 |
| --- | --- | --- |
| 1.1 / 1.3 / 1.4 DTO 与字段命名 | **遵循** | `XxxRequest` / `XxxResponse` 惯例；JSON 全 camelCase；无布尔字段，故 1.4 去 `is` 前缀条款不涉及。 |
| 1.5 端点命名 | **遵循** | 见上 1.7。 |
| 1.6 / 1.7 命名冻结 | **遵循** | 新端点、新函数名 `askAssistant`、新 schema 名一并写进本 design，并在归档时落进 9.1 冻结表与附录 A；落地后不"顺手改名"。 |
| 2.1–2.6 数据格式 | **遵循** | 无日期字段进 DTO（窗口在后端内部推导，只输出天数整数）；空集合场景不存在（帧序列必有 `end`）；「无目标」不用 4xx 表达——按 2.6 走 200 + 引导文案（A1 规则），只在 message 空白时用 400（写操作性质的入参非法）。 |
| 3 分页 | **不适用** | 无列表响应；历史由请求体携带且后端硬截断为最后 10 条（等价于容量上限，不引入分页参数）。 |
| 4 统一响应信封 | **遵循** | 不引入信封；错误 body 维持 `{ status, detail }`，前端不渲染 `detail` 原文。流式成功响应不是裸 DTO，属本契约未覆盖的新形态 → 由 4 节新增的 `api-type-alignment` Requirement + 本 design 2.2 定死，不改任何既有 JSON 端点行为。 |
| 5.1 后端错误分支 | **需追加** | 新增一条：`POST /api/home/assistant/reply` 的 message 去除首尾空白后为空 → 400（`ResponseStatusException`，中文原因，与 `GoalService` 先例同法）。归档时写进 5.1 表（该表为穷举承诺）。 |
| 5.2 前端映射 | **需追加** | 新增 `askAssistant` 的分支文案：网络异常 / 非 2xx / 流未到 `end` 就中断 → 「发送失败，请重试」（与 `goalsApi` 的「提交失败，请重试」同类口径）。**流程合规**：文案先进 5.2 表（即本 design 归档时的契约更新），再落代码。 |
| 6 幂等 | **遵循** | 只读端点，无副作用，可安全重试；不引入 `Idempotency-Key`；前端防重靠在途禁用输入（沿用 6.6），`useRemoteData` 的自动重试不适用于本端点（非 GET，见 3.1 说明）。 |
| 7 块级四态 | **遵循** | 首屏=空态（引导语）、在途=助手行占位、失败=行内提示 + 重试、成功=消息内容。措辞不使用 `idle/loading/error/success`；本面板不用 `useRemoteData`（它只支持一次性 GET 语义），改由组件自身管理流式状态，但四态判据与文案口径与 7.1 一致。 |
| 8.1 / 8.2 枚举 | **需追加** | 新增两组枚举值进 8.1 字典：`AssistantTurn.role ∈ user / assistant`、`AssistantFrame.type ∈ chunk / end`。8.2.5 现状维持：springdoc 生成为宽 `string`，不进 `OpenAPI enum`（与本文件 Q4 裁决一致）；前端按值分派、未知值走兜底（收到未知 `type` 时忽略该帧且不报错）。 |
| 9.1 / 9.2 函数名 | **需追加** | 端点 → 前端函数冻结为 `askAssistant`（文件 `assistantApi.ts`），符合 9.2「新端点函数名随端点一起写进表」。 |
| 10.1–10.7 Mock 与快照 | **遵循并追加缺口** | 契约源仍是 `GET /v3/api-docs`；本变更后需重导 `openspec/contracts/openapi.json` 快照（10.2）。测试期维持 `vi.mock` 打桩（10.5），不引入 msw。**缺口**：10.1「前端类型只允许来自生成物」对流式推送体无从落地——由本变更在 `api-type-alignment` 新增 Requirement 补齐（见 4 节第 3 条），实现手段是显式 OpenAPI 声明，见 2.2。 |
| 11.2 合流验收 | **遵循** | 归档前逐项勾选；本能力新增冒烟场景：逐帧到达（非一次性）、多轮承接、无目标态、失败重试、5 入口选中态与不遮挡。 |

## 2. 后端设计

### 2.1 DTO（OpenAPI 契约）

```java
// assistant/AssistantAskRequest.java
public record AssistantAskRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String message,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<AssistantTurn> history) {

    public record AssistantTurn(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role, // user | assistant
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String text) {}
}

// assistant/AssistantFrame.java —— 每一个 SSE 帧的 data 负载
public record AssistantFrame(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String type, // chunk | end
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String text) {}
```

- 嵌套 record 惯例与 `StatsResponse.DayCell` / `GoalCheckupResponse.GoalWarning` 一致（内类名独立进 `components.schemas`）。
- **请求侧 `history` 可空**（首轮无历史，前端传 `[]` 或不传）：标注 `@Schema(nullable = true, requiredMode = REQUIRED)` → 前端得 `history: AssistantTurn[] | null`，后端把 null 与缺字段一律视作空列表（避免前端为首轮造假数组）。
- 不返回内部量（不返回 `ruleHit`）：与 review 保留 `ruleHit` 不同，本能力的分派结果没有任何前端消费方，测试直接断言返回文本；加字段属 YAGNI。
- 不引入 `intent` / `action` 字段：无目标情形的引导靠文案完成（见 proposal Out of Scope）。

### 2.2 端点与流式实现

`POST /api/home/assistant/reply`，`produces = MediaType.TEXT_EVENT_STREAM_VALUE`，返回 `ResponseEntity<StreamingResponseBody>`。

- **为什么是 `StreamingResponseBody`**：它由 spring-boot-starter-web 自带、由 Spring MVC 的异步任务执行器在新线程里跑，**不需要引入 WebFlux / 响应式栈，也不需要手配线程池**（后端规则 §1 明令禁止为"将来用得上"引入依赖）。相比 `SseEmitter`，不必在返回前注册 emitter、也不必自己管理 complete 时机，写循环最直白。
- **帧格式**（SSE 子集，后端手写、前端手写解析，两边在同一份规格里定死）：每帧一行 `data:<AssistantFrame 的 JSON>\n\n`；不输出 `id:` / `event:` / 注释行；UTF-8，`Content-Type: text/event-stream;charset=UTF-8`。
- **切帧口径（定死、可单测）**：把回复文本按中文句末标点 `。` `！」` `？」`（含 `?` `!` 的半角形式一并支持）切段，标点归入前段；空段丢弃；无标点则整段一段。回复模板固定为 1–2 句 → **正常轮次产出 2 帧 `chunk` + 1 帧 `end`**，单句轮次为 1 帧 `chunk` + 1 帧 `end`。
- **推送节奏**：相邻 `chunk` 之间固定 `Thread.sleep(120)`（包内 `private static final` 常量，**不做配置项**、不读环境变量——YAGNI，观感足够且真机可观察到逐段到达）；`end` 帧不等待。每帧写完立即 `flush()`。
- **异常与中断**：流内抛错时不再补帧，让连接结束；前端按"未到 `end` 即结束 = 失败"处理（见 5.2 映射）。不引入重连、续传、`Last-Event-ID`。
- **异步超时**：沿用 Spring MVC 默认（30s），不新增配置——单轮回复总耗时上界为 2 帧 × 120ms + 查询，远小于默认值。
- 入参校验（写在 Service，与 spec Scenario 一一对应）：`message` 去空白后为空 → 400；`history` 为 null / 缺字段 → 视作空列表。

### 2.3 上下文裁剪（多轮"上下文管理"的落点）

`AssistantService` 收到请求后按顺序处理：

1. 丢弃 `role` 不属于 `{user, assistant}` 的条目，丢弃 `text` 为 null 的条目；
2. 只保留**最后 10 条**（更早的整段丢弃，不做摘要——摘要属真模型阶段能力）；
3. 单条 `text` 超 500 字符截断至 500；
4. 拼上下文：主目标（1.2 口径）+ 近 7 天 done 记录（2.4 的 `checkedDays` / `dueDays`）+ 裁剪后的历史，其中**历史只被 A5 规则消费**（取"最后一条 `assistant` 消息的文本"判断是否在追问时间）。
5. **提问本身也截断（验收后增补，用户 2026-12-07 确认）**：`message` 去首尾空白后为空 → 400；超 500 字符则截断至 500，与第 3 条同口径。理由：A5 会把用户原话逐字回显进回复，不截断会产出一句超长回复并挤掉逐段到达的观感。

裁剪结果写成单测断言（传 12 条 → 只用后 10 条；传非法 role → 忽略；传 600 字 → 截断），保证下一变更接入真模型时同一套裁剪口径可复用。

### 2.4 回复规则（定稿，纯函数、按序命中第一条即停）

内部量：`title` / `miniAction` / `anchor` 取自主目标；`checkedDays` = 近 7 天窗口内 done 去重日期数；`dueDays = min(7, today − createdAt.toLocalDate() + 1)`（目标今天创建 → 1）。

关键词集（对 `message` 做「包含」匹配，大小写无关，命中多条按本表顺序取先）：

| 规则 | 触发条件 | 回复模板（`\n` 仅表示两句，实际为一段文本内的换行由前端按段落渲染） |
| --- | --- | --- |
| A1 无目标 | 无 active 目标 | 「现在还没有进行中的目标。先去目标页创建一个，我再帮你把它拆成 15 秒能做完的动作。」 |
| A2 状态不好 | 命中 `不想 / 放弃 / 算了 / 太累 / 累了 / 没时间 / 没空 / 忙` | mini_action 非空：「今天状态不好就用最小动作顶着：「{miniAction}」。这个目标断了不算输，回来接着算。」<br>mini_action 为空：「先去目标页给「{title}」填一个 15 秒能完成的最小动作，状态差的日子用它顶着。断了不算输，回来接着算。」 |
| A3 问成色 | 命中 `进度 / 完成率 / 做得怎么样 / 表现 / 多少天 / 这周` | 「{title}近 {dueDays} 天打卡 {checkedDays} / {dueDays} 天。想调一调的话，把每天那一下再降一档，比多加天数更管用。」 |
| A4 问怎么开始 | 命中 `怎么开始 / 太大 / 拆 / 从哪 / 计划 / 安排 / 做不到 / 太多` | mini_action 与 anchor 均非空：「{title}：{anchor}，只做「{miniAction}」这一小步。」<br>mini_action 非空、anchor 空：「{title}：先只做「{miniAction}」，把它钉在每天必然发生的那件事之后。」<br>mini_action 空：「{title}：先降到 15 秒能做完的一件事，比如只打开材料看一行。定下来后填进目标的最小动作里。」 |
| A5 承接上一问 | A1–A4 全不命中，且裁剪后历史里**最后一条 assistant 消息**以「你每天大概能留出多少时间？」结尾 | 「按你说的「{message}」，{title}就压到 15 秒的那一下：「{miniAction 或 '打开材料看一行'}」。接下来三天，都在「{anchor 或 '每天同一件事'}」这个时点做一遍。」 |
| A6 兜底追问 | 以上全不命中 | mini_action 非空：「我先按现在的目标答一句：{title}当前盯的是「{miniAction}」。你每天大概能留出多少时间？」<br>mini_action 为空：「我先按现在的目标答一句：{title}还没定最小动作。你每天大概能留出多少时间？」（尾句即 A5 触发条件，形成可测的两轮闭环） |

**文案定稿口径（验收后增补，用户 2026-12-07 确认“本轮顺手改通顺”）**：

- 用户自填的值（`miniAction` / `anchor` / `message`）一律用「」包住，不再依赖空格做分隔；
- 目标名在中文句中直接连写（前后不插 ASCII 空格），**同一段回复里目标名最多出现一次**，需再次指代时改用「这个目标」或省略主语；
- 模板不得与 `anchor` 尾词叠用（旧 A4「挂在「{anchor}」之后」在 `anchor="22:30 躺下之后"` 时会读成「之后之后」），改用「{title}：{anchor}，…」的冒号一句读完；

- **A4 不重算拆解数字**：不复制目标体检里的 `ceil(n/5)` 逻辑（那是第 2 次出现同类语义，按 DRY 硬规则**容忍重复、不抽象**；且 A4 只引用用户已填的 `mini_action`，不做数字推导，形似而语义不同）。
- **措辞审计（硬断言，进单测）**：六条模板产出的所有文本 SHALL NOT 含「漏」「连续」「坚持」「加油」「失败」「streak」；允许出现的数字只有 `dueDays` / `checkedDays` / 「15 秒」「三天」这类动作量，不出现断签天数。
- 每条规则、每个分支、边界（`dueDays=1`、`checkedDays=0`、关键词同时命中 A2 与 A4 时 A2 抢占、A5 的历史必须位于末尾）都配一条 Java 单测。
- 已知不做的判定（写进 spec 同 review 先例）：不识别意图冲突的多意图长句、不做意图排序以外的语义打分、不处理用户一句里同时问进度又喊累时给出复合回复（A2 抢占，回复不含进度数字）。

### 2.5 AssistantService

`AssistantService.ask(AssistantAskRequest req)` → `List<AssistantFrame>`（先完整算出帧列表，Controller 负责逐帧写出与 sleep/flush）。读 `GoalRepository`（既有主目标查询）+ `CheckInRepository`（**仅复用既有方法，本次不改仓储接口**），不写库、不注入其它 Service、不定义任何接口或策略抽象（YAGNI：单实现；下一变更真模型接入时直接替换本方法体内的分派逻辑，签名与帧契约不变）。

### 2.6 契约暴露（本变更唯一的技术不确定点）

`AssistantFrame` 必须出现在 `/v3/api-docs` 的 `components.schemas` 里，否则前端就没有合法的类型来源（硬规则禁止手写）。手段：在 Controller 方法上加显式声明，让 springdoc 把它挂进 200 响应内容：

```java
@Operation(summary = "助手流式回复", responses = @ApiResponse(
        responseCode = "200",
        content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                schema = @Schema(implementation = AssistantFrame.class))))
```

**验证方式为测试先行**（tasks T5）：新建契约测试断言 `paths["/api/home/assistant/reply"].post.responses["200"].content` 含 `text/event-stream` 且其 schema（经 `$ref` 解析后）有 `type` / `text` 两个属性、`components.schemas` 含 `AssistantFrame` / `AssistantAskRequest` / `AssistantTurn`。
**若 springdoc 2.8.17 未把该 schema 收录**：按并行契约 11.3「停下改契约，不改代码」处理——回到本 design 修订（候选手段：把方法返回类型写成 `StreamingResponseBody` 并在同包加一个仅用于文档的 `@Operation` 引用，或改用 `@Schema(name=...)` 显式命名），**禁止**在前端手打 `AssistantFrame` interface。此判断以真实 `/v3/api-docs` 输出为准，不靠推断。

## 3. 前端设计

### 3.1 assistantApi.ts

```ts
import type { components } from '@/lib/api-schema'
export type AssistantAskRequest = components['schemas']['AssistantAskRequest']
export type AssistantTurn = components['schemas']['AssistantTurn']
export type AssistantFrame = components['schemas']['AssistantFrame']

askAssistant(message: string, history: AssistantTurn[], onChunk: (text: string) => void): Promise<void>
```

- `fetch('/api/home/assistant/reply', { method: 'POST', headers: {'Content-Type':'application/json'}, body })`，URL 走相对路径依赖 Vite 代理；不写端口。
- 帧解析：`res.body!.getReader()` + `TextDecoder('utf-8')`，按 `\n\n` 分帧、只取以 `data:` 开头的行、`JSON.parse` 成 `AssistantFrame`；跨 chunk 边界的半帧缓冲到下一次。未知 `type` 值忽略不报错（并行契约 8.2.5 前端防御）。
- `type === 'chunk'` 且有文本 → 调 `onChunk`；收到 `type === 'end'` → resolve。
- 失败：非 2xx、`fetch` 抛错、或流结束但未收到 `end` → 抛 `new Error('发送失败，请重试')`；`onChunk` 已推送的半句由调用方保留。
- **不用 `useRemoteData`**：该 hook 是一次性 GET 取数语义（成功即整份 data），与流式逐段追加不匹配；组件内自建 `sending` 状态，四态文案口径仍对齐并行契约 7.1。

### 3.2 AssistantPage.tsx

- **状态**：`turns: {role, text}[]`（组件内 `useState`，即"历史由浏览器持有"的落点）、`sending: boolean`、`failed: boolean`。发送时把用户消息压入 `turns`，同时把当前助手占位行压入并以 `onChunk` 增量追加。
- **首屏空态**：`turns` 为空 → 一张 `PanelCard`，内含一句引导「说说你要追的目标，或者哪里卡住了。」（空态不留白，对齐 visual-theme「块级状态三件套」）。
- **消息行**：用户消息右对齐 `bg-ink text-on-ink rounded-input`，助手消息左对齐 `bg-pill text-ink rounded-input`，均 `text-body-md` + `break-words`；只用 v2 色板内 token（ink / on-ink / pill / card / hairline），不新增色相、不新增强调色。
- **在途**：助手占位行显示 `正在想…`（`text-label-sm text-muted`，并带 `animate-pulse` 呼吸），收到首个 chunk 后替换为累加文本；期间输入框与发送按钮 `disabled`（对齐并行契约 6.6 的 UI 在途防重）。**实际排播节奏见 3.4**：文字不是一次性贴上去，而是先约 1.1s 思考期、再按固定节拍逐字上屏。
- **失败**：该轮末尾追加一行「发送失败，请重试」+「重试」按钮（`pill-outline` + `pill-sm`，文案与 BlockFallback 口径一致），点击用同一句问题重发；已收到的半句保留在上一条助手行里，不重复上屏用户消息。
- **失败态不残留等待提示（验收后增补，用户 2026-12-07 确认）**：若本轮**一个 chunk 都没收到**就失败，则该条空的助手行不渲染（不出现「正在想…」与「发送失败，请重试」同屏并存）；等待提示只在真正在途时出现。
- **重发从干净文本开始（代码审查严重项 #1 / 中等项 #2 修正）**：重发是重新生成整条回复而非续传，故点「重试」时先把该条助手行文本清回空（重发在途重新显示等待提示），新回复不叠加在旧半句后面；重发请求携带的 `history` 与首发同口径（不含本轮提问）。
- **输入行**：`<input>` + `Button`（`rounded-input` 输入框沿用 GoalsTab 的输入样式），**排在消息流之后随内容滚动**；点击发送或输入框内回车提交；`message.trim()` 为空 → 就地提示「请填写要问的内容」且不发请求（先例：GoalsTab 空目标名）。
- **滚动**：新消息与每个 chunk 到达后对末尾锚点 `scrollIntoView({ block: 'end' })`（先例：`App.tsx` 的 `focusRef` + `RejoinBanner`）；**不新增滚动容器、不新增 fixed/sticky、不新增 z-index**——消息流由 `main` 唯一滚动容器承载，`pb-28` 已保证不被 dock 遮挡。
- **不请求不渲染**：组件挂载时不发任何请求（面板本身无初始数据）；`App.test.tsx` 断言切到其他 tab 时 `askAssistant` 未被调用（壳不取数不变量）。

### 3.3 底部导航与 App 接线

- `BottomNav.tsx`：`TabId` 增加 `'assistant'`；`items` 追加第 5 项 `{ id: 'assistant', label: '助手', icon: Bot }`（lucide-react `Bot`，`size={20} strokeWidth={1.8}`），5 项仍 `flex-1` 等分、`max-w-120` 居中；选中态沿用 `bg-ink text-on-ink font-semibold` 并**保留上一变更修好的 `hover:bg-ink hover:text-on-ink`**（防止激活项悬停变黑底黑字）。
- `App.tsx`：新增 `tab === 'assistant'` → `<AssistantPage />` 分支（渲染在 `main` 内）；品牌栏保持在条件渲染之外；不恢复任何占位分支与「即将上线」文案。
- `App.test.tsx` 补断言：导航含「助手」第 5 入口且非弱化、点击展示对话面板（输入框可见）并 `aria-current=page`、切到进度/目标/复盘不触发 `askAssistant`、默认仍选中「今日」。

### 3.4 回复排播节奏（验收后增补，用户 2026-12-07 选定方案 A）

**问题**：后端整条回复只切 2 段、段间节流 120ms，实测两句在 ≈250ms 内全部到达并上屏，人眼只能看到「突然全有了」，等待提示也一闪而没，不像有东西在思考。

**取舍**：节奏由**前端排播**实现，不改后端推送节奏、不改帧契约、不动 120ms 常量。代价是内容其实先到齐、只按节奏上屏；收益是节奏可调、只碰一个组件、不引入真实等待。方案 B（后端推得更慢）被否：真实等待拉到 2s 以上，且要重做已完成的 R2 探针、T11 场景⑦ 与集成测试的耗时断言。

**三个节拍常量**（写在组件模块顶层，与后端 120ms 同样不做配置项）：

| 常量 | 取值 | 作用 |
| --- | --- | --- |
| `FIRST_BEAT_DELAY` | 1100ms | 从请求发出到第一个字上屏之间的思考期，保证等待提示真的看得见、看得出在“想”（用户 2026-12-07 要求“停顿一秒”；首版取 600ms 偏短） |
| `CHAR_INTERVAL` | 55ms | 逐字节拍（≈ 18 字/秒，接近中文默读速度；首版 26ms ≈ 38 字/秒被用户反馈“还是有点快”） |
| `SENTENCE_PAUSE` | 260ms | 一段吐完后的呼吸，让分句能被看出来 |

一轮 2 段共 45 字时总时长≈ `1100 + 45×55 + 260 ≈ 3.8s`。

**思考期外观**：等待提示「正在想…」本身带 `animate-pulse`（与 `BlockSkeleton` 同一种明暗节奏）——用户 2026-12-07 提的“转圈一秒”因 `.qoder/rules/styling-conventions.md` 第 42 行「动效为一次性，禁止循环闪烁/抖动/强位移」而不做 spinner，复用全站唯一被 visual-theme 特许的循环动效（骨架块 `animate-pulse`）表达等待，**不新增 keyframes、不改硬规则、不加无障碍标注**（它是给人看的节奏，不是新状态）。

**状态机**（组件内实现，不建 hook、不建抽象）：

- `queueRef: { text, index }[]` 已到达但尚未上屏的段（按到达顺序 push）；`shownRef: string` 已上屏全文（写入 `turns` 的唯一真源）；`timerRef` 单条 `setTimeout` 链；`finishedRef` 后端已收完（收到 `end` 或已失败）。
- 每拍：队首段还有未吐字符 → 追加 1 字到 `shownRef` 并同步进 `turns` 末条助手行，下一拍隔 `CHAR_INTERVAL`；该段吐完 → 出队，下一拍隔 `SENTENCE_PAUSE`；队列为空但未 `finished` → 隔 `CHAR_INTERVAL` 空转等下一段（不引入额外唤醒标志）；队列为空且已 `finished` → 停链并置 `typing = false`。
- `onChunk` 不再直接改 `turns`，而是 push 进 `queueRef`（原 `appendDelta` 改名 `enqueueSegment`）。

**四个与现有行为绑定的口径**：

1. **禁用输入**从 `sending` 扩为 `sending || typing`：后端 ≈250ms 就返回，而文字要吐到 ≈2s，吐字未完不得发下一句（否则上一句会被下一句覆盖）。
2. **等待提示可见期**同步扩为 `sending || typing`：第一个字之前的 600ms 仍显「正在想…」；T14 的空助手行不渲染条件相应从 `!sending` 改为 `!sending && !typing`。
3. **失败立即补齐**：本轮失败时不再排队，把已收到的剩余文本一次性上屏再给失败提示，同时满足「已收到文本保留」与「看到的等于收到的」；零 chunk 失败仍按 T14 不渲染空气泡。
4. **卸载即停链**：`useEffect` 清理函数 `clearTimeout` 并置 `finished = true`（切 tab 会卸载本组件，剩余文字丢弃——对话本就不落库）。

**约束**：只上屏文本，不加闪烁光标与任何新增循环动效元件（来源为 `.qoder/rules/styling-conventions.md` 第 42 行「动效为一次性，禁止循环闪烁/抖动/强位移」；上一版本误标为“visual-theme 动效禁令”，此处更正）；唯一的循环动效是已规格里特许的 `animate-pulse`，且只用在等待提示上；不新增色板 token 与字阶；每拍只改 `turns` 末条的 `text`，DOM 结构不变（不新增滚动容器 / fixed / sticky / z-index）；滚动仍由现有 `endRef` 的 `useEffect` 驱动，逐字追平。

## 4. spec delta（C7，实现阶段落盘到本变更目录 `specs/`）

1. **新增** `specs/ai-planning-chat/spec.md`：入口与导航第 5 项、端点与请求/帧契约（含 400 与 `history` 可空）、上下文裁剪四条、六条回复规则与优先级（含 A5 承接的 WHEN/THEN）、逐段呈现与占位/在途禁用/失败保留半句、首屏空态、视觉与措辞禁令、零写入承诺。
2. **修改** `specs/homepage-shell/spec.md`（以主规格现文本为基线，共两条 Requirement）：
   - 「底部导航切换面板」：入口清单「今日 / 进度 / 目标 / 复盘」四个 → 五个（加"助手"），并补 Scenario「切换到助手」（选中态跟随 + 取数由面板自身发起、壳不取数）。
   - 「图标底部导航」：`4 个入口等分` → `5 个入口等分`，图标清单加「助手」；新增 Scenario「移动视口下入口不挤压」（把风险 R4 变成可验收项：标签不截断、dock 不遮挡末条消息与输入行）；「不出现占位入口」Scenario 保持（仍只排除"同伴"）。
   - 「默认展示今日面板」「移动端优先布局」「品牌栏」「内容卡片基座」不动。
3. **修改** `specs/api-type-alignment/spec.md`：**新增一条 Requirement**「非普通 JSON 响应体的类型来源」——流式（`text/event-stream`）推送体与请求体 DTO SHALL 经显式 OpenAPI 声明进入 `components.schemas`，前端消费方 SHALL 以 `components['schemas'][*]` 别名引用，禁止手写推送体结构。配 1 个 Scenario（以 `/api/home/assistant/reply` 为例）。理由：这是"类型只来自生成物"硬规则的真实缺口，不是预留设计。
4. **修改** `specs/visual-theme/spec.md`（只一条 Scenario，Requirement 正文不动）：「形状与阴影」的 Scenario「查看任一内容面板」面板清单由「今日焦点、进度、目标或复盘面板」加为含「助手面板」。
5. **不修改**：`homepage-today-focus`、`homepage-checkin-action`、`homepage-goals-tab`、`homepage-progress-tab`、`homepage-progress-summary`、`homepage-rejoin-banner`、`homepage-nudge-card`、`weekly-review`、`http-server`。

## 5. 契约文档同步（归档时落地，非代码变更）

| 文档 | 追加位置 | 内容 |
| --- | --- | --- |
| `shared-contract-baseline.md` | 1.5 / 1.7 / 第 6 节 **v9** | 三个新 schema 名（含结构）；端点清单增至 15 个（新端点标注"流式 `text/event-stream`"）；v9 修订记录说明本轮不新增待定契约、不改 1.10（无新例外） |
| `parallel-dev-contract.md` | 5.1 / 5.2 / 8.1 / 9.1 / 附录 A / 第 13 节 **v1.3** | 新错误分支（空 message 400）；新前端映射（`askAssistant` → 「发送失败，请重试」）；新枚举字典（`role`、`type`）；新端点↔函数冻结行；三个已占用名 |
| `openspec/contracts/openapi.json` | 覆盖重导 | 后端起来后 `curl /v3/api-docs` 重导快照，diff 只含本变更新增 paths / schemas |
| `AGENTS.md` | 目录地图与后端接口清单 | 业务接口由六组增至七组（加 assistant），已交付清单追加本能力 |

## 6. 关键取舍

| 取舍点 | 选择 | 理由 |
| --- | --- | --- |
| 回答生成 | 后端固定规则模板，非大模型 | 用户拍板本轮用替身；D3 与周报先例一致；不新增依赖 / 密钥 / 出网，且不需要先改项目边界 |
| 上下文存放 | 浏览器持有 + 后端裁剪 | 加表就连带出一套会话生命周期规则（多会话、过期、清理），与"跑通链路"无关，属 YAGNI；后端裁剪逻辑正是真模型阶段要复用的部分 |
| 流式实现 | `StreamingResponseBody` + 手写 SSE 帧 | 属既有 starter-web 能力，不引入 WebFlux/响应式（后端规则禁止），不需要自己管线程池与 `complete()` |
| 消费方式 | `fetch` + ReadableStream，不用 EventSource | EventSource 只支持 GET，会把请求体（历史）塞进 query，违反"不混用参数风格"；fetch 方案在 Vite 代理与现代浏览器下均可用 |
| 帧粒度 | 按中文句末标点切，非按字符/token | 与替身的输出形态天然一致，可确定性地断言"至少 2 帧"；真模型接入后按其分片自然映射，无需改前端 |
| 帧节流间隔 | 写死 120ms 常量 | 做成配置项 / 环境变量属"预留当前用不上的东西"，被 YAGNI 禁止 |
| A3 措辞 | 说「近 N 天打卡 X / N 天」，不说「完成率」 | 滚动 7 天窗口与 1.3 已固化的完成率分母口径不同，用"完成率"三字会造出第二套口径并污染既有规格 |
| A4 与目标体检的关系 | 只引用用户已填的 `mini_action`，不复用 `ceil(n/5)` 推导 | 形似而语义不同（体检是干跑预警，助手是对话建议）；且 DRY 硬规则要求第三次重复才抽象 |
| 生成中断/取消 | 不做 | 替身单轮 < 1 秒，触发不到；真模型接入时随该提案重新评估 |
| 无目标时的跳转按钮 | 不做，靠文案引导 | 需要一个契约字段 + 一套枚举映射测试才做得对，收益不抵成本 |
| 输入框吸底 | 不做 | 吸底要 fixed/sticky，直接违反首页壳"新面板不得引入固定定位与高层级遮挡"的结构性不变量 |

## 7. 风险

1. **R1（中）流式帧 schema 是否被 springdoc 收录**——唯一的技术未知，处理方式与验证测试已写在 2.6；失败则改 design，不允许前端手写类型。
2. **R2（中）Vite 代理对 `text/event-stream` 的缓冲**——若代理攒齐整包再吐，前端看不到逐段到达。冒烟必须验证"多个时间点分别收到不同长度文本"（真机分次截图 + `boot.log` 时间戳留证）；若确认被缓冲，回到本 design 增加禁用缓冲的处理（如响应头 `X-Accel-Buffering: no`），不在实现里临时发明方案。
3. **R3（低）MockMvc 不支持流式响应**——按既有 Controller 测试先例走 `@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate` 读原始文本解析帧（`ApiDocsTest` 同法），不引入 WebTestClient（那要拉进响应式测试依赖）。
4. **R4（低）5 入口后单格宽度收窄**（480px 上限下每格约 86px，含 2 字标签 + 20px 图标）——冒烟在移动视口实测标签不截断、dock 不遮挡末条消息；`.qoder/rules/styling-conventions.md` 仍是 v1 旧文与 v2 规格矛盾属已登记漂移（周报 T10 遗留），本变更以 `visual-theme` 主规格为准，不顺手改规则文件。

## 8. 模块依赖检查（动手前已完成）

- 依赖 `goal`（主目标口径 1.2 / C2、`mini_action` / `anchor` 字段语义见 `homepage-goals-tab` spec 与 baseline C1）、`check_in`（done 过滤口径见 1.4 与 `homepage-checkin-action`）、`homepage-shell`（导航与内容区不变量见 `homepage-shell` spec 与项目记忆「首页壳的结构性不变量」）、`visual-theme` v2（色板 token / 七级字阶 / 卡片语言 / 块级三态 / 展示禁令）、`api-type-alignment`（类型只来自生成物）、`parallel-dev-contract`（命名冻结、四态字典、枚举流程、Mock 与快照）。以上均已通读现文本，本 design 未另定任何被依赖模块的数据格式。
- 被依赖模块无需修订：现有字段与判定口径完全够用（本轮唯一新增的对外结构是助手自身的三个 DTO）。
- 并行冲突检查：当前 `openspec/changes/` 根目录无其他在途提案（`add-weekly-review-card` 已实现并归档于 `archive/2026-12-05-add-weekly-review-card/`，根目录残留的空同名目录不含文件，随本次归档一并清理说明）。`homepage-shell` 的两条 Requirement 与 `visual-theme` 的一条 Scenario 只由本变更改动，无需串行协调。
