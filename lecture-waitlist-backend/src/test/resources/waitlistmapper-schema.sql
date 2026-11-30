DROP TABLE IF EXISTS `waitlist_entry`;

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
