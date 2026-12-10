# Design: add-weather-badge

## 1. 方案总述

后端新增 `weather` 能力包，代理高德两个免费 Web 服务接口（行政区划查询：中文城市名 → adcode；天气查询 `extensions=base`：实况中文天气 + 整数温度），钥匙 `AMAP_API_KEY` 只从环境变量来，内存缓存 10 分钟，只读端点 `GET /api/home/weather?city=`。前端品牌栏日期右侧挂一个自取数的小组件：城市从固定 38 城清单里点选（原生下拉框），localStorage 记住，成功显示「城市 天气 温度°」，加载中不渲染，失败（含未配钥匙）下拉框重新出现、无错误文案；点天气文字可换城市或取消。壳不取数、品牌栏弱化、断签无损等全部既有不变量不动。

## 2. 实测证据（2026-12-08，本机出网探针，假钥匙）

```
GET https://restapi.amap.com/v3/weather/weatherInfo?city=110000&key=probe-invalid-key&extensions=base
→ { status: "0", info: "INVALID_USER_KEY", infocode: "10001" }

GET https://restapi.amap.com/v3/config/district?keywords=北京&subdistrict=0&key=probe-invalid-key
→ { status: "0", info: "INVALID_USER_KEY", infocode: "10001" }
```

两接口网络通路正常、返回结构化 JSON；`INVALID_USER_KEY` 证明只差真钥匙。真钥匙全链路验证放在 T12 冒烟（用户注册后配入环境变量）。

高德免费档事实（公开资料，2026-12 检索）：个人认证 5000 次/日、QPS 3；天气与行政区划查询共用配额；仅覆盖国内城市；天气接口 `city` 参数只认 adcode。单用户 + 10 分钟缓存下日用量几十次，余量充足。

**用户领钥匙步骤**（T12 前置）：lbs.amap.com 注册 → 控制台「应用管理」→ 创建新应用 → 「添加 Key」，服务平台选 **Web 服务** → 复制 Key，启动后端前配入环境变量 `AMAP_API_KEY`（绝不写入任何仓库文件）。

## 3. 候选方案与取舍

| 决策点 | 选定 | 放弃的候选 | 理由 |
| --- | --- | --- | --- |
| 天气源 | 高德 Web 服务（用户点名） | Open-Meteo（免注册免钥匙、全球覆盖，初版提案选定，已实测通）；和风 / 心知（同样要钥匙，无额外优势） | 用户明确决策；中文天气原生、国内服务稳定；代价是需注册钥匙、仅国内城市 |
| 城市名 → adcode | 高德行政区划查询接口（keywords=城市名，subdistrict=0，取第 1 条） | 前端内置 adcode 表（维护负担、覆盖不全）；让用户直接输 adcode（反人类） | 同平台同钥匙同免费额度；中文实测可达（探针） |
| 天气文案 | 直接用高德 `lives[0].weather` 中文 + 禁词检查 | 自建 WMO 映射表（Open-Meteo 版方案，高德不需要） | 少一张表少一处维护；外部文案过 `ForbiddenOutputGuard`（禁词单一来源，只引用不修改） |
| 钥匙管理 | `AMAP_API_KEY` 环境变量，`application.yml` 占位空串 | 写进配置文件 / 前端持有 | 沿用 DASHSCOPE 先例与项目红线；前端永不接触钥匙 |
| 未配钥匙语义 | 503（不出网）→ 前端静默 | 专用"未配置"状态码 / 前端提示去配钥匙 | 品牌栏弱化不抢焦点；单用户本地工具，配钥匙是部署动作不是用户动作 |
| 城市存储 | 清单点选一次，localStorage 记住 | 浏览器 geolocation / IP 定位 / 后端建表 | 零授权弹窗、零新表；对话历史浏览器侧持有已有先例 |
| 展示位置 | 品牌栏日期右侧一小截 | 今日页天气卡；新 tab | 用户已拍板方案 A；不抢今日目标焦点 |
| 缓存 | Service 内手写 ConcurrentHashMap + 时间戳，TTL 10 分钟 | Spring Cache / Caffeine（backend 规则禁止缓存依赖）；不缓存 | 纯 JDK 代码非依赖；免费配额 QPS 3 下缓存是必需品；重启即清 |
| 上游失败语义 | 503 + 前端静默隐藏 | 统一 500（api-conventions 禁止）；前端失败块（品牌栏非卡片块） | 语义准确；品牌栏保持弱化 |
| 设城市交互 | 原生下拉框 + 固定 38 城清单（用户拍板） | 自由输入（初版方案，要打字的）；省市两级联动（多一步操作）；自定义下拉浮层 / radix Select（portal 高层级遮挡，违反壳不变量） | 不打字不会错；系统弹层页面内零浮层零 z-index；零新依赖 |
| 城市清单 | 前端常量 38 城（4 直辖市 + 26 省会 + 8 热门，见 6.4） | 后端下发清单（多一个端点，单用户无必要）；全国全量城市（清单爆炸，用户已拍板主要城市） | 清单只存城市名，名→adcode 仍由后端负责；单处使用不抽象（DRY） |
| ADR | 不新增 | ADR-0005 | 无新依赖；钥匙管理沿用既有先例；可逆决策，取舍全量记录于本文件 |

