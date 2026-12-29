-- 基线迁移：与 2026-10-27 的线上库结构一致（含导师同意书列、token_version）。
-- 已有库由 spring.flyway.baseline-on-migrate 建立 baseline，本脚本不会重复执行；
-- 全新库则由本脚本一次性建表。

CREATE TABLE `lab` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `building` varchar(255) DEFAULT NULL,
  `capacity` int NOT NULL,
  `category` varchar(255) DEFAULT NULL,
  `close_time` varchar(10) NOT NULL,
  `code` varchar(30) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `description` varchar(500) DEFAULT NULL,
  `equipment` varchar(500) DEFAULT NULL,
  `manager` varchar(255) DEFAULT NULL,
  `name` varchar(60) NOT NULL,
  `open_time` varchar(10) NOT NULL,
  `phone` varchar(255) DEFAULT NULL,
  `room` varchar(255) DEFAULT NULL,
  `status` varchar(20) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_hl61imp7hayox017tllwtsu7e` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `active` bit(1) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `department` varchar(255) DEFAULT NULL,
  `email` varchar(255) DEFAULT NULL,
  `name` varchar(50) NOT NULL,
  `password` varchar(255) NOT NULL,
  `phone` varchar(255) DEFAULT NULL,
  `role` varchar(20) NOT NULL,
  `username` varchar(50) NOT NULL,
  `token_version` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_51bvuyvihefoh4kp5syh2jpi4` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `announcement` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `content` varchar(2000) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `pinned` bit(1) DEFAULT NULL,
  `publisher` varchar(255) DEFAULT NULL,
  `title` varchar(150) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `device` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `fault_desc` varchar(500) DEFAULT NULL,
  `lab_id` bigint NOT NULL,
  `model` varchar(255) DEFAULT NULL,
  `name` varchar(60) NOT NULL,
  `price` double DEFAULT NULL,
  `purchase_date` varchar(255) DEFAULT NULL,
  `remark` varchar(300) DEFAULT NULL,
  `report_at` datetime(6) DEFAULT NULL,
  `report_by` varchar(255) DEFAULT NULL,
  `status` varchar(20) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_device_lab` (`lab_id`),
  KEY `idx_device_status` (`status`),
  CONSTRAINT `fk_device_lab` FOREIGN KEY (`lab_id`) REFERENCES `lab` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `reservation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `date` date NOT NULL,
  `end_time` varchar(10) NOT NULL,
  `headcount` int NOT NULL,
  `lab_id` bigint NOT NULL,
  `purpose` varchar(500) DEFAULT NULL,
  `review_comment` varchar(300) DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `reviewed_by` varchar(255) DEFAULT NULL,
  `start_time` varchar(10) NOT NULL,
  `status` varchar(20) NOT NULL,
  `title` varchar(100) NOT NULL,
  `user_id` bigint NOT NULL,
  `attachment_key` varchar(120) DEFAULT NULL,
  `attachment_name` varchar(200) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_reservation_lab_date_status` (`lab_id`,`date`,`status`),
  KEY `idx_reservation_user_date` (`user_id`,`date`),
  KEY `idx_reservation_date` (`date`),
  KEY `idx_reservation_status` (`status`),
  CONSTRAINT `fk_reservation_lab` FOREIGN KEY (`lab_id`) REFERENCES `lab` (`id`),
  CONSTRAINT `fk_reservation_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
