# Design: add-nudge-card

## 方案总述

规则引擎（查询层）+ Nudge 落库去重 + 站内卡片。话术走内置模板（降级态），无 AI 依赖、无推送通道。

## 1. 数据模型（schema.sql 增量，幂等）

```sql
CREATE TABLE IF NOT EXISTS nudge (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    goal_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    content TEXT NOT NULL,
    triggered_at DATETIME NOT NULL,
    status VARCHAR(16) NOT NULL,
    rule_hit VARCHAR(32) NOT NULL,
    INDEX idx_nudge_goal_triggered (goal_id, triggered_at)
);

CREATE TABLE IF NOT EXISTS user_settings (
    id BIGINT PRIMARY KEY,
    nudge_enabled BOOLEAN NOT NULL DEFAULT TRUE
);
```

data.sql 追加 `INSERT IGNORE INTO user_settings (id, nudge_enabled) VALUES (1, TRUE)`（单用户单行，幂等）。type 本期仅 `high_risk_alert`（VARCHAR 不预留 rejoin_invite 枚举值，YAGNI）。

## 2. 后端：nudge 包

**实体/Repository**：`Nudge`（JPA 实体）、`NudgeRepository extends JpaRepository<Nudge, Long>`（派生查询 `findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc`）；`UserSettings` 实体 + `UserSettingsRepository`。

**DTO**：

```java
public record NudgeResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean enabled,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) NudgeView nudge) {
    public record NudgeView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String ruleHit) {}
}
```

nudge 可空（复用 GoalView.anchor 字符串可空先例）。文案由后端拼好，前端不接触 `goal.mini_action`（不改 TodayResponse 契约）。

**NudgeService.getNudge(LocalDate today)**（`getNudge()` 无参重载传 `LocalDate.now()`，同 StatsService/RejoinService 可测性先例）：

1. 读开关：`userSettingsRepository.findById(1L)`，缺失视为 enabled=true（容错）；`enabled=false` → 返回 `{enabled:false, nudge:null}`（不生成、不展示已 pending）。
2. 主目标：`goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")`（与 Today/Stats/Rejoin 共用同一派生方法，非重复代码）；无目标 → `{enabled:true, nudge:null}`。
3. 当天已有记录：查 `triggered_at` 在今天 00:00–23:59 的记录；存在且 status != dismissed → 若 pending 则置 shown，返回它；存在且 dismissed → 返回 null（当天不再展示）；不存在 → 进入规则判定。
4. 规则判定（`RuleEngine` 私有方法，输入 goal + 打卡历史 + today）：
   - 应打卡日集合：goal.createdAt.toLocalDate() … today；doneDates = 区间内 status=done 的 actual_date 集合（复用 `findByGoalIdAndActualDateBetweenAndStatus`，与 StatsService 同一 repository 方法）。
   - **R1 星期模式**：`tomorrow = today.plusDays(1)`；统计每个 DayOfWeek 的应打卡天数 due_w 与漏打卡天数 miss_w；命中条件 `tomorrow.getDayOfWeek() == w && due_w >= 2 && miss_w * 2 >= due_w`（漏打卡率 ≥50%）→ `ruleHit = "weekday:" + w`。
   - **R2 近期低谷**：取最近 7 个应打卡日（不足 7 个则全部），漏打卡 ≥3 天 → `ruleHit = "recent_low"`。
   - R1 优先（更具体），否则 R2；都不命中 → 返回 null，不落库。
5. 命中 → 生成 content（模板，见下）→ 保存 Nudge（status=pending, triggered_at=now）→ 置 shown → 返回。

**文案模板**（内置，降级态）：

| 命中 | mini_action 存在 | 文案 |
| --- | --- | --- |
| weekday | 是 | 「明天是{周几}，你通常容易漏——明天只做最小版就好：{mini_action}」 |
| weekday | 否 | 「明天是{周几}，你通常容易漏——明天只做最小版就好」 |
| recent_low | 是 | 「最近节奏有点低谷——明天只做最小版就好：{mini_action}」 |
| recent_low | 否 | 「最近节奏有点低谷——明天只做最小版就好」 |

