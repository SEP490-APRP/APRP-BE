-- ==============================================================================
-- CAPNONG - DỮ LIỆU TEST ĐẦY ĐỦ CHO SHIPPER MOBILE + ADMIN NOTIFICATIONS & VÍ
-- File: seed_shipper_and_notifications_test.sql
--
-- Cách chạy:
--   1. Chạy seed_hcm_two_flows.sql trước (và seed_wallet_and_shipper_ui_test.sql nếu muốn).
--   2. Chạy file này trong MySQL Workbench / CLI (chạy lại nhiều lần an toàn, tự dọn bản ghi [UI-TEST] cũ).
--   3. Xem bảng SELECT kết quả ở cuối script để lấy chính xác các ID đơn / hoàn trả / thông báo vừa tạo.
--
-- Tài khoản sử dụng (mật khẩu chung: Admin@123):
--   - admin@gmail.com      : Kiểm tra Chuông thông báo (DISPATCH_TIMEOUT -> mở Modal chi tiết đơn)
--                            & Ví sàn Admin -> Quyết toán đơn @ord_comp_unsettled.
--   - giaohang1@gmail.com  : ĐANG BẬN 1 đơn thường SHIPPING -> test Khóa chéo (Cross-Task Lock),
--                            Geofence 7011 -> ConfirmDialog "Mở bản đồ điều hướng", Chat Nhà vườn & Khách hàng,
--                            Lịch sử (Đơn thường, Hoàn trả, Giao thất bại), và Thu nhập (gồm Chiến dịch).
--   - giaohang2@gmail.com  : ĐANG RẢNH HOÀN TOÀN -> test nhận đơn mới (PayOS / COD / Đơn hoàn trả có 2 ảnh /
--                            PreOrder gộp cùng Hub & chặn khác Hub / HubTrip chở ra Hub).
--   - giaohang3@gmail.com  : ĐANG GIỮ 1 đơn RETURNING_TO_SHOP -> test badge/bộ lọc "Đang hoàn về"
--                            trên tab Đang giao & khóa chéo khi đang hoàn hàng về shop.
--   - taixe1@gmail.com     : Xe tải 1 tấn (TRUCK_1T) -> có thể nhận HubTrip mở trên app/web.
-- ==============================================================================

USE DB_CapNong;
SET NAMES utf8mb4;

SET @old_safe := @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

SET @now   := NOW();
SET @today := CURDATE();

-- ------------------------------------------------------------------------------
-- 1. TRA CỨU TÀI KHOẢN, SẢN PHẨM & HUB CÓ SẴN TỪ seed_hcm_two_flows.sql
-- ------------------------------------------------------------------------------
SET @admin     := (SELECT id FROM users WHERE email = 'admin@gmail.com' LIMIT 1);
SET @buyer1    := (SELECT id FROM users WHERE email = 'buyer1@gmail.com' LIMIT 1);
SET @buyer2    := (SELECT id FROM users WHERE email = 'buyer2@gmail.com' LIMIT 1);
SET @buyer3    := (SELECT id FROM users WHERE email = 'buyer3@gmail.com' LIMIT 1);
SET @shop1     := (SELECT id FROM users WHERE email = 'shop1@gmail.com' LIMIT 1);
SET @shop7     := (SELECT id FROM users WHERE email = 'shop7@gmail.com' LIMIT 1);
SET @shop9     := (SELECT id FROM users WHERE email = 'shop9@gmail.com' LIMIT 1);
SET @giaohang1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);
SET @giaohang2 := (SELECT id FROM users WHERE email = 'giaohang2@gmail.com' LIMIT 1);
SET @giaohang3 := (SELECT id FROM users WHERE email = 'giaohang3@gmail.com' LIMIT 1);

SET @hub_thuduc := (SELECT hub_id FROM delivery_hubs WHERE name LIKE '%Thủ Đức%' ORDER BY hub_id LIMIT 1);
SET @hub_q7     := (SELECT hub_id FROM delivery_hubs WHERE name LIKE '%Quận 7%' ORDER BY hub_id LIMIT 1);

SET @p_s1 := (SELECT product_id FROM products WHERE shop_id = @shop1 ORDER BY product_id LIMIT 1);
SET @p_s7 := (SELECT product_id FROM products WHERE shop_id = @shop7 ORDER BY product_id LIMIT 1);
SET @p_s9 := (SELECT product_id FROM products WHERE shop_id = @shop9 ORDER BY product_id LIMIT 1);

