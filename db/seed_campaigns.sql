-- File seed sạch: xóa hết chiến dịch cũ, chỉ giữ đúng 2 chiến dịch THRESHOLD_MET (có thể kêu gọi xe)
-- Mỗi chiến dịch có:
--   + 1 đơn xa mọi hub > 20km (Chưa chia hub)
--   + Các đơn gắn source_registration_id tới cả lô gấp (DAYS_2_3) và lô thường (DAYS_5_6)
-- Chạy sau khi đã chạy seed_hcm_two_flows.sql

USE DB_CapNong;

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE hub_trips;
TRUNCATE TABLE campaign_deposits;
TRUNCATE TABLE pre_orders;
TRUNCATE TABLE campaign_farm_registrations;
TRUNCATE TABLE campaigns;
SET FOREIGN_KEY_CHECKS = 1;

SET @now   := NOW();
SET @today := CURDATE();
SELECT id INTO @admin FROM users WHERE email = 'admin@gmail.com' LIMIT 1;

SET @site_name := 'Điểm tập kết Nông sản Hóc Môn';
SET @site_addr := '22/4 Quốc lộ 22, Xã Xuân Thới Sơn, Huyện Hóc Môn, TP. Hồ Chí Minh';
SET @site_lat  := 10.8840;
SET @site_lon  := 106.5940;

-- ============================================================================
-- CHIẾN DỊCH 1: SEED-XE-01 - Giải cứu Bưởi da xanh Bến Tre (THRESHOLD_MET)
-- ============================================================================
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('SEED-XE-01', 'Giải cứu Bưởi da xanh Bến Tre', 'Bưởi da xanh',
 '<p>Bưởi da xanh Bến Tre đạt chuẩn VietGAP, có cả hàng chín gấp (2–3 ngày) và hàng thường (5–6 ngày), sẵn sàng điều phối xe.</p>',
 3, 'Vụ Đông 2026', 3000, 1200, 22000, 0.3000,
 @now - INTERVAL 7 DAY, @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY, @today, @today + INTERVAL 3 DAY, @today + INTERVAL 5 DAY, @today + INTERVAL 1 DAY,
 @site_name, @site_addr, @site_lat, @site_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 8 DAY, @now);

SET @camp1 := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp1;

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp1, s.id, v.kg, @today, NULL, 'APPROVED', NULL, @now - INTERVAL 2 DAY, 'Bưởi da xanh', '',
       22000, 22000, 1, v.tier, v.kg, @now - INTERVAL 5 DAY, @now
FROM users s
JOIN (
    SELECT 'shop1@gmail.com' AS email, 490 AS kg, 'DAYS_2_3' AS tier
    UNION ALL SELECT 'shop2@gmail.com', 540, 'DAYS_5_6'
    UNION ALL SELECT 'shop3@gmail.com', 470, 'DAYS_5_6'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

DROP TEMPORARY TABLE IF EXISTS tmp_seed_xe_1;
CREATE TEMPORARY TABLE tmp_seed_xe_1 (
    n INT, buyer INT, method VARCHAR(10), address VARCHAR(300), ward VARCHAR(150), lat DOUBLE, lon DOUBLE, kg INT, shop_email VARCHAR(100)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_seed_xe_1 VALUES
-- Hàng gấp (DAYS_2_3 -> shop1)
( 1, 1,'DELIVERY','20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh', 'Phường Trung Mỹ Tây', 10.8520,106.6200,150,'shop1@gmail.com'),
( 2, 2,'DELIVERY','55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 10', 10.8330,106.6660,180,'shop1@gmail.com'),
( 3, 3,'DELIVERY','9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 13', 10.8030,106.6480,160,'shop1@gmail.com'),
-- Hàng thường (DAYS_5_6 -> shop2, shop3)
( 4, 4,'DELIVERY','45 Tên Lửa, Phường An Lạc A, Quận Bình Tân, TP. Hồ Chí Minh', 'Phường An Lạc A', 10.7500,106.6140,140,'shop2@gmail.com'),
( 5, 5,'DELIVERY','208 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 21', 10.8040,106.7110,200,'shop2@gmail.com'),
( 6, 6,'DELIVERY','12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Trung', 10.8620,106.7760,200,'shop2@gmail.com'),
( 7, 7,'DELIVERY','101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Phú', 10.7390,106.7100,180,'shop3@gmail.com'),
( 8, 8,'DELIVERY','30 Nguyễn Hữu Thọ, Phường Tân Hưng, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Hưng', 10.7350,106.7040,170,'shop3@gmail.com'),
-- 1 đơn xa mọi hub > 20km: Chưa chia hub
( 9, 9,'DELIVERY','5 Lê Duẩn, Thị trấn Long Thành, Tỉnh Đồng Nai', 'Thị trấn Long Thành', 10.7800,106.9500, 70,'shop3@gmail.com'),
(10,10,'PICKUP',  NULL, NULL, NULL, NULL, 50,'shop3@gmail.com');

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('SEED-XE1-PO-', LPAD(t.n, 2, '0')), @camp1, b.id, reg.registration_id,
       CASE WHEN t.kg >= 50 THEN 'KG_50' WHEN t.kg >= 20 THEN 'KG_20' WHEN t.kg >= 10 THEN 'KG_10' ELSE 'KG_5' END,
       (t.kg DIV 50) + ((t.kg % 50) DIV 20) + (((t.kg % 50) % 20) DIV 10) + ((((t.kg % 50) % 20) % 10) DIV 5),
       CONCAT_WS(',',
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('50,', t.kg DIV 50)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('20,', (t.kg % 50) DIV 20)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('10,', ((t.kg % 50) % 20) DIV 10)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('5,', (((t.kg % 50) % 20) % 10) DIV 5)), '')
       ),
       t.kg, 22000, 22000 * t.kg, 0, 0,
       b.full_name, b.phone_number,
       IF(t.method = 'PICKUP', CONCAT('Nhận tại ', @site_name, ': ', @site_addr), t.address),
       IF(t.method = 'PICKUP', @site_lat, t.lat), IF(t.method = 'PICKUP', @site_lon, t.lon), t.method,
       t.ward,
       IF(t.method = 'PICKUP', NULL, ROUND(ST_Distance_Sphere(POINT(@site_lon, @site_lat), POINT(t.lon, t.lat)) / 1000 * 1.25, 1)),
       0, 0, 0, 0,
       'DEPOSIT_PAID', @now - INTERVAL (40 - t.n) HOUR, @now - INTERVAL (41 - t.n) HOUR, @now
