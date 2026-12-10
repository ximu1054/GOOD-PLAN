# ai-planning-chat Specification

## Purpose

底部导航第 5 个入口「助手」及其对话面板：用户就自己的目标提问，后端只读端点 `POST /api/home/assistant/reply` 以 `text/event-stream` 分帧推送回复，前端按固定节拍逐字上屏。回复内容优先由 **RAG（检索增强生成）** 产出：把用户真实数据（目标含归档、近况打卡、进度、最新周度小结、归队状态）经既有只读服务灌注为向量知识库，本轮提问做相似度检索后交给对话模型（阿里云百炼 / 通义千问 `qwen-plus`）生成**接地**回答；生成文本必过输出护栏。**固定规则模板 A1–A6 完整保留为兜底**——无密钥 / 无 active 目标 / 检索为空 / 模型或检索异常 / 护栏拦截时一律退回模板。接入真模型的替换点严格限定在「生成回复的内部实现」（`AssistantService.compose`），帧契约、SSE 分帧、多轮裁剪、前端均不变。对话历史由浏览器侧持有，不落库、刷新即清空。助手输出的每一句话（无论 RAG 还是模板）均受全站展示禁令（`shared-contract-baseline.md` 1.10 / `visual-theme` 展示禁令）约束。

助手另提供**案例接地的计划流程**（add-case-grounded-plan-flow）：预置自制计划案例存入独立案例向量库，对照用户输入的目标 + 真实数据检索案例生成计划草案（`POST /api/home/assistant/plan/draft`，帧契约与 reply 一致），经用户确认后转结构化目标提案（`POST /api/home/assistant/plan/proposal`），再次确认后由前端编排复用既有目标接口执行（归档旧 active 目标 + 创建新目标，零新写库端点）。两段确认有人在环、无自动执行；全链路降级（无密钥 / 异常 / 护栏 / 检索空 → 内置简版计划 / 确定性映射，执行不依赖 AI）。

助手还回答「别人怎么做」类问题（add-assistant-experience-search）：提问先经**经验意图**判定，命中且两把钥匙（`BOCHA_API_KEY` + `DASHSCOPE_API_KEY`）齐备时调用博查 Web Search 取回网友经验帖摘要，交对话模型**浓缩**成一段合规短段（不展示任何原始帖文 / 标题 / 链接）；缺钥匙 / 搜索空 / 搜索或模型异常 / 护栏拦截 / 配额耗尽时退回**内置精选经验书架**三条固定文案。该能力 piggyback 既有 reply 管线，不新增端点、不新增 schema、不改帧契约与前端。

## Requirements

### Requirement: 助手入口与对话面板

应用 SHALL 在底部导航提供第 5 个真实入口「助手」，点击进入对话面板；面板 SHALL 渲染在内容区（`main`）内部，随内容区滚动，SHALL NOT 引入新的滚动容器、固定/吸底定位或更高层级遮挡。面板 SHALL 由消息流与输入行组成，输入行排在消息流之后。

#### Scenario: 进入助手面板

- **WHEN** 用户点击底部导航「助手」
- **THEN** 内容区展示对话面板（输入框与发送按钮可见）
- **AND** 「助手」为选中态，「今日」及其余入口取消选中态

#### Scenario: 首屏为空态

- **WHEN** 用户首次进入助手面板、尚未发送任何内容
- **THEN** 面板展示一句引导语，不出现空白区域
- **AND** 面板自身不发起任何请求（壳不取数），其他 tab 的切换也不触发助手请求

### Requirement: 流式回复端点与请求契约

系统 SHALL 提供只读端点 `POST /api/home/assistant/reply`，请求体为 `{ message, history, skipPlanIntent }`，其中 `history` 为 `[{ role, text }]`、可空；`skipPlanIntent` 可空布尔，true 时跳过计划意图识别直接走原回复管线（add-plan-intent-offer）；响应 SHALL 为 `text/event-stream`，由若干 `data:` 帧组成，每帧负载为 `{ type, text, planOffer }`：`type` 取 `chunk`（携带一段文本）或 `end`（`text` 为 null，标记本轮结束）；`planOffer` 可空布尔，仅意图询问回复的收尾帧为 true，其余帧为 null。帧顺序 SHALL 为 0 至多个 `chunk` 后恰有一个 `end`。

- `message` 去除首尾空白后为空 SHALL 返回 400。
- 响应 SHALL NOT 暴露堆栈、SQL、内部类名。
- 本端点 SHALL NOT 写入任何数据。

#### Scenario: 正常流式返回

- **WHEN** 用户发送一句与目标有关的提问
- **THEN** 返回 200 且 `Content-Type` 含 `text/event-stream`
- **AND** 响应按空行分帧后每帧以 `data:` 开头，末尾恰有一帧 `type` 为 `end`
- **AND** 全部 `chunk` 帧的 `text` 依次拼接等于该输入下的完整回复

#### Scenario: 回复按整句切段

- **WHEN** 回复文本内含句末标点（全角 `。！？` 与半角 `!?` 同等有数）
- **THEN** 每个整句单独成帧，句末标点及其紧跟的收尾引号归入前一段
- **AND** 切段不丢字、不产出空帧

#### Scenario: 空提问

- **WHEN** 请求体 `message` 为空白字符串
- **THEN** 返回 400，不产生回复

#### Scenario: 首轮无历史

- **WHEN** 请求体不带 `history` 或 `history` 为 null / 空数组
- **THEN** 返回 200 并正常出一帧 `end`，不返回 4xx

#### Scenario: 只读不写库

- **WHEN** 调用本端点
- **THEN** `goal` 与 `check_in` 表行数与内容不变

### Requirement: 逐段呈现与在途、失败态