SET @b1_name  := (SELECT full_name FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_phone := (SELECT phone_number FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_addr  := COALESCE((SELECT address FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1), '45 Lê Lợi, Quận 1, TP. HCM');
SET @b1_lat   := COALESCE((SELECT latitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1), 10.7730);
SET @b1_lng   := COALESCE((SELECT longitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1), 106.7010);

SET @b2_name  := (SELECT full_name FROM users WHERE id = @buyer2 LIMIT 1);
SET @b2_phone := (SELECT phone_number FROM users WHERE id = @buyer2 LIMIT 1);
SET @b2_addr  := COALESCE((SELECT address FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1), '120 Võ Văn Tần, Quận 3, TP. HCM');
SET @b2_lat   := COALESCE((SELECT latitude FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1), 10.7760);
SET @b2_lng   := COALESCE((SELECT longitude FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1), 106.6880);

SET @b3_name  := (SELECT full_name FROM users WHERE id = @buyer3 LIMIT 1);
SET @b3_phone := (SELECT phone_number FROM users WHERE id = @buyer3 LIMIT 1);
SET @b3_addr  := COALESCE((SELECT address FROM saved_addresses WHERE user_id = @buyer3 LIMIT 1), '101 Nguyễn Thị Thập, Quận 7, TP. HCM');
SET @b3_lat   := COALESCE((SELECT latitude FROM saved_addresses WHERE user_id = @buyer3 LIMIT 1), 10.7390);
SET @b3_lng   := COALESCE((SELECT longitude FROM saved_addresses WHERE user_id = @buyer3 LIMIT 1), 106.7100);

SET @s1_lat := COALESCE((SELECT shop_latitude FROM users WHERE id = @shop1 LIMIT 1), 10.8890);
SET @s1_lng := COALESCE((SELECT shop_longitude FROM users WHERE id = @shop1 LIMIT 1), 106.5940);
SET @s7_lat := COALESCE((SELECT shop_latitude FROM users WHERE id = @shop7 LIMIT 1), 10.8506);
SET @s7_lng := COALESCE((SELECT shop_longitude FROM users WHERE id = @shop7 LIMIT 1), 106.7719);
SET @s9_lat := COALESCE((SELECT shop_latitude FROM users WHERE id = @shop9 LIMIT 1), 10.8480);
SET @s9_lng := COALESCE((SELECT shop_longitude FROM users WHERE id = @shop9 LIMIT 1), 106.7650);

-- ------------------------------------------------------------------------------
-- 2. DỌN DẸP SẠCH DỮ LIỆU [UI-TEST] CŨ NẾU ĐÃ CHẠY FILE NÀY TRƯỚC ĐÓ (IDEMPOTENT)
-- ------------------------------------------------------------------------------
-- Dọn thông báo [UI-TEST]
DELETE un FROM user_notifications un
JOIN notifications n ON n.noti_id = un.notification_id
WHERE n.title LIKE '[UI-TEST]%' OR n.message LIKE '%[UI-TEST]%';

DELETE FROM notifications
WHERE title LIKE '[UI-TEST]%' OR message LIKE '%[UI-TEST]%';

-- Dọn ảnh hoàn trả & return_requests [UI-TEST]
DELETE img FROM images img
JOIN return_requests rr ON rr.return_id = img.return_id
WHERE rr.reason LIKE '[UI-TEST]%';

DELETE FROM return_requests
WHERE reason LIKE '[UI-TEST]%';

-- Dọn bút toán ví, order_details & orders [UI-TEST]
DELETE wt FROM wallet_transactions wt
JOIN orders o ON o.order_id = wt.order_id
WHERE o.note LIKE '[UI-TEST]%';

DELETE od FROM order_details od
JOIN orders o ON o.order_id = od.order_id
WHERE o.note LIKE '[UI-TEST]%';

DELETE FROM orders
WHERE note LIKE '[UI-TEST]%';

-- Dọn chiến dịch TEST-UI-CD (pre_orders, campaign_deposits, hub_trips, campaigns)
SET @old_camp_ui := (SELECT campaign_id FROM campaigns WHERE code = 'TEST-UI-CD' LIMIT 1);
DELETE cd FROM campaign_deposits cd
JOIN pre_orders po ON po.pre_order_id = cd.pre_order_id
WHERE po.code LIKE 'TEST-UI-PO-%' OR (@old_camp_ui IS NOT NULL AND po.campaign_id = @old_camp_ui);

DELETE FROM pre_orders
WHERE code LIKE 'TEST-UI-PO-%' OR (@old_camp_ui IS NOT NULL AND campaign_id = @old_camp_ui);

DELETE FROM hub_trips
WHERE @old_camp_ui IS NOT NULL AND campaign_id = @old_camp_ui;

DELETE FROM campaign_farm_registrations
WHERE @old_camp_ui IS NOT NULL AND campaign_id = @old_camp_ui;

DELETE FROM campaigns
WHERE code = 'TEST-UI-CD';

-- Đảm bảo giaohang2 đang hoàn toàn rảnh (clear active orders/returns/pre-orders do test tay trước đó)
UPDATE orders
SET status = 'COMPLETED', completed_at = @now
WHERE shipper_id = @giaohang2 AND status IN ('SHIPPING', 'PICKED_UP', 'RETURNING_TO_SHOP');

UPDATE return_requests
SET status = 'COMPLETED', returned_at = @now
WHERE shipper_id = @giaohang2 AND status IN ('RETURN_SHIPPING', 'RETURN_PICKED_UP');

UPDATE pre_orders
SET status = 'DELIVERED', delivered_at = @now
WHERE shipper_id = @giaohang2 AND status IN ('READY', 'SHIPPING');

UPDATE hub_trips
SET status = 'DELIVERED', delivered_at = @now
WHERE driver_id = @giaohang2 AND status IN ('ACCEPTED', 'IN_TRANSIT');

-- Đảm bảo giaohang1 giữ đúng trạng thái đang giao 1 đơn thường (nếu đơn #4 đã giao xong thì cấp lại đơn SHIPPING)
SET @gh1_has_active := (
    SELECT COUNT(*) FROM orders
    WHERE shipper_id = @giaohang1 AND status IN ('SHIPPING', 'PICKED_UP', 'RETURNING_TO_SHOP')
);

-- Đặt GPS xa Shop/Buyer (> 10km) để khi bấm thao tác ngoài map sẽ kích hoạt Geofence 7011 ConfirmDialog
UPDATE shipper_locations
SET latitude = 10.7385, longitude = 106.7155, online = 1, last_seen_at = @now
WHERE shipper_id IN (@giaohang1, @giaohang2, @giaohang3);

-- ------------------------------------------------------------------------------
-- 3. ĐƠN HÀNG THƯỜNG PHỤC VỤ TEST UI SHIPPER + GEOFENCE + CHAT + ADMIN SETTLEMENT
-- ------------------------------------------------------------------------------

-- 3.1 Đơn READY (PAYOS) -> Tab "Đơn mới" -> "24.250đ (cước 25.000đ, -3% phí sàn)" & Notification DISPATCH_TIMEOUT Admin
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at
) VALUES (
    @buyer1, @shop7, NULL, 25000.00, @b1_name, @b1_phone, @b1_addr,
    '[UI-TEST] Đơn READY PayOS chờ nhận (test -3% phí sàn & DISPATCH_TIMEOUT Admin)',
    'READY', 130000.00, 'PAYOS', 0.00, 0.00,
    @b1_lat, @b1_lng, @s7_lat, @s7_lng, DATE_SUB(@now, INTERVAL 20 MINUTE), DATE_SUB(@now, INTERVAL 35 MINUTE)
);
SET @ord_ready_payos_ui := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES (@ord_ready_payos_ui, @p_s7, 3, 35000.00, 'PRODUCT', 0);

-- 3.2 Đơn READY (COD) -> Tab "Đơn mới" -> test BottomSheet nút ngang "Để sau | Nhận đơn" & ký quỹ COD
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, cod_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at
) VALUES (
    @buyer2, @shop9, NULL, 30000.00, @b2_name, @b2_phone, @b2_addr,
    '[UI-TEST] Đơn READY COD chờ nhận (test ký quỹ & ConfirmDialog Geofence)',
    'READY', 118000.00, 118000.00, 'COD', 0.00, 0.00,
    @b2_lat, @b2_lng, @s9_lat, @s9_lng, DATE_SUB(@now, INTERVAL 12 MINUTE), DATE_SUB(@now, INTERVAL 25 MINUTE)
);
SET @ord_ready_cod_ui := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES (@ord_ready_cod_ui, @p_s9, 2, 44000.00, 'PRODUCT', 0);

-- 3.3 Đơn RETURNING_TO_SHOP gán cho giaohang3 -> Test bộ lọc "Đang hoàn về" & khóa chéo giaohang3
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    picked_up_at, fail_reason, fail_note, fail_call_attempts, failed_at, created_at
) VALUES (
    @buyer2, @shop1, @giaohang3, 25000.00, @b2_name, @b2_phone, @b2_addr,
    '[UI-TEST] Đơn khách từ chối đang hoàn về nhà vườn (giaohang3)',
    'RETURNING_TO_SHOP', 95000.00, 'PAYOS', 0.00, 0.00,
    @b2_lat, @b2_lng, @s1_lat, @s1_lng,
    DATE_SUB(@now, INTERVAL 2 HOUR), 'KHACH_TU_CHOI', 'Khách hẹn hôm khác nên hoàn hàng về nhà vườn', 3, DATE_SUB(@now, INTERVAL 30 MINUTE), DATE_SUB(@now, INTERVAL 3 HOUR)
);
SET @ord_returning_gh3 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES (@ord_returning_gh3, @p_s1, 2, 35000.00, 'PRODUCT', 0);

