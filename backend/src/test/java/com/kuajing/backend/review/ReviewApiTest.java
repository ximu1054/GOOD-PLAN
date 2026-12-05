package com.kuajing.backend.review;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/weekly-review：GET /api/home/review 的端点契约（随机端口真实请求，同 ApiDocsTest 先例）。
 * 仓储层用 mock 保证响应内容可控；真实库只经 sql 初始化，用例前后比对行数证明零写入。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewApiTest {

    private static final Long GOAL_ID = 1L;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private GoalRepository goalRepository;

    @MockitoBean
    private CheckInRepository checkInRepository;

    private final ObjectMapper mapper = new ObjectMapper();

    private void givenGoalCreatedOn(LocalDate createdAt) {
        Goal goal = new Goal();
        goal.setId(GOAL_ID);
        goal.setUserId("dev-user");
        goal.setTitle("每天背单词");
        goal.setStatus("active");
        goal.setCreatedAt(createdAt.atTime(8, 0));
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    private void givenDoneRecordsOn(LocalDate... dates) {
        List<CheckIn> records = new ArrayList<>();
        for (LocalDate date : dates) {
            CheckIn record = new CheckIn();
            record.setGoalId(GOAL_ID);
            record.setActualDate(date);
            record.setStatus("done");
            record.setIsDowngraded(false);
            record.setRecordedAt(date.atTime(8, 30));
            records.add(record);
        }
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                eq(GOAL_ID), any(LocalDate.class), any(LocalDate.class), eq("done")))
                .thenAnswer(invocation -> {
                    LocalDate start = invocation.getArgument(1);
                    LocalDate end = invocation.getArgument(2);
                    return records.stream()
                            .filter(record -> !record.getActualDate().isBefore(start)
                                    && !record.getActualDate().isAfter(end))
                            .toList();
                });
    }

    /** 以真实"今天"推导最近一个完整周，验证端点走的是 LocalDate.now() 口径。 */
    private LocalDate lastCompletedWeekStart() {
        LocalDate today = LocalDate.now();
        return today.minusDays(today.getDayOfWeek().getValue() - 1L).minusWeeks(1);
    }

    @Test
    void returnsCompletedWeekWithAllContractFields() throws Exception {
        givenGoalCreatedOn(LocalDate.of(2026, 1, 5));
        LocalDate weekStart = lastCompletedWeekStart();
        givenDoneRecordsOn(weekStart, weekStart.plusDays(1), weekStart.plusDays(2));

        ResponseEntity<String> res = rest.getForEntity("/api/home/review?weeks=2", String.class);

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode weeks = mapper.readTree(res.getBody()).path("weeks");
        assertThat(weeks.isArray()).isTrue();
        assertThat(weeks).hasSize(2);
        JsonNode latest = weeks.get(0);
        assertThat(latest.path("weekStart").asText()).isEqualTo(weekStart.toString());
        assertThat(latest.path("weekEnd").asText()).isEqualTo(weekStart.plusDays(6).toString());
        for (String field : List.of("weekStart", "weekEnd", "whatHappened", "possibleWhy", "tryNext", "ruleHit")) {
            assertThat(latest.path(field).isTextual()).as(field).isTrue();
            assertThat(latest.path(field).asText()).as(field).isNotBlank();
        }
        assertThat(latest.path("whatHappened").asText()).isEqualTo("打卡 3 / 7 天");
        assertThat(latest.path("ruleHit").asText()).isEqualTo("low_attendance");
        // 倒序：更早一周排在后面
        assertThat(weeks.get(1).path("weekStart").asText()).isEqualTo(weekStart.minusWeeks(1).toString());
    }

    @Test
    void responseCarriesOnlyContractFieldsWithoutNumericLeak() throws Exception {
        // 守卫基线 1.10 + design 2.1：漏卡 / 降级 / 补签 / 完成率只能作后端内部判定量，
        // 不得作为独立数字字段进入契约，否则前端可能直接拿来展示（违反「不派生任何统计」禁令）。
        givenGoalCreatedOn(LocalDate.of(2026, 1, 5));
        LocalDate weekStart = lastCompletedWeekStart();
        givenDoneRecordsOn(weekStart, weekStart.plusDays(1));

        ResponseEntity<String> res = rest.getForEntity("/api/home/review?weeks=1", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode week = mapper.readTree(res.getBody()).path("weeks").get(0);

        List<String> fieldNames = new ArrayList<>();
        week.fieldNames().forEachRemaining(fieldNames::add);
        assertThat(fieldNames).containsExactlyInAnyOrderElementsOf(
                List.of("weekStart", "weekEnd", "whatHappened", "possibleWhy", "tryNext", "ruleHit"));
        for (String leak : List.of("missedDays", "checkedDays", "downgradedDays", "backfilledDays", "ratePercent")) {
            assertThat(week.has(leak)).as(leak).isFalse();
        }
    }

    @Test
    void returnsEmptyArrayWhenNoActiveGoal() throws Exception {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.empty());

        ResponseEntity<String> res = rest.getForEntity("/api/home/review", String.class);

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode weeks = mapper.readTree(res.getBody()).path("weeks");
        assertThat(weeks.isArray()).isTrue();
        assertThat(weeks).isEmpty();
    }

    @Test
    void missingOrOutOfRangeWeeksFallBackToEightCards() throws Exception {
        givenGoalCreatedOn(LocalDate.of(2025, 1, 6));
        givenDoneRecordsOn();

        assertThat(cardCount("/api/home/review")).isEqualTo(8);
        assertThat(cardCount("/api/home/review?weeks=0")).isEqualTo(8);
        assertThat(cardCount("/api/home/review?weeks=-3")).isEqualTo(8);
        assertThat(cardCount("/api/home/review?weeks=99")).isEqualTo(8);
        assertThat(cardCount("/api/home/review?weeks=2")).isEqualTo(2);
    }

    @Test
    void reviewReadsWithoutWritingAnyRow() throws Exception {
        givenGoalCreatedOn(LocalDate.of(2025, 1, 6));
        givenDoneRecordsOn(lastCompletedWeekStart());
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        rest.getForEntity("/api/home/review", String.class);

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
        verify(goalRepository, never()).save(any(Goal.class));
        verify(goalRepository, never()).delete(any(Goal.class));
        verify(checkInRepository, never()).save(any(CheckIn.class));
        verify(checkInRepository, never()).delete(any(CheckIn.class));
    }

    @Test
    void unexpectedFailureDoesNotLeakInternals() {
        givenGoalCreatedOn(LocalDate.of(2026, 1, 5));
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                any(), any(), any(), eq("done")))
                .thenThrow(new IllegalStateException("内部查询失败 detail=Duplication on check_in"));

        ResponseEntity<String> res = rest.getForEntity("/api/home/review?weeks=1", String.class);

        assertThat(res.getStatusCode().value()).isEqualTo(500);
        assertThat(res.getBody())
                .doesNotContain("java.lang.IllegalStateException")
                .doesNotContain("at com.kuajing")
                .doesNotContain("ReviewService")
                .doesNotContain("Duplication on check_in");
    }

    private int cardCount(String uri) throws Exception {
        ResponseEntity<String> res = rest.getForEntity(uri, String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode weeks = mapper.readTree(res.getBody()).path("weeks");
        return weeks.size();
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }
}
