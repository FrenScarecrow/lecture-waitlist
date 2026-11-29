DROP TABLE IF EXISTS `user`;

CREATE TABLE `user` (
    `id`            BIGINT       NOT NULL,
    `username`      VARCHAR(50)  NOT NULL,
    `password_hash` VARCHAR(100) NOT NULL,
    `name`          VARCHAR(50)  NOT NULL,
    `role`          VARCHAR(20)  NOT NULL,
    PRIMARY KEY (`id`)
);

INSERT INTO `user` (`id`, `username`, `password_hash`, `name`, `role`) VALUES
    (2, '20260001', 'hash', '学生一', 'student');