-- 3.4 Đơn COMPLETED CHƯA QUYẾT TOÁN (settled_at IS NULL) gán giaohang1 -> Test Admin nút "Quyết toán & giải ngân ngay"
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    picked_up_at, delivered_at, completed_at, settled_at, rescued_weight, created_at
) VALUES (
    @buyer1, @shop9, @giaohang1, 25000.00, @b1_name, @b1_phone, @b1_addr,
    '[UI-TEST] Đơn COMPLETED chưa quyết toán (Admin tra cứu & bấm Quyết toán ngay)',
    'COMPLETED', 130000.00, 'PAYOS', 0.00, 0.00,
    @b1_lat, @b1_lng, @s9_lat, @s9_lng,
    DATE_SUB(@now, INTERVAL 5 HOUR), DATE_SUB(@now, INTERVAL 3 HOUR), DATE_SUB(@now, INTERVAL 1 HOUR), NULL, 4.00, DATE_SUB(@now, INTERVAL 6 HOUR)
);
SET @ord_comp_unsettled := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES (@ord_comp_unsettled, @p_s9, 3, 35000.00, 'PRODUCT', 0);

-- 3.5 Đơn FAILED đã trả hàng về Shop & được trả cước (shipper_paid_at != null) cho giaohang1 -> Lịch sử "Giao thất bại" & Thu nhập
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, cod_amount, cod_settled, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    picked_up_at, fail_reason, fail_note, fail_call_attempts, failed_at, returned_to_shop_at, return_confirmed_at, shipper_paid_at, created_at
) VALUES (
    @buyer3, @shop7, @giaohang1, 25000.00, @b3_name, @b3_phone, @b3_addr,
    '[UI-TEST] Đơn giao thất bại đã hoàn Shop & nhận cước',
    'FAILED', 88000.00, 88000.00, 1, 'COD', 0.00, 0.00,
    @b3_lat, @b3_lng, @s7_lat, @s7_lng,
    DATE_SUB(@now, INTERVAL 28 HOUR), 'KHONG_LIEN_LAC_DUOC', 'Gọi 3 cuộc không nghe máy', 3, DATE_SUB(@now, INTERVAL 26 HOUR), DATE_SUB(@now, INTERVAL 24 HOUR), DATE_SUB(@now, INTERVAL 23 HOUR), DATE_SUB(@now, INTERVAL 23 HOUR), DATE_SUB(@now, INTERVAL 29 HOUR)
);
SET @ord_failed_paid := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES (@ord_failed_paid, @p_s7, 3, 21000.00, 'PRODUCT', 0);

