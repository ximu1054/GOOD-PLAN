# Tasks：首页首屏信息层次重排

> 每条一个 TDD 循环（RED → GREEN）。凡涉及视觉的条目，验收标准里写清"可观察证据"，不允许只写"改好了"。
> 全程不改后端、不改 `api-schema.d.ts`、不动 `PanelCard / BlockSkeleton / BlockFallback / NudgeCard / RejoinBanner / ProgressPage / GoalsTab`。

## 1. 按钮基座：字重落实 + 删除无需求支撑的变体

- [x] 1.1 **RED**：`TodayFocus.test.tsx` 新增用例「主按钮与降级入口的字号类」——断言主按钮 className 含 `text-card-title` 且含 `font-semibold`。运行 `cd frontend; npm test`。
      **验收**：新用例失败，失败原因是实现尚未加 `font-semibold`；既有用例保持绿。
      **实现调整**：原条目要求的"降级入口含 `pill-outline` 语义"断言并入第 3.1 条——该断言的实现落在 3.2（改 `TodayFocus.tsx`），留在 1.1 会让 1.2 无法只改 `button.tsx` 就变绿，破坏"一次 TDD 循环只动一处"。
- [x] 1.2 **GREEN**：改 `components/ui/button.tsx`——`pill` size 加 `font-semibold`；`sm` size 的 `rounded-md` 换成 `rounded-pill`；删除未被使用的 variant（`default / destructive / outline / secondary / link`）与 size（`default / lg / icon`），`defaultVariants` 改为 `{ variant: 'pill', size: 'pill' }`。运行 `npm test`。
      **验收（实测）**：158/158 绿（较改前 +1）、`npm run build` 通过；`text-white`/`rounded-md` 命中 0。
      **实现调整**：同时删掉基座里的 `font-medium`——它才是覆盖字阶字重的根源，只加 `font-semibold` 的话 `pill-sm`（`text-label-lg` 14/600）仍会被压成 500。

## 2. 壳：品牌栏退回弱化 + dock 收缩为 3 入口

- [x] 2.1 **RED**：更新 `App.test.tsx`——①「品牌栏展示归队与当前日期」补断言：品牌名节点 className 含 `text-card-title` 且不含 `text-hero`；日期节点 className 不含 `shadow-card`、不含 `bg-card`、含 `text-muted`；②删除 4 条占位相关用例（「复盘与同伴为占位入口…」「从今日切到复盘或同伴时不请求目标接口」「复盘与同伴占位不请求进度数据」「占位面板为卡片容器」）；③「底部导航五个入口各带图标」改为三个入口、nav 内 svg 数量=3。运行 `npm test`。
      **验收（实测）**：失败 2 条——`expected 'font-headline text-hero text-ink' to match /text-card-title/` 与导航 svg 数量不符（当前 5、期望 3）；4 条占位用例已不再执行（总数 15→11）。
- [x] 2.2 **GREEN**：改 `App.tsx`——品牌名 `font-headline text-card-title text-ink`（小红点保留）；日期改为 `text-label-sm text-muted` 纯文字，去掉 `border / bg-card / shadow-card / px-3 py-1.5` 胶囊修饰；`TabId` 收缩为 `'today' | 'progress' | 'goals'`，删除 `labels` 常量与占位分支（连带不再 import 只为占位而引的东西）。改 `BottomNav.tsx`——`items` 删除 review/buddy 两项及其 icon import。运行 `npm test`。
      **验收（实测）**：`App.test.tsx` 11/11 绿；全量 154/154 绿（158 减去删除的 4 条）、`npm run build` 通过；`BottomNav` 的 `placeholder` 字段与 `opacity-55` 分支、`TabId` 的 `review/buddy` 均随之删除。

## 3. 今日焦点区：单向动线 + 打卡双入口

- [x] 3.1 **RED**：更新 `TodayFocus.test.tsx`——①删除用例「降级入口为小字弱化样式」，替换为「降级入口为通栏描边胶囊」：断言其 className 含 `w-full`、`rounded-pill`、`border-hairline`、`bg-card`，且不含 `text-label-sm`；②新增「未完成态不重复表述状态」：断言 `queryByText('今天还没完成')` 不存在，而问句「今天完成了吗？」存在；③新增「完成态不并列展示问句与徽章」：断言 `checkedIn=true` 时 `queryByText('今天完成了吗？')` 与 `queryByText('已完成')`（徽章文本）均不存在，仅「今日已完成」存在；④保留打卡点击、记录中禁用、失败可重试、409 文案、跨 tab 保持等既有用例。运行 `npm test`。
      **验收（实测）**：3 条失败（未完成态不重复表述状态 / 完成态不并列展示问句与徽章 / 降级入口为通栏描边胶囊），24 条既有绿（总数 24→27）。因「今日未打卡展示未完成态」原用例断言的就是被删掉的那行重复文案，同步改写为断言问句与主按钮存在。
