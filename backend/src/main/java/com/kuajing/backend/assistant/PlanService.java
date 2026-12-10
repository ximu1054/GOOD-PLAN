package com.kuajing.backend.assistant;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.assistant.rag.CaseLibraryService;
import com.kuajing.backend.assistant.rag.ForbiddenOutputGuard;
import com.kuajing.backend.assistant.rag.KnowledgeBaseService;
import com.kuajing.backend.assistant.rag.PlanDraftGenerator;
import com.kuajing.backend.assistant.rag.PlanProposalGenerator;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 计划草案与提案服务（add-case-grounded-plan-flow design 第 3/4/6 节）：只读，仓储仅用于读当前 active 目标（willArchive）。
 * 降级矩阵：草案列——无密钥 / 模型或检索异常 / 护栏拦截 / 案例检索空 → 内置简版计划；
 * 提案列——同情形 / JSON 解析或校验失败 → 确定性映射（title=goalText、description=planText、miniAction/anchor=null）。
 * 帧契约与 reply 一致，整句切段复用 AssistantService.split（同包静态复用，不另写一套）。
 */
@Service
public class PlanService {

    private static final Logger log = LoggerFactory.getLogger(PlanService.class);
    private static final int MAX_TEXT_CHARS = 500;
    /** 提案四字段长度上限（与 goal 表 title/mini_action/anchor 的 VARCHAR(255) 一致）。 */
    private static final int MAX_FIELD_CHARS = 255;
    private static final String USER_ID = "dev-user";
    private static final String STATUS_ACTIVE = "active";

    /** 内置简版计划：15 秒最小动作示例 + 锚点引导 + 断了不算输（措辞过展示禁令）。 */
    private static final String SIMPLE_PLAN =
            "先把目标压到 15 秒能做完的一件事，比如只打开材料看一行。"
                    + "把它钉在每天必然发生的事之后，比如刷牙之后。"
                    + "今天先做一遍，断了不算输，回来接着算。";

    /** RAG 协作者：无密钥时对应 bean 不创建，经可选注入为 null → 全程内置简版计划 / 确定性映射（零 token、零外部调用）。 */
    private final CaseLibraryService caseLibrary;
    private final KnowledgeBaseService knowledgeBase;
    private final PlanDraftGenerator draftGenerator;
    private final PlanProposalGenerator proposalGenerator;
    /** 只读：仅用于 willArchive 读当前 active 目标，绝不 save/delete。 */
    private final GoalRepository goalRepository;
    private final ForbiddenOutputGuard guard = new ForbiddenOutputGuard();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final boolean planRagEnabled;

    public PlanService(@Nullable CaseLibraryService caseLibrary, @Nullable KnowledgeBaseService knowledgeBase,
            @Nullable PlanDraftGenerator draftGenerator, @Nullable PlanProposalGenerator proposalGenerator,
            GoalRepository goalRepository) {
        this.caseLibrary = caseLibrary;
        this.knowledgeBase = knowledgeBase;
        this.draftGenerator = draftGenerator;
        this.proposalGenerator = proposalGenerator;
        this.goalRepository = goalRepository;
        this.planRagEnabled = caseLibrary != null && knowledgeBase != null
                && draftGenerator != null && proposalGenerator != null;
    }

    public List<AssistantFrame> draft(PlanDraftRequest request) {
        String goalText = normalize(request.goalText());
        return AssistantService.split(composeDraft(goalText));
    }