-- Nếu giaohang1 chưa có đơn SHIPPING (do trước đó đã bấm giao xong Đơn #4), cấp 1 đơn SHIPPING để test Lock + Geofence + Chat
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at
)
SELECT
    @buyer1, @shop1, @giaohang1, 20000.00, @b1_name, @b1_phone, @b1_addr,
    '[UI-TEST] Đơn SHIPPING khóa chéo cho giaohang1 (test Geofence & Chat trực tiếp)',
    'SHIPPING', 98000.00, 'PAYOS', 0.00, 0.00,
    @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 15 MINUTE)
FROM DUAL
WHERE @gh1_has_active = 0;

SET @ord_gh1_extra := IF(@gh1_has_active = 0, LAST_INSERT_ID(), NULL);
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
SELECT @ord_gh1_extra, @p_s1, 3, 26000.00, 'PRODUCT', 0
FROM DUAL
WHERE @ord_gh1_extra IS NOT NULL;

-- Đơn đã giao dùng làm gốc cho 2 ReturnRequest bên dưới
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address,
    note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    picked_up_at, delivered_at, completed_at, settled_at, shipper_paid_at, created_at
) VALUES (
    @buyer1, @shop1, @giaohang1, 18000.00, @b1_name, @b1_phone, @b1_addr,
    '[UI-TEST] Đơn gốc phát sinh yêu cầu hoàn trả',
    'COMPLETED', 108000.00, 'PAYOS', 0.00, 0.00,
    @b1_lat, @b1_lng, @s1_lat, @s1_lng,
    DATE_SUB(@now, INTERVAL 3 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 3 DAY)
);
SET @ord_for_return := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return)
VALUES
(@ord_for_return, @p_s1, 2, 22000.00, 'PRODUCT', 1),
(@ord_for_return, @p_s1, 2, 23000.00, 'PRODUCT', 1);
SET @od_ret_open := (SELECT MIN(order_detail_id) FROM order_details WHERE order_id = @ord_for_return);
SET @od_ret_done := (SELECT MAX(order_detail_id) FROM order_details WHERE order_id = @ord_for_return);

