-- ==============================================================================
-- CAPNONG - BỘ DỮ LIỆU TEST CHUYÊN SÂU LUỒNG CHIẾN DỊCH / HUBTRIP / TRACKING / BUYER
-- File: seed_qa_hubtrip_flow_test.sql
--
-- MỤC ĐÍCH:
--   Chạy BỔ SUNG NGAY SAU seed_hcm_two_flows.sql (KHÔNG xoá dữ liệu chính TEST-HV-01..04).
--   Có thể chạy lại nhiều lần để reset riêng nhóm dữ liệu QA (TEST-QA-* / QA-ST-*).
--
-- CÁCH DÙNG:
--   1. Đảm bảo đã chạy BE ít nhất 1 lần (tạo/cập nhật bảng) và đã chạy seed_hcm_two_flows.sql.
--   2. Chạy toàn bộ file này trong MySQL Workbench / MySQL CLI.
--   3. Mở web/mobile và test theo tài liệu manual_qa_test_cases.md (mật khẩu chung: Admin@123).
--
-- TÀI KHOẢN DÙNG TRONG BỘ TEST NÀY (mật khẩu tất cả: Admin@123):
--   admin@gmail.com          -> Admin Tổng (SYSTEM_ADMIN - không xem map tracking)
--   vanhanh1@gmail.com       -> Admin Chiến dịch (CAMPAIGN_ADMIN cho TEST-QA-FLOW)
--   vanhanh2@gmail.com       -> Admin Chiến dịch khác (CAMPAIGN_ADMIN cho TEST-QA-BUYER, test chặn chéo)
--   hub.thuduc@gmail.com     -> Admin Hub 1 (Hub Thủ Đức)
--   hub.binhthanh@gmail.com  -> Admin Hub 2 (Hub Bình Thạnh)
--   hub.govap@gmail.com      -> Admin Hub Gò Vấp
--   taixe1@gmail.com         -> Tài xế xe tải 1 tấn (chạy Xe 1 Đa Hub & Xe 2/3 Đặt lịch)
--   taixe3@gmail.com         -> Tài xế xe tải 1 tấn dự phòng (test bị chiếm/đổi tài xế)
--   giaohang1@gmail.com      -> Shipper nhận đơn thường / thông báo
--   giaohang2@gmail.com      -> Shipper đang giữ TEST-QA-PO-06 tại Hub Thủ Đức (test rejectAtHub)
--   giaohang3@gmail.com      -> Shipper đang giữ QA-ST-10 (chờ lấy ở Hub) + đang giao QA-ST-11 & QA-ST-11B
--   giaohang4@gmail.com      -> Shipper rảnh, dùng test tab Nhận đơn gom QA-ST-09 & QA-ST-09B tại Hub Thủ Đức
--   buyer1@gmail.com         -> Buyer đặt đơn trong TEST-QA-FLOW
--   buyer5@gmail.com         -> Buyer showcase đủ 15 trạng thái PreOrder tại TEST-QA-BUYER
--   shop1@gmail.com          -> Nhà vườn test deep-link thông báo /shop/campaigns trên Mobile
-- ==============================================================================

USE DB_CapNong;
SET NAMES utf8mb4;

SET @now   := NOW();
SET @today := CURDATE();
SET @old_safe := @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

-- Tra cứu ID tài khoản & Hub sẵn có từ seed_hcm_two_flows.sql
SET @admin     := (SELECT id FROM users WHERE email = 'admin@gmail.com' LIMIT 1);
SET @camp_mgr1 := (SELECT id FROM users WHERE email = 'vanhanh1@gmail.com' LIMIT 1);
SET @camp_mgr2 := (SELECT id FROM users WHERE email = 'vanhanh2@gmail.com' LIMIT 1);

SET @shop1 := (SELECT id FROM users WHERE email = 'shop1@gmail.com' LIMIT 1);
SET @shop7 := (SELECT id FROM users WHERE email = 'shop7@gmail.com' LIMIT 1);
SET @shop8 := (SELECT id FROM users WHERE email = 'shop8@gmail.com' LIMIT 1);
SET @shop9 := (SELECT id FROM users WHERE email = 'shop9@gmail.com' LIMIT 1);

SET @buyer1 := (SELECT id FROM users WHERE email = 'buyer1@gmail.com' LIMIT 1);
SET @buyer2 := (SELECT id FROM users WHERE email = 'buyer2@gmail.com' LIMIT 1);
SET @buyer3 := (SELECT id FROM users WHERE email = 'buyer3@gmail.com' LIMIT 1);
SET @buyer4 := (SELECT id FROM users WHERE email = 'buyer4@gmail.com' LIMIT 1);
SET @buyer5 := (SELECT id FROM users WHERE email = 'buyer5@gmail.com' LIMIT 1);

SET @tx1 := (SELECT id FROM users WHERE email = 'taixe1@gmail.com' LIMIT 1);
SET @tx3 := (SELECT id FROM users WHERE email = 'taixe3@gmail.com' LIMIT 1);
SET @tx8 := (SELECT id FROM users WHERE email = 'taixe8@gmail.com' LIMIT 1);
SET @gh1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);
SET @gh2 := (SELECT id FROM users WHERE email = 'giaohang2@gmail.com' LIMIT 1);
SET @gh3 := (SELECT id FROM users WHERE email = 'giaohang3@gmail.com' LIMIT 1);
SET @gh4 := (SELECT id FROM users WHERE email = 'giaohang4@gmail.com' LIMIT 1);

