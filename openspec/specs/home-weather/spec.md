# home-weather Specification

## Purpose

品牌栏天气段能力：后端只读端点 `GET /api/home/weather?city=<城市名>` 代理高德两个免费 Web 服务接口（行政区划查询：中文城市名 → adcode；天气查询 `extensions=base`：实况中文天气 + 整数温度），钥匙 `AMAP_API_KEY` 只从环境变量读取；内存缓存 10 分钟；不写任何业务表。前端在品牌栏日期右侧以原生下拉框从固定 38 城清单点选城市（localStorage 记住），成功显示「城市 天气 温度°」，加载中不渲染、失败下拉框重现且无错误文案。未配钥匙 / 断网 / 配额耗尽时天气不可见但其余功能照常；自动化测试恒离线、零出网、零配额消耗。

## Requirements

### Requirement: 天气查询端点与请求契约

系统 SHALL 提供只读端点 `GET /api/home/weather?city=<城市名>`，成功返回 200 与 `WeatherResponse { city, condition, temperature }`：`city` 为高德行政区划查询返回的行政区名（String）、`condition` 为高德实况中文天气（String）、`temperature` 为整数摄氏度（Integer），三字段均非空且进 OpenAPI required 列表。`city` 缺失、去首尾空白后为空、或超过 50 字符 SHALL 返回 400。本端点 SHALL NOT 写入任何数据表。

#### Scenario: 正常返回三字段

- **WHEN** 请求 `city=北京` 且钥匙已配置、上游正常
- **THEN** 返回 200，body 含非空 `city` / `condition` 与整数 `temperature`
- **AND** `goal` 与 `check_in` 表行数与内容不变

#### Scenario: 空城市名

- **WHEN** `city` 缺失 / 空串 / 仅空白
- **THEN** 返回 400，不发起任何出网调用

#### Scenario: 超长城市名

- **WHEN** `city` 去首尾空白后长 51 字符
- **THEN** 返回 400，不发起任何出网调用

#### Scenario: 契约可生成

- **WHEN** 后端在线拉取 `GET /v3/api-docs`
- **THEN** paths 含 `/api/home/weather`，schemas 含 `WeatherResponse` 且三字段进 required
- **AND** 前端以 `components['schemas']['WeatherResponse']` 别名引用，不手写字段

### Requirement: 钥匙门控与出网纪律

钥匙 SHALL 只从环境变量 `AMAP_API_KEY` 读取（`application.yml` 仅占位空串），绝不入代码 / 配置默认值 / git。未配置钥匙时端点 SHALL 返回 503 且 SHALL NOT 发起任何出网调用，不记 warn（预期部署态）。前端 SHALL NOT 接触钥匙。

#### Scenario: 未配钥匙零出网

- **WHEN** `AMAP_API_KEY` 未配置时请求本端点
- **THEN** 返回 503，上游桩零请求
- **AND** 响应不含堆栈 / SQL / 内部类名

#### Scenario: 仓库无钥匙

- **WHEN** 检索仓库全部文件
- **THEN** 不存在真钥匙明文；配置项默认值为空串

### Requirement: 城市解析与天气实况

系统 SHALL 先调高德行政区划查询（`keywords=<城市名>`、`subdistrict=0`）取 `districts[0]` 的 adcode 与 name，再调天气查询（`city=<adcode>`、`extensions=base`）取 `lives[0]` 的 `weather` 与 `temperature`。行政区划 `districts` 缺失 / 空数组 SHALL 返回 404。任一接口 `status != "1"`（含钥匙无效 / 日配额耗尽 / QPS 超限等全部 infocode）、网络异常 / 超时、`lives` 缺失 / 空、字段缺失、`temperature` 非整数 SHALL 返回 503。`temperature` SHALL 为高德实况温度字符串解析的整数（不做四舍五入运算，高德已给整数）。

#### Scenario: 两跳解析成功

- **WHEN** 行政区划桩返回「北京」adcode、天气桩返回 weather=阴 / temperature="-4"
- **THEN** 响应 city=北京、condition=阴、temperature=-4

#### Scenario: 城市没找到

- **WHEN** 行政区划桩返回空 districts / 缺 districts
- **THEN** 返回 404，不调天气查询

#### Scenario: 高德业务失败

- **WHEN** 任一接口桩返回 status=0（如 infocode=10003 配额耗尽）
- **THEN** 返回 503，记一条 warn 且只含 infocode 与 info

#### Scenario: 实况缺字段或温度非整数

- **WHEN** 天气桩 lives 为空 / 缺 weather / temperature="abc"
- **THEN** 返回 503

#### Scenario: 网络异常

- **WHEN** 上游桩抛异常（含超时）
- **THEN** 返回 503，响应不含堆栈 / SQL / 内部类名

### Requirement: 天气文案禁词检查

`condition` SHALL 经全站禁词单一来源检查（复用 `ForbiddenOutputGuard`，只引用不修改）：含禁词（「漏」「连续」「坚持」「加油」「失败」「streak」，大小写无关）或 streak 类数字即判违规，SHALL 返回 503 且不出对外文案。

#### Scenario: 含禁词的天气文案被拦

- **WHEN** 天气桩返回 weather=「坚持晴」
- **THEN** 返回 503，响应 body 不含该文案

#### Scenario: 常见天气词放行

- **WHEN** 天气桩返回晴 / 多云 / 阴 / 阵雨 / 雷阵雨 / 小雨 / 中雨 / 大雨 / 雪 / 雾 / 霾
- **THEN** 检查放行，正常组装响应

