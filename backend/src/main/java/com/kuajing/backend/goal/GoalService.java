package com.kuajing.backend.goal;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 目标清单、新建、归档与内置规则体检。
 */
@Service
public class GoalService {

    private static final String USER_ID = "dev-user";
    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_ARCHIVED = "archived";
    private static final int MAX_TEXT_LENGTH = 255;
    private static final long VOLUME_THRESHOLD = 30;
    private static final Pattern VOLUME_PATTERN = Pattern.compile(
            "(\\d+)\\s*(个|遍|页|次|组|道|条|杯|公里|kg|斤)");

    private final GoalRepository goalRepository;

    public GoalService(GoalRepository goalRepository) {
        this.goalRepository = goalRepository;
    }

    public GoalsResponse list() {
        GoalResponse activeGoal = goalRepository
                .findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, STATUS_ACTIVE)
                .map(this::toResponse)
                .orElse(null);
        List<GoalResponse> archivedGoals = goalRepository
                .findByUserIdAndStatusOrderByArchivedAtDesc(USER_ID, STATUS_ARCHIVED)
                .stream()
                .map(this::toResponse)
                .toList();
        return new GoalsResponse(activeGoal, archivedGoals);
    }

    public GoalResponse create(GoalCreateRequest request) {
        String title = trimToNull(request.title());
        String description = trimToNull(request.description());
        String miniAction = trimToNull(request.miniAction());
        String anchor = trimToNull(request.anchor());

        if (title == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标名不能为空");
        }
        if (exceedsMaxLength(title) || exceedsMaxLength(miniAction) || exceedsMaxLength(anchor)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标名、最小动作或锚点超过 255 字符");
        }
        if (goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, STATUS_ACTIVE).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已有进行中目标");
        }

        Goal goal = new Goal();
        goal.setUserId(USER_ID);
        goal.setTitle(title);
        goal.setDescription(description);
        goal.setMiniAction(miniAction);
        goal.setAnchor(anchor);
        goal.setStatus(STATUS_ACTIVE);
        goal.setCreatedAt(LocalDateTime.now());
        goal.setArchivedAt(null);
        return toResponse(goalRepository.save(goal));
    }

    public GoalResponse archive(Long id) {
        Goal goal = goalRepository.findById(id)
                .filter(existing -> STATUS_ACTIVE.equals(existing.getStatus()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, "目标不存在或已归档"));

        goal.setStatus(STATUS_ARCHIVED);
        goal.setArchivedAt(LocalDateTime.now());
        return toResponse(goalRepository.save(goal));
    }

    public GoalCheckupResponse checkup(GoalCreateRequest request) {
        List<GoalCheckupResponse.GoalWarning> warnings = new ArrayList<>();

        String text = trimToEmpty(request.title()) + " " + trimToEmpty(request.description());
        VolumeMatch volume = largestVolume(text);
        if (volume != null && volume.amount() >= VOLUME_THRESHOLD) {
            long suggested = (volume.amount() + 4) / 5;
            warnings.add(new GoalCheckupResponse.GoalWarning(
                    "volume_too_large",
                    "目标量偏大（" + volume.amount() + volume.unit() + "），更难持续",
                    "建议先降到约 " + suggested + volume.unit()
                            + "（原目标的 1/5），或只保留 15 秒能干完的版本"));
        }
        if (trimToNull(request.miniAction()) == null) {
            warnings.add(new GoalCheckupResponse.GoalWarning(
                    "missing_mini_action",
                    "还没设置最小动作，状态不好时只能硬撑或放弃",
                    "填一个 15 秒内能完成的动作，状态不好时用它降级"));
        }
        return new GoalCheckupResponse(warnings);
    }

    private GoalResponse toResponse(Goal goal) {
        return new GoalResponse(
                goal.getId(),
                goal.getTitle(),
                goal.getDescription(),
                goal.getMiniAction(),
                goal.getAnchor(),
                goal.getStatus(),
                goal.getCreatedAt(),
                goal.getArchivedAt());
    }

    private VolumeMatch largestVolume(String text) {
        Matcher matcher = VOLUME_PATTERN.matcher(text);
        VolumeMatch largest = null;
        while (matcher.find()) {
            try {
                long amount = Long.parseLong(matcher.group(1));
                if (largest == null || amount > largest.amount()) {
                    largest = new VolumeMatch(amount, matcher.group(2));
                }
            } catch (NumberFormatException ignored) {
                // 数字超出 long 范围时跳过该匹配，避免体检接口因异常输入 500
            }
        }
        return largest;
    }

    private boolean exceedsMaxLength(String value) {
        return value != null && value.length() > MAX_TEXT_LENGTH;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private record VolumeMatch(long amount, String unit) {
    }
}