-- ------------------------------------------------------------------------------
-- 4. ĐƠN HOÀN TRẢ (RETURN REQUESTS) + ẢNH PHÓNG TO FULL-SCREEN
-- ------------------------------------------------------------------------------

-- 4.1 Đơn hoàn trả RETURN_SHIPPING chưa có shipper -> Tab "Đơn mới -> Đơn hoàn trả" + 2 ảnh + ConfirmDialog Geofence
INSERT INTO return_requests (
    order_detail_id, shop_id, buyer_id, reason, status, refund_amount, shipper_id,
    is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid,
    shop_response, created_at, updated_at
) VALUES (
    @od_ret_open, @shop1, @buyer1,
    '[UI-TEST] Khoai lang bị dập 1 phần khi vận chuyển, cần shipper thu hồi về nhà vườn',
    'RETURN_SHIPPING', 44000.00, NULL,
    1, 24000.00, 'WALLET', 1,
    'Nhà vườn đồng ý thu hồi hoàn hàng, nhờ shipper lấy hàng tại khách.', DATE_SUB(@now, INTERVAL 2 HOUR), @now
);
SET @ret_open_ui := LAST_INSERT_ID();

INSERT INTO images (image_url, media_type, created_at, return_id) VALUES
('https://images.unsplash.com/photo-1596097635121-14b63b7a0c19?w=900&auto=format&fit=crop', 'PHOTO', @now, @ret_open_ui),
('https://images.unsplash.com/photo-1518977676601-b53f82aba655?w=900&auto=format&fit=crop', 'PHOTO', @now, @ret_open_ui);

-- 4.2 Đơn hoàn trả COMPLETED của giaohang1 -> Lịch sử "Đơn hoàn trả" & Thu nhập (gộp vào nguồn Hoàn trả)
INSERT INTO return_requests (
    order_detail_id, shop_id, buyer_id, reason, status, refund_amount, shipper_id,
    is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid,
    picked_up_at, returned_at, shop_response, created_at, updated_at
) VALUES (
    @od_ret_done, @shop1, @buyer1,
    '[UI-TEST] Hoàn hàng đã giao trả về nhà vườn thành công',
    'COMPLETED', 46000.00, @giaohang1,
    1, 22000.00, 'WALLET', 1,
    DATE_SUB(@now, INTERVAL 30 HOUR), DATE_SUB(@now, INTERVAL 26 HOUR), 'Đã nhận lại đủ hàng hoàn.', DATE_SUB(@now, INTERVAL 32 HOUR), DATE_SUB(@now, INTERVAL 26 HOUR)
);
SET @ret_done_gh1 := LAST_INSERT_ID();

INSERT INTO images (image_url, media_type, created_at, return_id) VALUES
('https://images.unsplash.com/photo-1540420773420-3366772f4999?w=900&auto=format&fit=crop', 'PHOTO', @now, @ret_done_gh1);

-- ------------------------------------------------------------------------------
-- 5. CHIẾN DỊCH TEST ĐƠN HUB + CHUYẾN XE RA HUB + THU NHẬP CHIẾN DỊCH (GIAI ĐOẠN 4)
-- ------------------------------------------------------------------------------
INSERT INTO campaigns (
    code, title, product_name, description, category_id, season,
    target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
    publish_at, farm_cutoff_at, cutoff_at, evaluated_at, call_posted_at, published_at,
    start_date, end_date, finish_date, delivery_date,
    collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
    pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at
) VALUES (
    'TEST-UI-CD', 'Giải cứu bưởi da xanh - Test Hub & Shipper', 'Bưởi da xanh',
    '<p>Chiến dịch ở trạng thái FULFILLING phục vụ test HubRunPicker (gộp cùng Hub / chặn khác Hub), HubTrip và Thu nhập chiến dịch.</p>',
    3, 'Vụ Test UI 2026', 1000.00, 300.00, 20000.00, 0.3000,
    DATE_SUB(@now, INTERVAL 6 DAY), DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 3 DAY),
    DATE_SUB(@now, INTERVAL 3 DAY), DATE_SUB(@now, INTERVAL 6 DAY), DATE_SUB(@now, INTERVAL 6 DAY),
    DATE_SUB(@today, INTERVAL 2 DAY), @today, DATE_ADD(@today, INTERVAL 2 DAY), @today,
    'Điểm tập kết Thủ Đức - Test UI', '20 Võ Văn Ngân, TP. Thủ Đức, TP. HCM', 10.8506, 106.7719,
    1, 'FULFILLING', 435.00, @admin, DATE_SUB(@now, INTERVAL 7 DAY), @now
);
SET @camp_ui := LAST_INSERT_ID();

