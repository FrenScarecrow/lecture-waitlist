DROP TABLE IF EXISTS `audit_log`;
DROP TABLE IF EXISTS `notification`;
DROP TABLE IF EXISTS `registration`;
DROP TABLE IF EXISTS `waitlist_entry`;
DROP TABLE IF EXISTS `lecture`;
DROP TABLE IF EXISTS `user`;

CREATE TABLE `user` (
    `id`            BIGINT      NOT NULL,
    `username`      VARCHAR(50) NOT NULL,
    `password_hash` VARCHAR(100) NOT NULL,
    `name`          VARCHAR(50) NOT NULL,
    `role`          VARCHAR(20) NOT NULL,
    PRIMARY KEY (`id`)
);

CREATE TABLE `lecture` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `title`        VARCHAR(200) NOT NULL,
    `start_at`     DATETIME     NOT NULL,
    `end_at`       DATETIME     NOT NULL,
    `capacity`     INT          NOT NULL,
    `reg_open_at`  DATETIME     NULL,
    `reg_deadline` DATETIME     NOT NULL,
    `location`     VARCHAR(200) NULL,
    `speaker`      VARCHAR(100) NULL,
    `type`         VARCHAR(50)  NULL,
    `created_at`   DATETIME     NOT NULL,
    PRIMARY KEY (`id`)
);

CREATE TABLE `registration` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT,
    `lecture_id`       BIGINT      NOT NULL,
    `student_id`       BIGINT      NOT NULL,
    `source`           VARCHAR(20) NOT NULL,
    `registered_at`    DATETIME(6) NOT NULL,
    `first_entered_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE (`lecture_id`, `student_id`)
);

CREATE TABLE `waitlist_entry` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `lecture_id` BIGINT      NOT NULL,
    `student_id` BIGINT      NOT NULL,
    `cohort`     VARCHAR(20) NOT NULL,
    `sort_ts`    DATETIME(6) NOT NULL,
    `joined_at`  DATETIME(6) NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE (`lecture_id`, `student_id`)
);

CREATE TABLE `notification` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`    BIGINT       NOT NULL,
    `text`       VARCHAR(500) NOT NULL,
    `is_read`    TINYINT(1)   NOT NULL DEFAULT 0,
    `created_at` DATETIME     NOT NULL,
    PRIMARY KEY (`id`)
);

CREATE TABLE `audit_log` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `actor_id`   BIGINT      NULL,
    `actor_type` VARCHAR(20) NOT NULL,
    `lecture_id` BIGINT      NULL,
    `action`     VARCHAR(50) NOT NULL,
    `seq`        INT         NULL,
    `cohort`     VARCHAR(20) NULL,
    `sort_ts`    DATETIME(6) NULL,
    `before`     TEXT        NULL,
    `after`      TEXT        NULL,
    `created_at` DATETIME    NOT NULL,
    PRIMARY KEY (`id`)
);
