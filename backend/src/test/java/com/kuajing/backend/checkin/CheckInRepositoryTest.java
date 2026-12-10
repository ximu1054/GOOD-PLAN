package com.kuajing.backend.checkin;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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

import static com.kuajing.backend.RepoTestFixtures.CHECK_IN_DONE;
import static com.kuajing.backend.RepoTestFixtures.CHECK_IN_SKIPPED;
import static com.kuajing.backend.RepoTestFixtures.STATUS_ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 取数语义用例（add-repository-layer-tests T3）：`CheckInRepository` 四个自定义查询在<b>真实 MySQL</b>
 * 上返回的是不是业务要的那批行、那个顺序。对应 design 第 3 节表格第 3–6 行、spec Scenario 7。
 *
 * <p>业务口径：`findByGoalIdAndActualDateBetweenAndStatus` 是完成率分母、热力图、趋势、提醒判定的
 * 唯一取数入口（`Between` 含不含端点直接让完成率分母差一天）；`findByGoalIdAndActualDateAndStatus`
 * 决定今日面板是否已打卡；`findFirstByGoalIdAndStatusOrderByActualDateDesc` 是断签天数的起点
 * （`homepage-rejoin-banner` 的「已断签 N 天」，基线 1.10 唯一例外条款）；
 * `findByGoalIdAndActualDate` 决定打卡是覆盖还是新增（`CheckInService.checkIn:34`）。
 *
 * <p>数据边界（design 2.4）：造数只用 {@code repo-test-user}，goalId 一律取自己插入拿到的自增 id，
 * 不写死主键、不断言全表行数、类级 {@code @Transactional} 跑完回滚。库里既有的 3 条 {@code dev-user}
 * 目标行不进入任何断言。
 *
 * <p>注解组合与 {@code GoalRepositoryTest} / {@code NudgeRepositoryTest} 完全一致且无
 * {@code @MockitoBean}，三类共享同一个 Spring 上下文。
 */
@NoVendorKeysSpringBootTest
@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
@Transactional
class CheckInRepositoryTest {

    /** 固定参照日：断言的是相对日期关系，不依赖 `now()`（用例 5 除外，它必须用真实的「今天」）。 */
    private static final LocalDate BASE_DATE = LocalDate.of(2026, 3, 10);

    private static final String USER = RepoTestFixtures.USER_ID;

    @Autowired
    private CheckInRepository checkInRepository;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    /** 造一个测试专属目标，返回库分配的自增 id；绝不复用库里既有的 goal id。 */
    private Long newGoalId(String title) {
        return goalRepository
                .save(RepoTestFixtures.goal(USER, title, STATUS_ACTIVE, BASE_DATE.minusDays(30).atTime(8, 0), null))
                .getId();
    }

    private CheckIn saveCheckIn(Long goalId, LocalDate actualDate, String status) {
        return saveCheckIn(goalId, actualDate, status, actualDate.atTime(9, 0));
    }

    private CheckIn saveCheckIn(Long goalId, LocalDate actualDate, String status, LocalDateTime recordedAt) {
        CheckIn record = new CheckIn();
        record.setGoalId(goalId);
        record.setActualDate(actualDate);
        record.setRecordedAt(recordedAt);
        record.setIsDowngraded(false);
        record.setStatus(status);
        return checkInRepository.save(record);
    }

    /**
     * T3 用例 1：三天各一条 done + 一天 skipped，`findByGoalIdAndActualDateBetweenAndStatus`
     * 的结果<b>含起点日也含终点日</b>、且不含 skipped。
     *
     * <p>造数：起点日 done、次日 skipped、第三日 done、终点日 done（四行四个不同日期）。
     * skipped 落在窗口<b>内部</b>，所以「不含 skipped」这条断言真的在过滤，而不是因为窗口外恰好没有。
     *
     * <p>结果集用 {@code containsExactlyInAnyOrder}：方法名里没有 {@code OrderBy}，
     * 返回顺序不由契约保证，钉死顺序会造成假红。
     */
    @Test
    void betweenAndStatus_includesBothEndpointsAndExcludesSkipped() {
        Long goalId = newGoalId("between-goal");
        saveCheckIn(goalId, BASE_DATE, CHECK_IN_DONE);
        saveCheckIn(goalId, BASE_DATE.plusDays(1), CHECK_IN_SKIPPED);
        saveCheckIn(goalId, BASE_DATE.plusDays(2), CHECK_IN_DONE);
        saveCheckIn(goalId, BASE_DATE.plusDays(3), CHECK_IN_DONE);

        List<CheckIn> found = checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalId, BASE_DATE, BASE_DATE.plusDays(3), CHECK_IN_DONE);