-- 5.1 PreOrder DELIVERED của giaohang1 -> Hiện trong Tab Thu nhập (filter "Chiến dịch" + biểu đồ 7 ngày)
INSERT INTO pre_orders (
    code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights,
    total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
    recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude,
    note, hub_id, delivery_zone, fulfillment_method, delivery_ward, shipping_distance_km,
    shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
    hub_delivery_pay, shipper_income_amount, qr_code, status, shipper_id,
    deposit_paid_at, packed_at, ready_at, picked_up_at, hub_received_at, hub_received_by, delivered_at,
    created_at, updated_at
) VALUES (
    'TEST-UI-PO-DONE', @camp_ui, @buyer1, 'KG_10', 2, '10,10',
    20.00, 20000.00, 400000.00, 120000.00, 280000.00,
    @b1_name, @b1_phone, @b1_addr, @b1_lat, @b1_lng,
    '[UI-TEST] Đơn chiến dịch đã giao xong của giaohang1', @hub_thuduc, 'Hub Thủ Đức', 'DELIVERY', 'Phường Bến Nghé', 6.2,
    25000.00, 20000.00, 0.00, 0,
    19000.00, 18500.00, 'QR-TEST-UI-DONE', 'DELIVERED', @giaohang1,
    DATE_SUB(@now, INTERVAL 5 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 1 DAY), DATE_SUB(@now, INTERVAL 22 HOUR), DATE_SUB(@now, INTERVAL 26 HOUR), 'Trực Hub Thủ Đức', DATE_SUB(@now, INTERVAL 20 HOUR),
    DATE_SUB(@now, INTERVAL 5 DAY), DATE_SUB(@now, INTERVAL 20 HOUR)
);

-- 5.2 Hai đơn PreOrder READY tại Hub Thủ Đức (hub_received_at IS NOT NULL) -> Test nhận gộp nhiều đơn cùng 1 Hub
INSERT INTO pre_orders (
    code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights,
    total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
    recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude,
    note, hub_id, delivery_zone, fulfillment_method, delivery_ward, shipping_distance_km,
    shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
    hub_delivery_pay, qr_code, status, shipper_id,
    deposit_paid_at, packed_at, ready_at, hub_received_at, hub_received_by,
    created_at, updated_at
) VALUES
(
    'TEST-UI-PO-TD1', @camp_ui, @buyer2, 'KG_20', 2, '20,20',
    40.00, 20000.00, 800000.00, 240000.00, 560000.00,
    @b2_name, @b2_phone, @b2_addr, @b2_lat, @b2_lng,
    '[UI-TEST] Đơn chiến dịch Hub Thủ Đức #1 (gộp cùng Hub)', @hub_thuduc, 'Hub Thủ Đức', 'DELIVERY', 'Phường Võ Thị Sáu', 7.5,
    30000.00, 25000.00, 0.00, 0,
    25000.00, 'QR-TEST-UI-TD1', 'READY', NULL,
    DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 1 DAY), DATE_SUB(@now, INTERVAL 3 HOUR), DATE_SUB(@now, INTERVAL 2 HOUR), 'Trực Hub Thủ Đức',
    DATE_SUB(@now, INTERVAL 4 DAY), @now
),
(
    'TEST-UI-PO-TD2', @camp_ui, @buyer1, 'KG_10', 3, '10,10,10',
    30.00, 20000.00, 600000.00, 180000.00, 420000.00,
    @b1_name, @b1_phone, @b1_addr, @b1_lat, @b1_lng,
    '[UI-TEST] Đơn chiến dịch Hub Thủ Đức #2 (gộp cùng Hub)', @hub_thuduc, 'Hub Thủ Đức', 'DELIVERY', 'Phường Bến Nghé', 6.8,
    28000.00, 22000.00, 0.00, 0,
    22000.00, 'QR-TEST-UI-TD2', 'READY', NULL,
    DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 1 DAY), DATE_SUB(@now, INTERVAL 3 HOUR), DATE_SUB(@now, INTERVAL 2 HOUR), 'Trực Hub Thủ Đức',
    DATE_SUB(@now, INTERVAL 4 DAY), @now
);

-- 5.3 Một đơn PreOrder READY tại Hub Quận 7 -> Test bị CHẶN khi đã chọn đơn Hub Thủ Đức
INSERT INTO pre_orders (
    code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights,
    total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
    recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude,
    note, hub_id, delivery_zone, fulfillment_method, delivery_ward, shipping_distance_km,
    shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
    hub_delivery_pay, qr_code, status, shipper_id,
    deposit_paid_at, packed_at, ready_at, hub_received_at, hub_received_by,
    created_at, updated_at
) VALUES (
    'TEST-UI-PO-Q7', @camp_ui, @buyer3, 'KG_10', 2, '10,10',
    20.00, 20000.00, 400000.00, 120000.00, 280000.00,
    @b3_name, @b3_phone, @b3_addr, @b3_lat, @b3_lng,
    '[UI-TEST] Đơn chiến dịch Hub Quận 7 (test chặn khác Hub)', @hub_q7, 'Hub Quận 7', 'DELIVERY', 'Phường Tân Phú', 4.5,
    22000.00, 20000.00, 0.00, 0,
    20000.00, 'QR-TEST-UI-Q7', 'READY', NULL,
    DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 1 DAY), DATE_SUB(@now, INTERVAL 3 HOUR), DATE_SUB(@now, INTERVAL 2 HOUR), 'Trực Hub Quận 7',
    DATE_SUB(@now, INTERVAL 4 DAY), @now
);
SET @po_q7_id := LAST_INSERT_ID();

