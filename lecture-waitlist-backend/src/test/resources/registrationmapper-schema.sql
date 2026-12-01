DROP TABLE IF EXISTS `registration`;
DROP TABLE IF EXISTS `waitlist_entry`;
DROP TABLE IF EXISTS `lecture`;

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
    `registered_at`    DATETIME    NOT NULL,
    `first_entered_at` DATETIME    NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE (`lecture_id`, `student_id`)
);

-- register() 增「已候补」互斥后需读该表（2-2）
CREATE TABLE `waitlist_entry` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `lecture_id` BIGINT      NOT NULL,
    `student_id` BIGINT      NOT NULL,
    `cohort`     VARCHAR(20) NOT NULL,
    `sort_ts`    DATETIME    NOT NULL,
    `joined_at`  DATETIME    NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE (`lecture_id`, `student_id`)
);
