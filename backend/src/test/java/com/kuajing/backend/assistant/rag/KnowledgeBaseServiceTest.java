package com.kuajing.backend.assistant.rag;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import com.kuajing.backend.goal.GoalResponse;
import com.kuajing.backend.goal.GoalService;
import com.kuajing.backend.goal.GoalsResponse;
import com.kuajing.backend.rejoin.RejoinResponse;
import com.kuajing.backend.rejoin.RejoinService;
import com.kuajing.backend.review.ReviewResponse;
import com.kuajing.backend.review.ReviewService;
import com.kuajing.backend.stats.ProgressResponse;
import com.kuajing.backend.stats.ProgressService;
import com.kuajing.backend.stats.StatsResponse;
import com.kuajing.backend.stats.StatsService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/ai-planning-chat「知识库灌注与刷新」：事实文档由既有只读服务产出构造、灌注全程只读、
 * 数据指纹驱动刷新（未变不重复 add、变化才重灌）、重启从文件加载不重复 embedding。
 * 纯 Mockito 单测（同 AssistantServiceTest 先例），mock SimpleVectorStore 与 5 个只读服务，不出网、不触库。
 * 「无密钥不灌注」由 bean 门控保证（见 T8 RagConfig 与 AssistantService 降级），非本层内部状态。
 */
class KnowledgeBaseServiceTest {

    private final SimpleVectorStore vectorStore = mock(SimpleVectorStore.class);
    private final GoalService goalService = mock(GoalService.class);
    private final StatsService statsService = mock(StatsService.class);
    private final ProgressService progressService = mock(ProgressService.class);
    private final ReviewService reviewService = mock(ReviewService.class);
    private final RejoinService rejoinService = mock(RejoinService.class);

    @TempDir
    Path tempDir;

    private File vectorFile() {
        return tempDir.resolve("assistant-vector-store.json").toFile();
    }

    private KnowledgeBaseService newService() {
        return new KnowledgeBaseService(vectorStore, goalService, statsService, progressService,
                reviewService, rejoinService, vectorFile());
    }