- [x] 3.2 **GREEN**：改 `TodayFocus.tsx`——未完成态：删掉「今天还没完成」段落，动作区改为主按钮（`pill` + `pill` size + `w-full`，文案不变）与降级入口（`variant="pill-outline" size="pill-sm" className="w-full"`，文案不变），两者间距 `gap-2`，错误提示位置不变；完成态：删除顶部问句行与右上「已完成」徽章（连带不再需要的 `success-tint` 用法），只保留对勾图形 + 完成文案（`text-card-title`）。运行 `npm test`。
      **验收（实测）**：`TodayFocus.test.tsx` 27/27 绿；全量 156/156 绿、`npm run build` 通过；`success-tint` 徽章已从焦点卡移除（仍用于目标页「进行中」徽章，token 未变成孤儿）。

## 4. 进度摘要：分母分档 + 删除不可达的未来格

- [x] 4.1 **RED**：更新 `ProgressSummary.test.tsx`——①新增「dueDays<7 时不显示百分比大数字」：mock `dueDays=4, checkedDays=2, ratePercent=50`，断言出现「本月已打卡 2 天」与「本月第 4 天」，且 `queryByText(/50%/)` 不存在、不存在 `text-metric` 节点；②新增「dueDays≥7 时维持完成率」：mock `dueDays=12, ratePercent=67`，断言「本月完成率」+「67%」+ 说明行「已打卡 8 / 应打卡 12 天」；③改写「今日格带 today-ring、未来格用虚线描边」为「今日格带 today-ring，且不存在虚线未来格」——mock 数据不再包含未来日期（后端 `days` 只到今天）；④骨架、失败重试、`dueDays=0` 隐藏、`refreshKey` 重取、补签角点等用例不动。运行 `npm test`。
      **验收（实测）**：4 条失败（达阈值展示完成率 / 不足 7 天只出天数 / 满 7 天全完成 / 无 future 分支样式），失败原因均为当前实现无条件渲染百分比与保留虚线未来格分支；8 条既有绿（总数 10→12）。
      **实现调整**：①共享 fixture 的 `days` 改为基上今天回推的相对日期（原写死 2026-12-10… 与组件的今日 ring 比较在不同日期下担心漂移）；②≥7 档说明行按 design.md 的口语化方向取「N 天里完成 M 天」而不是本条原写的「已打卡 X / 应打卡 Y 天」（“应打卡”属内部术语，用户已拍板换日常说法）；③增加一条断言：≥7 档不再出现「本月第 N 天」，避免与「N 天里…」同行双表述。
- [x] 4.2 **GREEN**：改 `ProgressSummary.tsx`——新增模块级常量 `const MIN_RATE_SAMPLE_DAYS = 7`；`dueDays < 7` 分支渲染「本月已打卡 {checkedDays} 天」（`text-card-title text-ink`）+ 格子 + 「本月第 {dueDays} 天」（`text-label-sm text-muted`）；`dueDays >= 7` 分支保持现有三行结构；删除 `day.date > today` 的虚线分支与 `todayIso()` 中仅为该分支服务的比较逻辑（若今日格 ring 仍需 `todayIso()` 则保留该函数）。运行 `npm test`。
      **验收（实测）**：全量 158/158 绿；`grep 'date > today' ProgressSummary.tsx` 命中 0；`npm run build` 通过。`todayIso()` 仍为今日格 ring 服务，保留；常量按 design.md 定名为 `MIN_RATE_SAMPLE_DAYS`，低档文案按 design.md 图注取 `text-card-title`（16/600）。

## 5. 空态：补一句产品定位

- [x] 5.1 **RED**：`TodayFocus.test.tsx` 新增「无目标时先给一句定位说明」：mock `goal=null`，断言引导句「还没有进行中的目标…」之前存在一句定位说明节点（文本以「归队」开头、不超过 20 字、`text-card-title text-ink`），且「去创建目标」按钮仍在其后。运行 `npm test`。
      **验收（实测）**：新用例失败——`Unable to find an element with the text: 归队：把一件事变成每天的小动作。`，27 条既有绿（总数 27→28）。
