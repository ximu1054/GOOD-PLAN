package com.kuajing.backend.assistant.rag;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

/**
 * 知识库灌注，对应 specs/ai-planning-chat「知识库灌注与刷新」。
 * 语料＝既有只读服务（目标 / 统计 / 进度 / 周度小结 / 归队）的产出，格式化成少量「事实文档」向量化存入 SimpleVectorStore。
 * 全程只读业务表，只写 ./data 下的向量文件与指纹旁文件；刷新由数据指纹驱动，未变则不重复 add/embedding。
 * 事实文档为内部语料、不直接对用户展示，故措辞不受 1.10 禁词约束（约束只作用于模型对外输出，见 ForbiddenOutputGuard）。
 * 依赖 SimpleVectorStore 具体类以调用 save/load 做文件持久化；add/similaritySearch 仍是 VectorStore 接口方法，换独立向量库时只改本类的持久化胶水（见 ADR-0004）。
 */
public class KnowledgeBaseService {

    /** 进度与周度小结的取数窗口（周），与服务默认口径一致。 */
    private static final int LOOKBACK_WEEKS = 8;

    private final SimpleVectorStore vectorStore;
    private final GoalService goalService;
    private final StatsService statsService;
    private final ProgressService progressService;
    private final ReviewService reviewService;
    private final RejoinService rejoinService;
    private final File vectorFile;
    private final File fingerprintFile;

    /** 上次灌注时的数据指纹；构造时从旁文件恢复，用于「重启不重复 embedding」。 */
    private String lastFingerprint;

    public KnowledgeBaseService(SimpleVectorStore vectorStore, GoalService goalService,
            StatsService statsService, ProgressService progressService, ReviewService reviewService,
            RejoinService rejoinService, File vectorFile) {
        this.vectorStore = vectorStore;
        this.goalService = goalService;
        this.statsService = statsService;
        this.progressService = progressService;
        this.reviewService = reviewService;
        this.rejoinService = rejoinService;
        this.vectorFile = vectorFile;
        this.fingerprintFile = new File(vectorFile.getPath() + ".fingerprint");
        loadPersisted();
    }

    /**
     * 重启时从文件恢复向量与指纹：向量文件在则 load，指纹旁文件在则读回，避免重复 embedding。
     * 缓存不可信时（向量文件缺失、或 load/read 抛异常）一律把 lastFingerprint 置空，
     * 强制下次 ensureFresh 重灌——启动绝不因缓存问题崩溃（降级对前端透明），也不会因陈旧指纹静默跳过灌注。
     */
    private void loadPersisted() {
        if (!vectorFile.exists()) {
            // M1：向量文件不在（首次启动 / 被清理 / 上次持久化失败），指纹旁文件即使残留也不可信
            lastFingerprint = null;
            return;
        }
        try {
            vectorStore.load(vectorFile);
            if (fingerprintFile.exists()) {
                lastFingerprint = read(fingerprintFile);
            }
        } catch (RuntimeException e) {
            // C2：向量/指纹文件损坏——按缓存无效处理，不阻断后端启动；下次 ensureFresh 重灌并覆盖损坏文件
            lastFingerprint = null;
        }
    }

    /** 取既有只读服务产出算指纹；与上次一致则跳过，变化才重建事实文档、add 并持久化。全程只读业务表。 */
    public void ensureFresh() {
        GoalsResponse goals = goalService.list();
        StatsResponse stats = statsService.getStats();
        ProgressResponse progress = progressService.getProgress(LOOKBACK_WEEKS);
        ReviewResponse review = reviewService.weekly(LOOKBACK_WEEKS);
        RejoinResponse rejoin = rejoinService.getRejoin();

        String fingerprint = fingerprint(goals, stats, progress, review, rejoin);
        if (fingerprint.equals(lastFingerprint)) {
            return;
        }
        vectorStore.add(buildDocuments(goals, stats, progress, review, rejoin));
        ensureParentDir();
        vectorStore.save(vectorFile);
        write(fingerprintFile, fingerprint);
        lastFingerprint = fingerprint;
    }

    /** 指纹＝五个只读服务产出的稳定串接（record.toString 含全部字段）；任一数据变化即变化，未变则稳定。 */
    private String fingerprint(GoalsResponse goals, StatsResponse stats, ProgressResponse progress,
            ReviewResponse review, RejoinResponse rejoin) {
        return String.join("|", String.valueOf(goals), String.valueOf(stats),
                String.valueOf(progress), String.valueOf(review), String.valueOf(rejoin));
    }

    private List<Document> buildDocuments(GoalsResponse goals, StatsResponse stats,
            ProgressResponse progress, ReviewResponse review, RejoinResponse rejoin) {
        List<Document> documents = new ArrayList<>();
        if (goals.activeGoal() != null) {
            documents.add(goalDocument(goals.activeGoal()));
        }
        for (GoalResponse archived : goals.archivedGoals()) {
            documents.add(goalDocument(archived));
        }
        documents.add(new Document("stats",
                "当月打卡 " + stats.checkedDays() + " / " + stats.dueDays() + " 天，完成率 "
                        + stats.ratePercent() + "%。",
                Map.of("type", "stats")));
        documents.add(progressDocument(progress));
        if (!review.weeks().isEmpty()) {
            ReviewResponse.ReviewWeekView week = review.weeks().get(0);
            // M2：id 稳定为 review-latest，新一周小结覆盖旧的；若绑定 weekStart，旧周文档会滞留向量库污染检索
            documents.add(new Document("review-latest",
                    "周度小结（" + week.weekStart() + "~" + week.weekEnd() + "）：" + week.whatHappened()
                            + "；可能原因：" + week.possibleWhy() + "；下周试试：" + week.tryNext() + "。",
                    Map.of("type", "review")));
        }
        documents.add(new Document("rejoin",
                "归队状态：" + (rejoin.broken() ? "已断签，处于归队期" : "节奏正常")
                        + "，最近打卡 " + orNone(rejoin.lastCheckInDate()) + "。",
                Map.of("type", "rejoin")));
        return documents;
    }

    private Document goalDocument(GoalResponse goal) {
        String text = "目标『" + goal.title() + "』，状态 " + goal.status()
                + "，最小动作『" + orNone(goal.miniAction()) + "』，锚点『" + orNone(goal.anchor())
                + "』，创建于 " + goal.createdAt()
                + (goal.archivedAt() != null ? "，归档于 " + goal.archivedAt() : "") + "。";
        return new Document("goal-" + goal.id(), text, Map.of("type", "goal", "goalId", goal.id()));
    }

    private Document progressDocument(ProgressResponse progress) {
        StringBuilder trend = new StringBuilder();
        for (ProgressResponse.WeekPoint point : progress.trend()) {
            if (trend.length() > 0) {
                trend.append("；");
            }
            trend.append(point.weekStart()).append(" 周完成率 ").append(point.ratePercent()).append("%");
        }
        return new Document("progress",
                "本月完成率 " + progress.month().ratePercent() + "%。近期周趋势：" + trend + "。",
                Map.of("type", "progress"));
    }

    private String orNone(String value) {
        return value == null ? "未填" : value;
    }

    private void ensureParentDir() {
        File parent = vectorFile.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
    }

    private String read(File file) {
        try {
            return Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void write(File file, String content) {
        try {
            Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
