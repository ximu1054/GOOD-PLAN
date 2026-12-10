# homepage-checkin-action Specification

> 数据源：真实 API `POST /api/home/check-in` 与 `POST /api/home/check-in/backfill`（本地 MySQL 8，check_in 表）。

## Purpose

一键打卡：今日焦点区内的唯一强动作主按钮 + 降级入口（描边胶囊），一次点击完成当日记录；后端保证同日重复打卡覆盖不重复计次。治"打卡成负担"：记录压到一次点击，点完即走。

## Requirements

### Requirement: 一键打卡写入

系统 SHALL 提供 `POST /api/home/check-in`（请求体 `{ downgraded: boolean }`），为主目标写入当日打卡记录（actual_date=今日、recorded_at=当前时间、status=done），并返回最新今日状态。

#### Scenario: 普通打卡

- **WHEN** 请求 `{ downgraded: false }` 且存在进行中目标、当日无记录
- **THEN** 返回 200 `{ checkedIn: true, downgraded: false }`
- **AND** check_in 新增一条当日 done 记录

### Requirement: 降级完成

系统 SHALL 支持降级打卡：`downgraded=true` 时记录 is_downgraded=true，计入完成但标记降级。

#### Scenario: 降级打卡

- **WHEN** 请求 `{ downgraded: true }`
- **THEN** 返回 200 `{ checkedIn: true, downgraded: true }`
- **AND** 当日记录 is_downgraded=true

### Requirement: 同日重复覆盖

系统 SHALL 在同日重复打卡时覆盖该日记录，不重复计次。

#### Scenario: 当日已有记录再次打卡

- **WHEN** 主目标当日已存在记录，再次请求打卡（任意 downgraded 值）
- **THEN** 更新该条记录（is_downgraded/recorded_at/status），不新增记录
- **AND** 当日记录行数保持 1

#### Scenario: 并发重复打卡不产生第二行

- **WHEN** 两个打卡请求针对同一天几乎同时到达
- **THEN** 数据库中该目标该天最多一条 `check_in` 记录
- **AND** 第二次写入 SHALL 被数据层唯一约束拒绝而不是静默新增行

#### Scenario: 重复提交对调用方表现为幂等

- **WHEN** 打卡写入撞上同日唯一约束冲突
- **THEN** 接口仍返回正常打卡视图
- **AND** 该天的记录被本次请求的降级标记与记录时间覆盖

### Requirement: 无目标拒绝打卡

无进行中目标时，系统 SHALL 拒绝打卡并返回 409。

#### Scenario: 无进行中目标

- **WHEN** 请求打卡且 dev-user 无 active 目标
- **THEN** 返回 409，不写入任何记录

### Requirement: 补签端点与留痕

系统 SHALL 提供 `POST /api/home/check-in/backfill`（请求体 `{ date }`），为主目标写入该日记录：actual_date=请求日期、recorded_at=当前时间、status=done、is_downgraded=false，返回 200 `{ date, backfilled: true }`。补签 SHALL 不新增数据库字段：`recorded_at` 的日期晚于 `actual_date` 即视为补签。

#### Scenario: 补上过去漏掉的一天

- **WHEN** 请求 date 为目标创建日至昨天的某天，且该日无 done 记录
- **THEN** 返回 200 `{ date, backfilled: true }`
- **AND** 该日出现 done 记录，`recorded_at` 为今天、is_downgraded=false
- **AND** 其他日的记录不被修改

#### Scenario: 不能补今天

- **WHEN** date 为今天
- **THEN** 返回 400（理由「今天请直接打卡」），不写入

#### Scenario: 不能补未来

- **WHEN** date 在未来
- **THEN** 返回 400（理由「不能补签未来的日子」），不写入

#### Scenario: 不能补目标开始之前

- **WHEN** date 早于主目标创建日
- **THEN** 返回 400（理由「这天还没开始这个目标」），不写入

#### Scenario: 不能覆盖已有打卡

- **WHEN** date 已有 done 记录
- **THEN** 返回 409（理由「这天已经打过卡了」），不修改原记录

#### Scenario: 无进行中目标

- **WHEN** dev-user 无 active 目标
- **THEN** 返回 409，不写入

### Requirement: 唯一打卡主按钮

今日焦点区未完成时 SHALL 展示唯一强动作主按钮「今天完成了」，一次点击完成普通打卡并即时更新完成态。主按钮视觉规格：56px 高、通栏、`rounded-pill` 胶囊、`bg-ink` 近黑底配 `text-on-ink` 白字、文字为 `text-card-title`（16px/600，字重须实际生效，不被按钮基座的默认字重覆盖）。降级入口的可见度提升 SHALL NOT 削弱主按钮的唯一强动作地位：二者靠**尺寸（56 vs 40）与填充（实心 vs 描边）**区分，不靠颜色区分。

#### Scenario: 点击主按钮

- **WHEN** 用户点击「今天完成了」
- **THEN** 发起普通打卡（downgraded=false）
- **AND** 成功后完成态更新为「今日已完成」，主按钮与降级入口消失

