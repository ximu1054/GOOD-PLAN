package com.kuajing.backend.nudge;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.kuajing.backend.NoVendorKeysSpringBootTest;
import com.kuajing.backend.RepoTestFixtures;
import com.kuajing.backend.goal.GoalRepository;

import static com.kuajing.backend.RepoTestFixtures.STATUS_ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 取数语义用例（add-repository-layer-tests T4）：`NudgeRepository` 的当天去重查询在<b>真实 MySQL</b>
 * 上的行为，外加 `user_settings.nudge_enabled` 这个从未被任何测试经过的列映射。
 * 对应 design 第 3 节表格第 7 行、第 4 节第 1 条、spec Scenario 7。
 *
 * <p>业务口径：`findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc` 是提醒
 * 「当天去重」与「知道了」的唯一依据（`NudgeService.findTodayNudge`，窗口 = 半开区间
 * {@code [今天 00:00:00, 明天 00:00:00)}）。窗口取错一行 = 当天重复推一条、用户点了「知道了」又冒出来。
 * 该方法原先是 `...TriggeredAtBetween...` 双闭区间、终点截在 {@code 今天 23:59:59}，由变更
 * {@code fix-datetime-day-rollover} T5 改成半开区间：当天最后一秒内的时刻原先会漏出窗口。
 *
 * <p>数据边界（design 2.4）：造数只用 {@code repo-test-user}，goalId 取自己插入拿到的自增 id，
 * 不写死主键、类级 {@code @Transactional} 跑完回滚。
 *
 * <p><b>本类对 {@code user_settings} 只做 INSERT 与 SELECT，绝不 UPDATE 既有行</b>：
 * 该表 id=1 是 {@code data.sql} 种的既有业务行（用户的干预开关），而 tasks.md T4 第三条要求
 * 「断言 user_settings(id=1) 的 nudge_enabled 能写入并读回」——在单行表上「写入 id=1」只能是一条
 * UPDATE，与 design 2.4 / 本次执行的硬性安全边界（禁止 UPDATE / DELETE 任何既有行）直接冲突。
 * 故本类改为：id=1 只读回验证映射，可写性用一条<b>自己 INSERT 的新行</b>验证（id 由
 * {@code MAX(id)+1} 现算，不写死），同样回滚。冲突已回报，由控制方裁定是否修订 tasks.md 措辞。
 *
 * <p>注解组合与 {@code GoalRepositoryTest} / {@code CheckInRepositoryTest} 完全一致且无
 * {@code @MockitoBean}，三类共享同一个 Spring 上下文。
 */
@NoVendorKeysSpringBootTest
@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
@Transactional
class NudgeRepositoryTest {

    private static final String USER = RepoTestFixtures.USER_ID;

    @Autowired
    private NudgeRepository nudgeRepository;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private UserSettingsRepository userSettingsRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    private Long newGoalId(String title) {
        return goalRepository
                .save(RepoTestFixtures.goal(USER, title, STATUS_ACTIVE,
                        LocalDate.now().minusDays(30).atTime(8, 0), null))
                .getId();
    }

    private Nudge saveNudge(Long goalId, LocalDateTime triggeredAt, String status) {
        Nudge nudge = new Nudge();
        nudge.setGoalId(goalId);
        nudge.setType("high_risk_alert");
        nudge.setContent("repo-layer test nudge triggered at " + triggeredAt);
        nudge.setTriggeredAt(triggeredAt);
        nudge.setStatus(status);
        nudge.setRuleHit("recent_low");
        return nudgeRepository.save(nudge);
    }

