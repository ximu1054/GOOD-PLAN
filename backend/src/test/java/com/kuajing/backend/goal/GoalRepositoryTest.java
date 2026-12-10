package com.kuajing.backend.goal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.kuajing.backend.NoVendorKeysSpringBootTest;
import com.kuajing.backend.RepoTestFixtures;

import static com.kuajing.backend.RepoTestFixtures.STATUS_ACTIVE;
import static com.kuajing.backend.RepoTestFixtures.STATUS_ARCHIVED;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 取数语义用例（add-repository-layer-tests T2）：`GoalRepository` 两个自定义查询在<b>真实 MySQL</b> 上
 * 返回的是不是业务要的那批行、那个顺序。对应 design 第 3 节表格前两行、spec Scenario 7。
 *
 * <p>业务口径：`findFirstByUserIdAndStatusOrderByCreatedAtAsc` 是全站唯一的「主目标」口径
 * （`backend.md §5` 明令不得另起第二套查询，today / stats / progress / nudge / rejoin / review /
 * assistant 七处共用）；`findByUserIdAndStatusOrderByArchivedAtDesc` 是目标页归档区顺序。
 *
 * <p>只断言「取哪条 / 什么顺序」，不重复断言 Service 层已验过的业务规则。
 *
 * <p>数据边界（design 2.4）：造数只用 {@code repo-test-user} / {@code repo-test-user-other}
 * 两个测试专属 user_id，不写死主键（id 由库自增），类级 {@code @Transactional} 跑完回滚；
 * 库里既有的 3 条 {@code dev-user} 行既不进入断言视野、也不被任何一条查询命中，用例对其内容无感知。
 *
 * <p>注解组合与 {@code CheckInRepositoryTest} / {@code NudgeRepositoryTest} 完全一致且无
 * {@code @MockitoBean}，三类共享同一个 Spring 上下文（design 2.3：新增上下文数应为 1）。
 */
@NoVendorKeysSpringBootTest
@TestPropertySource(properties = RepoTestFixtures.DDL_VALIDATE)
@Transactional
class GoalRepositoryTest {