SET @hub_td := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Thủ Đức' LIMIT 1);
SET @hub_bt := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Bình Thạnh' LIMIT 1);
SET @hub_gv := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Gò Vấp' LIMIT 1);
SET @hub_q9 := (SELECT hub_id FROM delivery_hubs WHERE name LIKE 'Hub Quận 9%' LIMIT 1);

SET @site_td_name := 'Điểm tập kết Linh Trung - 12 Đường số 9';
SET @site_td_addr := '12 Đường số 9, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh';
SET @site_td_lat  := 10.8700;
SET @site_td_lon  := 106.8030;

-- ------------------------------------------------------------------------------
-- 1. DỌN SẠCH DỮ LIỆU QA CŨ (chỉ xoá TEST-QA-* / QA-ST-*, giữ nguyên TEST-HV-*)
-- ------------------------------------------------------------------------------
UPDATE users
   SET managed_campaign_id = NULL
 WHERE email IN ('vanhanh1@gmail.com', 'vanhanh2@gmail.com');

UPDATE shipper_locations sl
  JOIN hub_trips ht ON ht.trip_id = sl.hub_trip_id
  JOIN campaigns c  ON c.campaign_id = ht.campaign_id
   SET sl.hub_trip_id = NULL, sl.gps_off = 0
 WHERE c.code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER');

UPDATE shipper_locations sl
  JOIN orders o ON o.order_id = sl.order_id
   SET sl.order_id = NULL, sl.delivery_phase = NULL, sl.gps_off = 0
 WHERE o.note LIKE '[TEST-QA-ORD-%';

DELETE un FROM user_notifications un
JOIN notifications n ON n.noti_id = un.notification_id
WHERE n.title LIKE '[QA]%';

DELETE FROM notifications WHERE title LIKE '[QA]%';

DELETE pdc FROM pre_order_damage_claims pdc
JOIN pre_orders po ON po.pre_order_id = pdc.pre_order_id
JOIN campaigns c ON c.campaign_id = po.campaign_id
WHERE c.code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER') OR po.code LIKE 'TEST-QA-%' OR po.code LIKE 'QA-ST-%';

DELETE cd FROM campaign_deposits cd
JOIN pre_orders po ON po.pre_order_id = cd.pre_order_id
JOIN campaigns c ON c.campaign_id = po.campaign_id
WHERE c.code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER') OR po.code LIKE 'TEST-QA-%' OR po.code LIKE 'QA-ST-%';

DELETE po FROM pre_orders po
WHERE po.code LIKE 'TEST-QA-%' OR po.code LIKE 'QA-ST-%';

DELETE ht FROM hub_trips ht
JOIN campaigns c ON c.campaign_id = ht.campaign_id
WHERE c.code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER');

DELETE cfr FROM campaign_farm_registrations cfr
JOIN campaigns c ON c.campaign_id = cfr.campaign_id
WHERE c.code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER');

DELETE FROM campaigns WHERE code IN ('TEST-QA-FLOW', 'TEST-QA-BUYER');

DELETE doff FROM dispatch_offers doff
JOIN orders o ON o.order_id = doff.order_id
WHERE o.note LIKE '[TEST-QA-ORD-%';

UPDATE wallet_transactions wt
  JOIN orders o ON o.order_id = wt.order_id
   SET wt.order_id = NULL
 WHERE o.note LIKE '[TEST-QA-ORD-%';

DELETE p FROM payments p
JOIN orders o ON o.order_id = p.order_id
WHERE o.note LIKE '[TEST-QA-ORD-%';

DELETE od FROM order_details od
JOIN orders o ON o.order_id = od.order_id
WHERE o.note LIKE '[TEST-QA-ORD-%';

DELETE FROM orders WHERE note LIKE '[TEST-QA-ORD-%';

-- Đảm bảo xe tải và shipper ở Thủ Đức đang online để nhận đơn/tracking mượt (~2.3 km cách điểm tập kết Linh Trung)
UPDATE shipper_locations
   SET order_id = NULL, hub_trip_id = NULL, gps_off = 0, online = 1, last_seen_at = @now, updated_at = @now,
       latitude = 10.8830, longitude = 106.7860
 WHERE shipper_id IN (@tx1, @tx3, @tx8);

UPDATE shipper_locations
   SET order_id = NULL, hub_trip_id = NULL, delivery_phase = NULL,
       online = 1, gps_off = 0, last_seen_at = @now, updated_at = @now,
       latitude = 10.8510, longitude = 106.7725
 WHERE shipper_id = @gh2;

UPDATE shipper_locations
   SET order_id = NULL, hub_trip_id = NULL, delivery_phase = NULL,
       online = 1, gps_off = 0, last_seen_at = @now, updated_at = @now,
       latitude = 10.8550, longitude = 106.7680
 WHERE shipper_id IN (@gh3, @gh4);