    /**
     * {@code NudgeService.findTodayNudge} 现在用的窗口：半开区间 {@code [今天零点, 明天零点)}，
     * 逐字照抄，不改良。
     */
    private Optional<Nudge> findWithServiceWindow(Long goalId, LocalDate today) {
        return nudgeRepository.findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
                goalId, today.atStartOfDay(), today.plusDays(1).atStartOfDay());
    }

    /**
     * T4 用例 1：同日三条 nudge（id 递增）+ 次日一条，当天窗口查询
     * 返回<b>同日 id 最大</b>那条，且不取到窗口外的行。
     *
     * <p>用例名里的 {@code halfOpenWindow} 指的是它经 {@link #findWithServiceWindow} 调用的生产方法
     * （半开区间 {@code [今天零点, 明天零点)}）。该用例建立时生产方法叫
     * {@code ...TriggeredAtBetween...}，由变更 {@code fix-datetime-day-rollover} T5 改成半开区间，
     * 用例名随之改掉——避免名字声称测的是一个已不存在的方法。
     *
     * <p>两个刻意的造数安排，让这条用例真的能区分「按 id 倒序」和「按 triggered_at 倒序」：
     * <ul>
     *   <li>同日三条的 {@code triggered_at} 顺序是 18:00 → 09:00 → 12:00，所以 <b>id 最大的那条
     *       并不是当天最晚触发的那条</b>。若排序键被换成 triggered_at，会取到 18:00 那条，用例变红。</li>
     *   <li>窗口外两侧各放一条，且它们的 id 都比同日三条大（后插入）：次日 08:00 与前一日 23:59:59。
     *       只要窗口任一端点被放宽，返回的就不是同日那条而是窗口外那条，用例立刻变红。
     *       前一日那条刻意取 23:59:59，与窗口下界 {@code 今天 00:00:00} 只差 1 秒。</li>
     * </ul>
     */
    @Test
    void halfOpenWindow_picksLargestIdInsideWindow() {
        Long goalId = newGoalId("nudge-window-goal");
        LocalDate today = LocalDate.now();

        Nudge sameDay1800 = saveNudge(goalId, today.atTime(18, 0), "shown");
        Nudge sameDay0900 = saveNudge(goalId, today.atTime(9, 0), "shown");
        Nudge sameDay1200BiggestIdOfDay = saveNudge(goalId, today.atTime(12, 0), "dismissed");
        Nudge nextDay = saveNudge(goalId, today.plusDays(1).atTime(8, 0), "pending");
        Nudge previousDay = saveNudge(goalId, today.minusDays(1).atTime(23, 59, 59), "pending");

        // 前置事实：id 顺序确实是「同日三条 < 次日 < 前一日」，否则本用例证明不了排序键
        assertThat(sameDay0900.getId()).isGreaterThan(sameDay1800.getId());
        assertThat(sameDay1200BiggestIdOfDay.getId()).isGreaterThan(sameDay0900.getId());
        assertThat(nextDay.getId()).isGreaterThan(sameDay1200BiggestIdOfDay.getId());
        assertThat(previousDay.getId()).isGreaterThan(nextDay.getId());

        Optional<Nudge> found = findWithServiceWindow(goalId, today);

        assertThat(found).as("当天有提醒时必须能取到（否则当天会重复推）").isPresent();
        assertThat(found.get().getId())
                .as("取同日 id 最大那条（OrderByIdDesc），不是同日 triggered_at 最晚那条")
                .isEqualTo(sameDay1200BiggestIdOfDay.getId());
        assertThat(found.get().getTriggeredAt()).isEqualTo(today.atTime(12, 0));
        assertThat(found.get().getStatus()).as("「知道了」状态能被读到，去重才不会失效").isEqualTo("dismissed");
        assertThat(found.get().getId())
                .as("不取同日更早的两条，更不取窗口外 id 更大的次日 / 前一日两条")
                .isNotIn(sameDay1800.getId(), sameDay0900.getId(), nextDay.getId(), previousDay.getId());
    }

    /**
     * 回归护栏（由 add-repository-layer-tests T4 的观测用例 2 改写）：<b>当天最后一秒内触发的提醒仍属当天</b>。
     *
     * <p>它原先刻画的正是缺陷本体：写入 {@code triggered_at = 今天 23:59:59.600}，在无小数秒的
     * {@code DATETIME(0)} 列上被四舍五入进位到次日零点，于是 JPA 读回日期是<b>明天</b>、生产窗口
     * {@code [今天 00:00:00, 今天 23:59:59]} 查不到它——跨零点前那 0.4 秒生成的提醒逃出「今天」，
     * 当天会重复推且关不掉。该缺陷已由变更 {@code fix-datetime-day-rollover} 修复（四个时间列改
     * {@code DATETIME(6)} + 当天窗口改半开区间 {@code [今天零点, 明天零点)}），故本用例从
     * 「断言 MISS 的现状记录」改为「断言 HIT 的回归护栏」，断言方向随修复反转；用例保留、断言未放宽。
     *
     * <p>四个读数照旧留档：JPA 写入值 / 库内字面值 {@code CAST(triggered_at AS CHAR)} /
     * {@code JdbcTemplate} 读数 / {@code flush()} + {@code clear()} 后的 JPA 读回值
     * （两种读法不能混用，见 {@code database.md §7}）。
     *
     * <p>与 {@link #todayServiceWindowCatchesNudgeAtLastSecondOfDay} 的分工：那条只钉「当天窗口命中」；
     * 本条额外钉「次日窗口 {@code [明天零点, 后天零点)} 查不到它」——两条一起才构成「归属当天」这个事实，
     * 缺后半句就会被「窗口被放宽到两天」这类改坏蒙混过去。
     */
    @Test
    void observation2_nudgeAtLastSecondOfDay_isRecordedAgainstServiceWindow() {
        Long goalId = newGoalId("nudge-rounding-goal");
        LocalDate today = LocalDate.now();
        LocalDateTime written = today.atTime(23, 59, 59, 600_000_000);

        Long id = saveNudge(goalId, written, "shown").getId();

        String dbLiteral = jdbcTemplate.queryForObject(
                "SELECT CAST(triggered_at AS CHAR) FROM nudge WHERE id = ?", String.class, id);
        LocalDateTime jdbcRead = jdbcTemplate.queryForObject(
                "SELECT triggered_at FROM nudge WHERE id = ?", LocalDateTime.class, id);

        entityManager.flush();
        entityManager.clear();
        LocalDateTime jpaReadBack = nudgeRepository.findById(id).map(Nudge::getTriggeredAt).orElseThrow();

        Optional<Nudge> hitInTodayWindow = findWithServiceWindow(goalId, today);
        Optional<Nudge> hitInNextDayWindow = nudgeRepository
                .findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
                        goalId, today.plusDays(1).atStartOfDay(), today.plusDays(2).atStartOfDay());

        System.out.println("OBS-T4-2| triggered_at (JPA written)   = " + written);
        System.out.println("OBS-T4-2| triggered_at (DB literal)    = " + dbLiteral);
        System.out.println("OBS-T4-2| triggered_at (JdbcTemplate)  = " + jdbcRead);
        System.out.println("OBS-T4-2| triggered_at (JPA readBack)  = " + jpaReadBack);
        System.out.println("OBS-T4-2| todayWindow=[today 00:00:00, tomorrow 00:00:00) hit = "
                + hitInTodayWindow.map(n -> "HIT id=" + n.getId() + " triggeredAt=" + n.getTriggeredAt())
                        .orElse("MISS"));
        System.out.println("OBS-T4-2| nextDayWindow=[tomorrow 00:00:00, dayAfter 00:00:00) hit = "
                + hitInNextDayWindow.map(n -> "HIT id=" + n.getId() + " triggeredAt=" + n.getTriggeredAt())
                        .orElse("MISS"));

        // 前置事实：这一行确实在库里，两种读法都取得到值
        assertThat(dbLiteral).as("库内字面值可读").isNotBlank();
        // 断言一：读回值的日期仍是今天（修复前读回的是明天，那就是缺陷本体）
        assertThat(jpaReadBack.toLocalDate())
                .as("当天最后半秒（今天 23:59:59.600）写入的提醒读回后仍归属当天（今天 = %s），实际读回的是 %s",
                        today, jpaReadBack.toLocalDate())
                .isEqualTo(today);
        // 断言二：生产当天窗口 [今天零点, 明天零点) 必须命中它
        assertThat(hitInTodayWindow)
                .as("当天窗口 [今天零点, 明天零点) 必须命中这条提醒")
                .isPresent()
                .get().extracting(Nudge::getId).isEqualTo(id);
        // 断言三：它没有滚到次日——同一个半开方法、换成次日窗口就查不到
        assertThat(hitInNextDayWindow)
                .as("次日窗口 [明天零点, 后天零点) 查不到它：记录确实没有跨到次日")
                .isEmpty();
    }

    /**
     * T4 第三条：{@code user_settings} 的 {@code nudge_enabled} 列映射能读能写
     * （该列此前无任何测试经过；{@code NudgeService.isEnabled/setEnabled} 全靠它）。
     *
     * <p>不 UPDATE 既有的 id=1（见类注释）：id=1 只读回验证映射；可写性用一条自己 INSERT 的新行验证，
     * id 由 {@code SELECT COALESCE(MAX(id),0)+1} 现算，不写死主键，跑完随事务回滚。
     */
    @Test
    void userSettingsNudgeEnabled_columnMappingReadsAndWrites() {
        // 既有行只读：验证 nudge_enabled 能被映射成 Boolean（此前无任何测试经过这一列）
        Optional<UserSettings> existing = userSettingsRepository.findById(1L);
        assertThat(existing).as("data.sql 种的 user_settings(id=1) 存在且列映射可读").isPresent();
        assertThat(existing.get().getNudgeEnabled())
                .as("nudge_enabled 映射成 Boolean 且非空").isNotNull();
        System.out.println("OBS-T4-3| user_settings(id=1).nudge_enabled read-only = "
                + existing.get().getNudgeEnabled());

        // 可写性：INSERT 一条自己的新行（id 现算，不写死），写入 false 再读回
        Long newId = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id), 0) + 1 FROM user_settings", Long.class);
        UserSettings created = new UserSettings();
        created.setId(newId);
        created.setNudgeEnabled(false);
        userSettingsRepository.saveAndFlush(created);

        String dbLiteral = jdbcTemplate.queryForObject(
                "SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = ?", String.class, newId);

        entityManager.clear();
        Boolean readBack = userSettingsRepository.findById(newId).map(UserSettings::getNudgeEnabled).orElse(null);

        System.out.println("OBS-T4-3| inserted user_settings id = " + newId);
        System.out.println("OBS-T4-3| nudge_enabled (DB literal)  = " + dbLiteral);
        System.out.println("OBS-T4-3| nudge_enabled (JPA readBack)= " + readBack);

        assertThat(dbLiteral).as("false 落库为 0").isEqualTo("0");
        assertThat(readBack).as("nudge_enabled 写入 false 后能原样读回").isFalse();

        // 既有行全程未被触碰：id=1 的开关值与本用例开始时一致
        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(nudge_enabled AS CHAR) FROM user_settings WHERE id = 1", String.class))
                .as("既有行 id=1 未被本用例改动").isEqualTo(existing.get().getNudgeEnabled() ? "1" : "0");
    }

    /**
     * fix-datetime-day-rollover T2 RED：<b>当天最后半秒写入的记录必须仍归属当天</b>。
     *
     * <p>钉的是「当天最后半秒写入的记录必须仍归属当天」：写入 {@code triggered_at = 今天 23:59:59.600}，
     * 落库后经仓储读回，读回值的日期必须仍是今天。
     *
     * <p>为什么现在必然红：{@code nudge.triggered_at} 是无小数秒的 {@code DATETIME(0)}，MySQL 对小数秒
     * 四舍五入（实测阈值 {@code .500}），{@code .600} 进位后读回日期跨到次日。本用例由后续把时间列改成
     * 带小数秒精度（{@code DATETIME(6)}）来修复，本轮不改表结构、不改任何生产代码。
     *
     * <p>两种读法都要留（{@code database.md §7}）：库内字面值用 {@code JdbcTemplate}；JPA 读回值必须先
     * {@code flush()} + {@code clear()} 再 {@code findById}，否则会命中一级缓存拿到与写入值连纳秒都相同的
     * 假读数。
     */
    @Test
    void writeAtLastHalfSecondOfDay_readBackStaysOnSameDay() {
        Long goalId = newGoalId("nudge-last-half-second-goal");
        LocalDate today = LocalDate.now();
        LocalDateTime written = today.atTime(23, 59, 59, 600_000_000);

        Long id = saveNudge(goalId, written, "shown").getId();
        entityManager.flush();

        String dbLiteral = jdbcTemplate.queryForObject(
                "SELECT CAST(triggered_at AS CHAR) FROM nudge WHERE id = ?", String.class, id);
        LocalDateTime jdbcRead = jdbcTemplate.queryForObject(
                "SELECT triggered_at FROM nudge WHERE id = ?", LocalDateTime.class, id);

        entityManager.flush();
        entityManager.clear();
        LocalDateTime jpaReadBack = nudgeRepository.findById(id).map(Nudge::getTriggeredAt).orElseThrow();

        System.out.println("RED-T2| triggered_at (JPA written)   = " + written);
        System.out.println("RED-T2| triggered_at (DB literal)    = " + dbLiteral);
        System.out.println("RED-T2| triggered_at (JdbcTemplate)  = " + jdbcRead);
        System.out.println("RED-T2| triggered_at (JPA readBack)  = " + jpaReadBack);

        assertThat(jpaReadBack.toLocalDate())
                .as("当天最后半秒（今天 23:59:59.600）写入的记录读回后必须仍归属当天（今天 = %s），实际读回的是 %s（明天）",
                        today, jpaReadBack.toLocalDate())
                .isEqualTo(today);
    }

    /**
     * fix-datetime-day-rollover T4 RED → T5 GREEN：<b>生产当天窗口必须覆盖当天最后一秒内的时刻</b>。
     *
     * <p>钉的是「生产当天窗口必须覆盖当天最后一秒内的时刻」：一条 {@code 今天 23:59:59.600} 触发的提醒，
     * 用类里已有的 {@link #findWithServiceWindow}（逐字照抄生产窗口，半开区间
     * {@code [今天零点, 明天零点)}）必须查得到，且命中的就是本用例自己造的那一行。
     *
     * <p>RED 阶段（列已是 {@code DATETIME(6)}，但窗口仍是 {@code [今天 00:00:00, 今天 23:59:59]} 闭区间）
     * 本用例必然红：终点被截在整秒，带 {@code .600} 的值落在窗口外。T5 把窗口改成半开区间后转绿。
     */
    @Test
    void todayServiceWindowCatchesNudgeAtLastSecondOfDay() {
        Long goalId = newGoalId("nudge-last-second-window-goal");
        LocalDate today = LocalDate.now();
        LocalDateTime written = today.atTime(23, 59, 59, 600_000_000);

        Long id = saveNudge(goalId, written, "shown").getId();
        entityManager.flush();

        Optional<Nudge> found = findWithServiceWindow(goalId, today);

        System.out.println("RED-T4| triggered_at (JPA written)   = " + written);
        System.out.println("RED-T4| todayWindow=[today 00:00:00, tomorrow 00:00:00) hit = "
                + found.map(n -> "HIT id=" + n.getId() + " triggeredAt=" + n.getTriggeredAt()).orElse("MISS"));

        assertThat(found)
                .as("生产当天窗口必须覆盖当天最后一秒内的时刻（今天 23:59:59.600 触发的提醒必须查得到）")
                .isPresent();
        assertThat(found.get().getId()).as("命中的是本用例自己造的那一行").isEqualTo(id);
    }
}
