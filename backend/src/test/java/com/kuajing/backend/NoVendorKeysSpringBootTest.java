package com.kuajing.backend;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;

/**
 * 测试专用组合注解：声明「本类跑在没有任何厂商密钥的分支上」，把结论从环境变量手里拿回代码里。
 *
 * <p>用于所有意图验证「没配密钥 → 走内置模板 / 简版计划 / 端点不可用」的 {@code @SpringBootTest}
 * 全上下文类（fix-backend-test-env-coupling）。缺了它，类是否走无钥匙分支取决于运行机器上恰好
 * 有没有导出 {@code DASHSCOPE_API_KEY}，测试结果就不可复现。
 *
 * <p>四件属性分两档，判据不同，不是同一种「必须」：
 *
 * <p><b>第一档：硬性。缺一件就得不到「无钥匙路径」而是「上下文起不来」（AssistantApiTest 实测）：</b>
 * <ul>
 *   <li>{@code DASHSCOPE_API_KEY=} —— RagConfig 的门控判据是环境变量本身（{@code RagConfig.java:29}），
 *       置空才关掉 11 个 RAG bean；这里钉的空值优先级高于系统环境变量。不钉则门控随运行机器翻转，
 *       即本变更要消灭的那个缺陷。</li>
 *   <li>{@code spring.ai.dashscope.api-key=not-configured-placeholder} —— 上一条把环境变量占位符盖成
 *       空串后，{@code application.yml:39} 也会解析为空，DashScope 自动配置会以
 *       「DashScope API key must be set」拒绝启动上下文；占位钥匙让 starter 仍能构造 bean（永不实际调用）。</li>
 * </ul>
 *
 * <p><b>第二档：兜底。判据是「本上下文里任何 bean 都不该拿到真钥匙」（真钥匙 = 真出网 = 烧付费配额）：</b>
 * <ul>
 *   <li>{@code AMAP_API_KEY=} —— 绑到 {@code amap.weather.key}（{@code application.yml:61}），决定天气端点
 *       查真天气还是不可用。它的绑定点是<b>无条件</b>的：{@code WeatherConfig} 上没有任何
 *       {@code @Conditional}，每个全上下文都会注入 {@code WeatherService} 并把该值交给它，与 RAG 门控开关
 *       无关。所以第一档关不掉它，本条是它唯一的封堵处。</li>
 *   <li>{@code BOCHA_API_KEY=} —— 绑到 {@code bocha.search.key}（{@code application.yml:67}），决定经验搜索
 *       能否真出网。它的读者（经验搜索分支）在 RAG 门控内，第一档已把门关上时本就拿不到真钥匙；
 *       留着是门控判据将来被改窄（例如改判 {@code spring.ai.dashscope.api-key}）时的兜底。</li>
 * </ul>
 *
 * <p>不纳入本注解的类（语义不同，保持各自内联）：{@code PlanIntentOfferRagApiTest} /
 * {@code PlanRagDegradationApiTest} 钉的是**非空**假钥匙（验证有钥匙分支），{@code WeatherApiTest}
 * 只钉天气一把且不指望关掉 RAG 门控。
 *
 * <p><b>上下文缓存（本注解带来的隐式耦合）</b>：Spring 测试上下文缓存键 = 注解属性 +
 * {@code @MockitoBean} 集合；两者完全相同的类共享同一个已启动的上下文。本注解让 6 个无钥匙类的
 * 属性完全一致，实测全上下文启动数由 7 降为 6（T4 两跑的 {@code Tomcat started on port} 计数相同），
 * {@code ReviewApiTest} 与 {@code AssistantApiTest} 即共享同一上下文（两者的 {@code @MockitoBean} 集合
 * 同为 {@code GoalRepository} + {@code CheckInRepository}，该类 surefire 耗时由 0.457s 降至 0.066s）。
 * 由此三条约束：
 * <ul>
 *   <li>给其中任一类增删 mock 会<b>静默</b>拆分或合并上下文——测试仍然全绿，只有启动数
 *       （{@code Tomcat started on port} 计数）与耗时能看出来，所以回归比对要盯这两个量。</li>
 *   <li>共享上下文内不得依赖跨类的桩：同上下文的各类看到的是同一批 mock 实例，一个类里的
 *       桩设置不属于它自己，用例必须自含所需桩。</li>
 *   <li>不要对这些类开启并行执行（共享上下文 + 共享 mock，并行下会相互踩桩）。</li>
 * </ul>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "DASHSCOPE_API_KEY=",
        "spring.ai.dashscope.api-key=not-configured-placeholder",
        "BOCHA_API_KEY=",
        "AMAP_API_KEY="
})
public @interface NoVendorKeysSpringBootTest {
}