UPDATE users
   SET status = 'ACTIVE', vehicle_type = 'TRUCK_1T'
 WHERE id IN (@tx1, @tx3, @tx8);

-- ------------------------------------------------------------------------------
-- 2. CHIẾN DỊCH QA #1: TEST-QA-FLOW (Luồng Shipper Xe Tải Đa Hub & Đặt Lịch)
-- ------------------------------------------------------------------------------
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at, evaluated_at, shipper_called_at)
VALUES
('TEST-QA-FLOW', '[QA] Giải cứu Bưởi Thủ Đức — Chuyến Đa Hub & Đặt Lịch', 'Bưởi da xanh',
 '<p>Chiến dịch QA test luồng Shipper HubTrip (check-in 500m, trả lịch, bốc hàng/báo thiếu, đa Hub 1->2), Admin Tracking RBAC 3 cấp và từ chối hàng tại Hub.</p>',
 3, 'Vụ QA 2026', 'https://images.unsplash.com/photo-1611080626919-7cf5a9dbab5b?auto=format&fit=crop&w=800&q=80',
 500, 100, 130, 20000, 0.3000,
 @now - INTERVAL 5 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 1 DAY, @today, @today + INTERVAL 2 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 1 DAY,
 @site_td_name, @site_td_addr, @site_td_lat, @site_td_lon,
 1, 'FULFILLING', @admin, @now - INTERVAL 6 DAY, @now, @now - INTERVAL 5 DAY, @now - INTERVAL 5 DAY, @now - INTERVAL 1 DAY, @now - INTERVAL 2 HOUR);

SET @qa_flow := LAST_INSERT_ID();

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at, created_at, updated_at)
VALUES
(@qa_flow, @shop7, 130, @today, 'Lô hàng QA test đa Hub', 'APPROVED', NULL, @now - INTERVAL 2 DAY, 'Bưởi da xanh', '',
 20000, 20000, 1, 'DAYS_5_6', 130, 130, 0, 130, 1, 'Đạt chuẩn đóng thùng QA', @now - INTERVAL 3 HOUR, @now - INTERVAL 4 DAY, @now);

SET @reg_flow := LAST_INSERT_ID();

-- Kích hoạt vanhanh1 làm Admin Chiến dịch cho TEST-QA-FLOW
UPDATE users
   SET status = 'ACTIVE', managed_campaign_id = @qa_flow, full_name = 'QL Chiến dịch QA #1'
 WHERE id = @camp_mgr1;

-- 6 PreOrder cho TEST-QA-FLOW:
-- PO-01: Hub Thủ Đức (Stop 1 của Xe 1 - hôm nay) - 3 thùng 10kg = 30 kg
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, delivery_zone, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-01', @qa_flow, @buyer1, @reg_flow, 'KG_10', 3, '10,10,10', 30, 20000, 600000,
 195000, 455000, 'Ngô Gia Sang (Stop 1)', '0911000001', '12 Đường số 7, Linh Trung, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 3.5, 20000, 50000, 0, 0,
 @hub_td, 'Hub Thủ Đức', 'QR-TEST-QA-PO-01', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);
SET @po1 := LAST_INSERT_ID();

-- PO-02: Hub Bình Thạnh (Stop 2 của Xe 1 - hôm nay) - 2 thùng 10kg = 20 kg
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, delivery_zone, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-02', @qa_flow, @buyer2, @reg_flow, 'KG_10', 2, '10,10', 20, 20000, 400000,
 141000, 329000, 'Nguyễn Minh Châu (Stop 2)', '0911000002', '208 Xô Viết Nghệ Tĩnh, Bình Thạnh', 10.8040, 106.7110, 'DELIVERY',
 'Phường 21', 9.0, 25000, 70000, 0, 0,
 @hub_bt, 'Hub Bình Thạnh', 'QR-TEST-QA-PO-02', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);
SET @po2 := LAST_INSERT_ID();

-- PO-03: Hub Gò Vấp (Xe 2 đặt lịch NGÀY MAI) - 2 thùng 10kg = 20 kg
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, delivery_zone, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-03', @qa_flow, @buyer3, @reg_flow, 'KG_10', 2, '10,10', 20, 20000, 400000,
 141000, 329000, 'Trần Quốc Bảo (Lịch Mai 1)', '0911000003', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 11.5, 25000, 70000, 0, 0,
 @hub_gv, 'Hub Gò Vấp', 'QR-TEST-QA-PO-03', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);
SET @po3 := LAST_INSERT_ID();

-- PO-04: Hub Quận 9 (Xe 3 đặt lịch TRÙNG NGÀY MAI với Xe 2) - 2 thùng 10kg = 20 kg
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, delivery_zone, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-04', @qa_flow, @buyer4, @reg_flow, 'KG_10', 2, '10,10', 20, 20000, 400000,
 141000, 329000, 'Lê Hoàng Yến (Lịch Mai 2)', '0911000004', '120 Nguyễn Duy Trinh, Q9', 10.8080, 106.8170, 'DELIVERY',
 'Phường Long Trường', 8.0, 20000, 70000, 0, 0,
 @hub_q9, 'Hub Quận 9 (Long Trường)', 'QR-TEST-QA-PO-04', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);
SET @po4 := LAST_INSERT_ID();