-- 5.3b Một đơn PreOrder đang chờ xe tải chở ra Hub (PROCESSING) để gắn vào HubTrip #2 OPEN (không làm ẩn TEST-UI-PO-Q7)
INSERT INTO pre_orders (
    code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights,
    total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
    recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude,
    note, hub_id, delivery_zone, fulfillment_method, delivery_ward, shipping_distance_km,
    shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
    hub_delivery_pay, qr_code, status, shipper_id,
    deposit_paid_at, packed_at, created_at, updated_at
) VALUES (
    'TEST-UI-PO-TRUCK', @camp_ui, @buyer3, 'KG_50', 6, '50,50,50,50,50,50',
    300.00, 20000.00, 6000000.00, 1800000.00, 4200000.00,
    @b3_name, @b3_phone, @b3_addr, @b3_lat, @b3_lng,
    '[UI-TEST] Lô hàng đang chờ xe tải chở ra Hub Quận 7', @hub_q7, 'Hub Quận 7', 'DELIVERY', 'Phường Tân Phú', 14.5,
    45000.00, 0.00, 0.00, 0,
    40000.00, 'QR-TEST-UI-TRUCK', 'PROCESSING', NULL,
    DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 2 HOUR), DATE_SUB(@now, INTERVAL 4 DAY), @now
);
SET @po_truck_id := LAST_INSERT_ID();

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT pre_order_id, deposit_amount, 'HELD_IN_ESCROW', deposit_paid_at, created_at, updated_at
FROM pre_orders
WHERE campaign_id = @camp_ui;

-- 5.4 Chuyến xe HubTrip DELIVERED của giaohang1 -> Hiện trong Thu nhập (Giai đoạn 4, gộp chuyến xe ra Hub)
INSERT INTO hub_trips (
    campaign_id, trip_no, pickup_date, total_kg, stops_json, status, confirmed,
    driver_id, loaded_boxes, vehicle_kg, route_km, fee_amount, payout_amount, paid_at,
    accepted_at, started_at, delivered_at, created_at, updated_at
) VALUES (
    @camp_ui, 1, DATE_SUB(@today, INTERVAL 2 DAY), 340.00,
    JSON_ARRAY(
        JSON_OBJECT(
            'hubId', @hub_thuduc,
            'hubName', 'Hub Thủ Đức',
            'hubAddress', '45 Võ Văn Ngân, TP. Thủ Đức, TP. HCM',
            'hubLatitude', 10.8506,
            'hubLongitude', 106.7719,
            'kg', 340.0,
            'orderCount', 3,
            'orderIds', JSON_ARRAY(),
            'arrivedAt', DATE_FORMAT(DATE_SUB(@now, INTERVAL 2 DAY), '%Y-%m-%dT%H:%i:%s'),
            'confirmed', TRUE
        )
    ),
    'DELIVERED', 1, @giaohang1, '{}', 500, 12.5, 290000.00, 281300.00, DATE_SUB(@now, INTERVAL 2 DAY),
    DATE_SUB(@now, INTERVAL 3 DAY), DATE_SUB(@now, INTERVAL 3 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 3 DAY), @now
);

-- 5.5 Chuyến xe HubTrip OPEN (total_kg = 320 <= 500 VAN) -> Cả giaohang2 (rảnh) và taixe1 đều nhận được / giaohang1 bị khóa
INSERT INTO hub_trips (
    campaign_id, trip_no, pickup_date, total_kg, stops_json, status, confirmed,
    driver_id, loaded_boxes, vehicle_kg, route_km, fee_amount, created_at, updated_at
) VALUES (
    @camp_ui, 2, @today, 320.00,
    JSON_ARRAY(
        JSON_OBJECT(
            'hubId', @hub_q7,
            'hubName', 'Hub Quận 7',
            'hubAddress', '15 Nguyễn Thị Thập, Quận 7, TP. HCM',
            'hubLatitude', 10.7380,
            'hubLongitude', 106.7150,
            'kg', 320.0,
            'orderCount', 1,
            'orderIds', JSON_ARRAY(@po_truck_id)
        )
    ),
    'OPEN', 1, NULL, '{}', 500, 14.5, 310000.00, @now, @now
);