    /** 一套可读的既有服务产出；checkedDays 作为可变项驱动指纹变化。 */
    private void givenReadOnlyData(int checkedDays) {
        GoalResponse active = new GoalResponse(1L, "每天背单词", "考研英语", "背 5 个单词", "刷牙之后",
                "active", LocalDateTime.of(2026, 11, 17, 8, 0), null);
        GoalResponse archived = new GoalResponse(2L, "旧目标", null, null, null,
                "archived", LocalDateTime.of(2026, 10, 1, 8, 0), LocalDateTime.of(2026, 11, 1, 8, 0));
        when(goalService.list()).thenReturn(new GoalsResponse(active, List.of(archived)));
        when(statsService.getStats()).thenReturn(new StatsResponse(43, checkedDays, 7, List.of()));
        when(progressService.getProgress(anyInt())).thenReturn(new ProgressResponse(
                new ProgressResponse.MonthHeatmap("2026-12", 43, checkedDays, 7, List.of()),
                List.of(new ProgressResponse.WeekPoint("2026-12-01", 50, 3, 6))));
        when(reviewService.weekly(anyInt())).thenReturn(new ReviewResponse(List.of(
                new ReviewResponse.ReviewWeekView("2026-11-30", "2026-12-06",
                        "打卡 3 / 7 天", "任务量可能偏重", "降到 15 秒的最小动作", "low_attendance"))));
        when(rejoinService.getRejoin()).thenReturn(new RejoinResponse(false, 0, "2026-12-07"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildsFactDocumentsFromReadOnlyServices() {
        givenReadOnlyData(3);

        newService().ensureFresh();

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(captor.capture());
        List<Document> documents = captor.getValue();

        // 目标（active + 1 归档）+ 近况 + 进度 + 周度小结 + 归队 = 6 篇
        assertThat(documents).hasSize(6);
        assertThat(documents).anySatisfy(doc -> {
            assertThat(doc.getText()).contains("每天背单词").contains("背 5 个单词").contains("刷牙之后");
            assertThat(doc.getMetadata()).containsEntry("type", "goal").containsEntry("goalId", 1L);
        });
        assertThat(documents).anySatisfy(doc -> assertThat(doc.getText()).contains("旧目标"));
        assertThat(documents).anySatisfy(doc -> assertThat(doc.getText()).contains("打卡 3 / 7 天"));
        assertThat(documents).anySatisfy(doc -> assertThat(doc.getMetadata()).containsEntry("type", "rejoin"));
        assertThat(documents).anySatisfy(doc -> assertThat(doc.getMetadata()).containsEntry("type", "progress"));
    }

    @Test
    void ingestIsReadOnlyAndNeverWritesGoalsOrCheckIns() {
        givenReadOnlyData(3);

        newService().ensureFresh();

        // 只读：goalService 仅被 list()，绝不触发写方法（create/archive）
        verify(goalService).list();
        verify(goalService, never()).create(any());
        verify(goalService, never()).archive(any());
        verifyNoMoreInteractions(goalService);
        // KB 不持有任何 CheckIn 仓储/服务协作者，结构上无法写 check_in（构造器无该依赖即为证）
    }

    @Test
    void sameFingerprintDoesNotReIngest() {
        givenReadOnlyData(3);
        KnowledgeBaseService service = newService();

        service.ensureFresh();
        service.ensureFresh();

        verify(vectorStore, times(1)).add(any());
    }

    @Test
    void changedFingerprintReIngests() {
        givenReadOnlyData(3);
        KnowledgeBaseService service = newService();
        service.ensureFresh();

        givenReadOnlyData(5); // 新增打卡使统计产出变化 → 指纹变化
        service.ensureFresh();

        verify(vectorStore, times(2)).add(any());
    }

    @Test
    void restartWithPersistedFingerprintLoadsInsteadOfReEmbedding() throws Exception {
        givenReadOnlyData(3);
        newService().ensureFresh();
        verify(vectorStore, times(1)).add(any());

        // 模拟重启：向量文件已落盘，全新实例复用同一份文件与指纹
        File vectorFile = vectorFile();
        Files.createFile(vectorFile.toPath());
        KnowledgeBaseService restarted = newService();
        restarted.ensureFresh();

        verify(vectorStore).load(vectorFile);
        verify(vectorStore, times(1)).add(any()); // 未重复灌注
    }

    @Test
    void corruptVectorFileDoesNotBreakStartupAndReIngests() throws Exception {
        givenReadOnlyData(3);
        File vectorFile = vectorFile();
        Files.createFile(vectorFile.toPath()); // 向量文件存在但内容损坏
        doThrow(new RuntimeException("corrupt vector json")).when(vectorStore).load(vectorFile);

        // C2：损坏的向量文件不得让构造器抛出——否则整个后端起不来，违反降级「对前端透明」
        KnowledgeBaseService service = newService();
        service.ensureFresh();

        // 按缓存无效处理：清指纹、下次重灌（而非崩启动或永久空库）
        verify(vectorStore, times(1)).add(any());
    }

    @Test
    void deletedVectorFileWithStaleFingerprintReIngests() {
        givenReadOnlyData(3);
        newService().ensureFresh(); // 真实写出指纹旁文件；save 是 mock 故向量文件未落盘
        verify(vectorStore, times(1)).add(any());

        // M1：向量文件缺失（被清理 / 上次持久化失败）但指纹旁文件残留且同指纹——指纹此时不可信
        assertThat(vectorFile().exists()).isFalse();
        assertThat(new File(vectorFile().getPath() + ".fingerprint").exists()).isTrue();
        newService().ensureFresh();

        // 必须重灌，否则向量库为空却因指纹匹配被短路 → RAG 永久静默失效
        verify(vectorStore, times(2)).add(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reviewDocumentUsesStableIdNotWeekBound() {
        givenReadOnlyData(3);
        newService().ensureFresh();

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(captor.capture());
        Document review = captor.getValue().stream()
                .filter(doc -> "review".equals(doc.getMetadata().get("type")))
                .findFirst().orElseThrow();

        // M2：id 必须与周无关（稳定），新一周小结才能覆盖旧的；
        // 若 id 绑定 weekStart，旧周文档会滞留向量库污染检索
        assertThat(review.getId()).isEqualTo("review-latest");
    }

    @Test
    void reIngestPersistsVectorFileAndFingerprint() {
        givenReadOnlyData(3);
        newService().ensureFresh();

        // M4：持久化 SHALL —— 重灌后必须 save 向量文件并写出指纹旁文件
        // （此前无断言：删掉 save/write 全套仍绿，spec「向量 SHALL 持久化」形同虚设）
        verify(vectorStore).save(vectorFile());
        assertThat(new File(vectorFile().getPath() + ".fingerprint")).exists();
    }
}