-- PO-05: Đơn PICKUP (buyer1 tự tới lấy) - trạng thái READY
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-05', @qa_flow, @buyer1, @reg_flow, 'KG_10', 2, '10,10', 20, 20000, 400000,
 120000, 280000, 'Ngô Gia Sang (Tự lấy)', '0911000001', CONCAT('Nhận tại ', @site_td_name, ': ', @site_td_addr), @site_td_lat, @site_td_lon, 'PICKUP',
 0, 0, 0, 0,
 'QR-TEST-QA-PO-05', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);

-- PO-06: Đơn đã về Hub Thủ Đức & giao cho giaohang2@gmail.com (chưa lấy khỏi Hub -> test giaohang2 bấm Từ chối nhận hàng không hợp lệ / rejectAtHub)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, cod_reserved_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, delivery_zone, shipper_id, hub_delivery_pay, hub_received_at, hub_received_by, qr_code,
  status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('TEST-QA-PO-06', @qa_flow, @buyer1, @reg_flow, 'KG_10', 2, '10,10', 20, 20000, 400000,
 141000, 329000, 329000, 'Ngô Gia Sang (Test Reject Hub)', '0911000001', '88 Phạm Văn Đồng, Linh Đông, Thủ Đức', 10.8440, 106.7600, 'DELIVERY',
 'Phường Linh Đông', 3.0, 20000, 70000, 0, 0,
 @hub_td, 'Hub Thủ Đức', @gh2, 20000, @now - INTERVAL 30 MINUTE, 'Trực Hub Thủ Đức', 'QR-TEST-QA-PO-06',
 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 2 DAY, @now);

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT p.pre_order_id, p.deposit_amount, 'HELD_IN_ESCROW', p.deposit_paid_at, p.created_at, p.updated_at
FROM pre_orders p WHERE p.campaign_id = @qa_flow;

-- 3 Chuyến HubTrip cho TEST-QA-FLOW:
-- Xe 1: Hôm nay, Đã chốt (confirmed=1), OPEN (chưa có tài xế), Đa Hub: Hub Thủ Đức -> Hub Bình Thạnh
SET @stops_t1 := JSON_ARRAY(
    JSON_OBJECT('hubId', @hub_td, 'hubName', 'Hub Thủ Đức', 'hubAddress', '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh',
                'hubLatitude', 10.8506, 'hubLongitude', 106.7719, 'kg', 30.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@po1)),
    JSON_OBJECT('hubId', @hub_bt, 'hubName', 'Hub Bình Thạnh', 'hubAddress', '152 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh',
                'hubLatitude', 10.8025, 'hubLongitude', 106.7105, 'kg', 20.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@po2))
);
INSERT INTO hub_trips
 (campaign_id, trip_no, pickup_date, total_kg, vehicle_kg, stops_json, status, confirmed, route_km, fee_amount, created_at, updated_at)
VALUES
(@qa_flow, 1, @today, 50.00, 1000, @stops_t1, 'OPEN', 1, 14.5, 270000.00, @now, @now);

-- Xe 2: Ngày mai, Dự kiến (confirmed=0), OPEN -> Nhận xong vẫn nhận đơn thường & trả lịch được!
SET @stops_t2 := JSON_ARRAY(
    JSON_OBJECT('hubId', @hub_gv, 'hubName', 'Hub Gò Vấp', 'hubAddress', '200 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',
                'hubLatitude', 10.8350, 'hubLongitude', 106.6700, 'kg', 20.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@po3))
);
INSERT INTO hub_trips
 (campaign_id, trip_no, pickup_date, total_kg, vehicle_kg, stops_json, status, confirmed, route_km, fee_amount, created_at, updated_at)
VALUES
(@qa_flow, 2, @today + INTERVAL 1 DAY, 20.00, 1000, @stops_t2, 'OPEN', 0, 14.0, 220000.00, @now, @now);

-- Xe 3: Ngày mai (TRÙNG NGÀY Xe 2), OPEN -> Dùng test chặn nhận 2 chuyến xe tải cùng ngày!
SET @stops_t3 := JSON_ARRAY(
    JSON_OBJECT('hubId', @hub_q9, 'hubName', 'Hub Quận 9 (Long Trường)', 'hubAddress', '100 Nguyễn Duy Trinh, Phường Long Trường, TP. Thủ Đức, TP. Hồ Chí Minh',
                'hubLatitude', 10.8090, 'hubLongitude', 106.8150, 'kg', 20.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@po4))
);
INSERT INTO hub_trips
 (campaign_id, trip_no, pickup_date, total_kg, vehicle_kg, stops_json, status, confirmed, route_km, fee_amount, created_at, updated_at)
VALUES
(@qa_flow, 3, @today + INTERVAL 1 DAY, 20.00, 1000, @stops_t3, 'OPEN', 0, 9.5, 200000.00, @now, @now);

