-- V2: 初始账号（1 管理员 + 3 学生，密码 BCrypt 哈希）
-- 管理员：admin / admin123
-- 学生：20260001..20260003 / student123

INSERT INTO `user` (`username`, `password_hash`, `name`, `role`, `created_at`) VALUES
    ('admin',    '$2a$10$CxfUV/pvlnpL77iZuNjlruAQr0Ap4IKVySGqHvmBYsvDp7YPmdIg.', '助教',   'admin',   UTC_TIMESTAMP()),
    ('20260001', '$2a$10$/trbU5Fz1eRE5aq6pMmj7OOF3DCVXkfMsp3YN2OojxRZ2Bns2OQ0e', '学生一', 'student', UTC_TIMESTAMP()),
    ('20260002', '$2a$10$ZO/lAHCC7KFvXvxuuun9Y.WVU4GZRMWn88Ev1Iwntk/tt9KsFmsWC', '学生二', 'student', UTC_TIMESTAMP()),
    ('20260003', '$2a$10$G/I6sxXn0.0vAEg/vxINaOe.tLgUI3cDLP4NiAv5gkhLb8nLknAIq', '学生三', 'student', UTC_TIMESTAMP());