对话面板 SHALL 把已到达的文本按**固定节拍逐字上屏**（取值依据见归档变更 `2026-12-07-add-ai-planning-chat/design.md` 3.4）：从请求发出到第一个字上屏之间 SHALL 保留一段可观察的思考期（约定 1100ms，不低于 1000ms），字符与字符之间 SHALL 约 55ms（≈ 18 字/秒），同一段落吐完到下一段开始之间 SHALL 约 260ms；用户 SHALL 能观察到同一条回复由短变长，而不是整句一次贴出。等待提示 SHALL 沿用全站已有的加载呼吸（`animate-pulse`）呈现，SHALL NOT 新增 spinner / keyframes 等循环动效元件（`.qoder/rules/styling-conventions.md` 动效条款），也 SHALL NOT 使用闪烁光标。文字尚未全部上屏时，输入框与发送按钮 SHALL 保持禁用。发送在途 SHALL 禁用输入框与发送按钮；助手行在收到首段之前 SHALL 显示一句等待提示，且该等待提示 SHALL ONLY 在真正在途（请求未结束或文字未吐完）时出现：本轮未收到任何文本就失败时，这条空的助手行 SHALL NOT 渲染（不得出现等待提示与失败提示同屏并存）。请求失败、响应非 2xx、或流未收到 `end` 帧即结束时，本轮尚未上屏的已收到文本 SHALL 一次性补齐，该轮 SHALL 给出「发送失败，请重试」与「重试」按钮，且已收到的文本 SHALL 保留、用户消息 SHALL NOT 重复上屏。由于重试是重新生成整条回复而不是续传，点「重试」时该条助手消息的已有文本 SHALL 作废并回到等待提示态，重发成功后的文本 SHALL 等于新一轮的完整回复（SHALL NOT 把新回复叠加在残句后面），且重试请求携带的 `history` SHALL NOT 含本轮提问。

#### Scenario: 回复逐段变长

- **WHEN** 一轮回复被切成多段送达
- **THEN** 助手消息文本按逐字节拍增长，出现至少两个不同的中间长度，最终等于完整回复
- **AND** 第一个字上屏之前该条仍显示等待提示（思考期可见不少于 1000ms）
- **AND** 该等待提示带 `animate-pulse` 呼吸，页面不出现 spinner 或新增 keyframes

#### Scenario: 在途禁用

- **WHEN** 用户已发送、本轮请求尚未结束
- **THEN** 输入框与发送按钮均为禁用态

#### Scenario: 文字未吐完前不能发下一句

- **WHEN** 本轮已结束返回，但已收到的文字仍在逐字上屏
- **THEN** 输入框与发送按钮仍为禁用态
- **AND** 最后一个字上屏后才恢复可用

#### Scenario: 失败时已收到的文本立即补齐

- **WHEN** 逐字上屏尚未追上已到达的文本时本轮失败
- **THEN** 剩余已收到文本一次性上屏，页面文本等于本轮实际收到的全部内容
- **AND** 此时才出现「发送失败，请重试」与可用的「重试」按钮

#### Scenario: 失败保留半句

- **WHEN** 已收到部分内容后流中断
- **THEN** 已收到的文本保留在该条助手消息里
- **AND** 下方出现「发送失败，请重试」与可用的「重试」按钮
- **AND** 点击「重试」用同一句提问重新请求，用户消息不出现第二条

#### Scenario: 重试从干净文本重新开始

- **WHEN** 上一轮先收到半句后失败，用户点「重试」并收到新回复
- **THEN** 该条助手消息只包含新一轮的完整回复，不残留旧半句
- **AND** 本次请求的 `history` 只含往轮问答，不含本轮提问

#### Scenario: 未收到任何文本就失败时不残留等待提示

- **WHEN** 本轮一个 `chunk` 都没收到就失败（如后端不可达）
- **THEN** 该轮不留下显示等待提示的助手行
- **AND** 页面上仍能看到「发送失败，请重试」与可用的「重试」按钮

#### Scenario: 逐字上屏期间持续跟随到底

- **WHEN** 一条长回复正在逐字上屏，已上屏内容高过一屏
- **THEN** 画面跟着文字一路贴底（每拍上屏后都跟一次），静止后最新一条助手消息整段可见
- **AND** 输入框与发送按钮不被底部导航遮挡（元素底边不越过 dock 顶边），且滚动位置与「可滚到底」的差额不超过为 dock 预留的底部留白（≤112px）

#### Scenario: 向上翻看历史时不硬拉回，发新提问恢复跟随

- **WHEN** 逐字上屏期间用户手动向上滚动查看更早的消息
- **THEN** 面板不把画面拉回底部，用户停留的位置保持不变
- **AND** 用户发送新提问后恢复跟随到底

### Requirement: 多轮上下文的携带与裁剪

对话历史 SHALL 由浏览器侧持有并在每次请求中携带；后端 SHALL 按以下顺序裁剪后再用于生成回复：忽略 `role` 不属于 `user` / `assistant` 或 `text` 为空的条目 → 只保留最后 10 条 → 单条 `text` 超过 500 字符截断至 500。本轮提问 `message` 去首尾空白后为空 SHALL 返回 400，超过 500 字符 SHALL 截断至 500 后再使用（与历史单条同口径）。系统 SHALL NOT 新增表或字段存储会话，页面刷新后对话不保留。

#### Scenario: 超出条数上限

- **WHEN** 请求携带 12 条合法历史
- **THEN** 生成回复时只使用其中最后 10 条

#### Scenario: 非法角色被忽略

- **WHEN** 历史中混有 `role` 为 `system` 的条目
- **THEN** 该条目不参与上下文，其余条目照常按序使用