-- ------------------------------------------------------------------------------
-- 6. BÚT TOÁN VÍ CHO SHIPPER GIAOHANG1 ĐỂ KHỚP ĐƠN FAILED ĐÃ TRẢ SHOP (AN TOÀN IDEMPOTENT)
-- ------------------------------------------------------------------------------
SET @w_gh1 := (SELECT wallet_id FROM wallets WHERE user_id = @giaohang1 LIMIT 1);
SET @gh1_bal := COALESCE((SELECT total_balance FROM wallets WHERE wallet_id = @w_gh1), 0);
SET @gh1_froz := COALESCE((SELECT frozen_balance FROM wallets WHERE wallet_id = @w_gh1), 0);

INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at)
SELECT @w_gh1, @ord_failed_paid, 'SHIPPER_INCOME', 24250.00, @gh1_bal + 24250.00, @gh1_froz,
       CONCAT('[UI-TEST] Cước hoàn hàng đơn #', @ord_failed_paid, ' (đã trừ 3% phí sàn)'),
       DATE_SUB(@now, INTERVAL 23 HOUR)
FROM DUAL
WHERE @w_gh1 IS NOT NULL;

UPDATE wallets
SET total_balance = total_balance + 24250.00,
    total_revenue_all_time = total_revenue_all_time + 24250.00,
    update_at = @now
WHERE wallet_id = @w_gh1;

-- ------------------------------------------------------------------------------
-- 7. THÔNG BÁO CHUÔNG ADMIN ĐỂ TEST MODAL CHI TIẾT ĐƠN & CÁC LINK ĐIỀU HƯỚNG FE
-- ------------------------------------------------------------------------------
INSERT INTO notifications (admin_id, title, message, evidence, create_at, receiver_type, type, reference_id) VALUES
(
    @admin,
    '[UI-TEST] Đơn chưa có tài xế',
    CONCAT('Đơn #', @ord_ready_payos_ui, ' đã sẵn sàng hơn 15 phút nhưng chưa có tài xế nhận. [UI-TEST]'),
    NULL, DATE_SUB(@now, INTERVAL 5 MINUTE), 'ADMIN', 'DISPATCH_TIMEOUT', @ord_ready_payos_ui
),
(
    @admin,
    '[UI-TEST] Nông sản chờ duyệt mới',
    'Nhà vườn vừa đăng ký sản phẩm "Xoài cát Hòa Lộc" cần kiểm duyệt. [UI-TEST]',
    NULL, DATE_SUB(@now, INTERVAL 10 MINUTE), 'ADMIN', 'PRODUCT_PENDING', @p_s9
),
(
    @admin,
    '[UI-TEST] Yêu cầu hoàn trả cần xử lý',
    CONCAT('Có khiếu nại hoàn trả mới cho đơn hoàn #', @ret_open_ui, '. [UI-TEST]'),
    NULL, DATE_SUB(@now, INTERVAL 15 MINUTE), 'ADMIN', 'RETURN_DISPUTE', @ret_open_ui
),
(
    @admin,
    '[UI-TEST] Yêu cầu rút tiền chờ duyệt',
    'Có yêu cầu rút tiền ví điện tử mới cần Admin kiểm tra và giải ngân. [UI-TEST]',
    NULL, DATE_SUB(@now, INTERVAL 20 MINUTE), 'ADMIN', 'WALLET_WITHDRAW', NULL
);

SET @first_admin_noti := LAST_INSERT_ID();
INSERT INTO user_notifications (user_id, notification_id, is_read, is_deleted)
SELECT @admin, n.noti_id, 0, 0
FROM notifications n
WHERE @admin IS NOT NULL
  AND n.noti_id >= @first_admin_noti
  AND n.title LIKE '[UI-TEST]%';

SET SQL_SAFE_UPDATES = @old_safe;

-- ------------------------------------------------------------------------------
-- 8. BẢNG TỔNG HỢP ID ĐỂ ĐỐI CHIẾU KHI TEST UI
-- ------------------------------------------------------------------------------
SELECT
    @ord_ready_payos_ui AS don_ready_payos_va_noti_admin,
    @ord_ready_cod_ui   AS don_ready_cod,
    @ord_returning_gh3  AS don_returning_to_shop_gh3,
    @ord_comp_unsettled AS don_completed_chua_quyet_toan_admin,
    @ord_failed_paid    AS don_failed_da_tra_shop_gh1,
    @ret_open_ui        AS don_hoan_tra_cho_nhan_2_anh,
    @ret_done_gh1       AS don_hoan_tra_completed_gh1,
    @camp_ui            AS chien_dich_test_ui_id,
    @first_admin_noti   AS noti_dispatch_timeout_admin_id;
