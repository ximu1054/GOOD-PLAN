# weekly-review Specification（变更增量）

> 本变更为**新增能力**：复盘 tab 的周度归因小结卡。归档时在 `openspec/specs/` 下新建 `weekly-review/spec.md` 收录全文。
> 措辞硬约束：全站展示禁令（`shared-contract-baseline.md` 1.10 / `visual-theme` 展示禁令）禁止漏卡类计数，本能力的全部对外文案 SHALL NOT 出现「漏」字与漏卡天数数字，只使用既有的「打卡 X / Y 天」与完成率表述。

## Requirements

### Requirement: 周报数据端点与响应契约

系统 SHALL 提供只读端点 `GET /api/home/review`，查询参数 `weeks` 为整数、范围 1–8、缺省或越界取 8。响应 SHALL 为 `{ weeks: [...] }`，按周**倒序**（最新一周在前），每项为 `{ weekStart, weekEnd, whatHappened, possibleWhy, tryNext, ruleHit }`：

- `weekStart` / `weekEnd`：`YYYY-MM-DD`，为该自然周的周一与周日。
- `whatHappened` / `possibleWhy` / `tryNext`：后端固定规则模板生成的中文文案，三行 SHALL 全部有值（兜底规则保证）。
- `ruleHit`：命中的规则标识字符串，沿用 `NudgeView.ruleHit` 先例，供测试与排障，页面不展示。
- 参数命名沿用 `homepage-progress-tab` 的 `weeks` 风格（同名、query 参数、越界取默认）；上限差异属预期：趋势最长回看 52 周，复盘只回看 8 周。
- 本端点 SHALL NOT 写入任何数据；主目标选取遵循 `homepage-goals-tab` / `homepage-today-focus` 口径。

#### Scenario: 正常返回

- **WHEN** 主目标已跑满至少一个完整周，请求 `GET /api/home/review`
- **THEN** 返回 200，`weeks` 非空且按 `weekStart` 倒序
- **AND** 每项三个文案字段均非空

#### Scenario: 无进行中目标

- **WHEN** dev-user 无 active 目标
- **THEN** 返回 200 与 `weeks: []`，不返回 4xx

#### Scenario: 目标创建不满一个完整周

- **WHEN** 主目标创建于本周一之后或上周之内
- **THEN** 返回 200 与 `weeks: []`

#### Scenario: weeks 参数越界

- **WHEN** 请求 `?weeks=0`、负数或大于 8
- **THEN** 按缺省 8 处理并返回 200

#### Scenario: 只读不写库

- **WHEN** 调用本端点
- **THEN** `goal` 与 `check_in` 表行数与内容不变

### Requirement: 周窗口口径（只收完整周）

系统 SHALL 只收录**完整落在目标应打卡区间内**的自然周：周以周一为起点（与 `homepage-progress-tab` 同一起点惯例），且 `weekStart >= 目标创建日` 且 `weekEnd < 今天`。进行中的本周 SHALL NOT 出卡。

#### Scenario: 周中查看周报

- **WHEN** 今天为 2026-12-04（周五），目标创建于 2026-10-01
- **THEN** 最新一张卡为 `2026-11-23` 至 `2026-11-29`
- **AND** 不含 2026-11-30 起的进行中含今天的周

#### Scenario: 目标周中创建

- **WHEN** 目标创建于 2026-11-25（周三）
- **THEN** 11-23 那一周不出卡，最早一张为 11-30 起的周

#### Scenario: 与趋势图口径不同属预期

- **WHEN** 同一周在进度页趋势里是只计到今天的残周（如 `dueDays=2`）
- **THEN** 周报不收录该周，两处周数可以不同，不为对齐而改动 `homepage-progress-tab` 口径

### Requirement: 归因规则与三行文案

系统 SHALL 用内置固定规则模板生成文案（不引入 Spring AI，沿用 `homepage-goals-tab` 目标体检先例）。规则内部量：`checkedDays` = 周内 status=done 按 `actual_date` 去重天数（降级计入）；漏卡天数、降级天数、补签天数 SHALL 由既有 `check_in` 字段推导（补签判定沿用基线 1.4），**SHALL NOT 新增数据库字段，SHALL NOT 新增仓储查询**（复用 `findByGoalIdAndActualDateBetweenAndStatus` 取 done 记录）。

R1 → R2 → R4 按序**命中第一条即停**；R5 为叠加规则；全不命中走兜底。

| 规则 | code | 内部判定 | possibleWhy（对外） | tryNext（对外） |
| --- | --- | --- | --- | --- |
| R1 出勤偏低 | `low_attendance` | 漏卡 ≥ 3 天 | 「本周只打卡了 {checkedDays} 天，任务量可能还是偏重」 | 「把每天的任务降到 15 秒能完成的最小动作，先保住节奏」 |
| R2 全靠最小动作 | `all_downgraded` | `checkedDays >= 1` 且降级占打卡日一半以上 | 「打卡的 {checkedDays} 天里有 {downgradedDays} 天用的是最小动作，状态普遍偏紧」 | 「看看是时间不够还是任务太重，挑一个方向调，而不是硬撑完整量」 |
| R4 靠补签凑 | `mostly_backfill` | 事后补上 ≥ 2 天 | 「本周有 {backfilledDays} 天是事后补上的，当天可能顾不上记」 | 「把打卡挪到当天必然发生的那件事之后，减少回头补的情况」 |
| R5 完成率偏低（叠加） | `low_rate` | `checkedDays * 2 < 7` | 不产出第二行 | 追加「本周完成率 {ratePercent}%，比想象中低，先从最容易的一天恢复」并入 tryNext |
| 兜底 | `steady` | R1、R2、R4 全不命中且未触发 R5 | 「节奏平稳，没看出特别的模式」 | 「保持现在的安排就行，不用加量」 |

