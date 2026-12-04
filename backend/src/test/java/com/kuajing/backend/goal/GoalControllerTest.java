package com.kuajing.backend.goal;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/homepage-goals-tab：四个端点的 HTTP 契约与状态码。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(GoalController.class)
class GoalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GoalService goalService;

    private GoalResponse goal(long id, String title, String status, LocalDateTime archivedAt) {
        return new GoalResponse(
                id,
                title,
                "每天背单词",
                "背 5 个单词",
                "吃完早饭",
                status,
                LocalDateTime.of(2026, 12, 1, 8, 0),
                archivedAt);
    }

    @Test
    void getGoalsReturnsActiveAndArchivedContracts() throws Exception {
        GoalResponse active = goal(1L, "每天背单词", "active", null);
        GoalResponse archived = goal(2L, "每天读 20 页", "archived",
                LocalDateTime.of(2026, 12, 3, 9, 0));
        when(goalService.list()).thenReturn(new GoalsResponse(active, List.of(archived)));

        mockMvc.perform(get("/api/home/goals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeGoal.id").value(1))
                .andExpect(jsonPath("$.activeGoal.title").value("每天背单词"))
                .andExpect(jsonPath("$.activeGoal.description").value("每天背单词"))
                .andExpect(jsonPath("$.activeGoal.miniAction").value("背 5 个单词"))
                .andExpect(jsonPath("$.activeGoal.anchor").value("吃完早饭"))
                .andExpect(jsonPath("$.activeGoal.status").value("active"))
                .andExpect(jsonPath("$.activeGoal.createdAt").value("2026-12-01T08:00:00"))
                .andExpect(jsonPath("$.activeGoal.archivedAt").doesNotExist())
                .andExpect(jsonPath("$.archivedGoals[0].id").value(2))
                .andExpect(jsonPath("$.archivedGoals[0].status").value("archived"))
                .andExpect(jsonPath("$.archivedGoals[0].archivedAt").value("2026-12-03T09:00:00"));
    }

    @Test
    void getGoalsReturnsNullActiveGoalWhenNoneExists() throws Exception {
        when(goalService.list()).thenReturn(new GoalsResponse(null, List.of()));

        mockMvc.perform(get("/api/home/goals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeGoal").isEmpty())
                .andExpect(jsonPath("$.archivedGoals").isEmpty());
    }

    @Test
    void postGoalReturnsCreatedContract() throws Exception {
        when(goalService.create(any(GoalCreateRequest.class)))
                .thenReturn(goal(7L, "每天背单词", "active", null));

        mockMvc.perform(post("/api/home/goals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"每天背单词\",\"description\":null,"
                                + "\"miniAction\":\"背 5 个\",\"anchor\":\"吃完早饭\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.archivedAt").doesNotExist());
    }

    @Test
    void postGoalReturnsBadRequestForInvalidPayload() throws Exception {
        when(goalService.create(any(GoalCreateRequest.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标名不能为空"));

        mockMvc.perform(post("/api/home/goals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"description\":null,"
                                + "\"miniAction\":null,\"anchor\":null}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void postGoalReturnsConflictWhenActiveGoalExists() throws Exception {
        when(goalService.create(any(GoalCreateRequest.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "已有进行中目标"));

        mockMvc.perform(post("/api/home/goals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"每天读 20 页\",\"description\":null,"
                                + "\"miniAction\":\"读 1 页\",\"anchor\":null}"))
                .andExpect(status().isConflict());
    }

    @Test
    void archiveGoalReturnsArchivedContract() throws Exception {
        when(goalService.archive(1L))
                .thenReturn(goal(1L, "每天背单词", "archived",
                        LocalDateTime.of(2026, 12, 4, 10, 0)));

        mockMvc.perform(put("/api/home/goals/1/archive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("archived"))
                .andExpect(jsonPath("$.archivedAt").value("2026-12-04T10:00:00"));
    }

    @Test
    void archiveGoalReturnsConflictWhenNotActive() throws Exception {
        when(goalService.archive(1L))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "目标不存在或已归档"));

        mockMvc.perform(put("/api/home/goals/1/archive"))
                .andExpect(status().isConflict());
    }

    @Test
    void checkupReturnsWarningsContract() throws Exception {
        when(goalService.checkup(any(GoalCreateRequest.class))).thenReturn(
                new GoalCheckupResponse(List.of(
                        new GoalCheckupResponse.GoalWarning(
                                "volume_too_large",
                                "目标量偏大（100个），更难持续",
                                "建议先降到约 20个（原目标的 1/5），或只保留 15 秒能干完的版本"))));

        mockMvc.perform(post("/api/home/goals/checkup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"每天背 100 个单词\",\"description\":null,"
                                + "\"miniAction\":null,\"anchor\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0].code").value("volume_too_large"))
                .andExpect(jsonPath("$.warnings[0].message").value("目标量偏大（100个），更难持续"))
                .andExpect(jsonPath("$.warnings[0].suggestion").value(
                        "建议先降到约 20个（原目标的 1/5），或只保留 15 秒能干完的版本"));
    }
}