#### Scenario: 超长文本截断

- **WHEN** 历史中某条 `text` 长 600 字符
- **THEN** 该条只取前 500 字符参与生成

#### Scenario: 超长提问同样截断

- **WHEN** 本轮 `message` 长 600 字符且命中 A5 承接
- **THEN** 回复里回显的原话只取前 500 字符

#### Scenario: 刷新后不残留

- **WHEN** 用户刷新页面后再次进入助手面板
- **THEN** 面板回到空态，不出现上次会话的消息

#### Scenario: 拒绝询问后重发的历史口径

- **WHEN** 用户在意图询问上点「不用，就聊聊」触发带 `skipPlanIntent=true` 的重发，或该重发失败后点「重试」
- **THEN** 发送历史只含往轮问答，不含本轮提问行与询问行（重试沿用同一上下文，仍带 skip）
- **AND** 询问句保留在屏上对话里，用户消息不重复上屏

### Requirement: 回复生成（RAG 接地 + 模板兜底）

系统 SHALL 优先以 RAG 生成回复：在 RAG 启用（`DASHSCOPE_API_KEY` 已配置）且存在 active 目标时，SHALL 对知识库做 topK 相似度检索取回最相关事实文档，把「检索到的事实 + 裁剪后历史 + 本轮提问」组装进 prompt，调用对话模型（`qwen-plus`）生成一段**接地**回答（`.call()` 取全文，非 token 级流式）；生成文本 SHALL 经输出护栏校验通过后才作为回复文本。回复文本无论来自 RAG 还是模板，SHALL 交由既有整句切段逻辑分帧，帧契约与切段行为不变。计划意图识别（见「计划意图识别与主动询问」）SHALL 先于本 Requirement 与 A1 短路判定：命中意图时直接返回询问帧，不进入检索与回复生成。

当 RAG 未启用、无 active 目标、检索为空、embedding / 检索 / 模型调用抛异常、或生成文本未过护栏时，系统 SHALL 退回下述 A1–A6 固定模板（**兜底 fallback，规则表与全部 Scenario 整体保留、逻辑一行不删**）。

系统 SHALL 按 A1 → A2 → A3 → A4 → A5 → A6 顺序判定并输出对应模板文案，只命中一条：

| 规则 | 触发条件 | 对外文案 |
| --- | --- | --- |
| A1 | dev-user 无 active 目标 | 引导先去目标页创建目标，并说明之后可拆成 15 秒能做完的动作 |
| A2 | 提问命中 `不想 / 放弃 / 算了 / 太累 / 累了 / 没时间 / 没空 / 忙` | 有最小动作时给出"今天用最小动作顶着：{最小动作}"；无最小动作时给出"先给 {目标名} 填一个 15 秒能完成的最小动作"；两者 SHALL 附「断了不算输，回来接着算」 |
| A3 | 提问命中 `进度 / 完成率 / 做得怎么样 / 表现 / 多少天 / 这周` | 「{目标名} 近 {dueDays} 天打卡 {checkedDays} / {dueDays} 天」+ 一句降档建议 |
| A4 | 提问命中 `怎么开始 / 太大 / 拆 / 从哪 / 计划 / 安排 / 做不到 / 太多` | 有最小动作与锚点时给出"把目标名用冒号引出，下一个时点就是锚点，只做这一小步「{最小动作}」"；只有最小动作时给出"先只做这件事并钉在每天必然发生的事之后"；无最小动作时给出降到 15 秒的示例并提示填进目标 |
| A5 | A1–A4 全不命中，且裁剪后历史**最后一条** `assistant` 消息以「你每天大概能留出多少时间？」结尾 | 引用用户本次说的内容，给出压到 15 秒的具体动作，并给出"接下来三天都在某个已有节点之后做一遍"的固定时点 |
| A6 | 以上全不命中 | 复述当前目标的最小动作（未填则说明未定），并以「你每天大概能留出多少时间？」结尾 |

`dueDays` SHALL 为 `min(7, 今天 − 目标创建日 + 1)`，`checkedDays` SHALL 为近 7 天窗口内 `status=done` 的去重日期数（降级计入）。A6 的结尾句 SHALL 恰为 A5 的触发条件。规则分派 SHALL NOT 使用机器学习或外部服务。

模板拼接 SHALL 遵守定稿口径（见归档变更 `2026-12-07-add-ai-planning-chat/design.md` 2.4）：用户自填值（最小动作 / 锚点 / 原话）用「」包住；目标名在句中直接连写不插空格，**同一段回复内目标名最多出现一次**；模板用词 SHALL NOT 与 `anchor` 尾词叠用（如 anchor 以「之后」结尾时模板不再写「…之后」）。

#### Scenario: 想放弃时给降级动作

- **WHEN** 有 active 目标且最小动作为「背 5 个单词」，用户说「今天太累了」
- **THEN** 回复含「背 5 个单词」与「断了不算输，回来接着算」
- **AND** 回复不含任何漏卡天数

#### Scenario: 问近况时报事实

- **WHEN** 目标创建于 20 天前、近 7 天有 3 天打卡，用户问「这周做得怎么样」
- **THEN** 回复含「近 7 天打卡 3 / 7 天」

#### Scenario: 目标刚创建时收窄分母

- **WHEN** 目标今天创建、用户问近况
- **THEN** 回复含「近 1 天打卡 0 / 1 天」，不返回错误

#### Scenario: 情绪与拆解同时命中时优先情绪

- **WHEN** 用户一句话同时命中 A2 与 A4 的关键词
- **THEN** 输出 A2 文案，不含 A4 的拆解句

#### Scenario: 承接上一问（多轮生效）