-- Đơn hàng thường READY (PAYOS, không cần COD) ngay tại Thủ Đức để taixe1 test chạy đơn thường xen kẽ trước ngày hoặc test cô lập Fake GPS
SET @prod_td := (SELECT product_id FROM products WHERE shop_id = @shop7 LIMIT 1);
INSERT INTO orders
 (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method,
  shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES
(@buyer4, @shop7, NULL, 20000, 'Lê Hoàng Yến (Đơn Thường Test)', '0911000004', '12 Đường số 7, Linh Trung, Thủ Đức',
 '[TEST-QA-ORD-01] Đơn thường test ShipperTaskGuard & cô lập Fake GPS', 'READY', 62000, 'PAYOS',
 0, 0, 10.8620, 106.7760, 10.8700, 106.8030, @now, @now);
SET @qa_ord := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type)
VALUES (@qa_ord, @prod_td, 2, 21000, 'PRODUCT');

-- ------------------------------------------------------------------------------
-- 3. CHIẾN DỊCH QA #2: TEST-QA-BUYER (Showcase đủ 15 trạng thái Buyer cho buyer5)
-- ------------------------------------------------------------------------------
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at, evaluated_at, shipper_called_at)
VALUES
('TEST-QA-BUYER', '[QA] Giải cứu Xoài — Bộ Trạng Thái Buyer (No Map)', 'Xoài cát',
 '<p>Chiến dịch chứa đủ các trạng thái PreOrder cho buyer5@gmail.com kiểm tra giao diện Buyer Web & Mobile.</p>',
 3, 'Vụ QA 2026', 'https://images.unsplash.com/photo-1553279768-865429fa0078?auto=format&fit=crop&w=800&q=80',
 1000, 200, 300, 22000, 0.3000,
 @now - INTERVAL 6 DAY, @now - INTERVAL 3 DAY, @now - INTERVAL 2 DAY, @today - INTERVAL 1 DAY, @today + INTERVAL 1 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 1 DAY,
 @site_td_name, @site_td_addr, @site_td_lat, @site_td_lon,
 1, 'FULFILLING', @admin, @now - INTERVAL 7 DAY, @now, @now - INTERVAL 6 DAY, @now - INTERVAL 6 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 1 DAY);

SET @qa_buyer := LAST_INSERT_ID();

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at, created_at, updated_at)
VALUES
(@qa_buyer, @shop9, 300, @today - INTERVAL 1 DAY, 'Lô xoài QA showcase Buyer', 'APPROVED', NULL, @now - INTERVAL 3 DAY, 'Xoài cát', '',
 22000, 22000, 1, 'DAYS_5_6', 300, 300, 0, 300, 1, 'Đạt chuẩn', @now - INTERVAL 1 DAY, @now - INTERVAL 5 DAY, @now);

SET @reg_buyer := LAST_INSERT_ID();

-- Kích hoạt vanhanh2 làm Admin Chiến dịch cho TEST-QA-BUYER (test phân quyền chéo giữa vanhanh1 và vanhanh2)
UPDATE users
   SET status = 'ACTIVE', managed_campaign_id = @qa_buyer, full_name = 'QL Chiến dịch QA #2'
 WHERE id = @camp_mgr2;

SET @camp_active := COALESCE((SELECT campaign_id FROM campaigns WHERE code = 'TEST-HV-03' LIMIT 1), @qa_buyer);
SET @reg_active  := COALESCE((SELECT registration_id FROM campaign_farm_registrations WHERE campaign_id = @camp_active LIMIT 1), @reg_buyer);

-- 15 trạng thái đơn cho buyer5@gmail.com:
-- ST-01: AWAITING_DEPOSIT (PENDING)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, status, created_at, updated_at)
VALUES
('QA-ST-01', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 87000, 203000, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, 'PENDING', @now - INTERVAL 1 MINUTE, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 87000, 'PENDING', @now - INTERVAL 1 MINUTE, @now);

-- ST-02: DEPOSIT_COLLECTING (DEPOSIT_PAID trên chiến dịch TEST-HV-03 đang ACTIVE)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, status, deposit_paid_at, created_at, updated_at)
VALUES
('QA-ST-02', @camp_active, @buyer5, @reg_active, 'KG_10', 1, '10', 10, 14000, 140000,
 63000, 147000, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, 'DEPOSIT_PAID', @now - INTERVAL 10 HOUR, @now - INTERVAL 10 HOUR, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 63000, 'HELD_IN_ESCROW', @now - INTERVAL 10 HOUR, @now - INTERVAL 10 HOUR, @now);

-- ST-03: HARVESTING (DEPOSIT_PAID trên TEST-QA-BUYER đang FULFILLING)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, status, deposit_paid_at, created_at, updated_at)
VALUES
('QA-ST-03', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, 'DEPOSIT_PAID', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-04: PACKED (PROCESSING DELIVERY)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, qr_code, status, deposit_paid_at, packed_at, created_at, updated_at)
VALUES
('QA-ST-04', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, 'QR-QA-ST-04', 'PROCESSING', @now - INTERVAL 2 DAY, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-05: WAITING_TRUCK (READY + HubTrip chưa chạy -> hubStage = AT_SITE)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, qr_code,
  status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-05', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, @hub_gv, 'Hub Gò Vấp', 'QR-QA-ST-05',
 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 4 HOUR, @now - INTERVAL 3 HOUR, @now - INTERVAL 2 DAY, @now);
