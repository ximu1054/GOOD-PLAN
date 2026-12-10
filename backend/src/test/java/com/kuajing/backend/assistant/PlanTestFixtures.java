package com.kuajing.backend.assistant;

/**
 * 计划流程测试共用夹具（DRY 第三次出现提炼）：内置简版计划期望文案。
 * 期望值独立于实现常量存放，避免「实现改文案、测试跟着改」的同义反复。
 */
final class PlanTestFixtures {

    /** 内置简版计划：15 秒最小动作示例 + 锚点引导 + 断了不算输（design 3）。 */
    static final String SIMPLE_PLAN =
            "先把目标压到 15 秒能做完的一件事，比如只打开材料看一行。"
                    + "把它钉在每天必然发生的事之后，比如刷牙之后。"
                    + "今天先做一遍，断了不算输，回来接着算。";

    private PlanTestFixtures() {
    }
}