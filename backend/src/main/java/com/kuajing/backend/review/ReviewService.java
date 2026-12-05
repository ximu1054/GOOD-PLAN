package com.kuajing.backend.review;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 周度归因小结，对应 specs/weekly-review：只读，按完整自然周（周一起算）出卡。
 * 取数只复用 CheckInRepository 既有查询，不新增仓储方法、不写库。
 * 规则为包内私有方法的固定模板（沿用 GoalService.checkup 先例），不建规则抽象。
 */
@Service
public class ReviewService {

    private static final String USER_ID = "dev-user";
    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_DONE = "done";
    private static final int DEFAULT_WEEKS = 8;
    private static final int MAX_WEEKS = 8;
    private static final int WEEK_DAYS = 7;

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;

    public ReviewService(GoalRepository goalRepository, CheckInRepository checkInRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
    }

    public ReviewResponse weekly(int weeks) {
        return weekly(LocalDate.now(), weeks);
    }

    /** 包内重载供单测固定"今天"，与 ProgressService.getProgress(today, weeks) 同法。 */
    ReviewResponse weekly(LocalDate today, int weeks) {
        int normalizedWeeks = (weeks >= 1 && weeks <= MAX_WEEKS) ? weeks : DEFAULT_WEEKS;
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, STATUS_ACTIVE)
                .orElse(null);
        if (goal == null) {
            return new ReviewResponse(List.of());
        }

        LocalDate goalStart = goal.getCreatedAt().toLocalDate();
        LocalDate currentWeekStart = today.minusDays(today.getDayOfWeek().getValue() - 1L);
        // 最新一张卡是上一个已结束的完整周；进行中的本周永不出卡
        LocalDate lastCompletedWeekStart = currentWeekStart.minusWeeks(1);

        List<ReviewResponse.ReviewWeekView> cards = new ArrayList<>();
        for (int index = 0; index < normalizedWeeks; index++) {
            LocalDate weekStart = lastCompletedWeekStart.minusWeeks(index);
            if (weekStart.isBefore(goalStart)) {
                break; // 更早的周都被创建日切断，不再往前取
            }
            cards.add(weekCard(goal, weekStart));
        }
        return new ReviewResponse(cards);
    }

    private ReviewResponse.ReviewWeekView weekCard(Goal goal, LocalDate weekStart) {
        LocalDate weekEnd = weekStart.plusDays(WEEK_DAYS - 1L);
        Set<LocalDate> checkedDates = new HashSet<>();
        Set<LocalDate> downgradedDates = new HashSet<>();
        Set<LocalDate> backfilledDates = new HashSet<>();
        for (CheckIn record : checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goal.getId(), weekStart, weekEnd, STATUS_DONE)) {
            LocalDate date = record.getActualDate();
            checkedDates.add(date);
            if (Boolean.TRUE.equals(record.getIsDowngraded())) {
                downgradedDates.add(date);
            }
            // 补签判定沿用基线 1.4：recorded_at 的日期晚于 actual_date
            if (record.getRecordedAt() != null && record.getRecordedAt().toLocalDate().isAfter(date)) {
                backfilledDates.add(date);
            }
        }
        int checkedDays = checkedDates.size();
        int missedDays = WEEK_DAYS - checkedDays;

        String whatHappened = "打卡 " + checkedDays + " / " + WEEK_DAYS + " 天";
        String possibleWhy;
        String tryNext;
        String ruleHit;
        if (missedDays >= 3) {
            ruleHit = "low_attendance";
            possibleWhy = "本周只打卡了 " + checkedDays + " 天，任务量可能还是偏重";
            tryNext = "把每天的任务降到 15 秒能完成的最小动作，先保住节奏";
        } else if (checkedDays >= 1 && downgradedDates.size() * 2 >= checkedDays) {
            ruleHit = "all_downgraded";
            possibleWhy = "打卡的 " + checkedDays + " 天里有 " + downgradedDates.size()
                    + " 天用的是最小动作，状态普遍偏紧";
            tryNext = "看看是时间不够还是任务太重，挑一个方向调，而不是硬撑完整量";
        } else if (backfilledDates.size() >= 2) {
            ruleHit = "mostly_backfill";
            possibleWhy = "本周有 " + backfilledDates.size() + " 天是事后补上的，当天可能顾不上记";
            tryNext = "把打卡挪到当天必然发生的那件事之后，减少回头补的情况";
        } else {
            ruleHit = "steady";
            possibleWhy = "节奏平稳，没看出特别的模式";
            tryNext = "保持现在的安排就行，不用加量";
        }

        // R5 为叠加规则：命中第一条规则的归因不变，只在第三行追加完成率句
        if (checkedDays * 2 < WEEK_DAYS) {
            long ratePercent = Math.round(checkedDays * 100f / WEEK_DAYS);
            tryNext = tryNext + "。本周完成率 " + ratePercent + "%，比想象中低，先从最容易的一天恢复";
        }
        return new ReviewResponse.ReviewWeekView(
                weekStart.toString(), weekEnd.toString(), whatHappened, possibleWhy, tryNext, ruleHit);
    }
}