SET @st05 := LAST_INSERT_ID();
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (@st05, 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-06: IN_TRANSIT_TO_HUB (READY + HubTrip đang IN_TRANSIT -> hubStage = ON_THE_WAY)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, qr_code,
  status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-06', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '208 Xô Viết Nghệ Tĩnh, Bình Thạnh', 10.8040, 106.7110, 'DELIVERY',
 'Phường 21', 20000, 70000, 0, 0, @hub_bt, 'Hub Bình Thạnh', 'QR-QA-ST-06',
 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 4 HOUR, @now - INTERVAL 3 HOUR, @now - INTERVAL 2 DAY, @now);
SET @st06 := LAST_INSERT_ID();
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (@st06, 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-07: AT_HUB_CHECKING (Xe đã tới Hub, chưa hubReceivedAt)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, qr_code,
  status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-07', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '12 Đường số 7, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức', 'QR-QA-ST-07',
 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
SET @st07 := LAST_INSERT_ID();
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (@st07, 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-08: AT_HUB_ISSUE (Có hub_issue_note dù hub_issue_crates NULL -> test fix AT_HUB_ISSUE + nút Gọi Hub)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone,
  hub_issue_crates, hub_issue_note, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-08', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '12 Đường số 7, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức',
 NULL, 'Shipper kiểm tại Hub phát hiện 1 thùng có dấu hiệu móp, chờ Hub kiểm lại', 'QR-QA-ST-08', 'READY',
 @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
SET @st08 := LAST_INSERT_ID();
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (@st08, 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-09: WAITING_SHIPPER (hub_received_at != null, shipper_id = null)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone,
  hub_received_at, hub_received_by, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-09', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 'Đỗ Minh Khoa', '0911000005', '12 Đường số 7, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức',
 @now - INTERVAL 1 HOUR, 'Trực Hub Thủ Đức', 'QR-QA-ST-09', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
SET @st09 := LAST_INSERT_ID();
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (@st09, 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-09B: WAITING_SHIPPER (thêm 1 đơn unassigned tại Hub Thủ Đức để test gom nhiều đơn trong tab Nhận đơn)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone,
  hub_received_at, hub_received_by, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-09B', @qa_buyer, @buyer4, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 66000, 179000, 'Phạm Thị Ngọc Ánh', '0911000004', '18 Đặng Văn Bi, Trường Thọ, Thủ Đức', 10.8428, 106.7625, 'DELIVERY',
 'Phường Trường Thọ', 16000, 25000, 0, 0, @hub_td, 'Hub Thủ Đức',
 @now - INTERVAL 55 MINUTE, 'Trực Hub Thủ Đức', 'QR-QA-ST-09B', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 66000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-10: SHIPPER_ASSIGNED (hub_received_at != null, shipper_id = giaohang3, picked_up_at = null -> test điểm H chờ lấy hàng ở Hub trên map)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, cod_reserved_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, shipper_id,
  hub_received_at, hub_received_by, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-10', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 357000, 'Đỗ Minh Khoa (Khách 3)', '0911000005', '15 Lê Văn Việt, Hiệp Phú, Thủ Đức', 10.8442, 106.7945, 'DELIVERY',
 'Phường Hiệp Phú', 18000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức', @gh3,
 @now - INTERVAL 1 HOUR, 'Trực Hub Thủ Đức', 'QR-QA-ST-10', 'READY', @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-11: OUT_FOR_DELIVERY (SHIPPING) - Khách 1 của giaohang3 (giữ @buyer5 để buyer5 có đủ 15 trạng thái showcase)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, cod_reserved_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, shipper_id,
  hub_received_at, hub_received_by, picked_up_at, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-11', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, '10,10', 20, 22000, 440000,
 153000, 357000, 357000, 'Đỗ Minh Khoa (Khách 1)', '0911000005', '48 Hoàng Diệu 2, Linh Trung, Thủ Đức', 10.8578, 106.7634, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức', @gh3,
 @now - INTERVAL 2 HOUR, 'Trực Hub Thủ Đức', @now - INTERVAL 20 MINUTE, 'QR-QA-ST-11', 'SHIPPING',
 @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 153000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-11B: OUT_FOR_DELIVERY (SHIPPING) - Khách 2 của giaohang3 (test lộ trình gom nhiều điểm Khách 1 -> Khách 2 -> Khách 3)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, cod_reserved_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, shipper_id,
  hub_received_at, hub_received_by, picked_up_at, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-11B', @qa_buyer, @buyer2, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 66000, 179000, 179000, 'Trần Thảo Vy (Khách 2)', '0911000002', '128 Kha Vạn Cân, Linh Tây, Thủ Đức', 10.8645, 106.7542, 'DELIVERY',
 'Phường Linh Tây', 17000, 25000, 0, 0, @hub_td, 'Hub Thủ Đức', @gh3,
 @now - INTERVAL 2 HOUR, 'Trực Hub Thủ Đức', @now - INTERVAL 18 MINUTE, 'QR-QA-ST-11B', 'SHIPPING',
 @now - INTERVAL 2 DAY, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 66000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- ST-12: DELIVERED + Bị giảm thùng khi kiểm tại Hub (2/3 thùng, đã hoàn cọc dư -> hiện tab Hoàn tiền / Báo hư & timeline giảm thùng)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, original_crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, shortfall_refund_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone, shipper_id,
  hub_received_at, hub_received_by, hub_issue_note, picked_up_at, delivered_at, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-12', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 2, 3, '10,10', 20, 22000, 440000,
 153000, 66000, 357000, 'Đỗ Minh Khoa', '0911000005', '12 Đường số 7, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 0, @hub_td, 'Hub Thủ Đức', @gh3,
 @now - INTERVAL 1 DAY, 'Trực Hub Thủ Đức', 'Dập 1 thùng trong lúc bốc xếp', @now - INTERVAL 20 HOUR, @now - INTERVAL 18 HOUR, 'QR-QA-ST-12', 'DELIVERED',
 @now - INTERVAL 3 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 3 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, released_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 153000, 'RELEASED_TO_FARMER', @now - INTERVAL 3 DAY, @now - INTERVAL 18 HOUR, @now - INTERVAL 3 DAY, @now);

-- ST-13: FAILED (Giao không thành công -> hiện timeline FAILED)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, hub_id, delivery_zone,
  hub_received_at, hub_received_by, picked_up_at, fail_reason, qr_code, status, deposit_paid_at, packed_at, ready_at, created_at, updated_at)
VALUES
('QA-ST-13', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 87000, 203000, 'Đỗ Minh Khoa', '0911000005', '12 Đường số 7, Thủ Đức', 10.8620, 106.7760, 'DELIVERY',
 'Phường Linh Trung', 15000, 70000, 0, 1, @hub_td, 'Hub Thủ Đức',
 @now - INTERVAL 1 DAY, 'Trực Hub Thủ Đức', @now - INTERVAL 12 HOUR, 'Không liên lạc được người nhận sau 3 lần gọi', 'QR-QA-ST-13', 'FAILED',
 @now - INTERVAL 3 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now - INTERVAL 3 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 87000, 'HELD_IN_ESCROW', @now - INTERVAL 3 DAY, @now - INTERVAL 3 DAY, @now);

-- ST-14: CANCELLED + REFUNDED (Hoàn cọc -> hiện "Đã hoàn cọc" & tab Hoàn tiền)
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, shortfall_refund_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, cancel_reason, qr_code,
  status, deposit_paid_at, cancelled_at, created_at, updated_at)
VALUES
('QA-ST-14', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 87000, 87000, 0, 'Đỗ Minh Khoa', '0911000005', '55 Quang Trung, Gò Vấp', 10.8330, 106.6660, 'DELIVERY',
 'Phường 10', 20000, 70000, 0, 0, 'Thiếu hàng tại điểm tập kết khi bốc lên xe', 'QR-QA-ST-14',
 'CANCELLED', @now - INTERVAL 3 DAY, @now - INTERVAL 6 HOUR, @now - INTERVAL 3 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, refunded_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 87000, 'REFUNDED', @now - INTERVAL 3 DAY, @now - INTERVAL 6 HOUR, @now - INTERVAL 3 DAY, @now);

-- ST-15: PICKUP_READY (PROCESSING + PICKUP -> Stepper 3 bước "Sẵn sàng lấy")
INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count, qr_code,
  status, deposit_paid_at, packed_at, created_at, updated_at)
