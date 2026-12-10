package com.kuajing.backend;

import java.time.LocalDateTime;

import com.kuajing.backend.goal.Goal;

/**
 * 取数语义测试（add-repository-layer-tests）共用的造数工厂，只造行、不碰库里任何既有业务行。
 *
 * <p>为什么存在：proposal「明确不做」里写的是<b>不预先</b>建 fixture 工厂，design 第 8 节同时定了
 * 「同一份造数第三次重复时才提炼」。`GoalRepositoryTest` / `CheckInRepositoryTest` /
 * `NudgeRepositoryTest` 三个类都要造 {@code repo-test-user} 的目标行（后两者只为拿一个 goalId 挂
 * 打卡与提醒），第三次重复已到，故提炼这一个静态方法；不做基类、不做流式构造器。
 *
 * <p>安全边界（design 2.4）：造数一律用 {@link #USER_ID} / {@link #OTHER_USER_ID} 这两个只属于测试的
 * user_id，库里既有的 {@code dev-user} 行既不进入断言视野也不被任何查询命中；调用方一律不写死主键，
 * id 由库自增分配；类级 {@code @Transactional} 保证跑完回滚。
 */
public final class RepoTestFixtures {

    /** 取数测试专用 user_id；T7 的零残留核对按此前缀查。 */
    public static final String USER_ID = "repo-test-user";

    /** 用例「跨用户不串味」需要的第二个 user_id，同样只属于测试、同样回滚。 */
    public static final String OTHER_USER_ID = "repo-test-user-other";

    public static final String STATUS_ACTIVE = "active";

    public static final String STATUS_ARCHIVED = "archived";

    public static final String CHECK_IN_DONE = "done";

    public static final String CHECK_IN_SKIPPED = "skipped";

    /**
     * 三个取数测试类（{@code GoalRepositoryTest} / {@code CheckInRepositoryTest} /
     * {@code NudgeRepositoryTest}）共用的 {@code @TestPropertySource} 属性字串，必须<b>逐字相同</b>。
     *
     * <p>为什么单一来源：Spring TestContext 用注解与属性字串参与计算 {@code MergedContextConfiguration}
     * 缓存键。三处只要有一个字符不同，缓存键就<b>静默</b>分裂，会多起一个 Tomcat 与一整套 bean——
     * 而测试<b>仍然全绿</b>，没有任何红灯提示，只能靠单一来源防止漂移。故本常量的判据不是
     * 「测试是否通过」，而是全量日志里 {@code Tomcat started on port} 的出现次数（当前应为 7）。
     *
     * <p>为什么用 {@code String} 常量而不是再叠一层组合注解：注解值必须是编译期常量，
     * 单个 {@code String} 常量合法、{@code String[]} 常量不合法；而多包一层
     * 「meta-annotated with {@code @NoVendorKeysSpringBootTest}」的组合注解会改变
     * {@code MergedContextConfiguration} 的构造路径，风险高于收益。本常量解析出的属性值与原先
     * 三处内联字串逐字不变，上下文缓存键不变。
     */
    public static final String DDL_VALIDATE = "spring.jpa.hibernate.ddl-auto=validate";

    private RepoTestFixtures() {
    }

    /**
     * 造一条目标行（未持久化）。所有列都给值，`archivedAt` 由调用方决定是否留 null，
     * 顺带让 `goal` 表 9 个列的映射在 {@code ddl-auto=validate} 之外再被真实读写一次。
     */
    public static Goal goal(String userId, String title, String status, LocalDateTime createdAt,
            LocalDateTime archivedAt) {
        Goal goal = new Goal();
        goal.setUserId(userId);
        goal.setTitle(title);
        goal.setDescription("repo-layer test row: " + title);
        goal.setMiniAction("repo-test mini action");
        goal.setAnchor("repo-test anchor");
        goal.setStatus(status);
        goal.setCreatedAt(createdAt);
        goal.setArchivedAt(archivedAt);
        return goal;
    }
}