### Requirement: 十分钟缓存

系统 SHALL 以 trim 后城市名为 key 做内存缓存（手写 JDK Map，不引入缓存依赖），TTL 10 分钟：命中且未过期 SHALL 直接返回、零出网；过期 SHALL 重走两跳并覆盖。400 / 404 / 503 SHALL NOT 写缓存（无负缓存）。重启清空，无持久化文件。

#### Scenario: 命中期内零出网

- **WHEN** 同一城市连续两次调用且间隔小于 10 分钟
- **THEN** 上游桩只被请求一轮（行政区划 + 天气各 1 次）

#### Scenario: 过期重取

- **WHEN** 缓存时间戳超过 10 分钟后再次调用
- **THEN** 上游被再次请求，缓存覆盖为新结果

#### Scenario: 失败不缓存

- **WHEN** 一次 404 / 503 之后立即重试
- **THEN** 仍发起出网调用（不缓存失败）

### Requirement: 日志脱敏

高德请求 URL 含 `key=` 明文：任何日志 SHALL NOT 记录完整 URL；异常消息入 warn 前 SHALL 将 `key=` 参数值打码为 `key=***`。业务失败 warn SHALL 只记 infocode 与 info。SHALL NOT 记录钥匙明文与堆栈入响应。

#### Scenario: 异常回声 URL 打码

- **WHEN** 上游异常消息回声含 `key=fake-secret` 的 URL
- **THEN** warn 日志中为 `key=***`，不含 fake-secret 明文

#### Scenario: 业务失败日志最小化

- **WHEN** 高德返回 status=0
- **THEN** warn 只含 infocode 与 info，不含 URL 与 key

### Requirement: 前端天气段与城市点选

品牌栏日期右侧 SHALL 渲染天气段，由挂载组件自行取数（壳不取数）。城市 SHALL 从固定 38 城清单（4 直辖市 + 26 省会 + 8 热门城市）以**原生下拉框**点选，占位项为「设城市」（空值）；SHALL NOT 提供自由输入。选中非空城市 SHALL 写入浏览器 localStorage（key `weather-city`）并触发取数；空值 SHALL NOT 发请求。状态机 SHALL 为：未设城市 → 下拉框（占位项）；加载中 → 天气段不渲染（无骨架）；成功 → 天气文字按钮 `{city} {condition} {temperature}°`；失败（任何非 200 / 网络错，含未配钥匙）→ 下拉框重新出现（有当前城市则预选）、无错误文案；点击天气文字 → 下拉框（预选当前城市）+「取消」文字按钮，选新城市即提交、取消回天气文字且不清 localStorage。重挂载 SHALL 读 localStorage 直接取数。切换 tab SHALL NOT 产生天气请求。

#### Scenario: 首次打开待选城市

- **WHEN** localStorage 无城市时打开应用
- **THEN** 日期旁为原生下拉框，占位项「设城市」，含 38 城选项
- **AND** 未发起天气请求

#### Scenario: 点选城市记住并取数

- **WHEN** 用户在下拉框选「北京」
- **THEN** localStorage 写入北京，发起一次天气请求
- **AND** 成功后显示「北京 {天气} {温度}°」格式文字

#### Scenario: 加载中不渲染

- **WHEN** 已选城市、请求未回
- **THEN** 天气段不渲染，无骨架、无错误文案

#### Scenario: 失败下拉框重现

- **WHEN** 请求失败（503 / 404 / 网络错）
- **THEN** 下拉框重新出现且预选当前城市，无错误文案，日期照常

#### Scenario: 换城市与取消

- **WHEN** 用户点击天气文字
- **THEN** 出现下拉框（预选当前城市）与「取消」按钮
- **AND** 选新城市后显示更新为新城市天气；点「取消」回原天气文字且 localStorage 不变

#### Scenario: 刷新后记住城市

- **WHEN** 已设城市后刷新页面
- **THEN** 读 localStorage 直接取数，无需重新点选

#### Scenario: 切 tab 不取数

- **WHEN** 用户在五个 tab 间切换
- **THEN** 天气请求只发生一次（挂载时），切换不产生新请求

### Requirement: 天气段视觉与文案约束

天气段 SHALL 只用 v2 色板 token（muted / card / hairline）与七级字阶（mono-sm / label-sm）：天气文字与日期同为 `font-mono text-mono-sm text-muted tabular-nums`、以 ` · ` 分隔；下拉框为原生 select（`bg-card border-hairline rounded-input`，高度不撑高 header），选项弹层由系统渲染，页面内 SHALL NOT 引入浮层 / 新 z-index / 新滚动容器 / 新依赖。整行 SHALL 在 ≤480px（含 320px）不折行、不溢出。品牌栏最大字号节点 SHALL 仍为今日目标名。全部新增文案（「设城市」「取消」「天气暂时不可用」与 38 个城市名）SHALL 过展示禁令审计：无禁词、无 streak 数字、事实陈述。

#### Scenario: 窄视口不折行

- **WHEN** 在 320px 宽视口查看品牌栏（未设态与成功态）
- **THEN** 不折行、不溢出、不与品牌字重叠

#### Scenario: 视觉不越界

- **WHEN** 检查天气段新增代码的字号类与色值类
- **THEN** 只出现七级语义字号与 v2 token，无新色相 / 图标 / 循环动效 / @keyframes

#### Scenario: 文案审计

- **WHEN** 遍历天气段全部对外文案与城市清单
- **THEN** 均不含被禁六词与 streak 类数字