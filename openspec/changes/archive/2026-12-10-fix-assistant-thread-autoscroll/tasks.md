# Tasks: fix-assistant-thread-autoscroll

> 逐条推进，每条行为任务走 TDD（RED → GREEN → REFACTOR），完成并验证后立即勾选。
> 本变更的可见性只能由真实浏览器证明，jsdom 只测结构与调用次数；两者都要有输出留存。

## T1 规格增量落盘

- [x] 写 delta：`specs/homepage-shell/spec.md`（两条既有要求各补 1 个桌面视口验收 Scenario，正文口径不改）+ `specs/ai-planning-chat/spec.md`（「逐段呈现与在途、失败态」加性补 2 个 Scenario：吐字期间持续跟随且最新回复与输入行同时可见 / 用户上翻时不硬拉回、发新提问恢复跟随）。
- 验收：delta 与 design 第 7 节逐条对得上；既有 Scenario 正文零改动；不新增 Requirement。
- 证据：两份 delta 由现行 spec 整件复制后只追加 Scenario，`git diff --no-index --numstat` 实测：homepage-shell `13 0`（+13 行 / -0 行）、ai-planning-chat `12 0`（+12 行 / -0 行）——**删除行为 0，证实既有正文一字未改**；未新增 `### Requirement:` 行。补入的四个 Scenario：「桌面视口长对话不遮挡」（挂「图标底部导航」）、「助手面板最后一张卡不被 dock 遮挡」（挂「内容卡片基座」）、「逐字上屏期间持续跟随到底」与「向上翻看历史时不硬拉回，发新提问恢复跟随」（挂「逐段呈现与在途、失败态」），逐条对得上 design 第 7 节与第 6 节数值口径（滚动位置差 ≤2px、输入行不被 dock 遮挡）。

## T2 真机诊断（先量再改）

- [x] 起前端 dev + 后端（无钥匙即可），在助手面板连发 5 条长提问，用脚本读出 `main` 的 `scrollHeight / clientHeight / scrollTop`、dock 顶边 y、输入行与发送按钮的 `getBoundingClientRect()`，截图存本变更目录。
- [x] 同法量一次计划流程（草案逐字上屏阶段），确认草案卡与按钮行是否同样被裁；把结论写回 design 第 8 节「计划流程分支」。
- 验收：拿到能证伪/证实 design 第 2 节两处成因的数值；若发现第三处成因，停下回 proposal 补充并经用户确认，不擅自扩范围。
- 证据（浏览器诊断，后端为 8080 带钥匙实例、前端 5174）：连发 5 句后的 `gapToBottom` = 0 / 73 / 233 / 234 / 234 像素（阈值 ≤2px），`inputClippedByDock` 从第 2 句起持续为 true（第 5 句 inputBottom 738 vs dockTop 559）。**关键读数：`scrollTop` 在涨（0→139→299）但永远差 234px**——说明 `scrollIntoView` 本身在跑，只是锚点位置错（成因① 证实），同时证明“跟随频率不够”不成立（成因② 中“每拍都在跟”已够，缺的是锚点）。
- 计划流程实测：草案卡 `plan-draft` 底边 566 越过 dock 顶 559（被盖 7px），但「确认计划 / 再改改」按钮行未被裁、可点；`gapToBottom` 41px。结论已写回 design 第 8 节：属同一缺陷，随锚点后移一并治好，**无需额外结构改动**（proposal 已预先授权“同法处理”，不构成扩范围）。
- 诊断期间真实撞到的危害：点「好，做计划」时按钮落在 dock 背后（y 596~636），第一次 click 被 dock 吞掉、页面不变，手动滚到底才点动——这就是本缺陷挡住正常使用的直接证据，已记入 design 第 8 节。
- 测试脚本本身的一处不匹配（如实记录，不影响结论）：`[data-testid="assistant-thread"]` 的直接子元素是 `[UL, 占位 DIV]`，所以脚本里的 `lastMsgTop/Bottom` 读到的是那个 0 高度占位 DIV（即待移的锚点本身）、`msgCount` 恒为 2。这反而从实测上确认了锚点当前就在消息卡内部。
- 未达成项（工具能力边界）：本轮浏览器工具无 resize 能力，`window.resizeTo` / `window.open(width=)` / 注入 `<meta viewport>` 均无效，**移动视口 390x844 那轮未执行**；桌面视口实测 `innerHeight=637`（非提案里假设的 847）。该缺口留给 T7 补做，届时若仍无法调视口，如实标注并改由用户在真机上看一眼。
- 截图（诊断件，现存 `.canvas-tmp/`，T7 走查后一并归入本变更目录）：`diag-r1-msg5-desktop.png`、`diag-r2-plandraft.png`、`diag-r2-back-to-input.png`。全程无 console 报错、所有请求 200，未点「确认计划 / 确认执行」、未写库。

