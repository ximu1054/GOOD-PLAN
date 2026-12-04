# visual-theme Specification（变更增量）

> 本增量只改措辞口径，**色板、字阶、圆角、阴影、三态定义全部不变**：把"首页 30 天胶囊格"改准为"首页本月天数格"（首页热力图实际渲染本月已过天数 1–31 格，且后端 `days` 不含未来日），并把"未来虚线格"的适用范围收敛到进度页月历。
> 合入时以本文件对应 Requirement 全文替换 `openspec/specs/visual-theme/spec.md` 中的同名 Requirement。
> 另记：`components/ui/button.tsx` 的 `sm` size 原用 `rounded-md`，属四套圆角语言之外的第 5 套，本变更已改为 `rounded-pill`；「形状与阴影」Requirement 的四套圆角定义本身不变，故不单列改写。

## Requirements

### Requirement: 热力图三态视觉

热力图（首页本月天数格与进度页月历）SHALL 只表达三种已发生状态，且互不混淆：已打卡 `bg-ink text-on-ink`、补签 `bg-ink text-on-ink` + 右上角 `bg-on-ink` 圆点、未打卡 `bg-pill text-muted`；非应打卡日为透明格，未来日为透明格（可加虚线描边，仅进度页月历会渲染到未来日，首页热力图不含未来日）。三者 SHALL 只用 v2 色板，不引入新色相，不得用红色或叉号表达任何一态。

#### Scenario: 三态可区分

- **WHEN** 同一月历里同时存在三种状态
- **THEN** 无点实心 / 带角点实心 / 浅灰三者在灰度下仍可区分

#### Scenario: 补签不引新色

- **WHEN** 检查补签格样式
- **THEN** 仅用 `ink` / `on-ink` / `card` / `pill`，无新色值

#### Scenario: 首页格子只到今天

- **WHEN** 查看首页今日 tab 的本月天数格
- **THEN** 格数等于本月已过天数，不出现代表未来的虚线格

### Requirement: 展示禁令

全站 SHALL 继续遵守展示禁令：不展示连续打卡天数或 streak；漏打卡显示为浅灰格，不标红、不打叉；断签不清零；文案只陈述事实，不催促、不羞辱；趋势图纵轴只有完成率。唯一例外为断签横幅副文案「已断签 {N} 天 · 随时归队」（须 12px 弱化、不用语义色，条件见 `openspec/shared-contract-baseline.md` 第 1.10 节）。

#### Scenario: 打卡历史格

- **WHEN** 查看首页本月天数格或进度页月历热力图
- **THEN** 已打卡为 ink 实心格、补签为 ink 实心格带右上角 `on-ink` 小圆点、漏打为 pill 浅灰格；进度页月历里的未来日为虚线空格外框
- **AND** 不出现红叉、红色边框或"失败"字样