    /** 固定的参照时刻：用例断言的是相对先后，不依赖 `now()`，可重复运行。 */
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 3, 1, 8, 0);

    private static final String USER = RepoTestFixtures.USER_ID;

    private static final String OTHER_USER = RepoTestFixtures.OTHER_USER_ID;

    @Autowired
    private GoalRepository goalRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private Goal save(String userId, String title, String status, LocalDateTime createdAt,
            LocalDateTime archivedAt) {
        return goalRepository.save(RepoTestFixtures.goal(userId, title, status, createdAt, archivedAt));
    }

    /**
     * T2 用例 1：同 user_id 下三条 active（创建时间不同）+ 一条 archived，
     * `findFirstByUserIdAndStatusOrderByCreatedAtAsc` 必须取到创建<b>最早</b>那条 active。
     *
     * <p>那条 archived 的 {@code created_at} 被刻意排在所有 active 之前：若状态过滤失效，
     * 它会被选中，用例立刻变红——一条用例同时钉住「OrderByCreatedAtAsc 取最早」与「AndStatus 不漏」。
     */
    @Test
    void findFirstByCreatedAtAsc_picksEarliestCreatedActiveAndIgnoresArchived() {
        Goal archivedEarliest = save(USER, "archived-earliest", STATUS_ARCHIVED, BASE.minusDays(10),
                BASE.minusDays(9));
        Goal activeLatest = save(USER, "active-latest", STATUS_ACTIVE, BASE.plusDays(3), null);
        Goal activeEarliest = save(USER, "active-earliest", STATUS_ACTIVE, BASE, null);
        Goal activeMiddle = save(USER, "active-middle", STATUS_ACTIVE, BASE.plusDays(1), null);

        Optional<Goal> found = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER, STATUS_ACTIVE);

        assertThat(found).as("主目标口径必须能取到一条").isPresent();
        assertThat(found.get().getId()).as("取创建最早那条 active").isEqualTo(activeEarliest.getId());
        assertThat(found.get().getTitle()).isEqualTo("active-earliest");
        assertThat(found.get().getCreatedAt()).isEqualTo(BASE);
        assertThat(found.get().getStatus()).as("AndStatus 过滤生效").isEqualTo(STATUS_ACTIVE);
        assertThat(found.get().getId())
                .as("不是最晚创建那条、不是中间那条、更不是创建时间全局最早但已归档那条")
                .isNotIn(activeLatest.getId(), activeMiddle.getId(), archivedEarliest.getId());
    }

    /**
     * T2 用例 2：另一 user_id 有一条创建更早的 active，断言不串味。
     *
     * <p>造数用 {@code repo-test-user-other}（同样只属于测试、同样回滚），不依赖也不触碰库里既有的
     * {@code dev-user} 行——那条 active 的「每天喝一口水」创建时间比本用例任何一行都早，
     * 若查询漏了 userId 条件就会被它顶掉，用例自然变红。
     */
    @Test
    void findFirstByCreatedAtAsc_doesNotLeakAcrossUserIds() {
        Goal otherUserEarlier = save(OTHER_USER, "other-user-earlier", STATUS_ACTIVE, BASE.minusDays(30), null);
        Goal mine = save(USER, "mine", STATUS_ACTIVE, BASE, null);
        save(OTHER_USER, "other-user-archived", STATUS_ARCHIVED, BASE.minusDays(40), BASE.minusDays(35));

        Optional<Goal> found = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER, STATUS_ACTIVE);

        assertThat(found).isPresent();
        assertThat(found.get().getId()).as("只看到自己的行").isEqualTo(mine.getId());
        assertThat(found.get().getUserId()).as("userId 条件生效").isEqualTo(USER);
        assertThat(found.get().getId()).isNotEqualTo(otherUserEarlier.getId());

        // 反向同样验一次：另一个 user_id 的查询也只看到它自己的行
        Optional<Goal> other = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(OTHER_USER, STATUS_ACTIVE);
        assertThat(other).isPresent();
        assertThat(other.get().getId()).isEqualTo(otherUserEarlier.getId());
    }

    /**
     * T2 用例 3：两条 archived（archived_at 不同）+ 一条 active，
     * `findByUserIdAndStatusOrderByArchivedAtDesc` 按 archived_at <b>倒序</b>返回两条且不含 active。
     *
     * <p>那条 active 的 {@code created_at} 晚于两条 archived 的 {@code archived_at}：若状态过滤失效
     * 且排序被误当成 created_at，它会挤进结果，hasSize(2) 与 containsOnly(archived) 同时变红。
     */
    @Test
    void findByArchivedAtDesc_returnsArchivedOnlyInDescendingOrder() {
        Goal archivedEarlier = save(USER, "archived-earlier", STATUS_ARCHIVED, BASE.minusDays(20),
                BASE.minusDays(5));
        Goal archivedLater = save(USER, "archived-later", STATUS_ARCHIVED, BASE.minusDays(10),
                BASE.minusDays(1));
        Goal active = save(USER, "active-now", STATUS_ACTIVE, BASE, null);

        List<Goal> found = goalRepository.findByUserIdAndStatusOrderByArchivedAtDesc(USER, STATUS_ARCHIVED);

        assertThat(found).as("归档区只返回归档行").hasSize(2);
        assertThat(found).extracting(Goal::getTitle)
                .as("按 archived_at 倒序（晚归档的在前）")
                .containsExactly("archived-later", "archived-earlier");
        assertThat(found).extracting(Goal::getId).containsExactly(archivedLater.getId(), archivedEarlier.getId());
        assertThat(found).extracting(Goal::getArchivedAt)
                .containsExactly(BASE.minusDays(1), BASE.minusDays(5));
        assertThat(found).extracting(Goal::getStatus).containsOnly(STATUS_ARCHIVED);
        assertThat(found).extracting(Goal::getId).as("active 行不混进归档列表").doesNotContain(active.getId());
    }

    /**
     * fix-datetime-day-rollover T6：{@code created_at} 带亚秒的写入往返，日期归属不变。
     *
     * <p>对应缺陷「目标起始日后移一天」：{@code created_at} 落在当天最后一秒内
     * （{@code 今天 23:59:59.600}）时，列精度不足会把小数秒四舍五入进位到次日零点，读回日期变成明天，
     * 而 {@code created_at} 的日期是应打卡区间与完成率分母的起点。四个时间列改 {@code DATETIME(6)}
     * 后不再进位，本用例即回归护栏。
     *
     * <p>读回必须先 {@code flush()} + {@code clear()}，否则会命中一级缓存拿到与写入值连纳秒都相同的假读数
     * （{@code database.md §7}）。
     */
    @Test
    void createdAtAtLastHalfSecondOfDay_readBackStaysOnSameDay() {
        LocalDate today = LocalDate.now();
        LocalDateTime written = today.atTime(23, 59, 59, 600_000_000);

        Long id = save(USER, "last-half-second-goal", STATUS_ACTIVE, written, null).getId();

        entityManager.flush();
        entityManager.clear();
        LocalDateTime readBack = goalRepository.findById(id).orElseThrow().getCreatedAt();

        System.out.println("OBS-T6-goal| created_at (JPA written)  = " + written);
        System.out.println("OBS-T6-goal| created_at (JPA readBack) = " + readBack);

        assertThat(readBack.toLocalDate())
                .as("当天最后半秒（今天 23:59:59.600）创建的目标读回后起始日仍是当天（今天 = %s），实际读回的是 %s",
                        today, readBack.toLocalDate())
                .isEqualTo(today);
    }
}