#### Scenario: 主按钮视觉规格

- **WHEN** 用户查看未完成态焦点区
- **THEN** 主按钮为 56px 高通栏胶囊近黑按钮（h-14 + rounded-pill + bg-ink）
- **AND** 为页面唯一强动作，字号类为 text-card-title 且带 font-semibold

#### Scenario: 主按钮与降级入口主次分明

- **WHEN** 主按钮与降级入口同时展示
- **THEN** 主按钮高 56px 实心填充，降级入口高 40px 描边不填充
- **AND** 二者均不使用语义色（无红/绿/橙底），语义色仅用于徽章与错误提示

### Requirement: 降级入口

今日焦点区 SHALL 提供通栏可见的降级入口「今天状态不好，按最小动作完成」，点击完成降级打卡。入口规格：`pill-outline`（40px 高、`rounded-pill`、`border-hairline` + `bg-card` + `text-ink`）、通栏宽度，文案保持不变。它仍不是强动作（不填充、不比主按钮大），但 SHALL 是"看得见的一个选项"，不得退化为需要主动寻找的脚注小字。

#### Scenario: 点击降级入口

- **WHEN** 用户点击降级入口
- **THEN** 发起降级打卡（downgraded=true）
- **AND** 成功后展示「今日已完成 · 最小动作」

#### Scenario: 入口可见性

- **WHEN** 用户查看未完成态焦点区
- **THEN** 降级入口为通栏描边胶囊按钮（rounded-pill + border-hairline + bg-card + w-full）
- **AND** 其文字不使用 text-label-sm 小字弱化，不依赖 hover 才可见

#### Scenario: 状态不好也留痕

- **WHEN** 用户通过降级入口完成打卡
- **THEN** 界面按完成态展示，不出现"失败""没做到"等评价措辞
- **AND** 该日在热力图中仍为已打卡实格（补签角点仅用于补签，不用于降级）

### Requirement: 记录中与失败反馈

打卡请求进行中 SHALL 禁用按钮并展示「记录中…」；失败 SHALL 展示后端返回的可行动文案且可再次点击：409 为「还没有进行中的目标，先去创建一个」，其余为「打卡失败，请重试」。

#### Scenario: 请求进行中

- **WHEN** 打卡请求尚未返回
- **THEN** 主按钮禁用，文案为「记录中…」

#### Scenario: 请求失败

- **WHEN** 打卡请求失败（网络错误或非 2xx 且非 409）
- **THEN** 展示「打卡失败，请重试」
- **AND** 主按钮恢复可点击

#### Scenario: 无进行中目标时打卡

- **WHEN** 打卡返回 409
- **THEN** 展示「还没有进行中的目标，先去创建一个」
- **AND** 主按钮恢复可点击，不写入任何记录

### Requirement: 一次性完成动效

打卡成功后完成态 SHALL 以一次性组合动效出现：72px 对勾圆环图形（对勾描边 450ms + 圆环脉冲 600ms，均 forwards 一次播放）+ 完成文案 `text-card-title` 缩放入场（300ms）；三者同时触发、各播放一次，不引入弹窗、循环动效或音效。完成态 SHALL 包含对勾图形（svg，无障碍名「已完成对勾」）。

#### Scenario: 打卡成功瞬间

- **WHEN** 打卡成功、完成态出现
- **THEN** 对勾描边、圆环脉冲、文案弹入各播放一次后静止
- **AND** 无其他弹窗或持续动画

#### Scenario: 完成态对勾图形

- **WHEN** today.checkedIn=true（普通或降级）
- **THEN** 完成态展示对勾圆环图形与完成文案（「今日已完成」或「今日已完成 · 最小动作」）
- **AND** 图形与文案均使用 `ink`，不引入 v2 色板之外的颜色

### Requirement: 已完成不展示打卡入口

今日已完成时，焦点区 SHALL 不展示主按钮与降级入口。

#### Scenario: 已完成态查看焦点区

- **WHEN** today.checkedIn=true
- **THEN** 焦点区内不存在「今天完成了」按钮与降级入口

### Requirement: 打卡状态跨 tab 保持

打卡成功后切换 tab 再返回今日，焦点区 SHALL 仍展示已完成态（重新请求 API 取数，不依赖组件残留状态）。

#### Scenario: 打卡后切走再切回

- **WHEN** 用户打卡成功后切换到其他 tab，再切回今日
- **THEN** 焦点区重新请求 /api/home/today 并展示已完成态
- **AND** 不重新展示打卡主按钮与降级入口

### Requirement: 打卡入口适配壳布局

打卡主按钮与降级入口 SHALL 位于内容区内，在移动视口（宽度 ≤ 480px）下不被固定底部导航遮挡、可直接点击。

#### Scenario: 移动视口点击打卡

- **WHEN** 用户在移动视口打开今日面板
- **THEN** 主按钮完整可见且可点击，不与底部导航重叠