-- ==============================================================================
-- CAPNONG PLATFORM (SEP490) - DATABASE SCHEMA CREATION SCRIPT (01_create_schema.sql)
-- ==============================================================================
-- Mục đích : Tạo mới Database DB_CapNong và toàn bộ 70 bảng dữ liệu (DDL)
--            khớp 100% với 70 JPA Entities của APRP-BE (Spring Boot 3.5 / Hibernate 6.6).
-- Hệ quản trị: MySQL 8.0 / 8.4 (InnoDB, utf8mb4_unicode_ci).
--
-- Cách chạy (khuyến nghị trên MySQL Workbench hoặc MySQL CLI):
--   Bước 1: Chạy toàn bộ file này (01_create_schema.sql) để tạo DB & 70 bảng.
--   Bước 2: Chạy tiếp file 02_seed_demo_data.sql để nạp dữ liệu demo đầy đủ.
--   Bước 3: Khởi động APRP-BE (hỗ trợ cả ddl-auto=validate và ddl-auto=update).
-- ==============================================================================

CREATE DATABASE IF NOT EXISTS DB_CapNong
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE DB_CapNong;

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

DROP TABLE IF EXISTS `allergens`;
CREATE TABLE `allergens` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `blog_comments`;
CREATE TABLE `blog_comments` (
  `blog_id` int NOT NULL,
  `comment_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`comment_id`),
  KEY `FKnadbu7mnnulxvib0jc5dqn7to` (`blog_id`),
  KEY `FKbovv268mg0vg57pkp0nb1bkq4` (`user_id`),
  CONSTRAINT `FKbovv268mg0vg57pkp0nb1bkq4` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKnadbu7mnnulxvib0jc5dqn7to` FOREIGN KEY (`blog_id`) REFERENCES `blogs` (`blog_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `blog_likes`;
CREATE TABLE `blog_likes` (
  `blog_id` int NOT NULL,
  `like_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`like_id`),
  UNIQUE KEY `UK2r7s5nedkxr29ray23enf1e2` (`blog_id`,`user_id`),
  KEY `FKfqaey79qg6v969ymdp40ft3b` (`user_id`),
  CONSTRAINT `FKfqaey79qg6v969ymdp40ft3b` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKojo8uaqhkmbtqa8duxtbq56w3` FOREIGN KEY (`blog_id`) REFERENCES `blogs` (`blog_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `blogs`;
CREATE TABLE `blogs` (
  `blog_id` int NOT NULL AUTO_INCREMENT,
  `product_id` int DEFAULT NULL,
  `shop_id` int NOT NULL,
  `views` int DEFAULT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `picture_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci,
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `category` enum('CAM_NANG','GUIDE','KHUYEN_MAI','ME_O_VAT','NEW_PRODUCT','NHA_NONG','NONG_NGHIEP','PROMOTION','STORY','SUC_KHOE','TIN_TUC_CAPNONG','XU_HUONG') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('DRAFT','HIDDEN','PUBLISHED') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`blog_id`),
  KEY `FKg4bdjhd8b47fhqtu5xycfyw9d` (`product_id`),
  KEY `FKa4kiavf76t09bvoncqurbb4ib` (`shop_id`),
  CONSTRAINT `FKa4kiavf76t09bvoncqurbb4ib` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKg4bdjhd8b47fhqtu5xycfyw9d` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `bot_knowledge`;
CREATE TABLE `bot_knowledge` (
  `active` bit(1) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci,
  `keywords` text COLLATE utf8mb4_unicode_ci,
  `title` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `build_combos`;
CREATE TABLE `build_combos` (
  `combo_id` int NOT NULL AUTO_INCREMENT,
  `price` decimal(38,2) DEFAULT NULL,
  `shop_id` int NOT NULL,
  `sold_quantity` int DEFAULT NULL,
  `total_quantity` int DEFAULT NULL,
  `status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cooking_suggestion` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `image_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `combo_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `region` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `meal_type` enum('BREAKFAST','DINNER','LUNCH','SNACK') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`combo_id`),
  KEY `FK4h6g63n0o3x3u0c0h985unudm` (`shop_id`),
  CONSTRAINT `FK4h6g63n0o3x3u0c0h985unudm` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `build_plans`;
CREATE TABLE `build_plans` (
  `buyer_id` int NOT NULL,
  `number_of_days` int DEFAULT NULL,
  `number_of_people` int DEFAULT NULL,
  `plan_id` int NOT NULL AUTO_INCREMENT,
  `target_budget` decimal(38,2) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `meal_type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `plan_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `source` enum('AI','MANUAL') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('AI_DRAFT','ARCHIVED','CONFIRMED','DRAFT') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`plan_id`),
  KEY `FKoy5h8ot9wjbc6ekp14ab9rm9w` (`buyer_id`),
  CONSTRAINT `FKoy5h8ot9wjbc6ekp14ab9rm9w` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `campaign_deposits`;
CREATE TABLE `campaign_deposits` (
  `amount` decimal(15,2) NOT NULL,
  `deposit_id` int NOT NULL AUTO_INCREMENT,
  `pre_order_id` int NOT NULL,
  `wallet_amount` decimal(38,2) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `held_at` datetime(6) DEFAULT NULL,
  `refunded_at` datetime(6) DEFAULT NULL,
  `released_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `wallet_refunded_at` datetime(6) DEFAULT NULL,
  `payos_order_code` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `checkout_url` text COLLATE utf8mb4_unicode_ci,
  `qr_code_url` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`deposit_id`),
  UNIQUE KEY `UKm69qh59hxlbk4fy3lw7k8ceci` (`pre_order_id`),
  UNIQUE KEY `UKp7rh6knjdvem7iwdtlgmas55e` (`payos_order_code`),
  CONSTRAINT `FK4yrddoblcddtdq6egmbw3fqh6` FOREIGN KEY (`pre_order_id`) REFERENCES `pre_orders` (`pre_order_id`),
  CONSTRAINT `campaign_deposits_chk_1` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'HELD_IN_ESCROW',_utf8mb4'RELEASED_TO_FARMER',_utf8mb4'REFUNDED',_utf8mb4'CANCELLED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `campaign_farm_registrations`;
CREATE TABLE `campaign_farm_registrations` (
  `accepted_weight_kg` decimal(12,2) DEFAULT NULL,
  `agreed_price_per_kg` decimal(12,2) DEFAULT NULL,
  `allocated_volume_kg` decimal(12,2) DEFAULT NULL,
  `campaign_id` int NOT NULL,
  `harvest_date` date NOT NULL,
  `payout_amount` decimal(15,2) DEFAULT NULL,
  `price_committed` bit(1) DEFAULT NULL,
  `product_id` int DEFAULT NULL,
  `proposed_price_per_kg` decimal(12,2) DEFAULT NULL,
  `quality_passed` bit(1) DEFAULT NULL,
  `received_weight_kg` decimal(12,2) DEFAULT NULL,
  `registration_id` int NOT NULL AUTO_INCREMENT,
  `rejected_weight_kg` decimal(12,2) DEFAULT NULL,
  `shop_id` int NOT NULL,
  `supplement_kg` decimal(12,2) DEFAULT NULL,
  `surplus_volume_kg` decimal(12,2) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `intake_at` datetime(6) DEFAULT NULL,
  `paid_out_at` datetime(6) DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `shelf_life_tier` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `product_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `intake_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `review_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `intake_photo_urls` text COLLATE utf8mb4_unicode_ci,
  `product_image_urls` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`registration_id`),
  KEY `idx_cfr_campaign_shop` (`campaign_id`,`shop_id`),
  KEY `FK1obltfqxvh8akx3khokhb9ara` (`product_id`),
  KEY `FKnwa4j6wir0oly1772kibw8qi9` (`shop_id`),
  CONSTRAINT `FK1obltfqxvh8akx3khokhb9ara` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FKnwa4j6wir0oly1772kibw8qi9` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKsgw0rckva66svj0cj65xh7v7o` FOREIGN KEY (`campaign_id`) REFERENCES `campaigns` (`campaign_id`),
  CONSTRAINT `campaign_farm_registrations_chk_1` CHECK ((`shelf_life_tier` in (_utf8mb4'DAYS_2_3',_utf8mb4'DAYS_3_4',_utf8mb4'DAYS_5_6'))),
  CONSTRAINT `campaign_farm_registrations_chk_2` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'APPROVED',_utf8mb4'REJECTED',_utf8mb4'CANCELLED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `campaign_proposal_members`;
CREATE TABLE `campaign_proposal_members` (
  `distance_km` double DEFAULT NULL,
  `estimated_kg` decimal(15,2) DEFAULT NULL,
  `member_id` int NOT NULL AUTO_INCREMENT,
  `proposal_id` int NOT NULL,
  `shop_id` int NOT NULL,
  `expires_at` datetime(6) DEFAULT NULL,
  `invited_at` datetime(6) DEFAULT NULL,
  `responded_at` datetime(6) DEFAULT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `message` varchar(300) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_proposal_shop` (`proposal_id`,`shop_id`),
  KEY `idx_cpm_shop_status` (`shop_id`,`status`),
  KEY `idx_cpm_status_expires` (`status`,`expires_at`),
  CONSTRAINT `FK1vuqlpeadeddcxod5ll6th866` FOREIGN KEY (`proposal_id`) REFERENCES `campaign_proposals` (`proposal_id`),
  CONSTRAINT `FKa397lhmf09d6bin50p9gxp1e4` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `campaign_proposal_members_chk_1` CHECK ((`role` in (_utf8mb4'INITIATOR',_utf8mb4'INVITED'))),
  CONSTRAINT `campaign_proposal_members_chk_2` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'ACCEPTED',_utf8mb4'DECLINED',_utf8mb4'EXPIRED',_utf8mb4'REMOVED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `campaign_proposals`;
CREATE TABLE `campaign_proposals` (
  `campaign_id` int DEFAULT NULL,
  `category_id` int DEFAULT NULL,
  `desired_price_per_kg` decimal(15,2) DEFAULT NULL,
  `harvest_from` date DEFAULT NULL,
  `harvest_to` date DEFAULT NULL,
  `initiator_shop_id` int NOT NULL,
  `market_price_per_kg` decimal(15,2) DEFAULT NULL,
  `proposal_id` int NOT NULL AUTO_INCREMENT,
  `proposed_close_date` date DEFAULT NULL,
  `proposed_open_date` date DEFAULT NULL,
  `reviewed_by` int DEFAULT NULL,
  `site_latitude` double DEFAULT NULL,
  `site_longitude` double DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `submitted_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `shelf_life_tier` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `product_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `site_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `admin_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `site_address` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `photo_urls` text COLLATE utf8mb4_unicode_ci,
  `story` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`proposal_id`),
  UNIQUE KEY `UKt5yqwbfjdb758ri3t9exysw82` (`code`),
  KEY `idx_cp_status` (`status`,`submitted_at`),
  KEY `idx_cp_initiator` (`initiator_shop_id`,`status`),
  KEY `FKshl9l0mfuybgo5ca1frvgql1` (`campaign_id`),
  KEY `FKnpmtke8ymstj9lpau28j75g3v` (`category_id`),
  KEY `FKi6skufvc0kgokogf3f1hcq26h` (`reviewed_by`),
  CONSTRAINT `FKi6skufvc0kgokogf3f1hcq26h` FOREIGN KEY (`reviewed_by`) REFERENCES `users` (`id`),
  CONSTRAINT `FKif8e5okisd9kormus2n7d9uvv` FOREIGN KEY (`initiator_shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKnpmtke8ymstj9lpau28j75g3v` FOREIGN KEY (`category_id`) REFERENCES `categories` (`category_id`),
  CONSTRAINT `FKshl9l0mfuybgo5ca1frvgql1` FOREIGN KEY (`campaign_id`) REFERENCES `campaigns` (`campaign_id`),
  CONSTRAINT `campaign_proposals_chk_1` CHECK ((`shelf_life_tier` in (_utf8mb4'DAYS_2_3',_utf8mb4'DAYS_3_4',_utf8mb4'DAYS_5_6'))),
  CONSTRAINT `campaign_proposals_chk_2` CHECK ((`status` in (_utf8mb4'DRAFT',_utf8mb4'SUBMITTED',_utf8mb4'NEEDS_CHANGES',_utf8mb4'APPROVED',_utf8mb4'REJECTED',_utf8mb4'WITHDRAWN')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `campaigns`;
CREATE TABLE `campaigns` (
  `banner_on_home` bit(1) DEFAULT NULL,
  `booked_volume_kg` decimal(12,2) NOT NULL,
  `campaign_id` int NOT NULL AUTO_INCREMENT,
  `category_id` int DEFAULT NULL,
  `collection_site_latitude` double DEFAULT NULL,
  `collection_site_longitude` double DEFAULT NULL,
  `created_by` int DEFAULT NULL,
  `delivery_date` date DEFAULT NULL,
  `deposit_percent` decimal(5,4) NOT NULL,
  `end_date` date DEFAULT NULL,
  `finish_date` date DEFAULT NULL,
  `home_slide_order` int DEFAULT NULL,
  `home_slide_seconds` int DEFAULT NULL,
  `min_threshold_kg` decimal(12,2) NOT NULL,
  `pickup_enabled` bit(1) DEFAULT NULL,
  `rescue_price_per_kg` decimal(15,2) NOT NULL,
  `shipper_call_trips` int DEFAULT NULL,
  `start_date` date DEFAULT NULL,
  `target_volume_kg` decimal(12,2) NOT NULL,
  `top_up_kg` decimal(12,2) DEFAULT NULL,
  `auto_publish_failed_at` datetime(6) DEFAULT NULL,
  `banner_updated_at` datetime(6) DEFAULT NULL,
  `call_posted_at` datetime(6) DEFAULT NULL,
  `cancelled_at` datetime(6) DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `cutoff_at` datetime(6) NOT NULL,
  `evaluated_at` datetime(6) DEFAULT NULL,
  `farm_cutoff_at` datetime(6) DEFAULT NULL,
  `farm_cutoff_checked_at` datetime(6) DEFAULT NULL,
  `publish_at` datetime(6) DEFAULT NULL,
  `published_at` datetime(6) DEFAULT NULL,
  `shipper_called_at` datetime(6) DEFAULT NULL,
  `top_up_call_at` datetime(6) DEFAULT NULL,
  `top_up_closed_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `banner_mode` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `banner_theme` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `code` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `banner_badge` varchar(60) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `banner_cta_text` varchar(60) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `season` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `banner_headline` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `collection_site_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `product_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `banner_subline` varchar(300) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `banner_image_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cancel_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `collection_site_address` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cover_image_url` text COLLATE utf8mb4_unicode_ci,
  `description` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`campaign_id`),
  UNIQUE KEY `UKsf34omfajh3s0y1phbhqby50x` (`code`),
  KEY `idx_campaign_status_cutoff` (`status`,`cutoff_at`),
  KEY `FKaqf3w59x5i7ckbfwpf8i8hosu` (`category_id`),
  KEY `FKyfby4s4hyhrlmj6j3c63xt6` (`created_by`),
  CONSTRAINT `FKaqf3w59x5i7ckbfwpf8i8hosu` FOREIGN KEY (`category_id`) REFERENCES `categories` (`category_id`),
  CONSTRAINT `FKyfby4s4hyhrlmj6j3c63xt6` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`),
  CONSTRAINT `campaigns_chk_1` CHECK ((`status` in (_utf8mb4'DRAFT',_utf8mb4'ACTIVE',_utf8mb4'THRESHOLD_MET',_utf8mb4'FULFILLING',_utf8mb4'COMPLETED',_utf8mb4'CANCELLED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `cart_items`;
CREATE TABLE `cart_items` (
  `build_combo_id` int DEFAULT NULL,
  `cart_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `mystery_box_id` int DEFAULT NULL,
  `product_id` int DEFAULT NULL,
  `quantity` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKgr0gydhnii2pkl82u9pu4e4u5` (`build_combo_id`),
  KEY `FKpcttvuq4mxppo8sxggjtn5i2c` (`cart_id`),
  KEY `FKq9xjsnpoti9ig6job0l6s2qil` (`mystery_box_id`),
  KEY `FK1re40cjegsfvw58xrkdp6bac6` (`product_id`),
  CONSTRAINT `FK1re40cjegsfvw58xrkdp6bac6` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FKgr0gydhnii2pkl82u9pu4e4u5` FOREIGN KEY (`build_combo_id`) REFERENCES `build_combos` (`combo_id`),
  CONSTRAINT `FKpcttvuq4mxppo8sxggjtn5i2c` FOREIGN KEY (`cart_id`) REFERENCES `carts` (`id`),
  CONSTRAINT `FKq9xjsnpoti9ig6job0l6s2qil` FOREIGN KEY (`mystery_box_id`) REFERENCES `mystery_boxes` (`mystery_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `carts`;
CREATE TABLE `carts` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK64t7ox312pqal3p7fg9o503c2` (`user_id`),
  CONSTRAINT `FKb5o626f86h46m4s7ms6ginnop` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `categories`;
CREATE TABLE `categories` (
  `category_id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `chat_bot`;
CREATE TABLE `chat_bot` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `role` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`id`),
  KEY `FK8fgiuyajesop5rhj1utcp2c5q` (`user_id`),
  CONSTRAINT `FK8fgiuyajesop5rhj1utcp2c5q` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `chat_messages`;
CREATE TABLE `chat_messages` (
  `conversation_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `is_read` bit(1) DEFAULT NULL,
  `reference_id` int DEFAULT NULL,
  `sender_id` int NOT NULL,
  `sent_at` datetime(6) DEFAULT NULL,
  `attachment_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `content` text COLLATE utf8mb4_unicode_ci,
  `type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_chat_msg_conv_sent` (`conversation_id`,`sent_at`),
  KEY `idx_chat_msg_conv_sender_read` (`conversation_id`,`sender_id`,`is_read`),
  KEY `FKgiqeap8ays4lf684x7m0r2729` (`sender_id`),
  CONSTRAINT `FKc8ljv426x8fj9tcywei40stu9` FOREIGN KEY (`conversation_id`) REFERENCES `conversations` (`id`),
  CONSTRAINT `FKgiqeap8ays4lf684x7m0r2729` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `checkout_batches`;
CREATE TABLE `checkout_batches` (
  `batch_discount_amount` decimal(38,2) DEFAULT NULL,
  `buyer_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `total_amount` decimal(38,2) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `checkout_url` text COLLATE utf8mb4_unicode_ci,
  `payment_method` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payos_order_code` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `qr_code_url` text COLLATE utf8mb4_unicode_ci,
  `status` enum('CANCELLED','COMPLETED','PENDING','PROCESSING') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK5kn4nxiwkc6ko8smj7n6690bt` (`buyer_id`),
  CONSTRAINT `FK5kn4nxiwkc6ko8smj7n6690bt` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `conversations`;
CREATE TABLE `conversations` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user1_id` int NOT NULL,
  `user2_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `last_message_at` datetime(6) DEFAULT NULL,
  `room_key` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKo3fur2eifewlkt2kaei46ckb7` (`room_key`),
  KEY `idx_conv_user1` (`user1_id`),
  KEY `idx_conv_user2` (`user2_id`),
  KEY `idx_conv_last_msg` (`last_message_at`),
  CONSTRAINT `FK8wv0rmd8jb3cqcbyng15ubrmk` FOREIGN KEY (`user1_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKe7w0k1xem21pp85wxh5moodnk` FOREIGN KEY (`user2_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `delivery_hubs`;
CREATE TABLE `delivery_hubs` (
  `active` bit(1) NOT NULL,
  `hub_id` int NOT NULL AUTO_INCREMENT,
  `latitude` double NOT NULL,
  `longitude` double NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `open_hours` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `name` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `address` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  `note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`hub_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `dispatch_offers`;
CREATE TABLE `dispatch_offers` (
  `distance_km` double DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `order_id` int NOT NULL,
  `shipper_id` int NOT NULL,
  `wave` int DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dispatch_offer_order_shipper` (`order_id`,`shipper_id`),
  KEY `FKo48bpdm3vt7kksfjsmbccob00` (`shipper_id`),
  CONSTRAINT `FKo48bpdm3vt7kksfjsmbccob00` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKqxf4lfjenq74i4uo6gftrerus` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `health_conditions`;
CREATE TABLE `health_conditions` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `hub_trips`;
CREATE TABLE `hub_trips` (
  `campaign_id` int NOT NULL,
  `confirmed` bit(1) NOT NULL,
  `deposit_amount` decimal(15,2) DEFAULT NULL,
  `deposit_released_amount` decimal(15,2) DEFAULT NULL,
  `driver_id` int DEFAULT NULL,
  `fee_amount` decimal(15,2) DEFAULT NULL,
  `payout_amount` decimal(15,2) DEFAULT NULL,
  `penalty_amount` decimal(15,2) DEFAULT NULL,
  `pickup_date` date DEFAULT NULL,
  `route_km` double DEFAULT NULL,
  `total_kg` decimal(12,2) NOT NULL,
  `trip_id` int NOT NULL AUTO_INCREMENT,
  `trip_no` int NOT NULL,
  `vehicle_kg` int DEFAULT NULL,
  `accepted_at` datetime(6) DEFAULT NULL,
  `arrived_at_site_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `delivered_at` datetime(6) DEFAULT NULL,
  `deposit_released_at` datetime(6) DEFAULT NULL,
  `paid_at` datetime(6) DEFAULT NULL,
  `shortage_reported_at` datetime(6) DEFAULT NULL,
  `started_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `shortage_resolution` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `load_photo_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `shortage_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `shortage_photo_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `declined_driver_ids` text COLLATE utf8mb4_unicode_ci,
  `loaded_boxes` text COLLATE utf8mb4_unicode_ci,
  `stops_json` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`trip_id`),
  KEY `idx_hub_trip_campaign_status` (`campaign_id`,`status`),
  KEY `idx_hub_trip_driver` (`driver_id`),
  CONSTRAINT `FK6aeagskdtqtgre97399dfhag7` FOREIGN KEY (`driver_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FK6gg0p7b4omig0bkp484ji3la2` FOREIGN KEY (`campaign_id`) REFERENCES `campaigns` (`campaign_id`),
  CONSTRAINT `hub_trips_chk_1` CHECK ((`status` in (_utf8mb4'OPEN',_utf8mb4'ACCEPTED',_utf8mb4'ARRIVED_AT_SITE',_utf8mb4'IN_TRANSIT',_utf8mb4'DELIVERED',_utf8mb4'CANCELLED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `images`;
CREATE TABLE `images` (
  `id` int NOT NULL AUTO_INCREMENT,
  `return_id` int DEFAULT NULL,
  `review_id` int DEFAULT NULL,
  `with_draw_id` int DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `image_url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  `media_type` enum('PHOTO','VIDEO') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKgxm12j9th736iupo782lucaii` (`return_id`),
  KEY `FKldf2s8wlcsqgmmrokc6syxw5q` (`review_id`),
  KEY `FK8oua7wx59on68pion1dcsdmsk` (`with_draw_id`),
  CONSTRAINT `FK8oua7wx59on68pion1dcsdmsk` FOREIGN KEY (`with_draw_id`) REFERENCES `withdraw_requests` (`request_id`),
  CONSTRAINT `FKgxm12j9th736iupo782lucaii` FOREIGN KEY (`return_id`) REFERENCES `return_requests` (`return_id`),
  CONSTRAINT `FKldf2s8wlcsqgmmrokc6syxw5q` FOREIGN KEY (`review_id`) REFERENCES `reviews` (`review_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `invalidated_token`;
CREATE TABLE `invalidated_token` (
  `expiry_time` datetime(6) DEFAULT NULL,
  `id` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `moderation_labels`;
CREATE TABLE `moderation_labels` (
  `confidence` decimal(38,2) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `moderation_result_id` int NOT NULL,
  `label_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `parent_label` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK1hei7o3wgnpr916cp7gkt31py` (`moderation_result_id`),
  CONSTRAINT `FK1hei7o3wgnpr916cp7gkt31py` FOREIGN KEY (`moderation_result_id`) REFERENCES `moderation_results` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `moderation_results`;
CREATE TABLE `moderation_results` (
  `id` int NOT NULL AUTO_INCREMENT,
  `is_flagged` bit(1) DEFAULT NULL,
  `overall_confidence` decimal(38,2) DEFAULT NULL,
  `product_id` int NOT NULL,
  `checked_at` datetime(6) DEFAULT NULL,
  `flag_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `raw_response` longtext COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKl51kly0q0reqvjsvd0yjmhobx` (`product_id`),
  CONSTRAINT `FKjmf1w1eyap1u9g2d7bb39d218` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `mystery_boxes`;
CREATE TABLE `mystery_boxes` (
  `is_active` bit(1) DEFAULT NULL,
  `mystery_id` int NOT NULL AUTO_INCREMENT,
  `price` decimal(38,2) DEFAULT NULL,
  `shop_id` int NOT NULL,
  `sold_quantity` int DEFAULT NULL,
  `total_quantity` int DEFAULT NULL,
  `box_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `image_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `note` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`mystery_id`),
  KEY `FKrioanlids15inu2u166wfrp4i` (`shop_id`),
  CONSTRAINT `FKrioanlids15inu2u166wfrp4i` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `notifications`;
CREATE TABLE `notifications` (
  `admin_id` int DEFAULT NULL,
  `noti_id` int NOT NULL AUTO_INCREMENT,
  `reference_id` int DEFAULT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  `type` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `title` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `receiver_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `evidence` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `message` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`noti_id`),
  KEY `FK3n39hhdax4bsti9y94vvqq573` (`admin_id`),
  CONSTRAINT `FK3n39hhdax4bsti9y94vvqq573` FOREIGN KEY (`admin_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `nutrition_info`;
CREATE TABLE `nutrition_info` (
  `calories` decimal(38,2) DEFAULT NULL,
  `carbs_g` decimal(38,2) DEFAULT NULL,
  `fat_g` decimal(38,2) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `product_id` int NOT NULL,
  `protein_g` decimal(38,2) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKrjdlave7uqrxfvmp885dho25l` (`product_id`),
  CONSTRAINT `FKfw0jfroy28gsi5us0gp7xo3p3` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `order_details`;
CREATE TABLE `order_details` (
  `combo_id` int DEFAULT NULL,
  `is_requested_return` bit(1) DEFAULT NULL,
  `mystery_id` int DEFAULT NULL,
  `order_detail_id` int NOT NULL AUTO_INCREMENT,
  `order_id` int NOT NULL,
  `product_id` int DEFAULT NULL,
  `quantity` int DEFAULT NULL,
  `unit_price` decimal(38,2) DEFAULT NULL,
  `item_type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`order_detail_id`),
  KEY `FKgs5ahlb018w90hm54v6hcmcsn` (`combo_id`),
  KEY `FKcdrhs2rhqdfreuescrbaul6ui` (`mystery_id`),
  KEY `FKjyu2qbqt8gnvno9oe9j2s2ldk` (`order_id`),
  KEY `FK4q98utpd73imf4yhttm3w0eax` (`product_id`),
  CONSTRAINT `FK4q98utpd73imf4yhttm3w0eax` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FKcdrhs2rhqdfreuescrbaul6ui` FOREIGN KEY (`mystery_id`) REFERENCES `mystery_boxes` (`mystery_id`),
  CONSTRAINT `FKgs5ahlb018w90hm54v6hcmcsn` FOREIGN KEY (`combo_id`) REFERENCES `build_combos` (`combo_id`),
  CONSTRAINT `FKjyu2qbqt8gnvno9oe9j2s2ldk` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `orders`;
CREATE TABLE `orders` (
  `batch_discount_amount` decimal(38,2) DEFAULT NULL,
  `buyer_id` int NOT NULL,
  `checkout_batch_id` int DEFAULT NULL,
  `cod_amount` decimal(38,2) DEFAULT NULL,
  `cod_prepaid_amount` decimal(38,2) DEFAULT NULL,
  `cod_reserved_amount` decimal(38,2) DEFAULT NULL,
  `cod_settled` bit(1) DEFAULT NULL,
  `dispatch_wave` int DEFAULT NULL,
  `fail_call_attempts` int DEFAULT NULL,
  `order_id` int NOT NULL AUTO_INCREMENT,
  `refund_amount` decimal(38,2) DEFAULT NULL,
  `rescued_weight` decimal(38,2) DEFAULT NULL,
  `reward_points` decimal(38,2) DEFAULT NULL,
  `shipper_id` int DEFAULT NULL,
  `shipping_discount_amount` decimal(38,2) DEFAULT NULL,
  `shipping_fee` decimal(38,2) DEFAULT NULL,
  `shipping_latitude` double DEFAULT NULL,
  `shipping_longitude` double DEFAULT NULL,
  `shop_id` int NOT NULL,
  `shop_latitude` double DEFAULT NULL,
  `shop_longitude` double DEFAULT NULL,
  `total_amount` decimal(38,2) DEFAULT NULL,
  `wallet_paid_amount` decimal(38,2) DEFAULT NULL,
  `cod_cash_confirmed_at` datetime(6) DEFAULT NULL,
  `cod_refunded_at` datetime(6) DEFAULT NULL,
  `cod_settled_at` datetime(6) DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `delivered_at` datetime(6) DEFAULT NULL,
  `dispatch_alerted_at` datetime(6) DEFAULT NULL,
  `estimated_delivery_date` datetime(6) DEFAULT NULL,
  `failed_at` datetime(6) DEFAULT NULL,
  `last_dispatched_at` datetime(6) DEFAULT NULL,
  `picked_up_at` datetime(6) DEFAULT NULL,
  `ready_at` datetime(6) DEFAULT NULL,
  `return_confirmed_at` datetime(6) DEFAULT NULL,
  `returned_to_shop_at` datetime(6) DEFAULT NULL,
  `settled_at` datetime(6) DEFAULT NULL,
  `shipper_paid_at` datetime(6) DEFAULT NULL,
  `wallet_refunded_at` datetime(6) DEFAULT NULL,
  `recipient_phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `recipient_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `delivery_proof_urls` text COLLATE utf8mb4_unicode_ci,
  `fail_proof_urls` text COLLATE utf8mb4_unicode_ci,
  `payment_method` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `pickup_proof_urls` text COLLATE utf8mb4_unicode_ci,
  `refund_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `return_to_shop_proof_urls` text COLLATE utf8mb4_unicode_ci,
  `shipping_address` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cod_payment_option` enum('FULL_COD','PREPAID_PARTIAL','PREPAID_SHIPPING') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cod_payment_status` enum('CONFIRMED','PENDING','REFUNDED','SETTLED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_reason` enum('KHAC','KHACH_TU_CHOI','KHONG_LIEN_LAC_DUOC','SAI_DIA_CHI','SHOP_CHUA_SAN_SANG','SHOP_DONG_CUA') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('AWAITING_PAYMENT','CANCELLED','COMPLETED','CONFIRMED','DELIVERED','FAILED','PAID','PENDING','PICKED_UP','READY','REFUNDED','REFUND_REQUESTED','RETURNED_TO_SHOP','RETURNING_TO_SHOP','SHIPPING') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`order_id`),
  KEY `FKhtx3insd5ge6w486omk4fnk54` (`buyer_id`),
  KEY `FKdvmywedcw8l93sbfsj1nyuuya` (`checkout_batch_id`),
  KEY `FKmjnf91amspoh2m4qg8ct5y8uj` (`shipper_id`),
  KEY `FK52l2y22apljc0a0v1grlq8obv` (`shop_id`),
  CONSTRAINT `FK52l2y22apljc0a0v1grlq8obv` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKdvmywedcw8l93sbfsj1nyuuya` FOREIGN KEY (`checkout_batch_id`) REFERENCES `checkout_batches` (`id`),
  CONSTRAINT `FKhtx3insd5ge6w486omk4fnk54` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKmjnf91amspoh2m4qg8ct5y8uj` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `otp_verification`;
CREATE TABLE `otp_verification` (
  `id` int NOT NULL AUTO_INCREMENT,
  `otp` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `expiration_time` datetime(6) DEFAULT NULL,
  `email` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `payments`;
CREATE TABLE `payments` (
  `amount` decimal(38,2) DEFAULT NULL,
  `order_id` int DEFAULT NULL,
  `payment_id` int NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `payment_date` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `checkout_url` text COLLATE utf8mb4_unicode_ci,
  `image` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payment_gateway` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payos_order_code` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `qr_code_url` text COLLATE utf8mb4_unicode_ci,
  `status` enum('CANCELLED','FAILED','PAID','PENDING','REFUNDED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`payment_id`),
  KEY `FK81gagumt0r8y3rmudcgpbk42l` (`order_id`),
  CONSTRAINT `FK81gagumt0r8y3rmudcgpbk42l` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `plan_days`;
CREATE TABLE `plan_days` (
  `date` date DEFAULT NULL,
  `day_index` int DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `plan_id` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKb9buwrnqfed1ilagerwga58f9` (`plan_id`),
  CONSTRAINT `FKb9buwrnqfed1ilagerwga58f9` FOREIGN KEY (`plan_id`) REFERENCES `build_plans` (`plan_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `plan_generation_requests`;
CREATE TABLE `plan_generation_requests` (
  `buyer_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `plan_id` int DEFAULT NULL,
  `requested_at` datetime(6) DEFAULT NULL,
  `input_params` longtext COLLATE utf8mb4_unicode_ci,
  `raw_ai_response` longtext COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`id`),
  KEY `FK4y61bfo6gnrnkeqey431yu9u3` (`plan_id`),
  KEY `FKqowbxrlwqgk29i6m4w281t560` (`buyer_id`),
  CONSTRAINT `FK4y61bfo6gnrnkeqey431yu9u3` FOREIGN KEY (`plan_id`) REFERENCES `build_plans` (`plan_id`),
  CONSTRAINT `FKqowbxrlwqgk29i6m4w281t560` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `plan_meal_items`;
CREATE TABLE `plan_meal_items` (
  `combo_id` int DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `is_ai_suggested` bit(1) DEFAULT NULL,
  `plan_meal_id` int NOT NULL,
  `position` int DEFAULT NULL,
  `quantity` int DEFAULT NULL,
  `unit_price_snapshot` decimal(38,2) DEFAULT NULL,
  `user_override` bit(1) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKhb7cm5s4qlniiygmxsi4b9r9` (`combo_id`),
  KEY `FKaqu3pyhsmt49mp2mw13s679tq` (`plan_meal_id`),
  CONSTRAINT `FKaqu3pyhsmt49mp2mw13s679tq` FOREIGN KEY (`plan_meal_id`) REFERENCES `plan_meals` (`id`),
  CONSTRAINT `FKhb7cm5s4qlniiygmxsi4b9r9` FOREIGN KEY (`combo_id`) REFERENCES `build_combos` (`combo_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `plan_meals`;
CREATE TABLE `plan_meals` (
  `completed` bit(1) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `plan_day_id` int NOT NULL,
  `sort_order` int DEFAULT NULL,
  `meal_type` enum('BREAKFAST','DINNER','LUNCH','SNACK') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK314xbj22woc6w48gyhtmmkmj8` (`plan_day_id`),
  CONSTRAINT `FK314xbj22woc6w48gyhtmmkmj8` FOREIGN KEY (`plan_day_id`) REFERENCES `plan_days` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `pre_order_damage_claims`;
CREATE TABLE `pre_order_damage_claims` (
  `approved_kg` decimal(10,2) DEFAULT NULL,
  `buyer_id` int NOT NULL,
  `claim_id` int NOT NULL AUTO_INCREMENT,
  `claimed_kg` decimal(10,2) NOT NULL,
  `pre_order_id` int NOT NULL,
  `refund_amount` decimal(15,2) DEFAULT NULL,
  `reviewed_by` int DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `admin_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `video_url` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `photo_urls` varchar(2000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` enum('APPROVED','PENDING','REJECTED') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`claim_id`),
  KEY `idx_damage_claim_pre_order` (`pre_order_id`),
  KEY `idx_damage_claim_status` (`status`),
  KEY `FKa0mf1hecgrugrtvaf8m9kjwwa` (`buyer_id`),
  KEY `FKnlhqidmoamdfo5m0wq39k231r` (`reviewed_by`),
  CONSTRAINT `FK7a95wd3levdj6rntnkp98nsjo` FOREIGN KEY (`pre_order_id`) REFERENCES `pre_orders` (`pre_order_id`),
  CONSTRAINT `FKa0mf1hecgrugrtvaf8m9kjwwa` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKnlhqidmoamdfo5m0wq39k231r` FOREIGN KEY (`reviewed_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `pre_orders`;
CREATE TABLE `pre_orders` (
  `buyer_id` int NOT NULL,
  `campaign_id` int NOT NULL,
  `cod_reserved_amount` decimal(15,2) DEFAULT NULL,
  `crate_quantity` int NOT NULL,
  `deposit_amount` decimal(15,2) NOT NULL,
  `hub_delivery_pay` decimal(15,2) DEFAULT NULL,
  `hub_id` int DEFAULT NULL,
  `hub_issue_crates` int DEFAULT NULL,
  `original_crate_quantity` int DEFAULT NULL,
  `pickup_remind_count` int DEFAULT NULL,
  `pre_order_id` int NOT NULL AUTO_INCREMENT,
  `remaining_amount` decimal(15,2) NOT NULL,
  `retry_count` int DEFAULT NULL,
  `return_to_hub_required` bit(1) DEFAULT NULL,
  `shipper_id` int DEFAULT NULL,
  `shipper_income_amount` decimal(15,2) DEFAULT NULL,
  `shipping_base_fee` decimal(38,2) DEFAULT NULL,
  `shipping_discount_amount` decimal(38,2) DEFAULT NULL,
  `shipping_distance_km` double DEFAULT NULL,
  `shipping_fee` decimal(38,2) DEFAULT NULL,
  `shipping_latitude` double DEFAULT NULL,
  `shipping_longitude` double DEFAULT NULL,
  `shortfall_refund_amount` decimal(15,2) DEFAULT NULL,
  `source_registration_id` int DEFAULT NULL,
  `total_amount` decimal(15,2) NOT NULL,
  `total_kg` decimal(12,2) NOT NULL,
  `unit_price` decimal(15,2) NOT NULL,
  `cancelled_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `delivered_at` datetime(6) DEFAULT NULL,
  `deposit_paid_at` datetime(6) DEFAULT NULL,
  `hub_received_at` datetime(6) DEFAULT NULL,
  `packed_at` datetime(6) DEFAULT NULL,
  `picked_up_at` datetime(6) DEFAULT NULL,
  `pickup_reminded_at` datetime(6) DEFAULT NULL,
  `ready_at` datetime(6) DEFAULT NULL,
  `return_handed_over_at` datetime(6) DEFAULT NULL,
  `returned_to_hub_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `crate_size` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL,
  `fulfillment_method` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `recipient_phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `code` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `delivery_zone` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `qr_code` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `recipient_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `delivery_ward` varchar(150) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cancel_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `fail_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `hub_issue_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `return_rejected_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `shipping_address` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `crate_weights` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `packed_crates` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `hub_received_by` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `pod_image_url` text COLLATE utf8mb4_unicode_ci,
  `returned_to_hub_by` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`pre_order_id`),
  UNIQUE KEY `UK3yngvw5ww8ntwcub88ikkcn11` (`code`),
  KEY `idx_pre_order_campaign_status` (`campaign_id`,`status`),
  KEY `idx_pre_order_buyer` (`buyer_id`),
  KEY `FKt14tc4mascmofio4falc3mqdo` (`hub_id`),
  KEY `FK6j9brrs1dxl41mdnl8cml5g3d` (`shipper_id`),
  KEY `FKfy9c0m7i49ushpkix1soo3swh` (`source_registration_id`),
  CONSTRAINT `FK6j9brrs1dxl41mdnl8cml5g3d` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKe79m5pl9he7kmoqevopblhty7` FOREIGN KEY (`campaign_id`) REFERENCES `campaigns` (`campaign_id`),
  CONSTRAINT `FKfy9c0m7i49ushpkix1soo3swh` FOREIGN KEY (`source_registration_id`) REFERENCES `campaign_farm_registrations` (`registration_id`),
  CONSTRAINT `FKsocydu98fsw0ffj13g28ttla2` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKt14tc4mascmofio4falc3mqdo` FOREIGN KEY (`hub_id`) REFERENCES `delivery_hubs` (`hub_id`),
  CONSTRAINT `pre_orders_chk_1` CHECK ((`crate_size` in (_utf8mb4'KG_3',_utf8mb4'KG_5',_utf8mb4'KG_10',_utf8mb4'KG_15',_utf8mb4'KG_20',_utf8mb4'KG_50'))),
  CONSTRAINT `pre_orders_chk_2` CHECK ((`status` in (_utf8mb4'PENDING',_utf8mb4'DEPOSIT_PAID',_utf8mb4'PROCESSING',_utf8mb4'READY',_utf8mb4'SHIPPING',_utf8mb4'DELIVERED',_utf8mb4'CANCELLED',_utf8mb4'FAILED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `product_allergens`;
CREATE TABLE `product_allergens` (
  `allergen_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `product_id` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK95v23b3wm2nnbjks4up3gwvkg` (`allergen_id`),
  KEY `FKps3ek2a1xvrk0h8dqaqn29hb1` (`product_id`),
  CONSTRAINT `FK95v23b3wm2nnbjks4up3gwvkg` FOREIGN KEY (`allergen_id`) REFERENCES `allergens` (`id`),
  CONSTRAINT `FKps3ek2a1xvrk0h8dqaqn29hb1` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `product_combo`;
CREATE TABLE `product_combo` (
  `combo_id` int NOT NULL,
  `product_combo_id` int NOT NULL AUTO_INCREMENT,
  `product_id` int NOT NULL,
  `product_quantity` int DEFAULT NULL,
  PRIMARY KEY (`product_combo_id`),
  KEY `FK5xvho7n3rh7crh9opmqa1m4iw` (`combo_id`),
  KEY `FK1c0ym4ftbabj94de77ye3kpu7` (`product_id`),
  CONSTRAINT `FK1c0ym4ftbabj94de77ye3kpu7` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FK5xvho7n3rh7crh9opmqa1m4iw` FOREIGN KEY (`combo_id`) REFERENCES `build_combos` (`combo_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `product_images`;
CREATE TABLE `product_images` (
  `display_order` int DEFAULT NULL,
  `is_approved` bit(1) NOT NULL DEFAULT b'1',
  `is_flagged` bit(1) NOT NULL DEFAULT b'0',
  `is_primary` bit(1) DEFAULT NULL,
  `product_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `flag_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `image_url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKqnq71xsohugpqwf3c9gxmsuy` (`product_id`),
  CONSTRAINT `FKqnq71xsohugpqwf3c9gxmsuy` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `product_mystery`;
CREATE TABLE `product_mystery` (
  `mystery_id` int NOT NULL,
  `product_id` int NOT NULL,
  `product_mystery_id` int NOT NULL AUTO_INCREMENT,
  `product_quantity` int DEFAULT NULL,
  PRIMARY KEY (`product_mystery_id`),
  KEY `FKm869lltgm0ox1hbbrx3n4l65h` (`mystery_id`),
  KEY `FKg65228ygkkn88ox7326xcm51g` (`product_id`),
  CONSTRAINT `FKg65228ygkkn88ox7326xcm51g` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FKm869lltgm0ox1hbbrx3n4l65h` FOREIGN KEY (`mystery_id`) REFERENCES `mystery_boxes` (`mystery_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `products`;
CREATE TABLE `products` (
  `category_id` int DEFAULT NULL,
  `discount_percent` int DEFAULT NULL,
  `expiry_date` date DEFAULT NULL,
  `product_id` int NOT NULL AUTO_INCREMENT,
  `selling_price` decimal(38,2) DEFAULT NULL,
  `shop_id` int NOT NULL,
  `stock_quantity` int DEFAULT NULL,
  `discount_end_date` datetime(6) DEFAULT NULL,
  `discount_start_date` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `origin` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` text COLLATE utf8mb4_unicode_ci,
  `product_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `reject_reason` text COLLATE utf8mb4_unicode_ci,
  `status` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `unit` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`product_id`),
  KEY `FKog2rp4qthbtt2lfyhfo32lsw9` (`category_id`),
  KEY `FK2nwen8vfrq31slojk8bxj97pq` (`shop_id`),
  CONSTRAINT `FK2nwen8vfrq31slojk8bxj97pq` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKog2rp4qthbtt2lfyhfo32lsw9` FOREIGN KEY (`category_id`) REFERENCES `categories` (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `profile_update_requests`;
CREATE TABLE `profile_update_requests` (
  `buyer_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `confirmed_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `extracted_diff` longtext COLLATE utf8mb4_unicode_ci,
  `raw_input_text` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`id`),
  KEY `FK5ts6ytas2jnufj04sf1y16npv` (`buyer_id`),
  CONSTRAINT `FK5ts6ytas2jnufj04sf1y16npv` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `referral_attributions`;
CREATE TABLE `referral_attributions` (
  `buyer_id` int NOT NULL,
  `converted_order_count` int NOT NULL,
  `max_conversions` int NOT NULL,
  `referrer_id` int NOT NULL,
  `target_id` int NOT NULL,
  `attributed_at` datetime(6) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `referral_link_id` bigint NOT NULL,
  `status` enum('ACTIVE','EXHAUSTED','EXPIRED') COLLATE utf8mb4_unicode_ci NOT NULL,
  `target_type` enum('BUILD_COMBO','MYSTERY_BOX','PRODUCT','SHOP') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_attr_buyer_target` (`buyer_id`,`target_type`,`target_id`,`status`),
  KEY `idx_attr_expires` (`expires_at`),
  KEY `FKpwdt9563o7nod2ugacvw82rdf` (`referral_link_id`),
  KEY `FKbs4po317i1efe0csok77mshlo` (`referrer_id`),
  CONSTRAINT `FK2meilp9ejve7qh6l9pqrdll3t` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKbs4po317i1efe0csok77mshlo` FOREIGN KEY (`referrer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKpwdt9563o7nod2ugacvw82rdf` FOREIGN KEY (`referral_link_id`) REFERENCES `referral_links` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `referral_clicks`;
CREATE TABLE `referral_clicks` (
  `buyer_id` int DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `referral_link_id` bigint NOT NULL,
  `ip_address` varchar(45) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `user_agent` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_click_link_created` (`referral_link_id`,`created_at`),
  KEY `FKp046qahled9hhrbq9kq49pnda` (`buyer_id`),
  CONSTRAINT `FKh3vjtj0hclxc3rrek5ah8x9f3` FOREIGN KEY (`referral_link_id`) REFERENCES `referral_links` (`id`),
  CONSTRAINT `FKp046qahled9hhrbq9kq49pnda` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `referral_commissions`;
CREATE TABLE `referral_commissions` (
  `base_amount` decimal(15,2) NOT NULL,
  `buyer_id` int NOT NULL,
  `commission_amount` decimal(15,2) NOT NULL,
  `commission_rate` decimal(5,2) NOT NULL,
  `order_detail_id` int NOT NULL,
  `order_id` int NOT NULL,
  `referrer_id` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `referral_attribution_id` bigint DEFAULT NULL,
  `referral_link_id` bigint NOT NULL,
  `settled_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `status` enum('CANCELLED','COMPLETED','PENDING') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ref_comm_order_detail` (`order_detail_id`),
  KEY `idx_ref_comm_order` (`order_id`),
  KEY `idx_ref_comm_referrer` (`referrer_id`),
  KEY `idx_ref_comm_status` (`status`),
  KEY `FKqqrvpt8dne25j7jsuee00e7vg` (`buyer_id`),
  KEY `FKpy2fgr3828p1eirnx4ey2w5w0` (`referral_attribution_id`),
  KEY `FKj6mru4xsgp4eyq65pta64l2dt` (`referral_link_id`),
  CONSTRAINT `FK4fqhqr61dtx6230bvey3tqn12` FOREIGN KEY (`order_detail_id`) REFERENCES `order_details` (`order_detail_id`),
  CONSTRAINT `FKj6mru4xsgp4eyq65pta64l2dt` FOREIGN KEY (`referral_link_id`) REFERENCES `referral_links` (`id`),
  CONSTRAINT `FKlcgac674wj1kylhogfn1aaukb` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`),
  CONSTRAINT `FKmkiciqltp1k1hyj0om2i9ac3d` FOREIGN KEY (`referrer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKpy2fgr3828p1eirnx4ey2w5w0` FOREIGN KEY (`referral_attribution_id`) REFERENCES `referral_attributions` (`id`),
  CONSTRAINT `FKqqrvpt8dne25j7jsuee00e7vg` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `referral_links`;
CREATE TABLE `referral_links` (
  `clicks_count` int NOT NULL,
  `commission_rate` decimal(5,2) DEFAULT NULL,
  `is_active` bit(1) NOT NULL,
  `referrer_id` int NOT NULL,
  `target_id` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) DEFAULT NULL,
  `referral_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `target_type` enum('BUILD_COMBO','MYSTERY_BOX','PRODUCT','SHOP') COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ref_code` (`referral_code`),
  UNIQUE KEY `uk_referrer_target` (`referrer_id`,`target_type`,`target_id`),
  KEY `idx_ref_code` (`referral_code`),
  KEY `idx_ref_referrer` (`referrer_id`),
  CONSTRAINT `FKs79dvti0g7s48byk9jas1li8` FOREIGN KEY (`referrer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `return_requests`;
CREATE TABLE `return_requests` (
  `buyer_id` int NOT NULL,
  `is_return_goods` bit(1) DEFAULT NULL,
  `is_shipping_fee_paid` bit(1) DEFAULT NULL,
  `order_detail_id` int NOT NULL,
  `refund_amount` decimal(38,2) DEFAULT NULL,
  `return_id` int NOT NULL AUTO_INCREMENT,
  `return_shipping_fee` decimal(38,2) DEFAULT NULL,
  `risk_flag_resolved` bit(1) DEFAULT NULL,
  `shipper_id` int DEFAULT NULL,
  `shop_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `picked_up_at` datetime(6) DEFAULT NULL,
  `returned_at` datetime(6) DEFAULT NULL,
  `risk_flag_resolved_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `shipping_payment_method` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `risk_flag_resolution_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `admin_remark` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `shop_response` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('ADMIN_APPROVED','APPROVED','CANCELLED','COMPLETED','DISPUTED','PENDING','REJECTED','RETURN_DELIVERED','RETURN_FAILED','RETURN_PICKED_UP','RETURN_SHIPPING','SHOP_APPROVED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`return_id`),
  KEY `FK2x5c7kwyx72wwpm68d19xkoey` (`buyer_id`),
  KEY `FKchd0thli7nmuccsg3kjj6ec4x` (`order_detail_id`),
  KEY `FKdi5uba913al35ejdrbdj016rk` (`shipper_id`),
  KEY `FKfjrhk8sai6kg0kbk2o13jwxt2` (`shop_id`),
  CONSTRAINT `FK2x5c7kwyx72wwpm68d19xkoey` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKchd0thli7nmuccsg3kjj6ec4x` FOREIGN KEY (`order_detail_id`) REFERENCES `order_details` (`order_detail_id`),
  CONSTRAINT `FKdi5uba913al35ejdrbdj016rk` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKfjrhk8sai6kg0kbk2o13jwxt2` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `review_reactions`;
CREATE TABLE `review_reactions` (
  `buyer_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `review_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `reaction_type` enum('DISLIKE','LIKE') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKagr32pdbkumqgp815prhhfo9d` (`buyer_id`),
  KEY `FKji3edp610yvsra9yyt29rgm9u` (`review_id`),
  CONSTRAINT `FKagr32pdbkumqgp815prhhfo9d` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKji3edp610yvsra9yyt29rgm9u` FOREIGN KEY (`review_id`) REFERENCES `reviews` (`review_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `reviews`;
CREATE TABLE `reviews` (
  `buyer_id` int NOT NULL,
  `combo_id` int DEFAULT NULL,
  `mystery_id` int DEFAULT NULL,
  `order_detail_id` int DEFAULT NULL,
  `product_id` int DEFAULT NULL,
  `rating_star` decimal(38,2) DEFAULT NULL,
  `review_id` int NOT NULL AUTO_INCREMENT,
  `shop_id` int DEFAULT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  `evidence` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `comment` text COLLATE utf8mb4_unicode_ci,
  `reply_from_shop` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`review_id`),
  KEY `FKd56v67w657bxxni0jae1y0fiu` (`combo_id`),
  KEY `FK2noibxu5e960l1c3wk929342s` (`buyer_id`),
  KEY `FKst85t8aalirodrny444ny6jsa` (`mystery_id`),
  KEY `FKa6fy7npl2qi9nu2fo9igepm9k` (`order_detail_id`),
  KEY `FKpl51cejpw4gy5swfar8br9ngi` (`product_id`),
  KEY `FKf7htnh5cn6mc1iap59afgwjl5` (`shop_id`),
  CONSTRAINT `FK2noibxu5e960l1c3wk929342s` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKa6fy7npl2qi9nu2fo9igepm9k` FOREIGN KEY (`order_detail_id`) REFERENCES `order_details` (`order_detail_id`),
  CONSTRAINT `FKd56v67w657bxxni0jae1y0fiu` FOREIGN KEY (`combo_id`) REFERENCES `build_combos` (`combo_id`),
  CONSTRAINT `FKf7htnh5cn6mc1iap59afgwjl5` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKpl51cejpw4gy5swfar8br9ngi` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`),
  CONSTRAINT `FKst85t8aalirodrny444ny6jsa` FOREIGN KEY (`mystery_id`) REFERENCES `mystery_boxes` (`mystery_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `roles`;
CREATE TABLE `roles` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `saved_addresses`;
CREATE TABLE `saved_addresses` (
  `is_active` bit(1) NOT NULL,
  `is_default` bit(1) NOT NULL,
  `latitude` double DEFAULT NULL,
  `longitude` double DEFAULT NULL,
  `user_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) DEFAULT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `label` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `recipient_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `address` text COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKu4i2opv686b8g0c943yqvm46` (`user_id`),
  CONSTRAINT `FKu4i2opv686b8g0c943yqvm46` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `shipper_locations`;
CREATE TABLE `shipper_locations` (
  `gps_off` bit(1) DEFAULT NULL,
  `hub_trip_id` int DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `latitude` double DEFAULT NULL,
  `longitude` double DEFAULT NULL,
  `online` bit(1) DEFAULT NULL,
  `order_id` int DEFAULT NULL,
  `shipper_id` int NOT NULL,
  `last_seen_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `delivery_phase` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK4bd3ui80p0a0tsrrhvlal9oql` (`hub_trip_id`),
  KEY `FKl493mn7xvjnpfo8lrtgiqsjan` (`order_id`),
  KEY `FKai8s7ee3y9lcoblsvoi42d3ku` (`shipper_id`),
  CONSTRAINT `FK4bd3ui80p0a0tsrrhvlal9oql` FOREIGN KEY (`hub_trip_id`) REFERENCES `hub_trips` (`trip_id`),
  CONSTRAINT `FKai8s7ee3y9lcoblsvoi42d3ku` FOREIGN KEY (`shipper_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKl493mn7xvjnpfo8lrtgiqsjan` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `transactions`;
CREATE TABLE `transactions` (
  `amount` decimal(38,2) DEFAULT NULL,
  `balance_after` decimal(38,2) DEFAULT NULL,
  `payment_id` int NOT NULL,
  `transaction_id` int NOT NULL AUTO_INCREMENT,
  `content` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payment_gateway` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reference_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('FAILED','PENDING','SUCCESS') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `transaction_type` enum('COMMISSION','DEPOSIT','PAYMENT','REFUND','WITHDRAW') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`transaction_id`),
  KEY `FKmt44qv8av8abvaqb5nbhjnmi2` (`payment_id`),
  CONSTRAINT `FKmt44qv8av8abvaqb5nbhjnmi2` FOREIGN KEY (`payment_id`) REFERENCES `payments` (`payment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `user_allergies`;
CREATE TABLE `user_allergies` (
  `allergen_id` int NOT NULL,
  `buyer_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  PRIMARY KEY (`id`),
  KEY `FK1enk7uwa8v1og9dil92khav7i` (`allergen_id`),
  KEY `FKee9oa7hwfervje4ggta9uok0g` (`buyer_id`),
  CONSTRAINT `FK1enk7uwa8v1og9dil92khav7i` FOREIGN KEY (`allergen_id`) REFERENCES `allergens` (`id`),
  CONSTRAINT `FKee9oa7hwfervje4ggta9uok0g` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `user_bank_accounts`;
CREATE TABLE `user_bank_accounts` (
  `id` int NOT NULL AUTO_INCREMENT,
  `is_default` bit(1) NOT NULL,
  `user_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `bank_account_number` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `bank_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `bank_account_holder` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKndnjcihxy2pntu4qa16briv1q` (`user_id`),
  CONSTRAINT `FKndnjcihxy2pntu4qa16briv1q` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `user_device_tokens`;
CREATE TABLE `user_device_tokens` (
  `is_active` bit(1) NOT NULL,
  `user_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `last_used_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `platform` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `token_type` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `device_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `device_token` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_device_token` (`device_token`),
  KEY `idx_user_active` (`user_id`,`is_active`),
  CONSTRAINT `FKevk16cemgy1bwx5s0d6oa8x41` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `user_health_conditions`;
CREATE TABLE `user_health_conditions` (
  `buyer_id` int NOT NULL,
  `condition_id` int NOT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  PRIMARY KEY (`id`),
  KEY `FKiqy57cw9p2fnpcrqn1qy99ti5` (`buyer_id`),
  KEY `FKap2884qlcl1cgtf5cbwoiawfv` (`condition_id`),
  CONSTRAINT `FKap2884qlcl1cgtf5cbwoiawfv` FOREIGN KEY (`condition_id`) REFERENCES `health_conditions` (`id`),
  CONSTRAINT `FKiqy57cw9p2fnpcrqn1qy99ti5` FOREIGN KEY (`buyer_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `user_notifications`;
CREATE TABLE `user_notifications` (
  `id` int NOT NULL AUTO_INCREMENT,
  `is_deleted` bit(1) DEFAULT NULL,
  `is_read` bit(1) DEFAULT NULL,
  `notification_id` int NOT NULL,
  `user_id` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKovvx0ab3h8s9lrm6fppuadn7d` (`notification_id`),
  KEY `FK9f86wonnl11hos1cuf5fibutl` (`user_id`),
  CONSTRAINT `FK9f86wonnl11hos1cuf5fibutl` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKovvx0ab3h8s9lrm6fppuadn7d` FOREIGN KEY (`notification_id`) REFERENCES `notifications` (`noti_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `users`;
CREATE TABLE `users` (
  `id` int NOT NULL AUTO_INCREMENT,
  `loyalty_points` decimal(38,2) DEFAULT NULL,
  `managed_campaign_id` int DEFAULT NULL,
  `managed_hub_id` int DEFAULT NULL,
  `rating_average` double DEFAULT NULL,
  `role_id` int DEFAULT NULL,
  `shop_active` bit(1) DEFAULT NULL,
  `shop_latitude` double DEFAULT NULL,
  `shop_longitude` double DEFAULT NULL,
  `total_rescued_weight` decimal(38,2) DEFAULT NULL,
  `create_at` datetime(6) DEFAULT NULL,
  `locked_at` datetime(6) DEFAULT NULL,
  `update_at` datetime(6) DEFAULT NULL,
  `license_class` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `cccd` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `vehicle_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `phone_number` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `achievement` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `address` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account_holder` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `email` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `full_name` text COLLATE utf8mb4_unicode_ci,
  `google_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `license` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `license_image_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `logo_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `password` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `shop_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `vehicle_doc_image_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `vehicle_number` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `diet_preference` enum('NON_VEGETARIAN','VEGAN','VEGETARIAN') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('ACTIVE','INACTIVE','LOCKED','PENDING') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6dotkott2kjsp8vw4d0m25fb7` (`email`),
  UNIQUE KEY `UKovh8xmu9ac27t18m56gri58i1` (`google_id`),
  KEY `FK87ikd5es45jwcxch1o70ohnob` (`managed_campaign_id`),
  KEY `FKb0evvqmt76xa7a4yfhfpc2taj` (`managed_hub_id`),
  KEY `FKp56c1712k691lhsyewcssf40f` (`role_id`),
  CONSTRAINT `FK87ikd5es45jwcxch1o70ohnob` FOREIGN KEY (`managed_campaign_id`) REFERENCES `campaigns` (`campaign_id`),
  CONSTRAINT `FKb0evvqmt76xa7a4yfhfpc2taj` FOREIGN KEY (`managed_hub_id`) REFERENCES `delivery_hubs` (`hub_id`),
  CONSTRAINT `FKp56c1712k691lhsyewcssf40f` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `voucher_usages`;
CREATE TABLE `voucher_usages` (
  `discount_amount` decimal(38,2) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `order_id` int NOT NULL,
  `user_id` int NOT NULL,
  `voucher_id` int NOT NULL,
  `used_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKc6ctsyf63q19vkjb6k3lrecev` (`order_id`),
  KEY `FKayocv8v53p94c3jr2ookjd4jq` (`user_id`),
  KEY `FKguvf95urdn2namu0hgiasgttx` (`voucher_id`),
  CONSTRAINT `FKayocv8v53p94c3jr2ookjd4jq` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKc6ctsyf63q19vkjb6k3lrecev` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`),
  CONSTRAINT `FKguvf95urdn2namu0hgiasgttx` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `voucher_users`;
CREATE TABLE `voucher_users` (
  `id` int NOT NULL AUTO_INCREMENT,
  `quantity` int DEFAULT NULL,
  `quantity_used` int DEFAULT NULL,
  `user_id` int NOT NULL,
  `voucher_id` int NOT NULL,
  `claim_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voucher_user` (`user_id`,`voucher_id`),
  KEY `FKhch97p4o3m93b69juyxcm58j6` (`voucher_id`),
  CONSTRAINT `FKgcq0hnw08m7r3kkg82ggxi40i` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKhch97p4o3m93b69juyxcm58j6` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `vouchers`;
CREATE TABLE `vouchers` (
  `active` bit(1) DEFAULT NULL,
  `auto_created_from_order_id` int DEFAULT NULL,
  `claim_limit` int DEFAULT NULL,
  `claimed_count` int DEFAULT NULL,
  `discount_value` decimal(38,2) DEFAULT NULL,
  `max_discount` decimal(38,2) DEFAULT NULL,
  `min_order_value` decimal(38,2) DEFAULT NULL,
  `per_user_limit` int DEFAULT NULL,
  `shop_id` int NOT NULL,
  `usage_limit` int DEFAULT NULL,
  `used_count` int DEFAULT NULL,
  `voucher_id` int NOT NULL AUTO_INCREMENT,
  `create_at` datetime(6) DEFAULT NULL,
  `expiry_date` datetime(6) DEFAULT NULL,
  `voucher_code` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `auto_created_reason` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voucher_scope` enum('PLATFORM','SHOP','SYSTEM','WELCOME') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voucher_target` enum('ITEM','ORDER','SHIPPING','SHOP') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voucher_type` enum('FIXED_AMOUNT','FREE_SHIPPING','PERCENTAGE') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`voucher_id`),
  KEY `FK5i8v6m9wrwtu0ig59551qdl3i` (`shop_id`),
  CONSTRAINT `FK5i8v6m9wrwtu0ig59551qdl3i` FOREIGN KEY (`shop_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `wallet_topups`;
CREATE TABLE `wallet_topups` (
  `amount` decimal(38,2) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `wallet_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `paid_at` datetime(6) DEFAULT NULL,
  `payos_order_code` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `checkout_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('CANCELLED','PAID','PENDING') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKj7r0cfd233lvugh75igx8uau8` (`payos_order_code`),
  KEY `FKgcabh1c5wnt2ot4j1jgfuvgh9` (`wallet_id`),
  CONSTRAINT `FKgcabh1c5wnt2ot4j1jgfuvgh9` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`wallet_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `wallet_transactions`;
CREATE TABLE `wallet_transactions` (
  `amount` decimal(15,2) NOT NULL,
  `balance_after` decimal(15,2) NOT NULL,
  `frozen_after` decimal(15,2) DEFAULT NULL,
  `order_id` int DEFAULT NULL,
  `wallet_id` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `referral_commission_id` bigint DEFAULT NULL,
  `type` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK9c0ygp3t94hsn1hogj0p6tvi3` (`referral_commission_id`),
  KEY `idx_wallet_tx_wallet_created` (`wallet_id`,`created_at`),
  KEY `idx_wallet_tx_order` (`order_id`),
  KEY `idx_wallet_tx_ref_comm` (`referral_commission_id`),
  CONSTRAINT `FK8seu7b87ifqi09ghhssusmb0x` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`wallet_id`),
  CONSTRAINT `FKetfi6nehbld4k4ma3oshxpp8j` FOREIGN KEY (`order_id`) REFERENCES `orders` (`order_id`),
  CONSTRAINT `wallet_transactions_chk_1` CHECK ((`type` in (_utf8mb4'SHOP_INCOME',_utf8mb4'SHIPPER_INCOME',_utf8mb4'PLATFORM_FARMER_FEE',_utf8mb4'PLATFORM_SHIPPER_FEE',_utf8mb4'PLATFORM_VOUCHER_SUBSIDY',_utf8mb4'PLATFORM_FREESHIP_SUBSIDY',_utf8mb4'COD_CASH_COLLECTED',_utf8mb4'COD_CASH_REMITTED',_utf8mb4'SHOP_INCOME_HOLD',_utf8mb4'SHIPPER_INCOME_HOLD',_utf8mb4'PLATFORM_INCOME_HOLD',_utf8mb4'HOLD_RELEASED',_utf8mb4'HOLD_CANCELLED',_utf8mb4'BUYER_REFUND',_utf8mb4'SHOP_REFUND_DEDUCT',_utf8mb4'PLATFORM_REFUND_DEDUCT',_utf8mb4'SHOP_RETURN_SHIPPING_DEDUCT',_utf8mb4'SHOP_RETURN_SHIPPING_REFUND',_utf8mb4'COD_RESERVED',_utf8mb4'COD_RESERVE_RELEASED',_utf8mb4'TOP_UP',_utf8mb4'WITHDRAW_REQUESTED',_utf8mb4'WITHDRAW_REFUNDED',_utf8mb4'CAMPAIGN_DEPOSIT_HOLD',_utf8mb4'CAMPAIGN_DEPOSIT_RELEASED',_utf8mb4'CAMPAIGN_DEPOSIT_REFUNDED',_utf8mb4'CAMPAIGN_REMAINING_COLLECTED',_utf8mb4'CAMPAIGN_FARM_INCOME',_utf8mb4'CAMPAIGN_FARM_PAYOUT',_utf8mb4'CAMPAIGN_SHIPPER_PAYOUT',_utf8mb4'ORDER_WALLET_PAYMENT',_utf8mb4'ORDER_WALLET_REFUND',_utf8mb4'CAMPAIGN_DEPOSIT_WALLET_PAID',_utf8mb4'CAMPAIGN_DEPOSIT_WALLET_REFUND',_utf8mb4'CAMPAIGN_DAMAGE_COMPENSATION',_utf8mb4'CAMPAIGN_DAMAGE_REFUND',_utf8mb4'HUB_TRIP_DAMAGE_DEDUCT',_utf8mb4'HUB_TRIP_DAMAGE_COMPENSATION',_utf8mb4'REFERRAL_COMMISSION')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `wallets`;
CREATE TABLE `wallets` (
  `cod_reserved` decimal(38,2) DEFAULT NULL,
  `commission_wallet` decimal(38,2) DEFAULT NULL,
  `frozen_balance` decimal(38,2) DEFAULT NULL,
  `total_balance` decimal(38,2) DEFAULT NULL,
  `total_revenue_all_time` decimal(38,2) DEFAULT NULL,
  `total_withdrawn` decimal(38,2) DEFAULT NULL,
  `user_id` int NOT NULL,
  `wallet_id` int NOT NULL AUTO_INCREMENT,
  `create_at` datetime(6) DEFAULT NULL,
  `update_at` datetime(6) DEFAULT NULL,
  `type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('ACTIVE','FROZEN','INACTIVE') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`wallet_id`),
  KEY `FKc1foyisidw7wqqrkamafuwn4e` (`user_id`),
  CONSTRAINT `FKc1foyisidw7wqqrkamafuwn4e` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

DROP TABLE IF EXISTS `withdraw_requests`;
CREATE TABLE `withdraw_requests` (
  `admin_id` int DEFAULT NULL,
  `amount` decimal(38,2) DEFAULT NULL,
  `fee` decimal(38,2) DEFAULT NULL,
  `receive_amount` decimal(38,2) DEFAULT NULL,
  `request_id` int NOT NULL AUTO_INCREMENT,
  `wallet_id` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `payout_at` datetime(6) DEFAULT NULL,
  `processed_at` datetime(6) DEFAULT NULL,
  `admin_note` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account_holder` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account_number` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payout_checkout_url` text COLLATE utf8mb4_unicode_ci,
  `payout_message` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payout_order_code` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payout_provider` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payout_qr_url` text COLLATE utf8mb4_unicode_ci,
  `payout_transaction_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payout_status` enum('FAILED','PENDING','PROCESSING','SUCCESS') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` enum('APPROVED','COMPLETED','FAILED','PENDING','REJECTED') COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`request_id`),
  KEY `FKofvg6jjm70i73jfffj4ivhaf` (`admin_id`),
  KEY `FK5vx22tfga0q5qi2k0fmh3tt4o` (`wallet_id`),
  CONSTRAINT `FK5vx22tfga0q5qi2k0fmh3tt4o` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`wallet_id`),
  CONSTRAINT `FKofvg6jjm70i73jfffj4ivhaf` FOREIGN KEY (`admin_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Kiểm tra nhanh sau khi chạy: kết quả mong đợi total_tables_created = 70
SELECT COUNT(*) AS total_tables_created
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_type = 'BASE TABLE';