- [x] 5.2 **GREEN**：改 `TodayFocus.tsx` 无目标分支——按定稿文案渲染：第一行「归队：把一件事变成每天的小动作。」（`text-card-title text-ink`），第二行保留原引导句（`text-body-md text-muted`），第三行保留「去创建目标」主按钮。运行 `npm test`。
      **验收（实测）**：5.1 转绿；全量 159/159 绿、`npm run build` 通过；定位行 16 字（含标点）、`text-card-title text-ink`，位于引导句与「去创建目标」按钮之前；文案只陈述产品是什么，无催促/鸡汤字样。

## 6. 规格同步（写入本变更目录 `specs/` delta，归档时合入 `openspec/specs/`）

- [x] 6.1 写 `specs/homepage-shell/spec.md` delta：品牌栏 Requirement 补「日期为纯文字弱化小字，不得使用卡片式描边或阴影」；「图标底部导航」5 入口→3 入口；**删除**「复盘与同伴为弱化占位入口」整条 Requirement 及其 Scenario；「内容卡片基座」移除占位面板相关句。
- [x] 6.2 写 `specs/homepage-today-focus/spec.md` delta：「今日完成态展示」增加「完成态不并列展示问句与状态徽章」；「焦点区视觉层次」把动作区描述改为「主按钮 + 降级入口双胶囊，主 56px 实心、次 40px 描边」；「无目标引导」增加定位行。
- [x] 6.3 写 `specs/homepage-checkin-action/spec.md` delta：重写「唯一打卡主按钮」与「弱化降级入口」——降级入口为通栏 `pill-outline` 描边胶囊（40px），仍非强动作但可见；主按钮仍为页面唯一 56px 实心强动作；完成态元素收敛为「对勾 + 一句结论」。
- [x] 6.4 写 `specs/homepage-progress-summary/spec.md` delta：「完成率与热力图展示」增加 `dueDays < 7` 分档（不渲染百分比大数字，改渲染「本月已打卡 X 天」+「本月第 Y 天」）；格子口径措辞由「30 天」改为「本月已过天数（1–31 格，7 列）」；删除未来格虚线描述。
- [x] 6.5 写 `specs/visual-theme/spec.md` delta：「热力图三态视觉」与「展示禁令」中「首页 30 天胶囊格」→「首页本月天数格」；三态定义与色板不变。
      **验收（6.1–6.5 共用）**：逐条与第 1–5 节实现对照一致，无"实现有而规格没写"或反之；`grep` 确认 `openspec/specs` 现有文件在本节未被直接改动（delta 只落在变更目录）。
      **验收（实测）**：5 份 delta 已落在本目录 `specs/<capability>/spec.md`（homepage-shell / homepage-today-focus / homepage-checkin-action / homepage-progress-summary / visual-theme）；`openspec/specs/` 下文件最后修改时间仍为上午归档时的 15:21–15:50，本变更未动过。
      **补充范围**：除本节原列四条外，额外写入了三处发现"规格与实现互相矛盾"的 Requirement：`homepage-today-focus`「展示问句与主目标名称」（原文无条件要求问句，与新完成态冲突）、`homepage-progress-summary`「视觉约束」与 `visual-theme`「展示禁令」（30 天/未来格措辞）。均为消除矛盾，不新增能力。

## 7. 回归与实测

- [x] 7.1 全量回归：`cd frontend; npm test` 与 `npm run build`。
      **验收（实测）**：`Test Files 15 passed (15)` / `Tests 159 passed (159)`（改前 157；净 +2 = 新增 6 条断言型用例 − 删除 4 条占位用例）；`npm run build` 末行 `✓ built in 1.10s`（含 `tsc`，无错误）。
- [x] 7.2 硬规则复检：检索 `frontend/src` 的色值、字号类、圆角类。
      **验收（实测）**：`*.tsx` 里硬编码色值/`rgb(` 命中 **0**；`text-white|rounded-md|F7F1E8|E8703A|3A2E26` 命中 **0**；越级字号类 `text-(xs|sm|base|lg|xl|2xl|3xl|4xl)` 命中 **0**；圆角类分布为 `rounded-pill` 14 / `rounded-input` 7 / `rounded-cell` 6 / `rounded-card` 2 / `rounded-full` 2。
      **遗留观察（不属本变更范围）**：`rounded-full` 那 2 处是小红点与补签角点这类圆形装饰点（宽高相等，与 `rounded-pill` 等效），归档时归入待确认项，本次不改。