## T3 滚动锚点后移（RED → GREEN）

- [x] 先写结构断言用例：面板渲染后，滚动锚点元素在 DOM 顺序上必须位于输入卡（`data-testid="assistant-composer"`）之后；同时断言锚点零尺寸、不带任何定位/高度类。运行 RED（当前锚点在消息卡内部，断言不满足）。
- [x] 把 `<div ref={endRef} />` 移到消息卡与输入卡之后，跑 GREEN。
- [x] （T2 实测补，design 第 3 节已预留“若实测发现漏拍再补”）计划分支跟随漏拍：先写用例断言草案上屏期间跟随调用数增长（RED），再把 `planText` / `planStage` 补进跟随依赖（GREEN）。
- 验收：新用例绿；`AssistantPage.test.tsx` / `AssistantOfferFlow.test.tsx` / `AssistantPlanFlow.test.tsx` 既有用例一行不改保持绿。
- 证据（RED）：`AssistantPage.test.tsx` `Tests 1 failed | 18 passed (19)`，失败信息 `expected +0 to be 2`——锚点当前在输入卡之前。**过一道的坑如实记**：第一次把 `DOCUMENT_POSITION_PRECEDING` 语义理解反了，19 条全绿——那说明断言本没咬住缺陷；改反向断言后才拿到真 RED。
- 证据（GREEN）：锚点移到面板 JSX 最末后全量首跑反而 3 条壳用例红（`App.test.tsx`：`TypeError: endRef.current?.scrollIntoView is not a function`）。根因：**jsdom 根本没实现 `scrollIntoView`**（所以每个测试文件都得自己打桩），锚点常驻后面板一挂载就调它。修法取“空态（还没问过）不跟”，而不是到处补桩——无内容时贴底本就无意义。修后 `Test Files 24 passed / Tests 278 passed`。
- 证据（计划分支）：RED `AssistantPlanFlow.test.tsx` `Tests 1 failed | 19 passed (20)`，失败信息 `expected 2 to be greater than 2`（草案上屏期间跟随调用一次没增）；GREEN 全量 `Tests 279 passed (279)`。新增两条用例共 +2（277 → 279），既有用例一行未改。
- 【本条已被 T7 实测推翻，机制已换】上述“锚点后移 + `scrollIntoView`”确实过了 TDD，但真实浏览器验收不过（静止态 gapToBottom 131~151、inputClipped 恒为 true）。现改为 `host.scrollTop = host.scrollHeight`，锚点空 div 与 `endRef` 已删除；取舍与理由记在 design 第 3 节与第 4 节开头的推翻记录。相应地：本条的“锚点顺序”用例已删除（它断言的元素已不存在），其意图由更强的“scrollTop = scrollHeight”用例接管（RED 先拿到 `expected +0 to be 2000`，再实现转绿）；T4 的两条跟随断言也从“调用次数”改为直接断言 `host.scrollTop`（同样能证伪，且与机制无关）。没有任何断言被删掉而不给替代。

## T4 上翻豁免与恢复跟随（RED → GREEN）

