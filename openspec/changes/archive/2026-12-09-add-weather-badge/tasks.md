# Tasks: add-weather-badge

> 逐条推进，每条行为任务走 TDD（RED → GREEN → REFACTOR），完成并验证后立即勾选。
> 全部自动化测试恒离线：后端 MockRestServiceServer / Mockito，前端 mock fetch，零真实出网、零高德配额消耗。
> 真钥匙只在 T12 冒烟使用（用户注册后配入环境变量 AMAP_API_KEY），绝不入仓库文件。

## T1 规格增量落盘

- [x] 在 `openspec/changes/add-weather-badge/specs/` 下写 `home-weather/spec.md`（新能力，Requirement + WHEN/THEN Scenario，覆盖 design 4.1–4.5 与 6.2 全部行为）与 `homepage-shell/spec.md`（delta，品牌栏天气段 + 壳不取数延续 + 静默豁免）。
- 验收：两份 delta 与 design.md 逐条对得上；场景覆盖 400/404/503/200、未配钥匙零出网、高德 status=0 分支、禁词检查、缓存命中与过期、日志脱敏、只读不写库、前端五态（未设/加载/成功/失败/换城市）、38 城清单、320px 不折行、切 tab 不取数。

## T2 后端：城市校验与行政区划查询（RED → GREEN）

- [x] 先写 `WeatherServiceTest`：city 为 null/空白/超 50 字符 → 400 语义异常；未配钥匙（空串）→ 503 语义且 MockRestServiceServer 零请求；district 桩返回「北京」→ 解析出 adcode/name；桩返回空 districts / 缺 districts → 404 语义；桩返回 status=0 → 503 语义。运行确认 RED（功能未实现）。
- [x] 实现 `WeatherService` 校验、钥匙门控与 district 调用（MockRestServiceServer 桩上游，恒离线），跑 GREEN。
- 验收：T2 用例全绿；测试输出留存；无真实出网。

## T3 后端：天气实况解析、禁词检查与脱敏日志（RED → GREEN）

- [x] 先写测试：weather 桩返回 lives[0]（weather=阴、temperature="-4"）→ 组装 WeatherResponse（city 用 district 名、温度整数）；lives 空 / 缺字段 / temperature 非整数 → 503 语义；weather 文案含禁词（桩造「坚持晴」）→ 503 语义；weather 桩 status=0（10003 配额耗尽）→ 503 且 warn 只含 infocode/info；桩抛异常且异常消息回声含 `key=fake-secret` 的 URL → 503 且 warn 中 key 打码为 `key=***`、无 fake-secret 明文、响应不含堆栈/类名。运行 RED。
- [x] 实现 weather 调用、`ForbiddenOutputGuard.isClean` 复用（只引用不修改）、异常分支与脱敏 warn，跑 GREEN。
- 验收：全部分支绿；日志零钥匙明文（假钥匙断言）；高德常见天气词（晴/多云/阴/阵雨/雷阵雨/小雨/中雨/大雨/雪/雾/霾等）抽查过禁词检查。

## T4 后端：10 分钟缓存（RED → GREEN）

- [x] 先写测试：同一城市连续两次调用，上游桩只被请求一轮（district+weather 各 1）；注入时钟使缓存过期后再调，上游被再次请求；404/503 后重试仍出网（无负缓存）。运行 RED。
- [x] 实现 ConcurrentHashMap + 时间戳缓存（可注入时钟以便测试），跑 GREEN。
- 验收：缓存命中/过期/不缓存失败三条全绿；不引入任何缓存依赖。

## T5 后端：Controller + DTO + OpenAPI + 配置（RED → GREEN）