- [x] 7.3 浏览器实测（本地库造数，验证后恢复）：
      ①无目标态首屏截图；②新建目标后未完成态（`dueDays=1` → 应走「本月已打卡 0 天」档）；③点主按钮 → 完成态（问句与徽章都不应出现）；④把种子目标 `created_at` 回拨至当月 1 日使 `dueDays>=7`，核对百分比大数字回来；⑤补签一格核对角点仍正确；⑥三个 tab 往返核对 dock 为 3 入口、品牌栏仍可见、最后一张卡不被遮挡。
      **实测记录**：
      ① 无目标态：截图 `first-screen-01-empty.png`；实测品牌名 16px/600、日期 12px/500 纯文字（无底无阴影）、定位句 16px/600 在引导句之前，焦点卡高 164px。
      ② 新建目标（id=10）后未完成态：截图 `first-screen-02-low-tier.png`；实测主按钮 h=56 / 16px / **600**，降级入口 h=40 / `border-hairline` 描边 / 14px；进度卡为「本月已打卡 0 天」+ 1 格 + 「本月第 1 天」，无百分比大字。
      ③ 点主按钮后完成态：截图 `first-screen-03-done.png`；实测卡内文本只剩「目标名 + 锚点 + 今日已完成」，`今天完成了吗？` 不存在、「已完成」徽章节点 0 个、按钮 0 个；进度卡联动变「本月已打卡 1 天」且格子转 ink。
      ④ 满 7 天高档：**今日无法在浏览器复现**——后端 `start` 被钳到当月 1 日（`StatsService.java:48-51`），12 月 4 日无论怎么改 `created_at`，`dueDays` 最大只能到 4；最早 12 月 7 日才能自然达到 7。改以单测证据覆盖：`ProgressSummary.test.tsx` 「达阈值时展示完成率标题、百分比与说明行」与「满 7 天且全完成时展示完成率」（mock dueDays=7）。
      ⑤ 补签角点：**被工具权限拦住**——需先回写 `created_at` 造出可补签的历史日，而沙箱拒绝执行 mysql 写命令（`Access is denied`，已请示用户）。改以单测证据覆盖：「补签格同为实心，右上角带一个点，与当天打卡可区分」。
      ⑥ 三 tab 往返：截图 `first-screen-04-today-scrolled.png`；实测 dock 为 3 入口（今日/进度/目标）、品牌栏三 tab 均可见；滚到底后最后一张卡与 dock 间距 进度 34px / 目标 34px / 今日 100px，均不遮挡。
      **④⑤ 处理（经用户拍板）**：④ 日历上不可达，⑤ 需要改库而用户选择"跳过，看测试就行"——两条均以单测证据计入验收，不记为失败。
      **恢复（实测）**：演示目标 id=10 已归档；`GET /api/home/stats` 回到 `{ratePercent:0, checkedDays:0, dueDays:0, days:[]}`，`GET /api/home/today` 回到 `goal:null`；`created_at` 未被改动（那条 UPDATE 命令被拦下，未执行）。残留：`check_in` 表 id=195（挂在已归档的 id=10 上，界面不可见），删除需写库权限，待用户处理。
- [x] 7.4 人工观感核对（需用户在真实窗口尺寸下看）：390×844 与 1280×900 两档下的留白、中文字形（品牌字体不覆盖中文，回落系统字体）。
      **完成方式（2026-12-04）**：服务已起（前端 5173 / 后端 8080，健康检查 UP），用户自行查看后直接给出“可以归档”的验收确认，未逐档回填截图；本条以用户口头验收计入，不以自动化证据替代。

## 8. 归档

- [x] 8.1 **已经用户验收确认后执行（2026-12-04）**：第 6 节 delta 已合入 `openspec/specs/`：`homepage-shell`（替换品牌栏 / 图标底部导航 / 内容卡片基座，并整条删除「复盘与同伴为弱化占位入口」，7→6 条）、`homepage-today-focus`（替换四条）、`homepage-checkin-action`（替换「唯一打卡主按钮」，“弱化降级入口”改名为「降级入口」，连带 Purpose 行用词同步）、`homepage-progress-summary`（替换两条）、`visual-theme`（替换热力图三态视觉 / 展示禁令）。本目录已整体移入 `archive/2026-12-04-rework-homepage-first-screen/`。
      **归档后遗留（已记录、不属本变更范围）**：`visual-theme`「组件语言」仍写“含 5 个入口”、「形状与阴影」Scenario 仍提“占位面板”，均与已归档的 3 入口现状不符——修正方案已写在 `add-weekly-review-card` 的 visual-theme delta 里（去入口个数、改面板清单），随该变更归档时落地。
