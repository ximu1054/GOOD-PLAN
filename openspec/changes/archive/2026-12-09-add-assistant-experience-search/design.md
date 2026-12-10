# Design: add-assistant-experience-search

## 1. 方案总述

助手 `ask()` 管线在计划意图判定之后、既有回复管线之前插入"经验意图"判定：命中则走经验回复分支——双钥匙齐备时博查 Web Search 取 5 条网页摘要 → qwen-plus 浓缩 ≤200 字 → 既有输出护栏 → 既有整句切段帧流；任一环节不成立则退内置精选书架三条固定文案（关键词分派）。不新增端点 / schema / 前端改动；A1–A6 与计划流程一行不改。

## 2. 实测与查证证据（2026-12-09）

```
POST https://api.bochaai.com/v1/web-search   Authorization: Bearer probe-invalid-key
body {"query":"复盘 经验","count":3}
→ HTTP 401（网络通路正常，只差真钥匙）
```

- 博查免费档：注册送 1000 次调用资源包（3 个月有效）；超额按量 0.036 元/次（阿里云市场目录价核对）；另有活动兑换码可领更大资源包（以官网当期活动为准，不依赖）。
- 候选对比：Tavily 1000 积分/月免费、免卡（海外）；Brave 每月 $5 额度≈1000 次但注册需信用卡核验（海外、CN 延迟未实测）；Bing Search API 已退役（2025-08）、Google CSE 对新客户关闭——均不选。
- 选博查理由：用户既定偏好"国内免费 API"；中文经验帖覆盖强；数据不出海；本机探针可达。

## 3. 候选方案与取舍

| 决策点 | 选定 | 放弃的候选 | 理由 |
| --- | --- | --- | --- |
| 搜索源 | 博查 Web Search | Tavily / Brave（海外、卡核验或延迟未知）；SearXNG 自托管（运维负担） | 国内免费额度 + 中文强 + 探针可达 |
| 载体 | 助手 reply 管线内新分支 | 独立端点 / 新 tab / 搜索页 | 帧契约与前端零改动；不压"社交广场"边界 |
| 意图识别 | 独立模型小调用（有 DASHSCOPE）+ 窄说法清单（无） | 复用 A4 词表（误伤拆解问句）；一次调用同时出意图+回复（动护栏链路） | 镜像 PlanIntentClassifier 先例 |
| 结果呈现 | 模型浓缩成合规短段 | 原样标题/链接/摘要列表 | 展示禁令：帖文满屏禁词与连续天数 |
| 备胎形态 | 三条固定策展文案常量 | 第三向量库 + 经验 RAG 灌注 | 无钥匙也要能用；固定文案可控可审计；省 embedding 与灌注链路（YAGNI） |
| 搜索缓存 | 不做 | 10 分钟缓存 | 单用户低频问句重复率极低；1000 次免费额度充足；配额耗尽自动退书架 |
| 浓缩模型 | qwen-plus `.call()` 取全文 | token 级流式 | 与既有 RAG 回复同口径，护栏先于分帧 |
| ADR | 不新增 | — | 钥匙管理沿用 DASHSCOPE/AMAP 先例；可逆决策 |

## 4. 管线与门控矩阵

`ask()` 顺序：normalize/trim → **计划意图**（既有，skipPlanIntent 可跳过）→ **经验意图**（新）→ `compose()`（既有 A1 短路 / RAG / A2–A6）。

经验意图识别：`experienceClassifier != null`（DASHSCOPE 门控 bean）→ 模型只答是/否，异常按否 + 脱敏 warn；否则说法清单命中：`复盘经验 / 打卡经验 / 自律经验 / 经验帖 / 别人怎么 / 大家的经验 / 有没有经验`。

经验回复分支门控矩阵：

| DASHSCOPE | BOCHA | 行为 |
| --- | --- | --- |
| 有 | 有 | 博查搜索 → 浓缩 → 护栏 → 回复；搜索空/异常/护栏拦截/配额错 → 书架 + 脱敏 warn |
| 有 | 无 | 不调博查（省配额），直接书架 |
| 无 | 任意 | 说法清单识别；命中直接书架（无浓缩能力） |

书架分派（命中第一条即停）：含「复盘」→ 复盘条；含「打卡」→ 打卡条；其余 → 默认条。书架文案不声称搜过网。

优先级不变量：计划意图 > 经验意图 > A1 无目标短路（无 active 目标问经验仍得书架/搜索回复，与计划流程先例同口径）。

## 5. 博查调用契约（内部，不进 OpenAPI）

- 请求：`POST https://api.bochaai.com/v1/web-search`，头 `Authorization: Bearer {key}`、`Content-Type: application/json`；体 `{ "query": <用户原话>, "count": 5, "summary": true }`。
- 响应解析（包内私有 record）：`code == 200` 且 `data.webPages.value` 非空 → 取每条 `name` + `summary`（缺 summary 退 `snippet`），单条摘要截断 300 字符；`code != 200` / 缺字段 / 空列表 → 返回 null（调用方退书架）。
- 超时沿用 Boot RestClient（connect 3s / read 20s）；异常向上抛由 AssistantService catch 退书架。
- 钥匙空串 → generate 直接返回 null，零出网。

## 6. 浓缩 prompt（定死）

system：`你是「归队」打卡助手。只依据给出的网友经验帖摘要回答，不编造来源与数据；中文；3–4 句、不超过 200 字；开头可以说「翻了几篇大家的经验帖」；不得出现「漏」「连续」「坚持」「加油」「失败」「streak」与任何连续天数；语气为事实陈述，不催促不鸡汤。`

