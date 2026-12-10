package com.kuajing.backend.assistant;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 助手流式回复端点，对应 specs/ai-planning-chat：POST /api/home/assistant/reply → text/event-stream。
 * 用 StreamingResponseBody（starter-web 自带，由 MVC 异步执行器在新线程执行），不引入响应式栈。
 * 回复内容先由 Service 完整算出，再按帧写出：入参错误因此在流开始前以 400 返回，不会开出半个流。
 */
@RestController
public class AssistantController {

    /** 相邻 chunk 帧之间的固定推送间隔（毫秒），只为"逐段到达"的观感，不做配置项。 */
    private static final long CHUNK_INTERVAL_MILLIS = 120L;
    private static final String DATA_PREFIX = "data:";
    private static final String FRAME_SEPARATOR = "\n\n";
    /** StreamingResponseBody 自己写字节，Spring 不会根据 produces 填响应头，故显式声明。 */
    private static final MediaType EVENT_STREAM_UTF8 =
            MediaType.parseMediaType(MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8");

    private final AssistantService assistantService;
    private final PlanService planService;
    private final ObjectMapper objectMapper;

    public AssistantController(AssistantService assistantService, PlanService planService, ObjectMapper objectMapper) {
        this.assistantService = assistantService;
        this.planService = planService;
        this.objectMapper = objectMapper;
    }

    @Operation(summary = "助手流式回复",
            description = "逐帧推送 data:{AssistantFrame}，收尾一帧 type=end；只读不写库。",
            responses = @ApiResponse(responseCode = "200",
                    description = "SSE 流：0 至多个 chunk 帧后恰有一个 end 帧",
                    content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                            schema = @Schema(implementation = AssistantFrame.class))))
    @PostMapping("/api/home/assistant/reply")
    public ResponseEntity<StreamingResponseBody> reply(@RequestBody AssistantAskRequest request) {
        List<AssistantFrame> frames = assistantService.ask(request);
        return ResponseEntity.ok().contentType(EVENT_STREAM_UTF8)
                .body(output -> writeFrames(output, frames));
    }

    @Operation(summary = "计划草案（案例接地）",
            description = "逐帧推送 data:{AssistantFrame}，收尾一帧 type=end；帧契约与 reply 一致；只读不写库。",
            responses = @ApiResponse(responseCode = "200",
                    description = "SSE 流：0 至多个 chunk 帧后恰有一个 end 帧",
                    content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                            schema = @Schema(implementation = AssistantFrame.class))))
    @PostMapping("/api/home/assistant/plan/draft")
    public ResponseEntity<StreamingResponseBody> planDraft(@RequestBody PlanDraftRequest request) {
        List<AssistantFrame> frames = planService.draft(request);
        return ResponseEntity.ok().contentType(EVENT_STREAM_UTF8)
                .body(output -> writeFrames(output, frames));
    }

    @Operation(summary = "计划提案（结构化目标字段）",
            description = "把确认后的计划转成 {title, description, miniAction, anchor} + willArchive 归档提示；只读不写库。",
            responses = @ApiResponse(responseCode = "200", description = "计划提案",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PlanProposalResponse.class))))
    @PostMapping("/api/home/assistant/plan/proposal")
    public PlanProposalResponse planProposal(@RequestBody PlanProposalRequest request) {
        return planService.proposal(request);
    }

    private void writeFrames(OutputStream output, List<AssistantFrame> frames) throws IOException {
        boolean firstFrame = true;
        for (AssistantFrame frame : frames) {
            if (!firstFrame && AssistantFrame.TYPE_CHUNK.equals(frame.type())) {
                try {
                    Thread.sleep(CHUNK_INTERVAL_MILLIS);
                } catch (InterruptedException interrupted) {
                    // 客户端断开或容器中断：不再补帧，前端按"未收到 end 即结束"判失败
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            output.write((DATA_PREFIX + toJson(frame) + FRAME_SEPARATOR).getBytes(StandardCharsets.UTF_8));
            output.flush();
            firstFrame = false;
        }
    }

    private String toJson(AssistantFrame frame) {
        try {
            return objectMapper.writeValueAsString(frame);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("助手回复帧序列化失败", failure);
        }
    }
}
