package com.kuajing.backend.checkin;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;
import com.kuajing.backend.today.TodayResponse;

/**
 * 一键打卡写入，对应 specs/homepage-checkin-action。
 * 同日重复打卡覆盖该日记录，不重复计次。
 * 补签只接受过去且晚于目标创建日的某天，不覆盖已有 done 记录；是否补签由
 * recorded_at 与 actual_date 的日期差判定，不新增字段。
 */
@Service
public class CheckInService {

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;

    public CheckInService(GoalRepository goalRepository, CheckInRepository checkInRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
    }

    public TodayResponse.TodayView checkIn(boolean downgraded) {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "无进行中目标"));
        CheckIn record = checkInRepository.findByGoalIdAndActualDate(goal.getId(), LocalDate.now())
                .orElseGet(CheckIn::new);
        record.setGoalId(goal.getId());
        record.setActualDate(LocalDate.now());
        record.setRecordedAt(LocalDateTime.now());
        record.setIsDowngraded(downgraded);
        record.setStatus("done");
        checkInRepository.save(record);
        return new TodayResponse.TodayView(true, downgraded);
    }

    public BackfillResponse backfill(LocalDate date) {
        // 今天只取一次快照，避免跨零点时两条校验用不同日期
        LocalDate today = LocalDate.now();
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "无进行中目标"));
        if (date.isAfter(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能补签未来的日子");
        }
        if (date.isEqual(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "今天请直接打卡");
        }
        if (goal.getCreatedAt() != null && date.isBefore(goal.getCreatedAt().toLocalDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "这天还没开始这个目标");
        }
        if (checkInRepository.findByGoalIdAndActualDateAndStatus(goal.getId(), date, "done").isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这天已经打过卡了");
        }
        CheckIn record = new CheckIn();
        record.setGoalId(goal.getId());
        record.setActualDate(date);
        record.setRecordedAt(LocalDateTime.now());
        record.setIsDowngraded(false);
        record.setStatus("done");
        checkInRepository.save(record);
        return new BackfillResponse(date, true);
    }
}