- **WHEN** 历史最后一条为助手发出的、以「你每天大概能留出多少时间？」结尾的回复，用户本次说「半小时」
- **THEN** 输出 A5 文案且引用「半小时」
- **AND** 不输出 A6 的追问句

#### Scenario: 追问句不在末尾时不承接

- **WHEN** 该追问句位于历史中间而非最后一条 `assistant` 消息
- **THEN** 输出 A6，重新以追问句结尾

### Requirement: 知识库灌注与刷新

知识库 SHALL 由既有只读服务（目标、统计、进度、周度小结、归队）的真实产出构造为少量「事实文档」并向量化存入 `VectorStore`；灌注全程 SHALL NOT 写入 `goal` / `check_in` / `nudge` 等任何业务表（只写 `./data/` 下的向量文件）。刷新 SHALL 由**数据指纹**驱动：指纹未变时 SHALL NOT 重复 embedding 或重复 `add`；指纹变化时才重灌。向量 SHALL 持久化到本地文件，重启后 SHALL 从文件加载而不重复 embedding。RAG 未启用（无密钥）时 SHALL NOT 灌注。

#### Scenario: 灌注只读不写库

- **WHEN** 触发一次知识库灌注
- **THEN** `goal` 与 `check_in` 表行数与内容不变
- **AND** 仅 `./data/` 下向量文件被写入

#### Scenario: 指纹未变不重复灌注

- **WHEN** 数据指纹与上次灌注时相同
- **THEN** 不再调用 embedding，也不再向 `VectorStore` 重复 `add`

#### Scenario: 指纹变化才重灌

- **WHEN** 新增一条打卡使数据指纹变化
- **THEN** 重新构造事实文档并 `add` 进 `VectorStore`

#### Scenario: 无密钥时不灌注

- **WHEN** `DASHSCOPE_API_KEY` 未配置（RAG 未启用）
- **THEN** 不构造事实文档、不向量化、不写向量文件

### Requirement: 检索接地

回答 SHALL 基于检索到的事实文档生成，SHALL NOT 在无事实支撑时凭空作答。无 active 目标 SHALL 短路 A1 模板（不进入检索与模型）；检索结果为空 SHALL 短路兜底模板（不交给模型），以避免幻觉。

#### Scenario: 无 active 目标短路

- **WHEN** dev-user 无 active 目标
- **THEN** 直接返回 A1 模板，不调用检索与模型

#### Scenario: 检索为空短路

- **WHEN** RAG 启用且存在 active 目标，但 topK 检索返回空
- **THEN** 退回兜底模板，不调用对话模型

#### Scenario: 回答引用真实事实

- **WHEN** 检索命中目标 / 近况 / 周度小结等事实文档
- **THEN** 生成回答的内容与这些事实一致，不编造不存在的目标或数据

### Requirement: 输出护栏

模型生成文本在作为回复返回前 SHALL 经输出护栏校验：命中禁词（「漏」「连续」「坚持」「加油」「失败」「streak」，大小写无关）或任何连续天数 / streak 类数字即判违规。违规时 SHALL 丢弃模型回答并退回兜底模板。护栏禁词集 SHALL 与「助手文案与视觉约束」的措辞审计**共用同一处常量**（单一来源）。

#### Scenario: 模型吐禁词则退回模板

- **WHEN** 模型生成文本含「连续」等禁词
- **THEN** 丢弃该文本，返回兜底模板
- **AND** 最终对外回复不含该禁词

#### Scenario: 干净文本放行

- **WHEN** 模型生成文本不含任何禁词与 streak 类数字
- **THEN** 护栏放行，该文本作为回复

### Requirement: 降级

系统 SHALL 在下列任一情况退回既有 A1–A6 模板：① RAG 未启用（无密钥）；② embedding / 检索 / 模型调用抛异常（出网失败、超时、限流、5xx 等）；③ 生成文本未过输出护栏；④ 无 active 目标或检索为空（按「检索接地」短路）。降级 SHALL NOT 向响应泄露堆栈 / SQL / 内部类名，且 SHALL 仍产出合法的 `chunk`+`end` 帧流（对前端透明）。降级与异常分支 SHALL 记录 warn 日志且**日志脱敏**：异常消息中的 `sk-` 密钥令牌 SHALL 打码、SHALL NOT 记录密钥明文或堆栈；会回声密钥的框架重试日志 SHALL 关闭。

#### Scenario: 出网失败退回模板

- **WHEN** 调用对话模型或 embedding 时抛出异常
- **THEN** 捕获异常并返回兜底模板，端点仍返回 200 与合法帧流
- **AND** 响应体不含堆栈、SQL 或内部类名

#### Scenario: 无密钥等价纯模板

- **WHEN** `DASHSCOPE_API_KEY` 未配置
- **THEN** 助手按既有 A1–A6 关键词分派输出，行为与接入 RAG 之前一致

#### Scenario: 降级日志脱敏

- **WHEN** 生成 / 检索抛异常且异常消息回声含密钥令牌的 Authorization 头
- **THEN** warn 日志中该 `sk-` 令牌被打码（如 `sk-***`），不含密钥明文、不含堆栈

### Requirement: 助手文案与视觉约束

助手输出的全部文案 SHALL NOT 出现「漏」「连续」「坚持」「加油」「失败」「streak」字样与任何连续天数或漏卡计数的数字；允许出现的数字只有近 7 天窗口的天数与动作量（如「15 秒」「三天」）。面板 SHALL 只用 v2 色板 token 与七级字阶（消息行为 `bg-ink text-on-ink` 与 `bg-pill text-ink`），不引入新色相与强调色；除规格已特许的加载呼吸（`animate-pulse`，本能力只用在等待提示上）外，SHALL NOT 使用循环闪烁、抖动或强位移动效，也 SHALL NOT 新增 `@keyframes`。