FROM tmp_seed_xe_1 t
JOIN users b ON b.email = CONCAT('buyer', t.buyer, '@gmail.com') COLLATE utf8mb4_unicode_ci
JOIN users s ON s.email = t.shop_email COLLATE utf8mb4_unicode_ci
JOIN campaign_farm_registrations reg ON reg.campaign_id = @camp1 AND reg.shop_id = s.id;

-- ============================================================================
-- CHIẾN DỊCH 2: SEED-XE-02 - Giải cứu Thanh long ruột đỏ Long An (THRESHOLD_MET)
-- ============================================================================
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('SEED-XE-02', 'Giải cứu Thanh long ruột đỏ Long An', 'Thanh long ruột đỏ',
 '<p>Thanh long ruột đỏ Châu Thành - Long An chín mọng, có cả hàng gấp (2–3 ngày) và hàng thường (5–6 ngày), sẵn sàng gọi xe.</p>',
 3, 'Vụ Đông 2026', 2500, 1000, 14000, 0.3000,
 @now - INTERVAL 6 DAY, @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY, @today, @today + INTERVAL 3 DAY, @today + INTERVAL 5 DAY, @today + INTERVAL 1 DAY,
 @site_name, @site_addr, @site_lat, @site_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 7 DAY, @now);

SET @camp2 := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp2;

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp2, s.id, v.kg, @today, NULL, 'APPROVED', NULL, @now - INTERVAL 2 DAY, 'Thanh long ruột đỏ', '',
       14000, 14000, 1, v.tier, v.kg, @now - INTERVAL 5 DAY, @now