> 实现期修订（T14，用户 2026-12-09 拍板）：本条原定为「不超过 120 字」，改为「不超过 200 字」。原因：真机第一轮实测里模型回了 124 字（即真实网文摘要的信息量常装不进 120 字），而当时讨论过的另一种做法（加一道按长度的硬拦、超长就退书架）被用户否掉，选了放宽上限。句数口径（3–4 句）与禁词、连续天数禁令均不变；计划草案的 ≤120 字（既有 Requirement）不受影响。

user：`【网友经验帖摘要】\n{逐条: 标题 — 摘要}\n【用户提问】\n{message}`

模型文本经 `ForbiddenOutputGuard.isClean` 后才作为回复；不过 → 书架 + warn（护栏拦截分支）。

## 7. 内置经验书架（常量，定死文案）

- 复盘条：`有人每周只写三行：这周做成了什么、卡在哪、下周试什么。你可以借这个格式，周末花两分钟写一遍。`
- 打卡条：`有人把打卡绑在每天必做的动作后面：刷完牙就背五个词。不靠记性，靠顺序。`
- 默认条：`有人把目标砍到 15 秒能做完：先翻开书就算数。状态差的日子，做最小版也算完成。`

三条均过禁词审计（测试遍历断言）；数字仅「15 秒」「两分钟」「三行」类动作量，无 streak 类。

## 8. 日志脱敏扩展

`AssistantService.redactSecrets` 加性增一条正则：`Bearer\s+\S+` → `Bearer ***`（博查钥匙走 Authorization 头，异常消息可能回声）；既有 `sk-` 打码保留；单一来源不新建方法。经验分支 warn 口径与既有降级一致：分支名 + 异常类名 + 脱敏消息，不记堆栈入响应、不记钥匙。

> 实现期修订（T11 代码审查项 3）：本条原写为字符类 `[A-Za-z0-9._-]+`，实现时改为 `\S+`。原因：真钥匙为 Base64 / JWT 形态时含 `+ / =`，窄字符类会在首个特殊符前停下，把令牌后半段明文留在日志里，击穿「密钥绝不入日志」红线。已按 TDD 补复现用例 `AssistantServiceTest.bearerTokenWithBase64CharsIsFullyRedacted`（旧写法红：尾段明文残留；新写法绿）。`sk-` 那条保持既有口径不动（百炼钥匙为字母数字形态；若跟在 `Bearer ` 后会被本条一并吃满）。

## 9. 装配与构造器

- `RagConfig`（DASHSCOPE 门控内）增 bean：`ExperienceIntentClassifier(ChatModel)`、`ExperienceReplyGenerator(RestClient.Builder, @Value bocha.search.key, ChatModel)`。
- `AssistantService` 构造器增 `@Nullable ExperienceIntentClassifier`、`@Nullable ExperienceReplyGenerator` 两参；既有测试调用点连带补 null（行为不变）。
- `application.yml`：`bocha.search.key: ${BOCHA_API_KEY:}`。
- 无 DASHSCOPE 时两 bean 不装配 → 说法清单 + 书架路径，零出网零 token（与既有无钥匙口径一致）。

## 10. 规格增量清单（T1 落盘，归档合入）

`specs/ai-planning-chat/spec.md` delta，加性新增 Requirement：
1. 经验意图识别与优先级（说法清单 / 模型判定 / 异常按否 / 计划意图优先 / 先于 A1）；
2. 搜索接地经验回复（双钥匙门控、博查契约、浓缩 prompt 约束、护栏、帧契约不变）；
3. 内置经验书架备胎（三条文案、分派、不声称搜网、各降级分支）；
4. 经验分支日志脱敏（Bearer 打码、warn 口径）。
既有 Requirement 正文不改（帧契约 / 多轮裁剪 / A1–A6 / 护栏 / 降级矩阵原样）。基线归档时仅 1.8 增 BOCHA_API_KEY 事实 + 修订记录；1.5/1.7 与 api-conventions 不动（零新 schema/端点）。

## 11. 测试策略（恒离线）

- `ExperienceIntentClassifierTest`：mock ChatModel 答是/否/异常前缀形态（镜像 PlanIntentClassifierTest）。
- `ExperienceReplyGeneratorTest`：MockRestServiceServer 桩博查（200 有结果 / 200 空 / code!=200 / 抛异常 / 钥匙空零请求）+ mock ChatModel 浓缩文本；摘要截断断言。
- `AssistantServiceTest` 增：说法清单命中/未命中；书架三分派；护栏拦截退书架；搜索 null 退书架；异常退书架 + Bearer 打码 warn；计划意图优先于经验意图；无 active 目标问经验仍得书架（先于 A1）；既有 A1–A6 用例零改动保持绿。
- `AssistantApiTest` 增：无钥匙说法清单路径真实帧流（chunk+end、拼接等于书架文案）；只读不写库回归。
- `RagConfigTest` 增：无 DASHSCOPE 时两新 bean 不装配。
- 前端：零改动，npm test / build 回归 + gen:api diff 为空断言。

## 12. 风险与边界

- **免费额度 3 个月到期 / 耗尽**：博查返回配额错 → 搜索 null → 书架，功能不坏；续费 0.036 元/次或换源属将来提案。
- **搜索质量**：经验帖 SEO 噪声 → 浓缩 prompt 限定"只依据摘要"；护栏兜底禁词；质量真机冒烟抽查。
- **双钥匙依赖**：真实搜索路径需两把钥匙；冒烟脚本两次 Read-Host；缺任一路径有独立测试与冒烟步骤。
- **展示禁令**：书架文案常量审计 + 模型文本护栏单一来源；不展示任何原始帖文/链接。
- **read 20s 超时**：搜索+浓缩串行最坏约 40s 悬挂？——博查 0.15s 级响应 + 模型秒级；异常即退书架；前端既有思考期与失败重试口径不变，不新增超时配置。