VALUES
('QA-ST-15', @qa_buyer, @buyer5, @reg_buyer, 'KG_10', 1, '10', 10, 22000, 220000,
 66000, 154000, 'Đỗ Minh Khoa (Tự lấy)', '0911000005', CONCAT('Nhận tại ', @site_td_name, ': ', @site_td_addr), @site_td_lat, @site_td_lon, 'PICKUP',
 0, 0, 0, 0, 'QR-QA-ST-15',
 'PROCESSING', @now - INTERVAL 2 DAY, @now - INTERVAL 2 HOUR, @now - INTERVAL 2 DAY, @now);
INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
VALUES (LAST_INSERT_ID(), 66000, 'HELD_IN_ESCROW', @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY, @now);

-- Các HubTrip phụ trợ trạng thái cho QA-ST-05, QA-ST-06, QA-ST-07/08 trong TEST-QA-BUYER (gắn taixe8 để taixe1 & taixe3 rảnh hoàn toàn cho TEST-QA-FLOW!)
SET @stops_b1 := JSON_ARRAY(JSON_OBJECT('hubId', @hub_gv, 'hubName', 'Hub Gò Vấp', 'hubAddress', '200 Quang Trung, Gò Vấp', 'hubLatitude', 10.8350, 'hubLongitude', 106.6700, 'kg', 20.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@st05)));
SET @stops_b2 := JSON_ARRAY(JSON_OBJECT('hubId', @hub_bt, 'hubName', 'Hub Bình Thạnh', 'hubAddress', '152 Xô Viết Nghệ Tĩnh, Bình Thạnh', 'hubLatitude', 10.8025, 'hubLongitude', 106.7105, 'kg', 20.0, 'orderCount', 1, 'orderIds', JSON_ARRAY(@st06)));
SET @stops_b3 := JSON_ARRAY(JSON_OBJECT('hubId', @hub_td, 'hubName', 'Hub Thủ Đức', 'hubAddress', '20 Võ Văn Ngân, Thủ Đức', 'hubLatitude', 10.8506, 'hubLongitude', 106.7719, 'kg', 40.0, 'orderCount', 2, 'orderIds', JSON_ARRAY(@st07, @st08), 'arrivedAt', DATE_FORMAT(@now - INTERVAL 1 HOUR, '%Y-%m-%dT%H:%i:%s')));