## 4. 接口契约（定死）

### 4.1 端点

`GET /api/home/weather?city=<城市名>` —— 只读，不写任何表。

| 情况 | 状态码 | 说明 |
| --- | --- | --- |
| 成功 | 200 | `WeatherResponse` |
| `city` 缺失 / 去首尾空白后为空 / 超 50 字符 | 400 | `ResponseStatusException` 中文原因（错误响应不带对外文案，前端按状态码映射，沿用既有约定） |
| 行政区划查询 `districts` 缺失 / 空数组 | 404 | 城市没找到（契约防御分支；前端清单城市均可解析，404 与其他失败同待遇，见 6.2） |
| 未配置钥匙（`AMAP_API_KEY` 空） | 503 | **不发起任何出网调用**，直接返回；属预期部署态，不记 warn |
| 高德业务失败（任一接口 `status != "1"`，含 10001 钥匙无效 / 10003 日配额耗尽 / 10044 QPS 超限等全部 infocode） | 503 | warn 日志只记 infocode + info，**不记 URL、不记 key** |
| 网络异常 / 超时 / 响应缺字段 / 温度解析失败 / 天气文案未过禁词检查 | 503 | warn 日志记异常类名 + 脱敏消息（`key=` 参数值打码为 `key=***`），不记堆栈入响应 |

### 4.2 DTO（避开基线 1.5 全部 26 个占用名）

```java
public record WeatherResponse(
    @Schema(requiredMode = REQUIRED) String city,        // 高德 districts[0].name，如「北京」
    @Schema(requiredMode = REQUIRED) String condition,   // 高德 lives[0].weather 中文，如「阴」
    @Schema(requiredMode = REQUIRED) Integer temperature // Integer.parseInt(lives[0].temperature)，°C 整数
) {}
```

三字段均非空，无 nullable 标注需求；普通 JSON，走既有 `gen:api` 链路，`api-type-alignment` 规格零增量。

### 4.3 上游调用（钥匙只出现在后端出网请求里）

1. 行政区划：`https://restapi.amap.com/v3/config/district?keywords={URLEncode(city)}&subdistrict=0&key={key}`
   → `status="1"` 且 `districts` 非空：取 `districts[0].adcode / name`；`districts` 空 → 404；`status!="1"` → 503。
2. 天气实况：`https://restapi.amap.com/v3/weather/weatherInfo?city={adcode}&extensions=base&key={key}`
   → `status="1"` 且 `lives` 非空：取 `lives[0].weather / temperature`；`lives` 空 / 缺字段 / temperature 非整数 → 503；`status!="1"` → 503。
3. `condition` 须过 `ForbiddenOutputGuard.isClean`（复用 `assistant.rag` 包禁词单一来源，plain 实例化，不修改该类）；不过 → 503。
4. 上游 JSON 用包内私有 record 反序列化（不进 OpenAPI schemas，不作对外 DTO）。
5. HTTP 客户端：注入 Boot 自动装配的 `RestClient.Builder`（沿用 `spring.http.client` connect 3s / read 20s，不新增超时配置项）。
6. 配置：`application.yml` 增 `amap.weather.key: ${AMAP_API_KEY:}`；Service 构造器注入该值，空串即"未配置"。

### 4.4 缓存

