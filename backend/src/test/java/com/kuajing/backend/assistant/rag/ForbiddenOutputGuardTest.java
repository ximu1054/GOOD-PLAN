package com.kuajing.backend.assistant.rag;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 对应 specs/ai-planning-chat「输出护栏」：禁词（大小写无关）与 streak 类连续天数数字判违规，
 * 干净接地文本放行；空/空白视为不合格（不展示空回复，由 compose 退回模板）。
 */
class ForbiddenOutputGuardTest {

    private final ForbiddenOutputGuard guard = new ForbiddenOutputGuard();

    @Test
    void rejectsEachForbiddenWord() {
        assertThat(guard.isClean("今天漏打了")).isFalse();
        assertThat(guard.isClean("已经连续五天")).isFalse();
        assertThat(guard.isClean("再坚持一下就好")).isFalse();
        assertThat(guard.isClean("加油你可以的")).isFalse();
        assertThat(guard.isClean("这次失败了")).isFalse();
        assertThat(guard.isClean("your streak is strong")).isFalse();
    }

    @Test
    void rejectsForbiddenWordIgnoringCase() {
        assertThat(guard.isClean("Keep your STREAK going")).isFalse();
        assertThat(guard.isClean("Streak: 12")).isFalse();
    }

    @Test
    void rejectsStreakStyleDayCounts() {
        assertThat(guard.isClean("12 天不间断")).isFalse();
        assertThat(guard.isClean("连着 5 天都做了")).isFalse();
        assertThat(guard.isClean("🔥 7")).isFalse();
    }

    @Test
    void acceptsCleanGroundedReply() {
        assertThat(guard.isClean("每天背单词近 7 天打卡 3 / 7 天，可以从「背 5 个单词」开始。")).isTrue();
        assertThat(guard.isClean("断了不算输，回来接着算。")).isTrue();
        assertThat(guard.isClean("先降到 15 秒能做完的一件事。")).isTrue();
    }

    @Test
    void rejectsBlankOrNull() {
        assertThat(guard.isClean(null)).isFalse();
        assertThat(guard.isClean("")).isFalse();
        assertThat(guard.isClean("   ")).isFalse();
    }
}