- [x] 先写 `WeatherControllerTest`（MockMvc + mock Service）：200 返回三字段 JSON；400/404/503 状态码映射；错误响应不含堆栈/SQL/类名。再写 api-docs 断言：paths 含 `/api/home/weather`、schemas 含 `WeatherResponse` 且三字段进 required；调用前后 goal/check_in 表零写入。运行 RED。
- [x] 实现 `WeatherController` 与 `WeatherResponse`（@Schema REQUIRED 标注）；`application.yml` 增 `amap.weather.key: ${AMAP_API_KEY:}`（占位空串，无真钥匙）。跑 GREEN。
- 验收：T5 全绿；`WeatherResponse` 不与基线 1.5 任何占用名冲突；仓库内无真钥匙；后端全量 `mvn test` 通过。

## T6 前端类型生成与契约快照

- [x] 后端在线（8080）执行 `cd frontend; npm run gen:api`；核对 `api-schema.d.ts` diff 仅新增 `WeatherResponse` schema 与 1 个 path；同步契约快照（沿用既有快照流程）。
- 验收：diff 无既有 schema/路径变化；`npm run build` 通过。
- 实测记录：8080 被用户旧后端占用，改从 8081 新代码实例生成（npx openapi-typescript 同参数）；与 8080 旧契约生成物 no-index 比对仅 +44 行（weather path + WeatherResponse + operation）；快照同步后 18 paths / 31 schemas；build 通过。

## T7 前端：weatherApi.ts（RED → GREEN）

- [x] 先写 `weatherApi.test.ts`：mock fetch 断言请求 URL 为相对路径 `/api/home/weather?city=...`（中文 encodeURIComponent）；200 → 返回生成类型数据；任何非 2xx（含 404 / 503）/ 网络错 → 统一抛「天气暂时不可用」。运行 RED。
- [x] 实现 `weatherApi.ts`（类型别名 `components['schemas']['WeatherResponse']`，禁止手写字段），跑 GREEN。
- 验收：T7 全绿；无手写后端 interface、无 any。

## T8 前端：WeatherBadge 组件（RED → GREEN）

- [x] 先写 `WeatherBadge.test.tsx`（mock weatherApi + localStorage）：①无城市渲染原生下拉框，占位项「设城市」+ 38 城选项；②选「北京」→ localStorage 写入且发起取数；③成功渲染「北京 阴 -4°」格式；④加载中不渲染天气段、无骨架；⑤失败（503/网络错/404）→ 下拉框重现且预选当前城市、无错误文案；⑥点击天气文字 → 下拉框预选 +「取消」按钮；⑦换城市态选新城市 → 更新显示并写 localStorage；⑧点「取消」→ 回天气文字、localStorage 不变；⑨重挂载后读 localStorage 直接取数；⑩选占位项空值不发请求。运行 RED。
- [x] 实现 `WeatherBadge.tsx`（useRemoteData 取数，状态机按 design 6.2，城市清单按 6.4），跑 GREEN。
- 验收：十场景全绿；原生 select、无自定义浮层/新滚动容器/新 keyframes/新依赖；断言用户可观察行为而非内部 state。

## T9 前端：App 壳集成（RED → GREEN）

- [x] 先写/改 `App.test.tsx`：①header 日期旁渲染天气段（mock 成功态）；②切换五个 tab 天气取数只发生一次（壳不取数回归：切 tab 不产生任何新天气请求）；③无城市时品牌栏与现状一致（仅日期 + 设城市按钮）；④320px 视口 header 不折行不溢出。运行 RED。
- [x] `App.tsx` header 挂载 `<WeatherBadge />`，跑 GREEN。
- 验收：T9 全绿；既有 App 回归用例零破坏。

## T10 视觉与文案审计

- [x] 检索本次新增前端代码：字号类仅七级语义（mono-sm/label-sm）、色值仅 v2 token（muted/card/hairline）、无新色相/图标/循环动效/@keyframes；审计全部新增文案（「设城市」占位项、「取消」、「天气暂时不可用」、38 个城市名）无禁词、无 streak 数字、事实陈述；品牌栏最大字号仍为目标名。
- 验收：审计清单逐项通过并留存证据；违规项为零。
- 实测记录：新增文件字号类仅 text-mono-sm/text-label-sm；色值类仅 bg-card/border-hairline/text-muted；禁词检索仅 2 处命中且均为代码注释（非对外文案）；无 @keyframes/animate-/hex；品牌栏品牌字 text-card-title 不变、天气段 12px。

