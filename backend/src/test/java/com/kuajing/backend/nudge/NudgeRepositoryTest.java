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
 * <p>业务口径：`findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc` 是提醒「当天去重」与
 * 「知道了」的唯一依据（`NudgeService.findTodayNudge:122-125`，窗口 =
 * {@code [今天 00:00:00, 今天 23:59:59]}）。窗口取错一行 = 当天重复推一条、用户点了「知道了」又冒出来。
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

    /** {@code NudgeService.findTodayNudge} 现在用的窗口，逐字照抄，不改良。 */
    private Optional<Nudge> findWithServiceWindow(Long goalId, LocalDate today) {
        return nudgeRepository.findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc(
                goalId, today.atStartOfDay(), today.atTime(23, 59, 59));
    }

    /**
     * T4 用例 1：同日三条 nudge（id 递增）+ 次日一条，`findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc`
     * 返回<b>同日 id 最大</b>那条，且不取到窗口外的行。
     *
     * <p>两个刻意的造数安排，让这条用例真的能区分「按 id 倒序」和「按 triggered_at 倒序」：
     * <ul>
     *   <li>同日三条的 {@code triggered_at} 顺序是 18:00 → 09:00 → 12:00，所以 <b>id 最大的那条
     *       并不是当天最晚触发的那条</b>。若排序键被换成 triggered_at，会取到 18:00 那条，用例变红。</li>
     *   <li>窗口外两侧各放一条，且它们的 id 都比同日三条大（后插入）：次日 08:00 与前一日 23:59:59。
     *       只要 {@code Between} 任一端点被放宽，返回的就不是同日那条而是窗口外那条，用例立刻变红。
     *       前一日那条刻意取 23:59:59，与窗口下界 {@code 今天 00:00:00} 只差 1 秒。</li>
     * </ul>
     */
    @Test
    void findFirstByTriggeredAtBetweenOrderByIdDesc_picksLargestIdInsideWindow() {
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
     * T4 观测用例 2（不预设结论）：写入 {@code triggered_at = 今天 23:59:59.600}，
     * 按 {@code NudgeService} 现有窗口 {@code [今天 00:00:00, 今天 23:59:59]} 查询，记录能否命中。
     *
     * <p>已知事实（本机 MySQL 8.4.9 实测，T1 探针 run3 复核）：{@code DATETIME(0)} 对小数秒是
     * <b>四舍五入不是截断</b>，{@code CAST('2026-12-10 23:59:59.600000' AS DATETIME)} =
     * {@code 2026-12-11 00:00:00}。叠加连接串 {@code serverTimezone=UTC} 的换算
     * （本地值 -8h 后入库），本用例把三个值一并记录：JPA 写入值 / 库内字面值 / JPA 读回值。
     *
     * <p><b>断言性质声明（防「偷偷固化现状」）</b>：下面对「命中与否」的断言刻画的是<b>本次实测到的
     * 行为</b>，不是规格认定的契约。若控制方另立 {@code fix-*} 变更修窗口或把列改成
     * {@code DATETIME(6)}，本断言<b>必须</b>随那次变更一起更新——它故意留在这里，
     * 就是为了让那次修改无法悄悄发生。缺陷本身按 tasks.md T4 验收回报，本变更不改窗口、不改表结构。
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
        Optional<Nudge> hitInNextDayWindow = nudgeRepository.findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc(
                goalId, today.plusDays(1).atStartOfDay(), today.plusDays(1).atTime(23, 59, 59));

        System.out.println("OBS-T4-2| triggered_at (JPA written)   = " + written);
        System.out.println("OBS-T4-2| triggered_at (DB literal)    = " + dbLiteral);
        System.out.println("OBS-T4-2| triggered_at (JdbcTemplate)  = " + jdbcRead);
        System.out.println("OBS-T4-2| triggered_at (JPA readBack)  = " + jpaReadBack);
        System.out.println("OBS-T4-2| serviceWindow=[today 00:00:00, today 23:59:59] hit = "
                + hitInTodayWindow.map(n -> "HIT id=" + n.getId() + " triggeredAt=" + n.getTriggeredAt())
                        .orElse("MISS"));
        System.out.println("OBS-T4-2| nextDayWindow hit = "
                + hitInNextDayWindow.map(n -> "HIT id=" + n.getId() + " triggeredAt=" + n.getTriggeredAt())
                        .orElse("MISS"));

        // 观测到的事实一：MySQL 把 .600 四舍五入进位，库内字面值已不是写入的那一秒
        assertThat(dbLiteral).as("DATETIME(0) 四舍五入后的库内字面值").isNotBlank();
        assertThat(jpaReadBack.toLocalDate())
                .as("实测：舍入进位后 JPA 读回的日期已跨到次日（这一条就是缺陷本体）")
                .isEqualTo(today.plusDays(1));
        // 观测到的事实二：按现有窗口查不到 → 跨零点前那 0.4 秒生成的提醒逃出「今天」，当天会重复推且关不掉
        assertThat(hitInTodayWindow)
                .as("实测：现有窗口 [今天 00:00:00, 今天 23:59:59] 查不到这条提醒")
                .isEmpty();
        assertThat(hitInNextDayWindow)
                .as("实测：它落进了次日的窗口")
                .isPresent()
                .get().extracting(Nudge::getId).isEqualTo(id);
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
}
