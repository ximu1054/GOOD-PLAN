package com.kuajing.backend.goal;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-goals-tab：清单、创建、归档与体检规则。
 * 纯 Mockito 单测，不依赖数据库；归档无损与真实 SQL 语义由运行验证任务证明。
 */
class GoalServiceTest {

    private static final String USER_ID = "dev-user";

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final GoalService service = new GoalService(goalRepository);

    private Goal goal(long id, String title, String status, LocalDateTime createdAt, LocalDateTime archivedAt) {
        Goal goal = new Goal();
        goal.setId(id);
        goal.setUserId(USER_ID);
        goal.setTitle(title);
        goal.setStatus(status);
        goal.setCreatedAt(createdAt);
        goal.setArchivedAt(archivedAt);
        return goal;
    }

    private void stubActive(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private void stubArchived(List<Goal> goals) {
        when(goalRepository.findByUserIdAndStatusOrderByArchivedAtDesc(USER_ID, "archived"))
                .thenReturn(goals);
    }

    private GoalCreateRequest request(String title, String description, String miniAction, String anchor) {
        return new GoalCreateRequest(title, description, miniAction, anchor);
    }

    private void stubSaveAssignsId(long id) {
        when(goalRepository.save(any(Goal.class))).thenAnswer(invocation -> {
            Goal saved = invocation.getArgument(0);
            saved.setId(id);
            return saved;
        });
    }

    private Goal captureSaved() {
        ArgumentCaptor<Goal> captor = ArgumentCaptor.forClass(Goal.class);
        verify(goalRepository).save(captor.capture());
        return captor.getValue();
    }

    private List<GoalCheckupResponse.GoalWarning> warnings(String title, String description, String miniAction) {
        return service.checkup(request(title, description, miniAction, "吃完早饭")).warnings();
    }

    @Test
    void listReturnsActiveGoalAndArchivedGoalsInRepositoryOrder() {
        Goal active = goal(1L, "每天背单词", "active",
                LocalDateTime.of(2026, 12, 1, 8, 0), null);
        Goal newerArchived = goal(3L, "每天读 20 页", "archived",
                LocalDateTime.of(2026, 11, 1, 8, 0), LocalDateTime.of(2026, 12, 3, 9, 0));
        Goal olderArchived = goal(2L, "每天走 10 分钟", "archived",
                LocalDateTime.of(2026, 10, 1, 8, 0), LocalDateTime.of(2026, 12, 2, 9, 0));
        stubActive(active);
        stubArchived(List.of(newerArchived, olderArchived));

        GoalsResponse result = service.list();

        assertThat(result.activeGoal().id()).isEqualTo(1L);
        assertThat(result.activeGoal().title()).isEqualTo("每天背单词");
        assertThat(result.activeGoal().status()).isEqualTo("active");
        assertThat(result.activeGoal().archivedAt()).isNull();
        assertThat(result.archivedGoals()).extracting(GoalResponse::id).containsExactly(3L, 2L);
    }

    @Test
    void listReturnsNullActiveGoalWhenNoneExists() {
        stubActive(null);
        stubArchived(List.of());

        GoalsResponse result = service.list();

        assertThat(result.activeGoal()).isNull();
        assertThat(result.archivedGoals()).isEmpty();
    }

    @Test
    void createTrimsFieldsAndWritesActiveGoal() {
        stubActive(null);
        stubSaveAssignsId(7L);

        GoalResponse result = service.create(request("  每天背单词  ", "  描述  ", "  背 5 个  ", "  吃完早饭  "));

        assertThat(result.id()).isEqualTo(7L);
        assertThat(result.title()).isEqualTo("每天背单词");
        assertThat(result.description()).isEqualTo("描述");
        assertThat(result.miniAction()).isEqualTo("背 5 个");
        assertThat(result.anchor()).isEqualTo("吃完早饭");
        assertThat(result.status()).isEqualTo("active");
        assertThat(result.createdAt()).isNotNull();
        assertThat(result.archivedAt()).isNull();

        Goal saved = captureSaved();
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getStatus()).isEqualTo("active");
        assertThat(saved.getArchivedAt()).isNull();
    }

    @Test
    void createStoresBlankOptionalFieldsAsNull() {
        stubActive(null);
        stubSaveAssignsId(7L);

        service.create(request("每天背单词", "   ", null, " "));

        Goal saved = captureSaved();
        assertThat(saved.getDescription()).isNull();
        assertThat(saved.getMiniAction()).isNull();
        assertThat(saved.getAnchor()).isNull();
    }

    @Test
    void createRejectsBlankTitle() {
        assertBadRequest(() -> service.create(request("   ", null, "背 1 个", "早上")));
        verify(goalRepository, never()).save(any(Goal.class));
    }

    @Test
    void createRejectsFieldsLongerThan255AfterTrim() {
        String over = "题".repeat(256);
        assertBadRequest(() -> service.create(request(over, null, "背 1 个", "早上")));
        assertBadRequest(() -> service.create(request("每天背单词", null, over, "早上")));
        assertBadRequest(() -> service.create(request("每天背单词", null, "背 1 个", over)));
        verify(goalRepository, never()).save(any(Goal.class));
    }

