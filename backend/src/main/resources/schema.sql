-- 表结构按产品方案数据模型（docs/归队-AI目标打卡助手-产品方案.md），可重复执行
CREATE TABLE IF NOT EXISTS goal (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id VARCHAR(64) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    mini_action VARCHAR(255),
    anchor VARCHAR(255),
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    archived_at DATETIME(6)
);

CREATE TABLE IF NOT EXISTS check_in (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    goal_id BIGINT NOT NULL,
    actual_date DATE NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    is_downgraded BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(16) NOT NULL,
    UNIQUE KEY uk_check_in_goal_date (goal_id, actual_date)
);

CREATE TABLE IF NOT EXISTS nudge (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    goal_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    content TEXT NOT NULL,
    triggered_at DATETIME(6) NOT NULL,
    status VARCHAR(16) NOT NULL,
    rule_hit VARCHAR(32) NOT NULL,
    INDEX idx_nudge_goal_triggered (goal_id, triggered_at)
);

CREATE TABLE IF NOT EXISTS user_settings (
    id BIGINT PRIMARY KEY,
    nudge_enabled BOOLEAN NOT NULL DEFAULT TRUE
);