#### Scenario: 措辞审计

- **WHEN** 遍历六条规则全部分支产出的文案
- **THEN** 均不含被禁的六个词，也不含 streak 类数字

#### Scenario: 视觉不越界

- **WHEN** 检查助手面板新增代码的字号类与色值类
- **THEN** 只出现七级语义字号与 v2 色板 token

### Requirement: 案例知识库灌注

系统 SHALL 把自制计划案例（classpath `rag-cases/cases.json`，元素 `{id, goalType, title, miniAction, anchor, cadence, why}`）构造为案例文档存入**独立案例向量库**（与事实向量库分离，持久化 `./data/assistant-case-store.json`）：一条案例一篇 `Document`（id `case-<id>`、metadata `type=case`），SHALL NOT 切块。灌注 SHALL 由案例指纹（语料内容 + 版本常量）驱动：指纹未变不重复 embedding / `add`，变化才重灌；重启后从文件加载不重复 embedding；RAG 未启用（无密钥）时不灌注。灌注全程 SHALL NOT 写入任何业务表。案例措辞 SHALL 遵守展示禁令（无禁词 / 无 streak 数字，与输出护栏共用同一禁词常量）。

#### Scenario: 一条案例一篇不切块

- **WHEN** 触发一次案例库灌注
- **THEN** 文档数等于语料条数，每篇 id 为 `case-<id>`、metadata `type=case`

#### Scenario: 指纹未变不重复灌注

- **WHEN** 案例指纹与上次灌注时相同
- **THEN** 不再调用 embedding，也不再向案例向量库重复 `add`

#### Scenario: 重启不重复 embedding

- **WHEN** 向量文件与指纹旁文件已落盘，服务重启后再次触发灌注
- **THEN** 从文件 `load` 而非重新 embedding / `add`

#### Scenario: 灌注只读不写业务表

- **WHEN** 触发案例库灌注
- **THEN** `goal` 与 `check_in` 表行数与内容不变，仅 `./data/` 下向量文件被写入

#### Scenario: 案例措辞审计

- **WHEN** 遍历全部案例文档文本
- **THEN** 均不含被禁的六个词，也不含 streak 类数字

### Requirement: 计划检索配额

计划草案的检索 SHALL 为案例库 top3 + 事实库 top2，两库独立调用、配额互不挤占；既有 reply 的事实 topK=4 SHALL 保持不变。案例检索为空 SHALL 短路兜底（不交给模型凭空写）。

#### Scenario: 两库配额独立

- **WHEN** 生成计划草案
- **THEN** 案例库以 topK=3、事实库以 topK=2 各被检索一次，互不挤占

#### Scenario: reply 配额不变

- **WHEN** 调用既有 reply 端点
- **THEN** 事实检索仍为 topK=4，行为与本变更前一致

#### Scenario: 案例检索为空短路

- **WHEN** 案例库 top3 检索返回空
- **THEN** 草案退内置简版计划、提案退确定性映射，不调用对话模型

### Requirement: 计划草案端点

系统 SHALL 提供只读端点 `POST /api/home/assistant/plan/draft`，请求体 `{ goalText }`；`goalText` 去除首尾空白后为空 SHALL 返回 400，超过 500 字符 SHALL 截断至 500。响应 SHALL 为 `text/event-stream`，帧契约与 reply 一致（0 至多个 `chunk` 后恰有一个 `end`，整句切段）。prompt SHALL 由 system（中文 / 只用案例与事实 / 体现最小动作·锚点·断了不算输 / 禁词 / ≤120 字 3–4 句）与 user（【参考案例】+【你的近况】+【用户目标】）组成；模型 `.call()` 取全文，过输出护栏后才作为草案文本。本端点 SHALL NOT 写入任何数据，响应 SHALL NOT 暴露堆栈 / SQL / 内部类名。

#### Scenario: 正常流式返回

- **WHEN** 请求体 `goalText` 非空且模型生成干净计划
- **THEN** 返回 200 且 `Content-Type` 含 `text/event-stream`，全部 `chunk` 拼接等于模型计划文本，末帧 `end`

#### Scenario: 空目标

- **WHEN** `goalText` 为 null / 空串 / 仅空白
- **THEN** 返回 400，不产生草案，不开半个流

#### Scenario: 超长目标截断

- **WHEN** `goalText` 长 600 字符
- **THEN** 只取前 500 字符参与检索与生成

#### Scenario: 只读不写库

- **WHEN** 调用本端点
- **THEN** `goal` 与 `check_in` 表行数与内容不变

### Requirement: 计划提案端点

系统 SHALL 提供只读端点 `POST /api/home/assistant/plan/proposal`，请求体 `{ goalText, planText }`，任一字段去首尾空白后为空 SHALL 返回 400；`goalText` 超 500 截断、`planText` 同口径超 500 截断。响应 SHALL 为 JSON `PlanProposalResponse { title, description, miniAction, anchor, willArchive }`：模型 JSON 四字段经解析 + 校验（title 非空、各字段 ≤255）+ 过输出护栏后返回；解析失败 / 校验不过 / 护栏拦截 / 异常 / 无密钥 / 案例检索空 SHALL 退**确定性映射**：title=goalText（超 255 截断，保证执行阶段创建可过）、description=planText、miniAction=null、anchor=null。`willArchive` SHALL 只读当前 active 目标：有则 `{id, title}`、无则 null。本端点 SHALL NOT 写入任何数据。

#### Scenario: 模型 JSON 返回四字段

- **WHEN** 模型输出合法 JSON 四字段且过校验与护栏
- **THEN** 返回该四字段，`willArchive` 按当前 active 目标有无给 `{id,title}` 或 null