    @Test
    void createAcceptsFieldsOf255AfterTrim() {
        stubActive(null);
        stubSaveAssignsId(7L);
        String max = "  " + "题".repeat(255) + "  ";

        assertThatCode(() -> service.create(request(max, null, max, max))).doesNotThrowAnyException();
        assertThat(captureSaved().getTitle()).hasSize(255);
    }

    @Test
    void createRejectsWhenActiveGoalAlreadyExists() {
        stubActive(goal(1L, "每天背单词", "active", LocalDateTime.now(), null));

        assertThatThrownBy(() -> service.create(request("每天读 20 页", null, "读 1 页", "早上")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(goalRepository, never()).save(any(Goal.class));
    }

    @Test
    void archiveMarksActiveGoalAsArchived() {
        Goal active = goal(1L, "每天背单词", "active",
                LocalDateTime.of(2026, 12, 1, 8, 0), null);
        when(goalRepository.findById(1L)).thenReturn(Optional.of(active));
        stubSaveAssignsId(1L);

        GoalResponse result = service.archive(1L);

        assertThat(result.status()).isEqualTo("archived");
        assertThat(result.archivedAt()).isNotNull();
        Goal saved = captureSaved();
        assertThat(saved.getStatus()).isEqualTo("archived");
        assertThat(saved.getArchivedAt()).isNotNull();
    }

    @Test
    void archiveMissingGoalThrowsConflict() {
        when(goalRepository.findById(99L)).thenReturn(Optional.empty());

        assertConflict(() -> service.archive(99L));
        verify(goalRepository, never()).save(any(Goal.class));
    }

    @Test
    void archiveAlreadyArchivedGoalThrowsConflict() {
        Goal archived = goal(1L, "每天背单词", "archived",
                LocalDateTime.of(2026, 12, 1, 8, 0), LocalDateTime.of(2026, 12, 3, 9, 0));
        when(goalRepository.findById(1L)).thenReturn(Optional.of(archived));

        assertConflict(() -> service.archive(1L));
        verify(goalRepository, never()).save(any(Goal.class));
    }

    @Test
    void checkupReturnsNoWarningsWhenRulesNotHit() {
        assertThat(warnings("每天背单词", null, "背 1 个")).isEmpty();
    }

    @Test
    void volume29DoesNotTrigger() {
        assertThat(warnings("每天背 29 个单词", null, "背 1 个"))
                .noneMatch(warning -> warning.code().equals("volume_too_large"));
    }

    @Test
    void volume30TriggersWithRoundedSuggestion() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("每天背 30 个单词", null, "背 1 个");

        assertThat(warnings).hasSize(1);
        GoalCheckupResponse.GoalWarning warning = warnings.get(0);
        assertThat(warning.code()).isEqualTo("volume_too_large");
        assertThat(warning.message()).isEqualTo("目标量偏大（30个），更难持续");
        assertThat(warning.suggestion())
                .isEqualTo("建议先降到约 6个（原目标的 1/5），或只保留 15 秒能干完的版本");
    }

    @Test
    void volume100Suggests20() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("每天背 100 个单词", null, "背 1 个");

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0).suggestion()).contains("约 20个");
    }

    @Test
    void minutesAreNotCountedAsVolumeUnit() {
        assertThat(warnings("每天运动 30 分钟", null, "动 1 分钟"))
                .noneMatch(warning -> warning.code().equals("volume_too_large"));
    }

    @Test
    void descriptionAlsoParticipatesInVolumeRule() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("保持运动", "每天 50 个深蹲", "蹲 1 个");

        assertThat(warnings).extracting(GoalCheckupResponse.GoalWarning::code)
                .containsExactly("volume_too_large");
        assertThat(warnings.get(0).message()).contains("50个");
    }

    @Test
    void largestNumberWinsWhenMultipleMatches() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("每天背 100 个单词，再读 40 页", null, "背 1 个");

        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0).message()).contains("100个");
        assertThat(warnings.get(0).suggestion()).contains("约 20个");
    }

    @Test
    void blankMiniActionTriggersMissingMiniAction() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("每天背单词", null, "   ");

        assertThat(warnings).hasSize(1);
        GoalCheckupResponse.GoalWarning warning = warnings.get(0);
        assertThat(warning.code()).isEqualTo("missing_mini_action");
        assertThat(warning.message()).isEqualTo("还没设置最小动作，状态不好时只能硬撑或放弃");
        assertThat(warning.suggestion()).isEqualTo("填一个 15 秒内能完成的动作，状态不好时用它降级");
    }

    @Test
    void volumeWarningComesBeforeMissingMiniAction() {
        List<GoalCheckupResponse.GoalWarning> warnings = warnings("每天背 100 个单词", null, null);

        assertThat(warnings).extracting(GoalCheckupResponse.GoalWarning::code)
                .containsExactly("volume_too_large", "missing_mini_action");
    }

    @Test
    void checkupDoesNotReadOrWriteGoals() {
        service.checkup(request("每天背 100 个单词", null, null, null));

        verifyNoInteractions(goalRepository);
    }

    private void assertBadRequest(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private void assertConflict(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