- `ConcurrentHashMap<String, CacheEntry>`，key = trim 后的 city 原串；entry = (WeatherResponse, fetchedAtMillis)。
- 命中且 `now - fetchedAt < 10min` → 直接返回，不出网（省配额、扛 QPS 3）；过期 → 重走两跳并覆盖。
- 400 / 404 / 503 不写缓存（无负缓存，YAGNI）；重启清空；无持久化文件。
- 每次缓存未命中消耗 2 次高德日配额（district + weather）。

### 4.5 日志脱敏（红线）

- 高德请求 URL 含 `key=` 明文：任何日志**不得记录完整 URL**；异常消息先经正则打码（`key=[^&\s"']+` → `key=***`）再入 warn。
- 业务失败 warn 只记 `infocode` + `info`（高德错误响应本身不含钥匙）。
- 与助手 `sk-` 打码先例同口径；T3 用假钥匙断言日志零明文。

## 5. 后端结构

```
com.kuajing.backend.weather/
  WeatherController.java   // 仅路由 + 参数绑定，GET /api/home/weather
  WeatherService.java      // 校验、钥匙门控、两跳调用、禁词检查、缓存、脱敏 warn；构造器注入 RestClient.Builder + key + 时钟
  WeatherResponse.java     // 对外 DTO
```

无 Repository / 实体（不碰数据库）。校验规则在 Service（与 backend 规则一致）。

**测试离线策略**：Service 单测用 `MockRestServiceServer.bindTo(RestClient.Builder)`（Spring Framework 6.2 原生支持，Boot 3.5 在栈内）桩掉两个高德 URL，恒不出网、零配额消耗；未配钥匙分支断言零出网请求。Controller 用 MockMvc + Mockito mock Service（沿用既有模式）。集成层面断言 api-docs 含新 path 与 schema、goal / check_in 表零写入。

## 6. 前端设计（清单点选版，后端 DTO / 状态码不变）

### 6.1 文件

- `src/lib/weatherApi.ts`：`fetchWeather(city)`，类型别名 `WeatherData = components['schemas']['WeatherResponse']`；URL 相对路径 `/api/home/weather?city=...`（encodeURIComponent）；任何非 2xx（含 404 / 503）/ 网络失败 → 统一抛 `Error('天气暂时不可用')`；无 404 专用文案（清单城市均可解析，404 仅为后端契约防御）。
- `src/components/WeatherBadge.tsx`（+ 同目录测试）：品牌栏天气段，自取数；城市清单为本文件内常量（单处使用，不抽象）。
- `App.tsx`：header 右侧日期 span 之后挂 `<WeatherBadge />`（header 在 tab 条件渲染之外，切 tab 不重挂、不重新取数——壳不取数不变量延续）。

### 6.2 组件状态机（定死）

| 状态 | 判定 | 渲染 |
| --- | --- | --- |
| 未设城市 | localStorage 无城市 | 原生下拉框，占位项「设城市」（空值）+ 38 城选项 |
| 加载中 | 已选城市、请求未回 | 天气段不渲染（下拉框也隐藏；无骨架——品牌栏非卡片块，块级三件套不适用，写入 shell delta 显式豁免） |
| 成功 | 200 | 天气文字按钮 `{city} {condition} {temperature}°`（如「北京 阴 -4°」） |
| 失败（任何非 200 / 网络错，含未配钥匙） | 请求未成功 | 下拉框重新出现（有当前城市则预选，否则占位项），无错误文案，日期照常 |
| 换城市 | 点击天气文字 | 下拉框（预选当前城市）+「取消」文字按钮；选新城市即提交，取消回天气文字 |

- onChange：空值（占位项）→ 不发请求；非空 → 写 localStorage（key `weather-city`）+ 更新城市状态触发取数（`useRemoteData`，deps=[city]）。
- 「取消」仅在换城市态出现，点击回上次成功的天气文字，不清 localStorage。
- 无自由输入、无 Esc 处理（原生下拉自带取消）、无 404 专用提示；失败后下拉框重现即为重试出口（重选同城即重发）。
- localStorage 只存城市名串；取数一律经后端（缓存兜住重复请求）；前端永不接触钥匙。

### 6.3 视觉与排版