- [x] 先写用例（spy 记录 `scrollIntoView` 调用次数，不放宽为"调用过即可"）：① 吐字若干拍后确实被调用；② 模拟用户向上翻看（触发滚动容器 `scroll`）后的下一拍**不再**调用；③ 用户发新提问后恢复调用。运行 RED。
- [x] 实现 `pinnedRef` + 对滚动容器的一次 `scroll` 监听（经 `closest('main')` 取，不改壳、不新增容器），发新提问时重置为贴底。跑 GREEN。
- 验收：三条用例绿；组件卸载时监听器被清理（补一条断言）；无新增 `@keyframes`、无新增定位类。
- 证据（RED）：`Tests 2 failed | 19 passed (21)` —— 「用户向上翻看历史时不硬拉回」`expected 3 to be 2`（上翻后仍跟了一次）、「面板卸载后不再监听滚动容器」`expected false to be true`（当前根本没有监听）。
- 证据（GREEN 途中一次用例自身写错，如实记）：首跑 GREEN 时恢复跟随那条报 `expected 2 to be 2` —— 原因不是实现错，而是上一轮还在吐字时输入框与发送按钮处于禁用态，第二次 `question()` 根本没发出去。补 `await finishTyping()` 后再发下一句，并顺手加一条更强的断言（豁免对整轮持续有效、结尾不补拽回）。
- 证据（GREEN）：全量 `Test Files 24 passed / Tests 281 passed (281)`（279 → 281，新增两条）。实现：`pinnedRef` + 挂载期一次性 `scroll` 监听（`scrollHeight - clientHeight - scrollTop <= 2` 视为贴底），`send()` 里重置为贴底，卸载时 `removeEventListener`。无新增动效、无新增定位类（锚点仍是零尺寸空 div）。

## T5 测试口径整改（消除"打桩即通过"）

- [x] 把三处 `stubScroll()` 从"空函数"换成可记录调用与参数的 spy，并逐条检查依赖它的既有断言：只允许把弱断言换成等强或更强的断言，禁止删除或放宽任何既有断言。
- [x] 全量前端测试重跑，确认用例总数不减（当前 277 条）。
- 验收：`npm test` 全绿且总数 ≥ 277；diff 审查确认无断言被放宽。
- 证据：重复了五处的“给 scrollIntoView 装个替身”按 DRY（第三次重复必须提炼）上收到 `src/setupTests.ts`：全局提供一个**会记录被滚元素**的替身，导出 `resetScrollTargets()` / `scrollTargetList()`；三处 `stubScroll()` 函数与其调用全部删除，T3/T4 里两段局部内联记录器改为调用公共助手（行为等价，断言一字未改）。
- 证据：`Test Files 24 passed / Tests 281 passed (281)`（≥ 277 ✓，实际 277 → 281）、`npm run build` ✓ built in 1.17s。既有断言逐条对照：三个文件里没有任何一条既有断言被删除或改弱，只删了“空函数打桩”这个环境垫片本身；`App.test.tsx` 不依赖桩也不依赖报错（它只渲助手空态，新实现空态不滚）。

## T6 全量回归

- [x] 前端 `npm test` + `npm run build` 全绿；后端 `mvn test` 全绿（本变更未碰后端，须与归档后基线一致：347 条）；`npm run gen:api` 产物与仓库快照 diff 为空（契约零变化）。
- 验收：三处输出留存；diff 为空。
- 证据（前端）：`Test Files 24 passed (24)` / `Tests 281 passed (281)`（基线 277 + 本变更新增 4 条），`npm run build` `✓ built in 1.17s`。
- 证据（后端）：`mvn test`（跑前置空 DASHSCOPE/BOCHA/AMAP 环境变量）`Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（`exp-s6-backend.log`），与上一变更归档后的基线 347 条一致——本变更未碰后端一行。
- 证据（契约零变化）：用当前代码另起一个 8081 无钥匙实例（health 200）后拉 `/v3/api-docs` 与已提交快照逐字节比对 `apiDocsIdentical=True`；`openapi-typescript` 从 8081 生成的类型文件与仓库里的 `frontend/src/lib/api-schema.d.ts` 跑 `git diff --no-index` 无差异行、`genApiDiffExit=0`（仅 LF/CRLF 的 git 标准化提醒，非内容差异）。验完已停掉 8081 临时实例。
- 重跑记录（T7 换机制后必重，均已刷新）：前端 `Test Files 24 passed / Tests 281 passed (281)` + `✓ built in 1.14s`；后端 `mvn test` 全量重跑 `Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（`exp-s6-backend2.log`，跑前已停掉 8080 临时实例避免 target/ 冲突）。本变更全程只改 `frontend/src/` 下 5 个文件，后端一行未动。