#### Scenario: 解析或校验失败退确定性映射

- **WHEN** 模型输出非 JSON、title 空白、或任一字段超 255
- **THEN** 返回 title=goalText（≤255）、description=planText、miniAction/anchor=null

#### Scenario: 禁词拦截退确定性映射

- **WHEN** 模型四字段任一含禁词或 streak 数字
- **THEN** 丢弃模型字段，返回确定性映射

#### Scenario: 超长目标 fallback 标题截断

- **WHEN** `goalText` 长 300 字符且走确定性映射
- **THEN** title 为前 255 字符，执行阶段创建不因超长被拒

#### Scenario: 只读不写库

- **WHEN** 调用本端点
- **THEN** `goal` 与 `check_in` 表行数与内容不变

### Requirement: 两段确认与执行复用

助手面板 SHALL 提供「制定计划」入口：目标输入态 → 草案逐字上屏 + 卡片[确认计划][再改改] → 确认后提案卡片（四字段 + 若 `willArchive` 非空显示「将归档当前目标《X》并创建新目标」）+ 卡片[确认执行][取消] → 再次确认后执行。执行 SHALL 由前端编排复用既有 `PUT /api/home/goals/{id}/archive` 与 `POST /api/home/goals`：`willArchive` 非空先归档再创建，为空仅创建；SHALL NOT 新造写库端点。取消 / 再改改 SHALL 回输入态且不写库；SHALL NOT 自动执行。归档已成功而创建失败 SHALL 提示「已归档旧目标但创建失败，请重试创建」并保留重试入口，重试只补创建不重复归档。执行 SHALL 尊重单进行中目标约束（D1）与断签无损（归档不删打卡）。

#### Scenario: 草案确认卡片

- **WHEN** 草案文字全部上屏
- **THEN** 出现[确认计划][再改改]两个按钮，未出现任何写库调用

#### Scenario: 提案卡片与归档提示

- **WHEN** 用户点「确认计划」且提案返回 `willArchive` 非空
- **THEN** 卡片展示四字段与「将归档当前目标《X》并创建新目标」，及[确认执行][取消]

#### Scenario: 执行顺序

- **WHEN** 用户点「确认执行」且 `willArchive` 非空
- **THEN** 先调归档接口、成功后再调创建接口，顺序不可颠倒

#### Scenario: 无 active 目标仅创建

- **WHEN** `willArchive` 为 null 时用户点「确认执行」
- **THEN** 只调创建接口，不发归档请求

#### Scenario: 半落地重试只补创建

- **WHEN** 归档已成功而创建失败，用户点重试
- **THEN** 提示「已归档旧目标但创建失败，请重试创建」，重试只调创建接口、不重复归档

#### Scenario: 取消与再改改零写

- **WHEN** 用户在提案卡片点「取消」或在草案卡片点「再改改」
- **THEN** 回输入态，全程无任何写库调用

#### Scenario: 无自动执行

- **WHEN** 提案卡片出现而用户未点「确认执行」
- **THEN** 归档与创建接口均未被调用

### Requirement: 计划降级

系统 SHALL 在下列任一情况降级：① RAG 未启用（无密钥）；② embedding / 检索 / 模型调用抛异常；③ 生成文本未过输出护栏；④ 案例检索为空。草案 SHALL 退内置简版计划（15 秒最小动作示例 + 锚点引导 + 断了不算输），提案 SHALL 退确定性映射；执行不依赖 AI，流程仍可走完。无 active 目标时草案 SHALL 正常生成、`willArchive` 为 null。降级 SHALL NOT 向响应泄露堆栈 / SQL / 内部类名 / 密钥，草案降级仍 SHALL 产出合法 `chunk`+`end` 帧流；降级分支 SHALL 记 warn 日志且日志脱敏（`sk-` 令牌打码，不记密钥明文与堆栈）。

#### Scenario: 无密钥流程仍可走完

- **WHEN** `DASHSCOPE_API_KEY` 未配置
- **THEN** 草案为内置简版计划、提案为确定性映射，两段确认与执行照常可走

#### Scenario: 异常退回不泄内部

- **WHEN** 模型或检索抛异常
- **THEN** 草案返回 200 与合法帧流（内置简版计划）、提案返回确定性映射，响应不含堆栈 / SQL / 类名 / 密钥

#### Scenario: 降级日志脱敏

- **WHEN** 异常消息回声含密钥令牌的 Authorization 头
- **THEN** warn 日志中该 `sk-` 令牌被打码，不含密钥明文与堆栈

#### Scenario: 无 active 目标草案照常

- **WHEN** dev-user 无 active 目标且 RAG 启用、案例检索非空
- **THEN** 草案正常生成，提案 `willArchive` 为 null，执行仅创建

### Requirement: 计划意图识别与主动询问

助手输入行 SHALL 只剩输入框与发送按钮（「制定计划」按钮移除，入口改为意图识别）。系统 SHALL 在每条提问（`skipPlanIntent != true`）回复生成前识别计划意图：RAG 启用时经独立模型小调用只答「是 / 否」；未启用时退窄口径说法清单（制定计划 / 做个计划 / 做一份计划 / 帮我制定 / 帮我计划 / 帮我安排 / 想养成 / 出个计划），SHALL NOT 复用 A4 拆解词表。识别为真 SHALL 只回固定问话「看起来你想定个计划，要我帮你做一份吗？」（chunk + 收尾帧 `planOffer=true`），SHALL NOT 同时生成正常回复；前端据此在该条下渲染［好，做计划］［不用，就聊聊］，busy 时禁用。点「好」SHALL 进计划输入态并将原话预填进目标框（零额外请求）；点「不用」SHALL 带 `skipPlanIntent=true` 重发原话走原回复管线。选过或发送新提问时未选择的询问按钮 SHALL 失效消失，询问句留历史。识别异常 SHALL 按「否」走原管线并记脱敏 warn。意图询问 SHALL 先于 A1 无目标短路。

