# homepage-checkin-action Specification（变更增量）

> 本增量修改两条 Requirement：「唯一打卡主按钮」与「弱化降级入口」。后者随语义变化**改名**为「降级入口」（原"弱化"要求一条 12px 灰字脚注，本变更把它升为可见按钮，"弱化"一词不再准确）；合入时删除原同名 Requirement，写入本文件的新名。
> 其余 Requirement（一键打卡写入、降级完成、同日重复覆盖、无目标拒绝打卡、补签端点与留痕、记录中与失败反馈、一次性完成动效、已完成不展示打卡入口、打卡状态跨 tab 保持、打卡入口适配壳布局）不改动。
> 关联：完成态元素收敛见 `homepage-today-focus` 同批增量的「今日完成态展示」。

## Requirements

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