## T11 全量回归

- [x] 后端 `mvn test` 全绿；前端 `npm test` 全绿 + `npm run build`（含 tsc）通过；确认全程零真实出网（测试日志无高德真实请求、零配额消耗）。
- 验收：三份输出留存；无跳过/放宽断言。
- 实测记录：后端 308/308（weather-t11-be.log，含天气 27 用例）；前端 277/277、24 文件（weather-t11-fe-test.log，含天气 19 用例）；build 通过（weather-t11-fe-build.log）；回归恒置空 DASHSCOPE 钥匙（环境残留钥匙曾致 3 个无钥匙用例假失败，置空后全绿）。

## T12 真机冒烟（需用户先领钥匙并配合启动后端）

- [x] 前置：用户按 design 第 2 节步骤注册高德、领 Web 服务 Key，配入环境变量 `AMAP_API_KEY` 后启动后端 + 前端 dev。
- [x] 带钥匙走查并截图：①首次打开显示「设城市」下拉框 → ②选「北京」→ 天气段出现真实天气 → ③点击天气 → 选「上海」→ 天气更新 → ④点击天气 → 点「取消」→ 回上海天气 → ⑤停后端/断网刷新 → 下拉框重现、无错误文案、日期照常 → ⑥恢复后刷新 → 天气回来。核对 header 移动端不折行、品牌栏不抢焦点。
- [x] 无钥匙路径走查：另起无 AMAP_API_KEY 的后端实例，确认选城市后下拉框重现、无错误文案、其余功能照常（截图）。
- [x] 日志钥匙审计：扫描冒烟日志，钥匙明文命中必须为 0。
- [x] 冒烟后清理：localStorage 测试城市复原、确认数据库种子零变化（只读端点）、停掉临时实例。
- 验收：截图留存于本变更目录；真实天气与高德控制台/探针抽查一致；日志零钥匙泄露；数据库零写入。
- 实测记录（2026-12-09）：9 张截图存于本目录验收截图/；带钥匙实显示「北京市 多云 -6°」「上海市 阴 8°」（city 为高德返回行政区名，含「市」后缀，符合 spec 口径）；390/320 视口单行无溢出（iframe 精确视口实测）；五 tab 禁词零命中；无钥匙实例选城市后下拉框重现预选、界面零错误文案；冒烟日志 32 位 hex / key= 命中 0；库中 goal=2/check_in=0 为昨日遗留（时间戳 12-08），非本次写入；临时 8081/5175 实例与临时 vite 配置已清理；⑤的断网等价路径由无钥匙 503 实例覆盖（同一 failed 分支）。

## T13 归档（⚠️ 待用户验收确认后才可执行）

- [x] 用户明确验收通过后：两份 delta 合入 `openspec/specs/`（home-weather 新建、homepage-shell 修订）；基线 1.5 增 `WeatherResponse`、1.7 增至 18 端点、1.8 补 AMAP_API_KEY 门控与高德免费档事实并追加修订记录；`api-conventions` §5 表同步（27 名）；变更目录移至 `openspec/changes/archive/<YYYY-MM-DD>-add-weather-badge/`；AGENTS.md 交付清单补「品牌栏天气」。
- 验收：归档前必须拿到用户肯定答复；未确认前本条保持未勾选。
- 实测记录（2026-12-09）：用户回复「归档吧~」确认验收；specs 合入、基线 v13、api-conventions 27 名、AGENTS 八组接口与交付清单均已同步；目录移至 archive/2026-12-09-add-weather-badge/。