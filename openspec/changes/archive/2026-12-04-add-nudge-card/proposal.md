# Proposal: add-nudge-card

## Why

首页第 6 单元（产品方案模块 4「低谷预测与干预·规则版」，差异化核心）：当前系统只在**断签之后**有反应（U5 横幅），缺少**断签之前**的轻推——产品方案的核心主张是"在断签之前介入"。依赖核查：打卡历史（U3）、断签口径（U5，不重复做归队邀请）、热力图刷新机制（U4）、壳布局、视觉规范、类型管道全部就绪。

## What Changes

- **高风险判定规则（本提案定死，经用户确认）**：基于打卡历史的两条规则，任一命中即明天高风险；样本不足不触发（低干预）：
  - **R1 星期模式**：目标创建日以来，某星期几的漏打卡率 ≥50% 且该星期几应打卡天数 ≥2，而明天正是该星期几 → 命中 `weekday:{N}`；
  - **R2 近期低谷**：最近 7 个应打卡日中漏打卡 ≥3 天 → 命中 `recent_low`。
  - 漏打卡 = 应打卡日无 status=done 记录；应打卡日 = 目标创建日至今天（不含未来）。
- **干预时机与形式**：命中时在**今天**（提前一天）展示站内干预卡片——无推送通道（产品方案 Out of Scope），仅站内展示；文案提示明天改做最小动作（`goal.mini_action`，无则回退通用文案）；命中规则标识落库 `rule_hit`。
- **话术走降级路径（不引入 Spring AI）**：项目至今未引入 Spring AI，本期直接使用内置模板文案——产品方案全局约定明确允许"AI 失败回退内置模板文案，不阻断主流程"，本次即为降级态落地；不新增任何 AI 依赖。
- **Nudge 落库与去重**：`nudge` 表（goal_id / type=high_risk_alert / content / triggered_at / status / rule_hit），`GET /api/home/nudge` 按需计算：当天已有记录则直接返回（不重复生成），无则判定后生成 pending；GET 时 pending 置 shown；用户点「知道了」→ `dismissed`（当天不再展示）。
- **一键关闭干预**：新增 `user_settings` 单行表（nudge_enabled，默认 true）；`PUT /api/home/nudge/settings` 关闭后不再生成新 Nudge 且已 pending 的不再展示（后端返回 null）。
- **前端 NudgeCard**：今日面板内、焦点区下方展示（低干预不抢焦点）；文案为事实陈述+最小动作建议，无鸡汤/催促/羞辱；带「知道了」与「不再提醒」两个动作。

**不做**：rejoin_invite 归队邀请（U5 横幅继续负责，避免双卡片重复打扰）、Spring AI 话术、实时推送/浏览器通知、ML/模型训练、恢复开关的 UI（关闭后需清数据或后续变更）、周度归因复盘（P1）、新的目标字段或改动 TodayResponse 契约。

## Impact

- **specs**：新增能力 `homepage-nudge-card`；不修改既有 spec（引用 U3 打卡判定与 U4 刷新机制，不改动；U5 横幅行为不变）。
- **代码**：backend 新增 `nudge` 包（Nudge 实体/NudgeRepository/UserSettings 实体与 Repository/NudgeService/NudgeController/NudgeResponse）+ `schema.sql` 新增 2 张表（幂等 CREATE TABLE IF NOT EXISTS）+ `data.sql` 插 settings 种子行；frontend 新增 `nudgeApi.ts`、`NudgeCard.tsx` + 测试，`App.tsx` 接线，`api-schema.d.ts` 重新生成。
- **破坏性变更**：无。新增表不影响既有表与端点；既有端点契约不变。
- **风险**：① 规则依赖历史样本，冷启动（打卡天数少）永不触发——符合低干预，属预期；② 冒烟需构造历史漏打卡数据（插入近 7 日 done/缺失组合），结束恢复种子态；③ schema.sql 变更后首次启动会自动建表，需重启后端验证幂等。