    private String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标内容不能为空");
        }
        String trimmed = raw.trim();
        return trimmed.length() <= MAX_TEXT_CHARS ? trimmed : trimmed.substring(0, MAX_TEXT_CHARS);
    }

    private String composeDraft(String goalText) {
        if (planRagEnabled) {
            try {
                caseLibrary.ensureCasesFresh();
                knowledgeBase.ensureFresh();
                String plan = draftGenerator.generate(goalText);
                if (plan == null) {
                    log.warn("计划草案降级（案例检索为空）");
                    return SIMPLE_PLAN;
                }
                if (guard.isClean(plan)) {
                    return plan;
                }
                log.warn("计划草案降级（护栏拦截）");
                return SIMPLE_PLAN;
            } catch (RuntimeException e) {
                // 出网 / 模型 / 检索 / embedding 失败：不外泄堆栈，退内置简版计划；日志脱敏沿用 redactSecrets 口径
                log.warn("计划草案降级（生成/检索异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
                return SIMPLE_PLAN;
            }
        }
        return SIMPLE_PLAN;
    }

    /** 日志脱敏（同 AssistantService 口径）：sk- 令牌一律打码，密钥绝不入日志。 */
    private static String redactSecrets(String message) {
        return message == null ? "" : message.replaceAll("sk-[A-Za-z0-9._-]+", "sk-***");
    }

    /**
     * 计划提案（design 第 4 节）：模型 JSON 四字段解析 + 校验（title 非空、各 ≤255）+ 过护栏 → 返回；
     * 任一失败 / 无密钥 / 案例检索空 / 异常 → 确定性映射。willArchive 只读当前 active 目标，全程不写库。
     */
    public PlanProposalResponse proposal(PlanProposalRequest request) {
        String goalText = normalize(request.goalText());
        if (request.planText() == null || request.planText().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "计划内容不能为空");
        }
        String planText = truncate(request.planText().trim());
        PlanProposalResponse.ArchiveRef willArchive = goalRepository
                .findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, STATUS_ACTIVE)
                .map(goal -> new PlanProposalResponse.ArchiveRef(goal.getId(), goal.getTitle()))
                .orElse(null);
        if (planRagEnabled) {
            try {
                caseLibrary.ensureCasesFresh();
                String raw = proposalGenerator.generate(goalText, planText);
                PlanProposalResponse parsed = parseProposal(raw);
                if (parsed != null && guard.isClean(fieldsText(parsed))) {
                    return new PlanProposalResponse(parsed.title(), parsed.description(),
                            parsed.miniAction(), parsed.anchor(), willArchive);
                }
                log.warn("计划提案降级（解析/校验/护栏未过或案例检索为空）");
            } catch (RuntimeException e) {
                log.warn("计划提案降级（生成/检索异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
            }
        }
        // S1：确定性映射 title 截到 255（goal 表 VARCHAR(255)），否则执行阶段 create 永久 400、半落地不可自愈
        String title = goalText.length() <= MAX_FIELD_CHARS ? goalText : goalText.substring(0, MAX_FIELD_CHARS);
        return new PlanProposalResponse(title, planText, null, null, willArchive);
    }

    /** 与 goalText 同口径：超 500 字符截断（避免直连 API 塞超长 description）。 */
    private String truncate(String value) {
        return value.length() <= MAX_TEXT_CHARS ? value : value.substring(0, MAX_TEXT_CHARS);
    }

    /** 解析模型 JSON：非对象 / title 空白 / description 缺失 / 任一字段超 255 → null（由调用方退确定性映射）。 */
    private PlanProposalResponse parseProposal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(raw);
        } catch (RuntimeException | JsonProcessingException e) {
            return null;
        }
        if (node == null || !node.isObject()) {
            return null;
        }
        String title = textOrNull(node, "title");
        String description = textOrNull(node, "description");
        String miniAction = textOrNull(node, "miniAction");
        String anchor = textOrNull(node, "anchor");
        if (title == null || title.isBlank() || description == null) {
            return null;
        }
        for (String field : new String[] {title, description, miniAction, anchor}) {
            if (field != null && field.length() > MAX_FIELD_CHARS) {
                return null;
            }
        }
        return new PlanProposalResponse(title, description, miniAction, anchor, null);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText() : null;
    }

    /** 四字段串接后过护栏：任一字段含禁词 / streak 数字即判违规。 */
    private String fieldsText(PlanProposalResponse response) {
        return String.join("\n", response.title(), response.description(),
                response.miniAction() == null ? "" : response.miniAction(),
                response.anchor() == null ? "" : response.anchor());
    }
}