-- 种子数据：dev-user 的一个进行中目标，无打卡记录（今日未完成）；INSERT IGNORE 保证重复启动幂等
INSERT IGNORE INTO goal (id, user_id, title, description, mini_action, anchor, status, created_at, archived_at)
VALUES (1, 'dev-user', '每天背单词', '每天背单词', '背 5 个单词', '吃完早饭', 'active', NOW(), NULL);

-- 单用户单行干预开关，默认开启；INSERT IGNORE 保证重复启动幂等
INSERT IGNORE INTO user_settings (id, nudge_enabled) VALUES (1, TRUE);