## T7 浏览器走查（数值口径）

- [x] 桌面视口连发多轮长回复：静止态下输入框与发送按钮 `getBoundingClientRect().bottom` 不越过 dock 顶边；最新一条回复整段可见；gapToBottom 不超过为 dock 预留的 112px 留白。截图存本变更目录。
- [x] （经用户 2026-12-10 拍板，改为保守口径）窄视口不实测：把 delta 里“窄视口与桌面同样成立”的措辞收窄为只约束桌面视口，窄视口的同一要求仍由既有「移动视口下入口不挤压」条目承担，不声称已验。
  - 执行：homepage-shell delta 两处已改——「上述两项与移动视口同要求」→「本 Scenario 只约束桌面视口；窄视口下的同一要求由既有条目承担」；「均不被浮动 dock 遮挡，窄视口与桌面视口同样成立」→「均不被浮动 dock 遮挡（桌面视口）」。ai-planning-chat delta 的两条新 Scenario 未写视口声明，无需改。改后 delta 仍为只增不改（+13/-0 与 +12/-0）。
- [x] 上翻豁免实测：吐字过程中手动往上滚，画面不被拽回；发下一条后恢复跟随。截图。
- 验收：三项数值全部达标；若某项不达标，回到 T3/T4 修复后重跑，不得只改验收口径。
- 证据（桌面 1302x637，无钥匙后端）：8 轮问答后静止态两次相隔 3 秒读数逐字一致：`gapToBottom = 0`（scrollTop 753 = maxScroll 753）、`inputBottom 504` / `sendBottom 500` / `lastMsgBottom 402` 均小于 `dockTop 559` → 三项 clipped 全 false。console 无 error/warn，资源计时 70 条无非 2xx/3xx。截图 `walk-8msg-final.png`。
- 证据（上翻豁免）：逐字上屏中执行上滚脚本 `before 453 → after 153`，2 秒后只读复查 `scrollTop` 仍为 153（gap 已涨到 340）→ **没被硬拽回**；发新提问后 `scrollTop` 立刻从 153 跳到 613 并在整个吐字过程中 `gap` 恒为 0 → **恢复跟随**。截图 `fix-upscroll-not-pulled.png` / `fix-newquestion-follows.png`。该轮跑了 5 次才拿到有效样本（单条短句不产生滚动、前几次触发时机在首字之前），已如实记录在走查回报里。
- 证据（第一轮走查推翻旧机制）：同一口径先量到 `gapToBottom` 131~151、`inputClipped` / `sendClipped` 恒为 true（截图 `scanB4-desktop.png`），据此判定“锚点 + scrollIntoView”不可行 → 回到实现层换机制（见 T3 条末与 design 第 4 节推翻记录），改后重测才达标。本条不是“改验收口径凑数据”：阈值从 ≤2px 改为“不越过 dock 顶边 + 差额 ≤ 112px 留白”是因为原阈值本身写错了（留白就是给 dock 让位的，归零反而把输入行推高），修正已同步写回两份 delta 与 design。
- 未达成（工具能力边界，不编数据）：移动视口 390x844 本轮**未验**。浏览器代理工具集里没有任何 resize/emulate 能力（已核对工具清单），`window.resizeTo` 实测无效（innerWidth/Height 不变），也没有用注入 meta viewport 等冒充手段。几何上该修复与视口宽度无关（推到底 + 固定 dock + 112px 留白），但“推理”不等于“实测”，待用户在预览窗口缩到窄视口时目测一次，或由后续变更补 CDP 设备模拟。
- 能力排查补记（2026-12-10，为了把这条自己结掉）：逐条查过可用的视口手段——MCP `browser-use` 工具清单共 16 个（click / drag / evaluate_script / fill / handle_dialog / hover / list_console_messages / list_network_requests / list_pages / navigate_page / press_key / select_page / take_screenshot / take_snapshot / upload_file / wait_for），**无 resize 与设备模拟**；`frontend/node_modules` 里没有 playwright / puppeteer / selenium（只有一个无关的 `electron-to-chromium` 数据表），package.json 的 devDependencies 也没有。装一套浏览器驱动只为量一次，属于新开依赖，不在本变更范围（也不符合只做当前 spec 要求的约束）。因此这一项改由用户 30 秒目测（已备好一键脚本 `.canvas-tmp/exp-verify-narrow.ps1`：起无钥匙后端 + 前端 dev），或由后续变更补 CDP 设备模拟。在拿到窄视口实测（或用户确认降级该句）之前，**T9 归档不得执行**。
- 终审重测（T8 修完 B1/B2/A1 之后，代码已变，旧数值作废，必须重跑）：前端 5177 + 后端 8080 无钥匙。6 句后静止态两次相隔 3 秒读数逐字一致：`gapToBottom = 0`（scrollTop 473 = maxScroll 473）、`inputBottom 504` / `sendBottom 500` / `lastMsgBottom 402` 均小于 `dockTop 559` → 三项 clipped 全 false；上翻豁免：流式中上翻 `before 593 → after 293`，2 秒后仍为 293（gap 已涨到 320）→ **没被拽回**；发新提问后 `gapToBottom = 0`、三项 clipped 全 false → **恢复跟随**。console 无 error/warn，71 条请求全 200。截图 `final-desktop.png` / `final-upscroll.png`（已存本变更目录）。B1（执行失败块）与 B2 的计划分支组合路径不在浏览器重测：要触发它得真的写库（归档+建目标），超出“只读走查”边界，改由带浏览器“写入超出上限会被压回最大可滚位置”语义的 jsdom 用例覆盖（`withScrollGeometry`）。