原 R3「断在固定日子」（`missed_clustered`）**本期经用户 2026-12-05 拍板删除**：一个自然周内每个星期几只出现一次，“同一星期几漏 ≥ 2 次”在单周口径下恒不成立；要成立必须跨周比对，与本能力「不做跨周对比」的既定边界冲突。因此 `ruleHit` SHALL NOT 出现 `missed_clustered`，后端 SHALL NOT 为本能力读取 `goal.anchor`。

`whatHappened` 固定为「打卡 {checkedDays} / 7 天」，与首页 / 进度页既有的「已打卡 X / 应打卡 Y 天」同源同口径， SHALL NOT 重复周区间日期（区间由页面上的周定位行给出）。

#### Scenario: 多条规则同时成立只出最先命中的

- **WHEN** 某周打卡 4 天（漏 3 天），且其中 2 天是事后补签
- **THEN** `ruleHit=low_attendance`（R1 先命中，不再输出 R4）

#### Scenario: 边界值不触发

- **WHEN** 某周只漏 2 天
- **THEN** 不命中 R1
- **WHEN** 某周打卡 5 天、其中 2 天降级
- **THEN** 不命中 R2（降级未过半）
- **WHEN** 某周打卡 5 天、其中 3 天降级
- **THEN** 命中 R2（降级已过半）
- **WHEN** 某周只有 1 天是事后补签
- **THEN** 不命中 R4

#### Scenario: 完成率句可叠加

- **WHEN** 某周打卡 3 天（完成率 43%）且命中 R1
- **THEN** `ruleHit=low_attendance`，`tryNext` 同时含最小动作句与完成率句

#### Scenario: 全部规则不命中

- **WHEN** 某周打卡 5 天、降级不过半、补签不足 2 天
- **THEN** `ruleHit=steady`，`possibleWhy` 为「节奏平稳，没看出特别的模式」

### Requirement: 复盘面板展示

应用 SHALL 在用户切换到"复盘"tab 时展示周报面板，取数由面板自身发起，壳不取数。面板 SHALL 为单张卡片，自上而下：周定位行 → 三行内容块 → 翻阅行。

#### Scenario: 正常展示

- **WHEN** 进入复盘 tab 且 `weeks` 非空
- **THEN** 周定位行为 `text-label-sm text-muted` 的「{起}–{止} · 上周」（当前项为数组第 1 项时）
- **AND** 三个浅底区块依次为标签「本周」「可能为什么」「下周试一个」与后端对应字段原文，正文 `text-body-md`

#### Scenario: 翻阅历史周

- **WHEN** 用户点「查看上一周」
- **THEN** 卡片内容切换为数组下一项，周定位行改为「{起}–{止} · 前 {i} 周」
- **AND** 不发起网络请求、不出现骨架、导航选中态不变

#### Scenario: 翻到最早一周

- **WHEN** 当前项为数组最后一项
- **THEN** 「查看上一周」不渲染，「返回最新」渲染
- **WHEN** 数组只有 1 项
- **THEN** 两个翻阅按钮均不渲染

#### Scenario: 返回最新

- **WHEN** 用户点「返回最新」
- **THEN** 切换回数组第 1 项，「返回最新」消失

#### Scenario: 空态

- **WHEN** 接口返回 `weeks: []`（无目标或目标未跑满一个完整周，前端不区分）
- **THEN** 卡片展示中性说明「还没有可复盘的完整一周」+「去今日打卡」按钮
- **AND** 点按钮切换到今日 tab

#### Scenario: 首屏加载

- **WHEN** 请求已发出且首次尚未返回
- **THEN** 展示 1 张卡片内的骨架块，无真实文案与数字

#### Scenario: 取数失败与重试

- **WHEN** 请求失败
- **THEN** 卡片内展示失败块「加载失败，请稍后重试」+「重试」按钮；请求中按钮为「重试中…」并禁用
- **AND** 重试成功后转入正常或空态，仍失败则回到失败块

### Requirement: 措辞与视觉约束

复盘面板 SHALL 只使用 v2 色板 token（`card / ink / muted / pill / hairline`）与既有字阶（仅 `text-label-sm` 与 `text-body-md`）；SHALL NOT 出现「漏」字与任何漏卡天数计数、SHALL NOT 出现连续天数 / streak、SHALL NOT 使用红色或叉号表达未打卡、SHALL NOT 使用催促 / 羞辱 / 鸡汤措辞。

#### Scenario: 文案审计

- **WHEN** 检查 weekly-review 的全部对外模板文案
- **THEN** 不含「漏」「连续」「坚持」「加油」「失败」字样
- **AND** 出现的数字只有打卡天数（`{checkedDays} / 7`）、降级天数、补签天数与完成率百分比

#### Scenario: 视觉审计

- **WHEN** 检查 `ReviewPage` 的样式类
- **THEN** 无第 8 种字号、无新色相、卡片为 `PanelCard` 基座