事实陈述 + 最小动作建议，无鸡汤/催促/羞辱字样。

**端点**：
- `GET /api/home/nudge` → 200 NudgeResponse；
- `PUT /api/home/nudge/dismiss` → 当天记录置 dismissed，返回 200；
- `PUT /api/home/nudge/settings`（body `{"enabled": boolean}`）→ 更新开关，返回 200。

**测试**：NudgeServiceTest（Mockito，today 固定 2026-12-15：R1 命中/R1 样本不足不触发/R2 命中/两者不命中/开关关闭不生成/当天已有不重复生成/dismissed 当天不再展示/无目标/mini_action 缺失回退文案）+ NudgeControllerTest（@WebMvcTest：GET 契约含 nudge=null、PUT settings/dismiss 200）。

## 3. 前端：nudgeApi + NudgeCard

- `nudgeApi.ts`：`getNudge(): Promise<NudgeData>`、`dismissNudge(): Promise<void>`、`setNudgeEnabled(enabled: boolean): Promise<void>`；`NudgeData = components['schemas']['NudgeResponse']`；fetch 模式同 todayApi/progressApi/rejoinApi（三个语义独立的 API 函数，不强行合并）。
- `NudgeCard.tsx`：props `{ refreshKey: number }`。useEffect 依赖 refreshKey 取数；`!data || !data.enabled || !data.nudge` → return null（静默，无错误文案）；否则渲染卡片：
  - 主文案 = `data.nudge.content`（16px/600）；
  - 次要行「提前一天，轻推一下」（12px，暖棕弱化）；
  - 动作区：「知道了」（Button）→ dismissNudge() 后本地隐藏；「不再提醒」（文本按钮，12px）→ setNudgeEnabled(false) 后隐藏。
- **App 接线**：今日面板顺序 = RejoinBanner → TodayFocus → **NudgeCard** → ProgressSummary；`refreshKey={statsVersion}`（复用 U4 计数器，打卡后同步刷新）。

- 字号/颜色全部走既有 token，不新增色相与字号（visual-theme 三条 Requirement 约束）。
- **壳约束**（homepage-shell）：壳不取数——取数在 NudgeCard 内，App 仅传 refreshKey；今日面板变四卡片（横幅/焦点/干预/进度）后内容区必然溢出，底部留白（pb-20）须保证滚动浏览时四卡片均不被固定导航遮挡，冒烟任务含壳层验收；进度 tab 占位文案不变；干预卡片与焦点区同在 main 滚动容器内。

## 4. 关键取舍

- **不做 rejoin_invite**（用户确认）：U5 横幅已覆盖断签归队入口，重复做会双卡片打扰；U5 spec 不变。
- **话术内置模板 vs Spring AI**：选模板——项目无 AI 依赖，产品方案允许降级；引入 AI 属扩 scope。
- **开关存 user_settings 表 vs 前端 localStorage**：选表——"关闭后停止生成新 Nudge"是后端行为，前端存会导致后端继续生成。
- **生成时机 = GET 按需判定 vs 定时任务**：选按需——无推送通道、用户打开才看得到，无需调度器（YAGNI）。
- **status 三态**：pending（生成）→ shown（GET 时）→ dismissed（用户关闭本次）；不改历史记录（无损原则）。
- **TDD 边界**：后端先 RED（骨架返回 `{enabled:true, nudge:null}` 使规则用例失败）；前端先 RED（骨架 return null）。

## 5. 涉及模块

backend：nudge 包（新）、schema.sql + data.sql（增量）、无既有类修改；frontend：nudgeApi.ts / NudgeCard.tsx（新）、App.tsx（接线）、api-schema.d.ts（重新生成）；specs：homepage-nudge-card（新）。