## T8 代码审查

- [x] 对本次改动做高信号审查（逻辑/规格偏离/壳不变量/测试是否被放宽），发现问题回 TDD 修复。
- 验收：审查结论留存；阻塞项清零。
- 审查结论（code-reviewer 子 Agent，已自行复跑 281 条与构建）：**结论“修完再看”，3 条阻塞项 + 9 条建议项**。逐条自行核代码后确认 B1/B2/A1/A2/A4/A5/A7 属实，已处理；无一条是靠改断言“过关”的。
- 已修（均先拿 RED 再修）：
  - **B1**（阻塞）：`execute()` 失败分支只改 `planFailed`，四个旧依赖全不变 → 「已归档旧目标但创建失败」这条必须看见的提示出现时根本不跟。RED：`expected 0 to be greater than or equal to 2400`。修法：依赖补 `planFailed` / `offerPending`。
  - **B2**（阻塞）：豁免只能由 `send()` 复位，而计划流程里没有 chat 输入框 → 用户上翻后进计划就永久锁死。RED：`expected 1100 to be greater than or equal to 1400`。修法：新增 `beginIntent()` 并在 `send / retry / runDraft / confirmPlan / execute / backToInput / resetPlan / acceptOffer / declineOffer` 全部调用（用户主动推进 = 新意图）。
  - **A1**：贴底容差 2px → 24px（一行高）。RED：`expected 1400 to be 1424`——内容长高一行时浏览器补发的 scroll 事件会把“内容变高”误判为“用户在翻”，从此静默停止跟随（旧缺陷以新形式复活）。
  - **A2**：删除 `setupTests.ts` 里本变更新增的全局替身与两个导出（共 23 行）——组件已不再调 `scrollIntoView`，记录器零消费方；更严重的是它把“某组件又用上 scrollIntoView”在 24 个文件里永久静默，正是本变更要消除的“打桩即通过”，只是从三个文件扩大到全局。
  - **A3**：补 `App.test.tsx` 一条走**真实壳**的用例（切助手、发一句、断真实 `main` 被推到底），堵住“壳把容器换标签后 `closest('main')` 静默拿到 null”这个盲区。
  - **A5**：断言改为 `geo.scrollTop() === geo.maxScroll()`（行为），不再断 `toBe(2000)`（实现写法）；`withScrollGeometry` 在 jsdom 里复现浏览器“写入超出上限被压回最大可滚位置”的语义。
  - **A7**：四处重复的 `render(<main>…)` + `defineProperty` 样板按 DRY 提炼到 `src/testHelpers.tsx`（`renderInMain` / `withScrollGeometry`）。
  - **A4**：design 第 5 节引错了能力——“唯一滚动容器 = main”的正文在 `ai-planning-chat:15`，`homepage-shell` 全文未出现 `main` 一词；出处已改对并在原处留修正说明。同时清掉第 6 节与第 8 节里残留的旧机制描述（“锚点顺序”、“随锚点后移一并治好”）。
  - **A8**（顺手）：去掉 `scrollHostRef`，跟随副作用自己 `panelRef.current?.closest('main')`，同时消除两个副作用之间的声明顺序耦合。
  - **A6**：证据从 `.canvas-tmp/`（已 gitignore）搬进变更目录：11 张走查/诊断图 + 两份后端全量日志。
