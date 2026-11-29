-- V1: 基线数据模型（6 张业务表 + Spring Session 表）
-- 语义：硬删除 + 普通 UNIQUE 兜底；历史留痕由 audit_log 承担。
-- 时间一律 UTC（展示层转 Asia/Shanghai）。

CREATE TABLE `user` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `username`      VARCHAR(50)  NOT NULL COMMENT '学号/登录名',
    `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt',
    `name`          VARCHAR(50)  NOT NULL,
    `role`          VARCHAR(20)  NOT NULL COMMENT 'student | admin',
    `created_at`    DATETIME     NOT NULL COMMENT 'UTC',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `lecture` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `title`        VARCHAR(200) NOT NULL,
    `start_at`     DATETIME     NOT NULL COMMENT 'UTC',
    `end_at`       DATETIME     NOT NULL COMMENT 'UTC',
    `capacity`     INT          NOT NULL,
    `reg_open_at`  DATETIME     NULL COMMENT 'UTC，报名开始时间（可空）',
    `reg_deadline` DATETIME     NOT NULL COMMENT 'UTC，派生 = start_at - 30min',
    `location`     VARCHAR(200) NULL,
    `speaker`      VARCHAR(100) NULL,
    `type`         VARCHAR(50)  NULL,
    `created_at`   DATETIME     NOT NULL COMMENT 'UTC，发布时间',
    PRIMARY KEY (`id`),
    KEY `idx_lecture_reg_deadline` (`reg_deadline`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `registration` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT,
    `lecture_id`       BIGINT      NOT NULL,
    `student_id`       BIGINT      NOT NULL,
    `source`           VARCHAR(20) NOT NULL COMMENT 'direct | promoted',
    `registered_at`    DATETIME(6) NOT NULL COMMENT 'UTC',
    `first_entered_at` DATETIME(6) NOT NULL COMMENT 'UTC，本次报名生命周期首次进入队列时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uq_registration` (`lecture_id`, `student_id`),
    KEY `idx_registration_lecture_id` (`lecture_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `waitlist_entry` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `lecture_id` BIGINT      NOT NULL,
    `student_id` BIGINT      NOT NULL,
    `cohort`     VARCHAR(20) NOT NULL COMMENT 'front | normal',
    `sort_ts`    DATETIME(6) NOT NULL COMMENT 'UTC，排序键',
    `joined_at`  DATETIME(6) NOT NULL COMMENT 'UTC，审计时间戳（不参与排序）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uq_waitlist` (`lecture_id`, `student_id`),
    KEY `idx_waitlist_lecture_id` (`lecture_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `notification` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`    BIGINT       NOT NULL,
    `text`       VARCHAR(500) NOT NULL,
    `is_read`    TINYINT(1)   NOT NULL DEFAULT 0,
    `created_at` DATETIME     NOT NULL COMMENT 'UTC',
    PRIMARY KEY (`id`),
    KEY `idx_notification_user_id` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `audit_log` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `actor_id`   BIGINT      NULL COMMENT 'system 操作时可为空',
    `actor_type` VARCHAR(20) NOT NULL COMMENT 'system | user',
    `lecture_id` BIGINT      NULL,
    `action`     VARCHAR(50) NOT NULL,
    `seq`        INT         NULL,
    `cohort`     VARCHAR(20) NULL,
    `sort_ts`    DATETIME(6) NULL,
    `before`     TEXT        NULL,
    `after`      TEXT        NULL,
    `created_at` DATETIME    NOT NULL COMMENT 'UTC',
    PRIMARY KEY (`id`),
    KEY `idx_audit_log_lecture_id` (`lecture_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Spring Session JDBC 标准表（会话存 MySQL，禁止 Redis/内存 session）
CREATE TABLE `SPRING_SESSION` (
    `PRIMARY_ID`            CHAR(36)     NOT NULL,
    `SESSION_ID`            CHAR(36)     NOT NULL,
    `CREATION_TIME`         BIGINT       NOT NULL,
    `LAST_ACCESS_TIME`      BIGINT       NOT NULL,
    `MAX_INACTIVE_INTERVAL` INT          NOT NULL,
    `EXPIRY_TIME`           BIGINT       NOT NULL,
    `PRINCIPAL_NAME`        VARCHAR(100) NULL,
    PRIMARY KEY (`PRIMARY_ID`),
    UNIQUE KEY `SPRING_SESSION_IX1` (`SESSION_ID`),
    KEY `SPRING_SESSION_IX2` (`EXPIRY_TIME`),
    KEY `SPRING_SESSION_IX3` (`PRINCIPAL_NAME`)
) ENGINE = InnoDB ROW_FORMAT = DYNAMIC DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE `SPRING_SESSION_ATTRIBUTES` (
    `SESSION_PRIMARY_ID` CHAR(36)     NOT NULL,
    `ATTRIBUTE_NAME`     VARCHAR(200) NOT NULL,
    `ATTRIBUTE_BYTES`    BLOB         NOT NULL,
    PRIMARY KEY (`SESSION_PRIMARY_ID`, `ATTRIBUTE_NAME`),
    CONSTRAINT `SPRING_SESSION_ATTRIBUTES_FK`
        FOREIGN KEY (`SESSION_PRIMARY_ID`) REFERENCES `SPRING_SESSION` (`PRIMARY_ID`) ON DELETE CASCADE
) ENGINE = InnoDB ROW_FORMAT = DYNAMIC DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