- 天气文字与日期同风格：`font-mono text-mono-sm text-muted tabular-nums`；与日期之间 ` · ` 分隔；整行 `whitespace-nowrap`，≤480px（含 320px）不折行、不溢出、不与品牌字重叠（成功态右侧仅日期 + 天气文字；未设态为日期 + 窄下拉框）。
- 下拉框：原生 `select`，`text-label-sm text-muted` + `bg-card border-hairline rounded-input`，高度 ≤24px 不撑高 header；选项弹层由系统渲染，页面内零浮层、零 z-index、零新滚动容器；不引入 radix Select 等新依赖。
- 「取消」为 12px muted 文字按钮（label-sm）。
- 只用 v2 既有 token（muted / card / hairline），七级字阶内（mono-sm / label-sm），无新色相、无图标、无新动效、无 `@keyframes`。
- 品牌栏弱化不变：最大字号节点仍是今日目标名（`text-hero`）；天气段不得用 `text-card-title` 及以上。

### 6.4 城市清单（前端常量，38 个，顺序即下拉选项顺序）

- 直辖市（4）：北京、上海、天津、重庆
- 省会（26）：哈尔滨、长春、沈阳、呼和浩特、石家庄、太原、济南、郑州、西安、兰州、西宁、乌鲁木齐、拉萨、成都、贵阳、昆明、南宁、长沙、武汉、南昌、合肥、南京、杭州、福州、广州、海口
- 热门城市（8）：深圳、苏州、青岛、大连、厦门、宁波、无锡、佛山

清单只存城市名（名 → adcode 由后端行政区划查询负责）；全部城市名过禁词审计；清单外城市不可选（用户拍板，将来要扩清单属新提案）。

## 7. 规格增量清单（T1 落盘，归档时合入）

| 文件 | 内容 |
| --- | --- |
| `specs/home-weather/spec.md`（新能力） | 端点契约（4.1–4.2）、两跳上游与禁词检查（4.3）、缓存（4.4）、钥匙门控与日志脱敏（4.5）、只读不写库、离线测试约束；前端天气段行为（6.2 状态机、localStorage、静默规则） |
| `specs/homepage-shell/spec.md`（delta） | 品牌栏 Requirement 修订：右侧 = 日期 + 可选天气段（下拉框 / 天气文字）；天气由挂载组件自取数（壳仍不取数、切 tab 不产生天气请求）；加载中不渲染、失败下拉框重现（无错误文案）为品牌栏显式规则（非卡片块，不适用块级三件套）；弱化与不抢焦点约束延续 |

`visual-theme` / `api-type-alignment` 无 delta。基线 1.5 / 1.7 / 1.8 与 `api-conventions` §5 表在归档任务中同步（18 端点、27 占用名、AMAP_API_KEY 门控事实）。

## 8. 风险与边界

- **钥匙依赖**：用户未注册 / 未配 `AMAP_API_KEY` 时，选城市后取数失败、下拉框重现，无错误文案不催促，但天气永不可见；T12 冒烟需用户先领钥匙。无钥匙路径本身是规格内行为（503 → 下拉框重现），有独立测试与冒烟步骤覆盖。
- **免费配额与 QPS**（5000 次/日、QPS 3）：单用户 + 10 分钟缓存远低于限；配额耗尽（10003）/ 超频（10044）→ 503 静默，次日自动恢复。不做配额计数与预警（YAGNI）。
- **仅国内城市 + 清单外不可选**：用户拍板主要城市清单点选；清单外城市无入口。后端 404 分支保留为契约防御，前端与其他失败同待遇（下拉框重现）。
- **高德可达性波动**：本机今日实测通；运行时失败 → 静默隐藏，品牌栏回到现状；不引入第二天气源（YAGNI，真长期不可达再立提案换源）。
- **read 20s 超时偏长**：加载期间天气段本就不渲染，用户无感知等待，不阻塞页面任何交互；不为天气单独加超时配置。
- **503 为新状态码用法**：加性、仅本端点使用，前端映射为静默，不影响既有端点状态码语义。
- **钥匙泄露面**：钥匙只在后端出网 URL 与进程环境变量中；日志打码有测试断言；前端 / git / 配置文件默认值均无钥匙。
- **展示禁令**：高德天气文案过禁词检查（单一来源复用）；「设城市」占位项 / 「取消」/ 「天气暂时不可用」与 38 个城市名全部事实陈述，过审计；不派生任何统计。