#### Scenario: 说法命中主动询问（无钥匙）

- **WHEN** 无钥匙且提问含「帮我制定一份每天阅读的计划」
- **THEN** 回复流为问话 chunk + 收尾帧 planOffer=true，前端出现两按钮

#### Scenario: 模型判定与异常降级（有钥匙）

- **WHEN** 有钥匙且分类器答「是」
- **THEN** 返回询问帧；答「否」或抛异常时走原回复管线，异常记脱敏 warn 且不泄内部

#### Scenario: 点好预填进计划流程

- **WHEN** 用户点「好，做计划」
- **THEN** 进计划输入态、目标框值为原话，未发起任何额外请求

#### Scenario: 点不用照常回答

- **WHEN** 用户点「不用，就聊聊」
- **THEN** 带 skipPlanIntent=true 重发原话并正常逐字回答，用户消息不重复上屏

#### Scenario: 闲聊不多问

- **WHEN** 提问为「这周做得怎么样」且分类器答「否」（或无钥匙未命中说法清单）
- **THEN** 按既有管线回答，不出现询问按钮

#### Scenario: 按钮失效口径

- **WHEN** 用户选过任一出路、或直接发送新提问
- **THEN** 询问按钮消失，询问句保留在对话历史里

#### Scenario: 询问文案过展示禁令

- **WHEN** 审计问话与两按钮文案
- **THEN** 不含禁词与 streak 数字，只用既有 token 与七级字阶

### Requirement: 经验意图识别与优先级

系统 SHALL 在计划意图判定之后、既有回复管线（A1 无目标短路与 RAG / A2–A6 分派）之前判定经验意图：`DASHSCOPE_API_KEY` 启用时经独立模型小调用只答「是 / 否」（与计划意图分类器各自一次调用、互不复用）；未启用时退窄口径说法清单（复盘经验 / 打卡经验 / 自律经验 / 经验帖 / 别人怎么 / 大家的经验 / 有没有经验），SHALL NOT 复用 A4 拆解词表。判定为真 SHALL 走经验回复分支（见「搜索接地的经验回复」与「内置经验书架备胎」），不再进入既有回复管线；判定为假或识别异常 SHALL 走原回复管线，异常按「否」处理并记脱敏 warn。`skipPlanIntent=true` 只跳过计划意图判定，经验意图判定照常。优先级不变量 SHALL 为：计划意图 > 经验意图 > A1 无目标短路（无 active 目标时问经验仍得经验回复，不得输出 A1 引导创建目标）。

#### Scenario: 说法清单命中（无钥匙）

- **WHEN** `DASHSCOPE_API_KEY` 未配置且提问为「有没有自律经验」
- **THEN** 走经验回复分支（书架备胎），不按 A2–A6 关键词分派

#### Scenario: 说法清单未命中走原管线

- **WHEN** 无钥匙且提问为「这周做得怎么样」
- **THEN** 按既有管线回答近况，不出现经验分支文案

#### Scenario: 模型判定为是（有钥匙）

- **WHEN** `DASHSCOPE_API_KEY` 已配置且经验意图分类器答「是」
- **THEN** 走经验回复分支，不调用事实检索与既有模板分派

#### Scenario: 模型判定为否走原管线

- **WHEN** 有钥匙且经验意图分类器答「否」
- **THEN** 按既有管线（RAG / A1–A6）回答，行为与本变更前一致

#### Scenario: 分类器异常按否

- **WHEN** 经验意图分类器抛异常
- **THEN** 按「否」继续原回复管线，记脱敏 warn，响应不泄堆栈 / 类名

#### Scenario: 计划意图优先于经验意图

- **WHEN** 一句话同时命中计划意图与经验意图的说法
- **THEN** 返回计划询问帧（收尾帧 `planOffer=true`），不进经验分支

#### Scenario: 经验意图先于 A1 短路

- **WHEN** dev-user 无 active 目标且提问命中经验意图（无钥匙时为说法清单直接命中的「有没有复盘经验」）
- **THEN** 回复为经验分支产物（搜索浓缩或书架文案），不含「现在还没有进行中的目标」

### Requirement: 搜索接地的经验回复

经验意图命中且 `BOCHA_API_KEY` 与 `DASHSCOPE_API_KEY` 两把钥匙齐备时，系统 SHALL 调用博查 Web Search（`POST https://api.bochaai.com/v1/web-search`，头 `Authorization: Bearer {key}` 与 `Content-Type: application/json`，体 `{ query: 用户原话, count: 5, summary: true }`），取回网页标题与摘要（缺 `summary` 退 `snippet`，单条摘要超 300 字符截断至 300），再交给对话模型（`qwen-plus`）浓缩（`.call()` 取全文，非 token 级流式）：中文、3–4 句、不超过 200 字。浓缩的 system 指令 SHALL 限定「只依据给出的摘要回答、不编造来源与数据、开头可说『翻了几篇大家的经验帖』、禁词与连续天数禁令、语气为事实陈述不催促不鸡汤」，user 内容 SHALL 由【网友经验帖摘要】与【用户提问】两段组成。浓缩文本 SHALL 经既有输出护栏校验通过后才作为回复，并 SHALL 交由既有整句切段逻辑分帧——帧契约不变（0 至多个 `chunk` 后恰有一个 `end`，`planOffer` 为 null）。博查调用契约与解析结果 SHALL NOT 进入 OpenAPI（零新端点、零新 schema、`/v3/api-docs` 的 paths 与 components.schemas 与本变更前完全一致），前端零改动。本分支 SHALL NOT 写入任何数据，SHALL NOT 对外展示任何原始帖文、标题或链接，钥匙 SHALL NOT 出现在响应中。