INSERT INTO hub_trips
 (campaign_id, trip_no, pickup_date, total_kg, vehicle_kg, stops_json, status, confirmed, driver_id, accepted_at, arrived_at_site_at, started_at, created_at, updated_at)
VALUES
(@qa_buyer, 1, @today + INTERVAL 1 DAY, 20.00, 1000, @stops_b1, 'OPEN', 0, NULL, NULL, NULL, NULL, @now, @now),
(@qa_buyer, 2, @today, 20.00, 1000, @stops_b2, 'IN_TRANSIT', 1, @tx8, @now - INTERVAL 3 HOUR, @now - INTERVAL 2 HOUR, @now - INTERVAL 1 HOUR, @now - INTERVAL 3 HOUR, @now),
(@qa_buyer, 3, @today, 40.00, 1000, @stops_b3, 'DELIVERED', 1, @tx8, @now - INTERVAL 5 HOUR, @now - INTERVAL 4 HOUR, @now - INTERVAL 3 HOUR, @now - INTERVAL 5 HOUR, @now);

-- ------------------------------------------------------------------------------
-- 4. THÔNG BÁO MẪU ĐỂ TEST DEEP-LINK MOBILE & WEB
-- ------------------------------------------------------------------------------
INSERT INTO notifications (admin_id, title, message, type, reference_id, create_at, receiver_type) VALUES
(@admin, '[QA] Mời tham gia chiến dịch mới', 'Vườn bạn được mời đăng ký sản lượng cho chiến dịch giải cứu mới tại Thủ Đức.', 'CAMPAIGN_INVITE', @qa_flow, @now - INTERVAL 10 MINUTE, 'SHOP'),
(@admin, '[QA] Báo hàng hư đã được duyệt', 'Yêu cầu báo hàng hư đơn QA-ST-12 đã được duyệt hoàn tiền vào ví CapNong.', NULL, @qa_buyer, @now - INTERVAL 5 MINUTE, 'BUYER');

SET @noti_shop := LAST_INSERT_ID();
SET @noti_buyer := @noti_shop + 1;

INSERT INTO user_notifications (user_id, notification_id, is_read, is_deleted) VALUES
(@shop1, @noti_shop, 0, 0),
(@buyer5, @noti_buyer, 0, 0);

-- Đồng bộ lại số dư ký quỹ ví sàn và ví shipper/tài xế QA để chạy lại script nhiều lần không bị kẹt cod_reserved
UPDATE wallets
   SET frozen_balance = (SELECT COALESCE(SUM(amount), 0) FROM campaign_deposits WHERE status = 'HELD_IN_ESCROW')
 WHERE type = 'PLATFORM';

UPDATE wallets w
   SET w.cod_reserved = COALESCE((SELECT SUM(COALESCE(o.cod_reserved_amount, 0)) FROM orders o WHERE o.shipper_id = w.user_id AND o.status IN ('SHIPPING', 'PICKED_UP')), 0)
                      + COALESCE((SELECT SUM(COALESCE(p.cod_reserved_amount, 0)) FROM pre_orders p WHERE p.shipper_id = w.user_id AND p.status IN ('READY', 'SHIPPING')), 0)
                      + COALESCE((SELECT SUM(GREATEST(COALESCE(ht.deposit_amount, 0) - COALESCE(ht.deposit_released_amount, 0), 0)) FROM hub_trips ht WHERE ht.driver_id = w.user_id AND ht.deposit_released_at IS NULL AND ht.status IN ('IN_TRANSIT', 'DELIVERED')), 0),
       w.total_balance = GREATEST(w.total_balance, 50000000),
       w.update_at = @now
 WHERE w.user_id IN (@gh1, @gh2, @gh3, @gh4, @tx1, @tx3, @tx8) AND w.type = 'SHIPPER';

SET SQL_SAFE_UPDATES = @old_safe;

-- Tóm tắt kết quả sau khi chạy bổ sung
SELECT (SELECT trip_id FROM hub_trips WHERE campaign_id = @qa_flow AND trip_no = 1 LIMIT 1) AS qa_trip1_id,
       (SELECT trip_id FROM hub_trips WHERE campaign_id = @qa_flow AND trip_no = 2 LIMIT 1) AS qa_trip2_id,
       (SELECT trip_id FROM hub_trips WHERE campaign_id = @qa_flow AND trip_no = 3 LIMIT 1) AS qa_trip3_id,
       (SELECT COUNT(*) FROM pre_orders WHERE campaign_id = @qa_flow) AS so_don_qa_flow,
       (SELECT COUNT(*) FROM pre_orders WHERE buyer_id = @buyer5 AND (code LIKE 'QA-ST-%')) AS so_don_showcase_buyer5,
       (SELECT order_id FROM orders WHERE note LIKE '[TEST-QA-ORD-01]%' LIMIT 1) AS qa_regular_order_id;