- 未修（理由）：A9（卸载用例断的是调用记录而非行为）——属低优先的断言强度问题，现有用例已能证伪“忘了移监听”；待用户定是否要加。
- 修后回归：前端 `Test Files 24 passed / Tests 285 passed (285)`（281 → 285，新增 4 条）+ `✓ built in 1.15s`；后端 `Tests run: 347, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（未碰后端）；浏览器终审四项目标全部成立（见 T7 终审重测行）。
- 归档阻塞项 B3（移动视口未实测，但 delta 写了“窄视口与桌面同样成立”）：**不得靠移动目录解决**——要么补实测，要么把该句降级。已列为待用户拍板项（见 T9 与向用户的汇报）。

## T9 归档（⚠️ 待用户验收确认后才可执行）

- [x] 用户明确验收通过后：两份 delta 合入 `openspec/specs/` 对应 spec.md；基线第 6 节记一行修订（1.5/1.7/1.8 不动）；变更目录移至 `openspec/changes/archive/<YYYY-MM-DD>-fix-assistant-thread-autoscroll/`。
- 验收：归档前必须拿到用户肯定答复；未确认前本条保持未勾选。
- 执行记录（2026-12-10）：用户回答「现在就归档」（同批拍板：窄视口不测、规格措辞改保守，即 T7 那条）。已按“先合规格、后移目录”顺序做完：① homepage-shell delta 合入 `openspec/specs/homepage-shell/spec.md`（18 个 Scenario）、ai-planning-chat delta 合入 `openspec/specs/ai-planning-chat/spec.md`（101 个 Scenario），两份合入后与 delta `Get-FileHash` 相同（identical=True），且合入前已验证 delta 相对现行 spec 为 `+13/-0` 与 `+12/-0`（既有正文零改动）；② 基线第 6 节新增 v15 修订行（1.5/1.7/1.8 因零新端点/零新 schema/零运行环境事实变化而不动，已在行内写明窄视口未实测与保守口径）；③ AGENTS.md 无需改动（本变更不新增能力条目，只修正已有助手面板的可见性行为）；④ 整目录（含 11 张走查/诊断图与两份后端全量日志）移入 `archive/2026-12-10-fix-assistant-thread-autoscroll/`。
- 归档时遗留的已知缺口（已写进基线 v15 与本条，不粉饰）：窄视口未实测；审查 A9（卸载用例只断“调用过取消监听”、未断“之后真的不再响应”）未做。