#### Scenario: 双钥匙齐备时搜索接地

- **WHEN** 两把钥匙均已配置、博查返回若干条经验帖、模型浓缩文本干净
- **THEN** 回复为该浓缩短段（3–4 句、≤200 字），走既有 `chunk`+`end` 帧流
- **AND** 回复不含「漏」「连续」「坚持」「加油」「失败」「streak」与连续天数

#### Scenario: 请求体与鉴权头

- **WHEN** 执行一次博查调用
- **THEN** 请求体 `count` 为 5、`summary` 为 true、`query` 为用户原话，头带 `Authorization: Bearer {BOCHA_API_KEY}`

#### Scenario: 摘要截断进 prompt

- **WHEN** 某条结果的摘要长 400 字符
- **THEN** 交给模型的该条摘要只取前 300 字符

#### Scenario: 缺博查钥匙不烧配额

- **WHEN** 有 `DASHSCOPE_API_KEY` 但无 `BOCHA_API_KEY`，提问命中经验意图
- **THEN** 不发起任何博查请求，直接返回内置书架文案

#### Scenario: 无对话钥匙时不浓缩

- **WHEN** 无 `DASHSCOPE_API_KEY`（不论是否配了博查钥匙），提问经说法清单命中经验意图
- **THEN** 不调用博查、不调用模型，直接返回内置书架文案（零出网、零 token）

#### Scenario: 浓缩文本未过护栏

- **WHEN** 模型浓缩文本含禁词或连续天数
- **THEN** 丢弃该文本，返回内置书架文案，对外回复不含该禁词

#### Scenario: 只读不写库

- **WHEN** 走经验回复分支
- **THEN** `goal` 与 `check_in` 表行数与内容不变

### Requirement: 内置经验书架备胎

系统 SHALL 内置三条人工策展的经验文案作为备胎（常量，与输出护栏共用同一禁词常量做审计），并在下列任一情况使用它：① 两把钥匙有任一缺失；② 博查返回空列表 / `code != 200` / 缺字段；③ 博查或模型调用抛异常（含配额耗尽返回错误码）；④ 浓缩文本未过输出护栏。书架文案 SHALL NOT 声称搜过网或引用了具体帖子来源。分派 SHALL 按命中第一条即停：提问含「复盘」取复盘条，否则含「打卡」取打卡条，其余取默认条。三条文案定死为：

| 分派 | 文案 |
| --- | --- |
| 复盘条 | 有人每周只写三行：这周做成了什么、卡在哪、下周试什么。你可以借这个格式，周末花两分钟写一遍。 |
| 打卡条 | 有人把打卡绑在每天必做的动作后面：刷完牙就背五个词。不靠记性，靠顺序。 |
| 默认条 | 有人把目标砍到 15 秒能做完：先翻开书就算数。状态差的日子，做最小版也算完成。 |

#### Scenario: 复盘条分派

- **WHEN** 经验意图命中且走书架，提问含「复盘」
- **THEN** 回复为复盘条文案

#### Scenario: 打卡条分派

- **WHEN** 经验意图命中且走书架，提问含「打卡」但不含「复盘」
- **THEN** 回复为打卡条文案

#### Scenario: 默认条分派

- **WHEN** 经验意图命中且走书架，提问既不含「复盘」也不含「打卡」（如「有没有自律经验」）
- **THEN** 回复为默认条文案

#### Scenario: 搜索空结果退书架

- **WHEN** 双钥匙齐备但博查返回空列表（或 `code != 200` / 缺字段）
- **THEN** 不调用对话模型，返回书架文案并记 warn

#### Scenario: 搜索或模型异常退书架

- **WHEN** 博查调用或模型浓缩抛异常
- **THEN** 返回书架文案并记脱敏 warn，端点仍返回 200 与合法帧流

#### Scenario: 书架文案不声称搜网

- **WHEN** 审计三条书架文案
- **THEN** 均不含搜索、联网或具体帖文来源的声称

#### Scenario: 书架措辞审计

- **WHEN** 遍历三条书架文案
- **THEN** 均不含被禁的六个词，也不含 streak 类数字

### Requirement: 经验分支日志脱敏

经验分支（意图识别、博查调用、浓缩生成）的降级与异常 SHALL 记录 warn 日志，口径为分支名 + 异常类名 + 脱敏后的异常消息，SHALL NOT 记录堆栈与密钥明文。既有日志脱敏单一来源方法 SHALL 在 `sk-` 令牌打码之外增补 `Bearer <token>` 打码（博查钥匙经 Authorization 头传递，异常消息可能回声该头），既有 `sk-` 打码与其他分支行为不变。响应 SHALL NOT 暴露堆栈 / SQL / 内部类名 / 密钥。

#### Scenario: Bearer 令牌打码

- **WHEN** 异常消息回声含 `Authorization: Bearer fake-bocha-key`
- **THEN** warn 日志中该令牌被打码为 `Bearer ***`，不含钥匙明文、不含堆栈

#### Scenario: sk- 打码保留

- **WHEN** 异常消息回声含 `sk-` 开头的令牌
- **THEN** 该令牌仍打码为 `sk-***`，与既有口径一致

#### Scenario: 降级不泄内部

- **WHEN** 经验分支任一环节失败退回书架
- **THEN** 端点返回 200 与合法 `chunk`+`end` 帧流，响应体不含堆栈 / SQL / 内部类名 / 密钥