FROM users s
JOIN (
    SELECT 'shop1@gmail.com' AS email, 450 AS kg, 'DAYS_2_3' AS tier
    UNION ALL SELECT 'shop5@gmail.com', 700, 'DAYS_5_6'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

DROP TEMPORARY TABLE IF EXISTS tmp_seed_xe_2;
CREATE TEMPORARY TABLE tmp_seed_xe_2 (
    n INT, buyer INT, method VARCHAR(10), address VARCHAR(300), ward VARCHAR(150), lat DOUBLE, lon DOUBLE, kg INT, shop_email VARCHAR(100)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_seed_xe_2 VALUES
-- Hàng gấp (DAYS_2_3 -> shop1)
(1, 2,'DELIVERY','66 Trường Chinh, Phường Đông Hưng Thuận, Quận 12, TP. Hồ Chí Minh', 'Phường Đông Hưng Thuận', 10.8390,106.6250,150,'shop1@gmail.com'),
(2, 4,'DELIVERY','120 Phan Huy Ích, Phường 12, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 12', 10.8380,106.6580,180,'shop1@gmail.com'),
(3, 6,'DELIVERY','210 Cộng Hòa, Phường 12, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 12', 10.8040,106.6400,120,'shop1@gmail.com'),
-- Hàng thường (DAYS_5_6 -> shop5)
(4, 8,'DELIVERY','12 Hồ Học Lãm, Phường An Lạc, Quận Bình Tân, TP. Hồ Chí Minh', 'Phường An Lạc', 10.7390,106.6110,160,'shop5@gmail.com'),
(5,10,'DELIVERY','100 Điện Biên Phủ, Phường 25, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 25', 10.8000,106.7150,200,'shop5@gmail.com'),
(6, 3,'DELIVERY','1 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Bình Thọ', 10.8510,106.7680,140,'shop5@gmail.com'),
(7, 5,'DELIVERY','8 Huỳnh Tấn Phát, Phường Phú Thuận, Quận 7, TP. Hồ Chí Minh', 'Phường Phú Thuận', 10.7420,106.7280,140,'shop5@gmail.com'),
-- 1 đơn xa mọi hub > 20km: Chưa chia hub
(8, 7,'DELIVERY','5 Lê Duẩn, Thị trấn Long Thành, Tỉnh Đồng Nai', 'Thị trấn Long Thành', 10.7800,106.9500, 60,'shop5@gmail.com');

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('SEED-XE2-PO-', LPAD(t.n, 2, '0')), @camp2, b.id, reg.registration_id,
       CASE WHEN t.kg >= 50 THEN 'KG_50' WHEN t.kg >= 20 THEN 'KG_20' WHEN t.kg >= 10 THEN 'KG_10' ELSE 'KG_5' END,
       (t.kg DIV 50) + ((t.kg % 50) DIV 20) + (((t.kg % 50) % 20) DIV 10) + ((((t.kg % 50) % 20) % 10) DIV 5),
       CONCAT_WS(',',
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('50,', t.kg DIV 50)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('20,', (t.kg % 50) DIV 20)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('10,', ((t.kg % 50) % 20) DIV 10)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('5,', (((t.kg % 50) % 20) % 10) DIV 5)), '')
       ),
       t.kg, 14000, 14000 * t.kg, 0, 0,
       b.full_name, b.phone_number,
       t.address, t.lat, t.lon, t.method,
       t.ward,
       ROUND(ST_Distance_Sphere(POINT(@site_lon, @site_lat), POINT(t.lon, t.lat)) / 1000 * 1.25, 1),
       0, 0, 0, 0,
       'DEPOSIT_PAID', @now - INTERVAL (30 - t.n) HOUR, @now - INTERVAL (31 - t.n) HOUR, @now
FROM tmp_seed_xe_2 t
JOIN users b ON b.email = CONCAT('buyer', t.buyer, '@gmail.com') COLLATE utf8mb4_unicode_ci
JOIN users s ON s.email = t.shop_email COLLATE utf8mb4_unicode_ci
JOIN campaign_farm_registrations reg ON reg.campaign_id = @camp2 AND reg.shop_id = s.id;

-- Tính phí ship, tiền cọc 30%, tạo campaign_deposits và cập nhật booked_volume_kg cho cả 2 chiến dịch
UPDATE pre_orders p
   SET p.shipping_base_fee = CASE WHEN p.shipping_distance_km IS NULL THEN 0
                                  WHEN p.shipping_distance_km < 5 THEN 15000 WHEN p.shipping_distance_km <= 10 THEN 20000
                                  WHEN p.shipping_distance_km <= 20 THEN 30000 ELSE 30000 + CEIL(p.shipping_distance_km - 20) * 3000 END,
       p.shipping_fee = IF(p.fulfillment_method = 'PICKUP', 0,
                           IF(p.total_kg >= 50, 0, IF(p.total_kg >= 30, 25000, 35000))
                           + IF(p.shipping_distance_km IS NOT NULL AND p.shipping_distance_km > 300,
                                ROUND(((p.shipping_distance_km - 300) * p.total_kg * 2) / 1000) * 1000, 0))
 WHERE p.campaign_id IN (@camp1, @camp2);

UPDATE pre_orders p
   SET p.deposit_amount = ROUND((p.total_amount + p.shipping_fee) * 0.3),
       p.remaining_amount = p.total_amount + p.shipping_fee - ROUND((p.total_amount + p.shipping_fee) * 0.3)
 WHERE p.campaign_id IN (@camp1, @camp2);

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT p.pre_order_id, p.deposit_amount, 'HELD_IN_ESCROW', p.deposit_paid_at, p.created_at, p.updated_at
FROM pre_orders p
WHERE p.campaign_id IN (@camp1, @camp2);

UPDATE campaigns c
   SET c.booked_volume_kg = (SELECT COALESCE(SUM(p.total_kg), 0) FROM pre_orders p WHERE p.campaign_id = c.campaign_id)
 WHERE c.campaign_id IN (@camp1, @camp2);

DROP TEMPORARY TABLE IF EXISTS tmp_seed_xe_1;
DROP TEMPORARY TABLE IF EXISTS tmp_seed_xe_2;