        assertThat(found).extracting(CheckIn::getActualDate)
                .as("含起点日 %s 也含终点日 %s，且不含 skipped 那天", BASE_DATE, BASE_DATE.plusDays(3))
                .containsExactlyInAnyOrder(BASE_DATE, BASE_DATE.plusDays(2), BASE_DATE.plusDays(3));
        assertThat(found).extracting(CheckIn::getStatus).containsOnly(CHECK_IN_DONE);

        // 端点最直接的证据：起点日单独成窗、终点日单独成窗，各自都必须命中那一行
        assertThat(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalId, BASE_DATE, BASE_DATE, CHECK_IN_DONE))
                .as("BETWEEN 含起点：[起点, 起点] 也返回该行").hasSize(1);
        assertThat(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalId, BASE_DATE.plusDays(3), BASE_DATE.plusDays(3), CHECK_IN_DONE))
                .as("BETWEEN 含终点：[终点, 终点] 也返回该行").hasSize(1);
        assertThat(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalId, BASE_DATE.plusDays(1), BASE_DATE.plusDays(1), CHECK_IN_DONE))
                .as("skipped 那天即使单独成窗也不返回").isEmpty();
    }

    /**
     * T3 用例 2：两个目标同一天各一条，断言按 goalId 隔离。
     *
     * <p>窗口刻意放宽到前后各 5 天：若 goalId 条件失效，B 目标的两行会灌进 A 的结果，hasSize(1) 变红。
     */
    @Test
    void queriesAreIsolatedByGoalId() {
        Long goalA = newGoalId("isolation-goal-a");
        Long goalB = newGoalId("isolation-goal-b");
        CheckIn onlyRowOfA = saveCheckIn(goalA, BASE_DATE, CHECK_IN_DONE);
        saveCheckIn(goalB, BASE_DATE, CHECK_IN_DONE);
        saveCheckIn(goalB, BASE_DATE.plusDays(1), CHECK_IN_DONE);

        LocalDate from = BASE_DATE.minusDays(5);
        LocalDate to = BASE_DATE.plusDays(5);

        List<CheckIn> ofA = checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalA, from, to, CHECK_IN_DONE);
        assertThat(ofA).as("A 目标只看到自己那一行").hasSize(1);
        assertThat(ofA.get(0).getId()).isEqualTo(onlyRowOfA.getId());
        assertThat(ofA).extracting(CheckIn::getGoalId).containsOnly(goalA);

        assertThat(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(goalB, from, to, CHECK_IN_DONE))
                .as("B 目标看到自己两行").hasSize(2)
                .extracting(CheckIn::getGoalId).containsOnly(goalB);

        // 单日等值查询同样按 goalId 隔离：A 在 B 有记录的那天查不到
        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalA, BASE_DATE, CHECK_IN_DONE)).isPresent();
        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalA, BASE_DATE.plusDays(1), CHECK_IN_DONE))
                .as("那天只有 B 有记录").isEmpty();
        assertThat(checkInRepository.findFirstByGoalIdAndStatusOrderByActualDateDesc(goalA, CHECK_IN_DONE))
                .map(CheckIn::getActualDate).contains(BASE_DATE);
        assertThat(checkInRepository.findFirstByGoalIdAndStatusOrderByActualDateDesc(goalB, CHECK_IN_DONE))
                .map(CheckIn::getActualDate).contains(BASE_DATE.plusDays(1));
    }

    /**
     * T3 用例 3：`findByGoalIdAndActualDateAndStatus` 只认指定日期的指定状态，相邻日不误命中。
     *
     * <p>前一天与后一天都刻意放了行：后一天是 skipped（同日期不同状态不得命中），
     * 前一天是 done（不同日期同状态也不得被「今天」那次查询命中）。
     */
    @Test
    void findByDateAndStatus_matchesOnlyThatDateAndThatStatus() {
        Long goalId = newGoalId("date-status-goal");
        CheckIn previousDay = saveCheckIn(goalId, BASE_DATE.minusDays(1), CHECK_IN_DONE);
        CheckIn target = saveCheckIn(goalId, BASE_DATE, CHECK_IN_DONE);
        saveCheckIn(goalId, BASE_DATE.plusDays(1), CHECK_IN_SKIPPED);

        Optional<CheckIn> found = checkInRepository.findByGoalIdAndActualDateAndStatus(
                goalId, BASE_DATE, CHECK_IN_DONE);
        assertThat(found).as("指定日期的指定状态能取到").isPresent();
        assertThat(found.get().getId()).isEqualTo(target.getId());
        assertThat(found.get().getActualDate()).isEqualTo(BASE_DATE);

        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalId, BASE_DATE.plusDays(1), CHECK_IN_DONE))
                .as("那天只有 skipped，按 done 查必须为空").isEmpty();
        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalId, BASE_DATE, CHECK_IN_SKIPPED))
                .as("那天只有 done，按 skipped 查必须为空").isEmpty();
        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalId, BASE_DATE.plusDays(2), CHECK_IN_DONE))
                .as("没有任何行的日期必须为空").isEmpty();
        assertThat(checkInRepository.findByGoalIdAndActualDateAndStatus(goalId, BASE_DATE.minusDays(1), CHECK_IN_DONE))
                .as("相邻日各归各，不被今天那次查询吞掉").isPresent()
                .get().extracting(CheckIn::getId).isEqualTo(previousDay.getId());
    }

    /**
     * T3 用例 4：`findFirstByGoalIdAndStatusOrderByActualDateDesc` 在「id 大但日期早」与
     * 「id 小但日期晚」并存时，取<b>日期最近</b>那条——把排序键钉死在 actual_date 上，不是 id。
     *
     * <p>插入顺序刻意与日期顺序相反：先插日期晚的（拿到更小的 id），再插日期早的（拿到更大的 id）。
     * 再补一条日期最晚但状态为 skipped 的行：它 id 最大、日期也最近，若状态过滤失效必被选中。
     */
    @Test
    void findFirstByActualDateDesc_sortsByActualDateNotById() {
        Long goalId = newGoalId("desc-goal");
        CheckIn lateDateSmallId = saveCheckIn(goalId, BASE_DATE.plusDays(5), CHECK_IN_DONE);
        CheckIn earlyDateBigId = saveCheckIn(goalId, BASE_DATE.plusDays(1), CHECK_IN_DONE);
        CheckIn latestButSkipped = saveCheckIn(goalId, BASE_DATE.plusDays(9), CHECK_IN_SKIPPED);

        // 前置事实：id 顺序与日期顺序确实相反，否则本用例证明不了任何事
        assertThat(earlyDateBigId.getId()).as("后插入的拿到更大的 id").isGreaterThan(lateDateSmallId.getId());
        assertThat(latestButSkipped.getId()).isGreaterThan(earlyDateBigId.getId());

        Optional<CheckIn> found = checkInRepository.findFirstByGoalIdAndStatusOrderByActualDateDesc(
                goalId, CHECK_IN_DONE);

        assertThat(found).as("断签起点必须能取到一条").isPresent();
        assertThat(found.get().getId()).as("取日期最近那条 done，不是 id 最大那条")
                .isEqualTo(lateDateSmallId.getId());
        assertThat(found.get().getActualDate()).isEqualTo(BASE_DATE.plusDays(5));
        assertThat(found.get().getStatus()).isEqualTo(CHECK_IN_DONE);
        assertThat(found.get().getId())
                .as("既不是 id 更大但日期早的那条，也不是日期最晚但 skipped 的那条")
                .isNotIn(earlyDateBigId.getId(), latestButSkipped.getId());
    }

    /**
     * T3 观测用例 5（不预设结论）：真实写入一条「今天」的打卡，读回后按基线 1.4 口径
     * （{@code recorded_at} 的日期晚于 {@code actual_date} 才算补签）判定必须为<b>非补签</b>。
     *
     * <p>为什么用固定时刻而不是 {@code LocalDateTime.now()}：要复现「本地凌晨跨 UTC 日界」这个形状，
     * 必须把 {@code recorded_at} 钉在 01:30（UTC+8 下换算成 UTC 会退到前一天 17:30），
     * {@code now()} 只在凌晨那几个小时里才可能撞上，用例就不可重复了。
     *
     * <p>三个值分别记录，不能混用（T1 探针实测：`JdbcTemplate` 走 `getObject` 拿到的是库内 UTC 字面值，
     * Hibernate 走 `getTimestamp` 拿到的是换算回本地的值，两者相差 8 小时；且 `findById` 会命中一级缓存，
     * 必须先 `em.clear()` 才是真的从库读回）：
     * <ol>
     *   <li>JPA 写入值 —— 传进 setter 的 {@code LocalDateTime}</li>
     *   <li>库内字面值 —— {@code CAST(recorded_at AS CHAR)}，即数据库里真实存的东西</li>
     *   <li>JPA 读回值 —— {@code em.flush(); em.clear();} 之后经仓储读回</li>
     * </ol>
     *
     * <p>若本用例变红（当天正常打卡被判成补签），说明 UTC 往返不对称，按 tasks.md T3 验收
     * <b>如实回报并另立变更</b>，不在本变更改判定逻辑。
     */
    @Test
    void observation5_todayCheckInAtLocalEarlyMorning_isNotJudgedAsBackfill() {
        Long goalId = newGoalId("timezone-goal");
        LocalDate today = LocalDate.now();
        LocalDateTime writtenRecordedAt = today.atTime(1, 30);

        Long id = saveCheckIn(goalId, today, CHECK_IN_DONE, writtenRecordedAt).getId();

        String dbRecordedAt = jdbcTemplate.queryForObject(
                "SELECT CAST(recorded_at AS CHAR) FROM check_in WHERE id = ?", String.class, id);
        String dbActualDate = jdbcTemplate.queryForObject(
                "SELECT CAST(actual_date AS CHAR) FROM check_in WHERE id = ?", String.class, id);

        entityManager.flush();
        entityManager.clear();
        CheckIn readBack = checkInRepository.findById(id).orElseThrow();
        LocalDateTime jpaRecordedAt = readBack.getRecordedAt();

        // 基线 1.4：recorded_at 的日期晚于 actual_date 即为补签，同日打卡不算
        boolean judgedAsBackfill = jpaRecordedAt.toLocalDate().isAfter(readBack.getActualDate());

        System.out.println("OBS-T3-5| actual_date (JPA written)  = " + today);
        System.out.println("OBS-T3-5| recorded_at (JPA written)  = " + writtenRecordedAt);
        System.out.println("OBS-T3-5| actual_date (DB literal)   = " + dbActualDate);
        System.out.println("OBS-T3-5| recorded_at (DB literal)   = " + dbRecordedAt);
        System.out.println("OBS-T3-5| recorded_at (JPA readBack) = " + jpaRecordedAt);
        System.out.println("OBS-T3-5| readBack.actualDate        = " + readBack.getActualDate());
        System.out.println("OBS-T3-5| baseline-1.4 backfill      = " + judgedAsBackfill);

        assertThat(dbActualDate).as("DATE 列无时区语义，库内字面值就是传入的日期").isEqualTo(today.toString());
        assertThat(jpaRecordedAt.toLocalDate())
                .as("JPA 写读往返后 recorded_at 的日期不变（仍与 actual_date 同日）")
                .isEqualTo(today);
        assertThat(judgedAsBackfill)
                .as("基线 1.4：当天凌晨打卡不得被判成补签")
                .isFalse();
    }

    /**
     * fix-datetime-day-rollover T6：给 {@code observation5} 补上<b>舍入日界</b>这一侧。
     *
     * <p>原用例只钉了 01:30 这个<b>时区</b>日界（UTC+8 下换算成 UTC 会退到前一天）；本条钉另一半：
     * {@code recorded_at} 落在当天最后一秒内（{@code 今天 23:59:59.600}）时，列精度不足会把小数秒
     * 四舍五入进位到次日零点，读回日期变成明天，按基线 1.4（{@code recorded_at} 的日期晚于
     * {@code actual_date} 才算补签）就会把一次当天正常打卡误判成补签。四个时间列改 {@code DATETIME(6)}
     * 后不再进位，本用例即回归护栏。
     *
     * <p>造数与断言口径与 {@link #observation5_todayCheckInAtLocalEarlyMorning_isNotJudgedAsBackfill} 一致：
     * 三个读数分别记录（JPA 写入值 / 库内字面值 / {@code flush()} + {@code clear()} 后的 JPA 读回值）。
     */
    @Test
    void todayCheckInAtLastHalfSecondOfDay_isNotJudgedAsBackfill() {
        Long goalId = newGoalId("rounding-goal");
        LocalDate today = LocalDate.now();
        LocalDateTime writtenRecordedAt = today.atTime(23, 59, 59, 600_000_000);

        Long id = saveCheckIn(goalId, today, CHECK_IN_DONE, writtenRecordedAt).getId();

        String dbRecordedAt = jdbcTemplate.queryForObject(
                "SELECT CAST(recorded_at AS CHAR) FROM check_in WHERE id = ?", String.class, id);
        String dbActualDate = jdbcTemplate.queryForObject(
                "SELECT CAST(actual_date AS CHAR) FROM check_in WHERE id = ?", String.class, id);

        entityManager.flush();
        entityManager.clear();
        CheckIn readBack = checkInRepository.findById(id).orElseThrow();
        LocalDateTime jpaRecordedAt = readBack.getRecordedAt();

        // 基线 1.4：recorded_at 的日期晚于 actual_date 即为补签，同日打卡不算
        boolean judgedAsBackfill = jpaRecordedAt.toLocalDate().isAfter(readBack.getActualDate());

        System.out.println("OBS-T6-5b| actual_date (JPA written)  = " + today);
        System.out.println("OBS-T6-5b| recorded_at (JPA written)  = " + writtenRecordedAt);
        System.out.println("OBS-T6-5b| actual_date (DB literal)   = " + dbActualDate);
        System.out.println("OBS-T6-5b| recorded_at (DB literal)   = " + dbRecordedAt);
        System.out.println("OBS-T6-5b| recorded_at (JPA readBack) = " + jpaRecordedAt);
        System.out.println("OBS-T6-5b| readBack.actualDate        = " + readBack.getActualDate());
        System.out.println("OBS-T6-5b| baseline-1.4 backfill      = " + judgedAsBackfill);

        assertThat(dbActualDate).as("DATE 列无时区语义，库内字面值就是传入的日期").isEqualTo(today.toString());
        assertThat(jpaRecordedAt.toLocalDate())
                .as("当天最后一秒（今天 23:59:59.600）写入的 recorded_at 读回后仍归属当天（今天 = %s），实际读回的是 %s",
                        today, jpaRecordedAt.toLocalDate())
                .isEqualTo(today);
        assertThat(judgedAsBackfill)
                .as("基线 1.4：当天最后一秒打卡不得被判成补签")
                .isFalse();
    }

    /**
     * T3 观测用例 6（design 第 4 节第 2 条；tasks.md T3 未列，见回报的「文档不一致」条目）：
     * 同一 {@code goal_id + actual_date} 存在两行不同状态时，`CheckInService.checkIn:34` 依赖的
     * {@code findByGoalIdAndActualDate}（返回 {@code Optional}，且<b>不带状态过滤</b>）到底会怎样。
     *
     * <p>{@code schema.sql} 只有普通索引 {@code idx_check_in_goal_date}，<b>没有</b>
     * {@code (goal_id, actual_date)} 唯一约束，所以这个形状库里可以真实存在。
     *
     * <p>本用例<b>先观测不预设</b>：把实际行为（取到哪一行 / 抛什么异常）打进日志留档，
     * 只断言「这个形状确实被造出来了」这一前置事实，不把任何一种结果固化成契约。
     * 若结论是缺陷，按 design 第 9 节另立变更定夺（加唯一约束 vs 查询补状态过滤）。
     *
     * <p><b>断言性质声明（防「偷偷固化现状」）</b>：下面这些断言刻画的是<b>{@code check_in} 表没有
     * {@code (goal_id, actual_date)} 唯一约束时的现状</b>，不是规格认定的契约——尤其
     * {@code rowCount == 2} 这条前置断言，它能成立的全部前提就是库里<b>没有</b>那个唯一约束。
     *
     * <p>一旦控制方另立变更给该表加上唯一约束（缺陷 2 的候选修法之一），本用例的前置造数
     * （同 {@code goal_id} + 同 {@code actual_date} 插两行）<b>就不再合法</b>：第二次
     * {@code saveCheckIn} 会在下面那个 {@code try/catch} <b>之外</b>抛
     * {@code DataIntegrityViolationException}，用例会以 <b>error</b> 收场，而不是一次干净的断言失败。
     * 因此加约束的那次变更<b>必须</b>同步下线或改写本用例——这段声明故意留在这里，
     * 就是为了让那次修改无法悄悄发生。缺陷本身按 tasks.md T3 验收回报，本变更不改表、不改查询。
     */
    @Test
    void observation6_sameGoalAndDateTwoRows_behaviourOfFindByGoalIdAndActualDateIsRecorded() {
        Long goalId = newGoalId("duplicate-day-goal");
        CheckIn skippedRow = saveCheckIn(goalId, BASE_DATE, CHECK_IN_SKIPPED);
        CheckIn doneRow = saveCheckIn(goalId, BASE_DATE, CHECK_IN_DONE);

        entityManager.flush();
        entityManager.clear();

        // 前置事实：同 goal_id + 同 actual_date 确实存在两行（用返回 List 的查询证明，不受单行查询影响）
        List<CheckIn> bothRows = checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goalId, BASE_DATE, BASE_DATE, CHECK_IN_DONE);
        assertThat(bothRows).as("done 那一行确实落库").hasSize(1);
        Integer rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM check_in WHERE goal_id = ? AND actual_date = ?",
                Integer.class, goalId, BASE_DATE);
        assertThat(rowCount).as("同一 goal_id + actual_date 确实有两行（库无唯一约束）").isEqualTo(2);
        assertThat(doneRow.getId()).isGreaterThan(skippedRow.getId());

        String outcome;
        try {
            Optional<CheckIn> found = checkInRepository.findByGoalIdAndActualDate(goalId, BASE_DATE);
            outcome = found.map(row -> "RETURNED id=" + row.getId() + " status=" + row.getStatus())
                    .orElse("EMPTY");
        } catch (RuntimeException ex) {
            outcome = "THREW " + ex.getClass().getName() + ": " + firstLine(ex.getMessage());
        }
        System.out.println("OBS-T3-6| findByGoalIdAndActualDate with 2 rows (skipped id="
                + skippedRow.getId() + ", done id=" + doneRow.getId() + ") -> " + outcome);
        System.out.println("OBS-T3-6| CheckInService.checkIn 走的正是这个方法（不带状态过滤、期望一行）");

        assertThat(outcome).as("观测结果必须落进日志，不能是空串").isNotBlank();
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "(null message)";
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }
}
