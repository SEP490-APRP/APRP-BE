-- ==============================================================================
-- CAPNONG - DỮ LIỆU MẪU KIỂM THỬ UI VÍ TIỀN (4 VAI TRÒ) & ĐƠN HÀNG SHIPPER
-- File: seed_wallet_and_shipper_ui_test.sql
--
-- Cách dùng:
--   1. Chạy seed_hcm_two_flows.sql trước (hoặc đảm bảo DB_CapNong đã có sẵn các tài khoản
--      admin@gmail.com, giaohang1@gmail.com, shop1/shop7/shop9@gmail.com, buyer1/buyer2@gmail.com).
--   2. Chạy toàn bộ file này trong MySQL Workbench / DBeaver / MySQL CLI.
--   3. Tải lại trang Web / Mobile để kiểm tra đầy đủ:
--      - Đơn Shipper (PAYOS, COD, WALLET ở trạng thái READY & DELIVERED trên shop9)
--      - Ví Shipper (giaohang1): Ví chính, Tạm giữ, Ký quỹ COD (giao thành công + giao thất bại),
--        Rút tiền (Chờ duyệt, Đã chuyển khoản, Bị từ chối + hoàn tiền)
--      - Ví Shop (shop1, shop7, shop9): Ví chính, Tạm giữ, Cước hoàn hàng, Chiến dịch, 3 trạng thái rút tiền
--      - Ví Buyer (buyer1, buyer2): Nạp tiền, Thanh toán ví, Hoàn tiền, Hoa hồng tiếp thị, 3 trạng thái rút tiền
--      - Ví Sàn / Admin (admin@gmail.com): Tạm giữ cọc chiến dịch, Phí dịch vụ, Sàn bù voucher/freeship, Quyết toán chiến dịch
--
-- Lưu ý: Mọi số dư (balance_after, frozen_after) khớp toán học 100% với bảng wallets.
-- ==============================================================================

USE DB_CapNong;
SET NAMES utf8mb4;
SET @old_safe := @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

-- Đảm bảo cột withdraw_requests.status hỗ trợ đầy đủ PENDING, APPROVED, REJECTED, COMPLETED, FAILED
ALTER TABLE withdraw_requests MODIFY COLUMN status VARCHAR(30) DEFAULT 'PENDING';

SET @now := NOW();

-- ------------------------------------------------------------------------------
-- 1. XÁC ĐỊNH ID TÀI KHOẢN & VÍ HIỆN CÓ
-- ------------------------------------------------------------------------------
SET @u_admin    := (SELECT id FROM users WHERE email = 'admin@gmail.com' LIMIT 1);
SET @u_shipper1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);
SET @u_shop1    := (SELECT id FROM users WHERE email = 'shop1@gmail.com' LIMIT 1);
SET @u_shop7    := (SELECT id FROM users WHERE email = 'shop7@gmail.com' LIMIT 1);
SET @u_shop9    := (SELECT id FROM users WHERE email = 'shop9@gmail.com' LIMIT 1);
SET @u_buyer1   := (SELECT id FROM users WHERE email = 'buyer1@gmail.com' LIMIT 1);
SET @u_buyer2   := (SELECT id FROM users WHERE email = 'buyer2@gmail.com' LIMIT 1);

SET @w_platform := (SELECT wallet_id FROM wallets WHERE type = 'PLATFORM' LIMIT 1);
SET @w_shipper1 := (SELECT wallet_id FROM wallets WHERE user_id = @u_shipper1 AND type = 'SHIPPER' LIMIT 1);
SET @w_shop1    := (SELECT wallet_id FROM wallets WHERE user_id = @u_shop1 AND type = 'SHOP' LIMIT 1);
SET @w_shop7    := (SELECT wallet_id FROM wallets WHERE user_id = @u_shop7 AND type = 'SHOP' LIMIT 1);
SET @w_shop9    := (SELECT wallet_id FROM wallets WHERE user_id = @u_shop9 AND type = 'SHOP' LIMIT 1);
SET @w_buyer1   := (SELECT wallet_id FROM wallets WHERE user_id = @u_buyer1 AND type = 'BUYER' LIMIT 1);
SET @w_buyer2   := (SELECT wallet_id FROM wallets WHERE user_id = @u_buyer2 AND type = 'BUYER' LIMIT 1);

SET @p_xoai := (SELECT product_id FROM products WHERE shop_id = @u_shop9 AND product_name LIKE '%Xoài%' LIMIT 1);
SET @p_oi   := (SELECT product_id FROM products WHERE shop_id = @u_shop9 AND product_name LIKE '%Ổi%' LIMIT 1);

-- ------------------------------------------------------------------------------
-- 2. DỌN DỮ LIỆU VÍ & ĐƠN MẪU CŨ CỦA CÁC TÀI KHOẢN TEST (CHẠY LẠI AN TOÀN)
-- ------------------------------------------------------------------------------
DELETE FROM wallet_transactions
WHERE wallet_id IN (@w_platform, @w_shipper1, @w_shop1, @w_shop7, @w_shop9, @w_buyer1, @w_buyer2);

DELETE FROM withdraw_requests
WHERE wallet_id IN (@w_shipper1, @w_shop1, @w_shop7, @w_shop9, @w_buyer1, @w_buyer2);

-- Xóa các đơn test cũ nếu đã nạp trước đó (chạy lại an toàn)
DELETE FROM order_details
WHERE order_id IN (
    SELECT order_id FROM (
        SELECT order_id FROM orders
        WHERE note LIKE '[UI-TEST]%'
           OR note IN (
               'Giao giờ hành chính, gọi trước khi đến giúp mình nhé',
               'Nhà có chuông cửa, vui lòng giao trước 18h',
               'Để hàng tại quầy lễ tân tầng trệt nếu mình bận họp',
               'Trái cây tươi đóng thùng cẩn thận, cảm ơn shop'
           )
    ) AS tmp_del
);

DELETE FROM orders
WHERE note LIKE '[UI-TEST]%'
   OR note IN (
       'Giao giờ hành chính, gọi trước khi đến giúp mình nhé',
       'Nhà có chuông cửa, vui lòng giao trước 18h',
       'Để hàng tại quầy lễ tân tầng trệt nếu mình bận họp',
       'Trái cây tươi đóng thùng cẩn thận, cảm ơn shop'
   );

-- ------------------------------------------------------------------------------
-- 3. ĐƠN HÀNG MẪU TRÊN SHOP9 (10.8460, 106.7650 — TRONG BÁN KÍNH NHẬN ĐƠN)
--    Đủ 3 phương thức thanh toán: PayOS, COD, Ví CapNong + 1 đơn PayOS đã giao
-- ------------------------------------------------------------------------------
INSERT INTO orders (
    buyer_id, shop_id, shipper_id, status, payment_method,
    shipping_fee, total_amount, cod_amount, wallet_paid_amount,
    recipient_name, recipient_phone, shipping_address,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    note, created_at, ready_at
) VALUES (
    @u_buyer2, @u_shop9, NULL, 'READY', 'PAYOS',
    25000, 174000, NULL, NULL,
    'Nguyễn Thị Minh Châu', '0911000002', '120 Võ Văn Tần, Phường Võ Thị Sáu, Quận 3, TP. Hồ Chí Minh',
    10.7760, 106.6880, 10.8460, 106.7650,
    'Giao giờ hành chính, gọi trước khi đến giúp mình nhé',
    DATE_SUB(@now, INTERVAL 25 MINUTE), DATE_SUB(@now, INTERVAL 20 MINUTE)
);
SET @ord_payos := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES
(@ord_payos, @p_xoai, 3, 35000, 'PRODUCT', 0),
(@ord_payos, @p_oi,   2, 22000, 'PRODUCT', 0);

INSERT INTO orders (
    buyer_id, shop_id, shipper_id, status, payment_method,
    shipping_fee, total_amount, cod_amount, wallet_paid_amount,
    recipient_name, recipient_phone, shipping_address,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    note, created_at, ready_at
) VALUES (
    @u_buyer1, @u_shop9, NULL, 'READY', 'COD',
    22000, 136000, 136000, NULL,
    'Ngô Gia Sang', '0911000001', '45 Lê Lợi, Phường Bến Nghé, Quận 1, TP. Hồ Chí Minh',
    10.7730, 106.7010, 10.8460, 106.7650,
    'Nhà có chuông cửa, vui lòng giao trước 18h',
    DATE_SUB(@now, INTERVAL 20 MINUTE), DATE_SUB(@now, INTERVAL 15 MINUTE)
);
SET @ord_cod := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES
(@ord_cod, @p_xoai, 2, 35000, 'PRODUCT', 0),
(@ord_cod, @p_oi,   2, 22000, 'PRODUCT', 0);

INSERT INTO orders (
    buyer_id, shop_id, shipper_id, status, payment_method,
    shipping_fee, total_amount, cod_amount, wallet_paid_amount,
    recipient_name, recipient_phone, shipping_address,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    note, created_at, ready_at
) VALUES (
    @u_buyer1, @u_shop9, NULL, 'READY', 'WALLET',
    18000, 84000, NULL, 84000,
    'Ngô Gia Sang', '0911000001', '45 Lê Lợi, Phường Bến Nghé, Quận 1, TP. Hồ Chí Minh',
    10.7730, 106.7010, 10.8460, 106.7650,
    'Để hàng tại quầy lễ tân tầng trệt nếu mình bận họp',
    DATE_SUB(@now, INTERVAL 15 MINUTE), DATE_SUB(@now, INTERVAL 10 MINUTE)
);
SET @ord_wallet := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES
(@ord_wallet, @p_oi, 3, 22000, 'PRODUCT', 0);

INSERT INTO orders (
    buyer_id, shop_id, shipper_id, status, payment_method,
    shipping_fee, total_amount, cod_amount, wallet_paid_amount,
    recipient_name, recipient_phone, shipping_address,
    shipping_latitude, shipping_longitude, shop_latitude, shop_longitude,
    note, created_at, ready_at, picked_up_at, delivered_at
) VALUES (
    @u_buyer2, @u_shop9, @u_shipper1, 'DELIVERED', 'PAYOS',
    25000, 95000, NULL, NULL,
    'Nguyễn Thị Minh Châu', '0911000002', '120 Võ Văn Tần, Phường Võ Thị Sáu, Quận 3, TP. Hồ Chí Minh',
    10.7760, 106.6880, 10.8460, 106.7650,
    'Trái cây tươi đóng thùng cẩn thận, cảm ơn shop',
    DATE_SUB(@now, INTERVAL 4 HOUR), DATE_SUB(@now, INTERVAL 3 HOUR),
    DATE_SUB(@now, INTERVAL 2 HOUR), DATE_SUB(@now, INTERVAL 1 HOUR)
);
SET @ord_delivered := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES
(@ord_delivered, @p_xoai, 2, 35000, 'PRODUCT', 0);

-- ------------------------------------------------------------------------------
-- 4. VÍ SHIPPER (giaohang1@gmail.com)
--    Số dư khớp từng đồng: 0 -> 2.000.000 -> ... -> Ví chính 1.394.250đ
--    Đang tạm giữ: 48.500đ | Đang ký quỹ COD: 136.000đ | Khả dụng: 1.258.250đ
-- ------------------------------------------------------------------------------
UPDATE wallets
SET total_balance = 1394250,
    frozen_balance = 48500,
    cod_reserved = 136000,
    total_revenue_all_time = 24250,
    total_withdrawn = 300000,
    update_at = @now
WHERE wallet_id = @w_shipper1;

INSERT INTO withdraw_requests (
    wallet_id, admin_id, status, amount, fee, receive_amount,
    bank_name, bank_account_number, bank_account_holder, reason, admin_note, created_at, processed_at
) VALUES
(@w_shipper1, NULL,     'PENDING',   200000, 0, 200000, 'VietinBank', '10190944000011', 'BUI ANH GIAO', 'Rút cước giao hàng tuần này', NULL,                                          DATE_SUB(@now, INTERVAL 15 MINUTE), NULL),
(@w_shipper1, @u_admin, 'COMPLETED', 300000, 0, 300000, 'VietinBank', '10190944000011', 'BUI ANH GIAO', 'Rút thu nhập tháng 12',       'Đã chuyển khoản đủ 300.000đ qua VietinBank',  DATE_SUB(@now, INTERVAL 24 HOUR),   DATE_SUB(@now, INTERVAL 20 HOUR)),
(@w_shipper1, @u_admin, 'REJECTED',  150000, 0, 150000, 'VietinBank', '10190944000011', 'BUI ANH GIAO', 'Rút tiền về tài khoản mới',   'Tên chủ tài khoản ngân hàng chưa khớp CCCD',  DATE_SUB(@now, INTERVAL 36 HOUR),   DATE_SUB(@now, INTERVAL 33 HOUR));

SET @wr_ship_pend := (SELECT request_id FROM withdraw_requests WHERE wallet_id = @w_shipper1 AND status = 'PENDING'   ORDER BY request_id DESC LIMIT 1);
SET @wr_ship_comp := (SELECT request_id FROM withdraw_requests WHERE wallet_id = @w_shipper1 AND status = 'COMPLETED' ORDER BY request_id DESC LIMIT 1);
SET @wr_ship_rej  := (SELECT request_id FROM withdraw_requests WHERE wallet_id = @w_shipper1 AND status = 'REJECTED'  ORDER BY request_id DESC LIMIT 1);

INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at) VALUES
(@w_shipper1, NULL,           'TOP_UP',               2000000, 2000000,     0, 'Nạp tiền vào ví tài xế qua PayOS',                                                  DATE_SUB(@now, INTERVAL 96 HOUR)),
(@w_shipper1, 5,              'COD_RESERVED',         -130000, 2000000,     0, 'Đơn #5: ký quỹ 130.000đ tiền COD, trả lại khi giao xong hoặc đơn không giao được',  DATE_SUB(@now, INTERVAL 72 HOUR)),
(@w_shipper1, 5,              'SHIPPER_INCOME_HOLD',    24250, 2000000, 24250, 'Đơn #5: tạm giữ cước giao hàng 24.250đ (25.000đ trừ 3% phí dịch vụ)',               DATE_SUB(@now, INTERVAL 71 HOUR)),
(@w_shipper1, 5,              'COD_RESERVE_RELEASED',  130000, 2000000, 24250, 'Đơn #5: giao thành công, gỡ ký quỹ 130.000đ',                                       DATE_SUB(@now, INTERVAL 70 HOUR)),
(@w_shipper1, 5,              'COD_CASH_COLLECTED',   -130000, 1870000, 24250, 'Đơn #5: thu tiền mặt COD 130.000đ của khách, trừ vào tiền ký quỹ',                  DATE_SUB(@now, INTERVAL 4199 MINUTE)),
(@w_shipper1, 5,              'HOLD_RELEASED',         -24250, 1870000,     0, 'Đơn #5 hoàn tất: giải ngân cước tạm giữ sang ví chính',                             DATE_SUB(@now, INTERVAL 48 HOUR)),
(@w_shipper1, 5,              'SHIPPER_INCOME',         24250, 1894250,     0, 'Đơn #5: nhận cước giao hàng 24.250đ về ví chính',                                   DATE_SUB(@now, INTERVAL 2879 MINUTE)),
(@w_shipper1, 4,              'COD_RESERVED',          -95000, 1894250,     0, 'Đơn #4: ký quỹ 95.000đ tiền COD khi nhận đơn',                                      DATE_SUB(@now, INTERVAL 42 HOUR)),
(@w_shipper1, 4,              'COD_RESERVE_RELEASED',   95000, 1894250,     0, 'Đơn #4: giao thất bại, gỡ ký quỹ 95.000đ hoàn lại hạn mức khả dụng',                DATE_SUB(@now, INTERVAL 40 HOUR)),
(@w_shipper1, NULL,           'WITHDRAW_REQUESTED',   -150000, 1744250,     0, CONCAT('Lệnh rút #', @wr_ship_rej, ': rút 150.000đ về VietinBank ••••0011'),         DATE_SUB(@now, INTERVAL 36 HOUR)),
(@w_shipper1, NULL,           'WITHDRAW_REFUNDED',     150000, 1894250,     0, CONCAT('Hoàn lại số dư lệnh rút #', @wr_ship_rej, ' (Tên chủ TK chưa khớp CCCD)'),   DATE_SUB(@now, INTERVAL 33 HOUR)),
(@w_shipper1, NULL,           'WITHDRAW_REQUESTED',   -300000, 1594250,     0, CONCAT('Lệnh rút #', @wr_ship_comp, ': rút 300.000đ về VietinBank ••••0011'),        DATE_SUB(@now, INTERVAL 24 HOUR)),
(@w_shipper1, @ord_delivered, 'SHIPPER_INCOME_HOLD',    24250, 1594250, 24250, CONCAT('Đơn #', @ord_delivered, ': tạm giữ cước giao hàng 24.250đ chờ khách xác nhận'), DATE_SUB(@now, INTERVAL 3 HOUR)),
(@w_shipper1, 6,              'SHIPPER_INCOME_HOLD',    24250, 1594250, 48500, 'Đơn #6: tạm giữ cước giao hàng 24.250đ chờ hoàn tất',                               DATE_SUB(@now, INTERVAL 2 HOUR)),
(@w_shipper1, @ord_cod,       'COD_RESERVED',         -136000, 1594250, 48500, CONCAT('Đơn #', @ord_cod, ': giữ chỗ ký quỹ 136.000đ cho đơn COD'),                  DATE_SUB(@now, INTERVAL 45 MINUTE)),
(@w_shipper1, NULL,           'WITHDRAW_REQUESTED',   -200000, 1394250, 48500, CONCAT('Lệnh rút #', @wr_ship_pend, ': rút 200.000đ về VietinBank ••••0011'),        DATE_SUB(@now, INTERVAL 15 MINUTE));

-- ------------------------------------------------------------------------------
-- 5. VÍ SHOP (shop1, shop7, shop9)
--    Số dư khớp từng đồng: 0 -> ... -> Ví chính 1.094.500đ | Tạm giữ: 134.100đ
-- ------------------------------------------------------------------------------
UPDATE wallets
SET total_balance = 1094500,
    frozen_balance = 134100,
    cod_reserved = 0,
    total_revenue_all_time = 2594500,
    total_withdrawn = 1000000,
    update_at = @now
WHERE wallet_id IN (@w_shop1, @w_shop7, @w_shop9);

INSERT INTO withdraw_requests (
    wallet_id, admin_id, status, amount, fee, receive_amount,
    bank_name, bank_account_number, bank_account_holder, reason, admin_note, created_at, processed_at
)
SELECT sw.wid, t.aid, t.st, t.amt, 0, t.amt, 'Vietcombank', sw.acc, sw.holder, t.rsn, t.anote, t.cat, t.pat
FROM (
    SELECT @w_shop1 AS wid, '0071000000001' AS acc, 'TRAN VAN KIET'  AS holder
    UNION ALL SELECT @w_shop7, '0071000000007', 'NGUYEN THI THU'
    UNION ALL SELECT @w_shop9, '0071000000009', 'LY THI HANH'
) sw
CROSS JOIN (
    SELECT NULL     AS aid, 'PENDING'   AS st,  500000 AS amt, 'Rút tiền bán nông sản đợt này' AS rsn, NULL                                      AS anote, DATE_SUB(@now, INTERVAL 20 MINUTE) AS cat, NULL                             AS pat
    UNION ALL SELECT @u_admin, 'COMPLETED',    1000000,        'Rút doanh thu tuần',                   'Kế toán đã chuyển khoản đủ 1.000.000đ',           DATE_SUB(@now, INTERVAL 18 HOUR),          DATE_SUB(@now, INTERVAL 14 HOUR)
    UNION ALL SELECT @u_admin, 'REJECTED',      400000,        'Rút doanh thu đợt 1',                  'Tài khoản nhận tiền tạm khóa giao dịch',          DATE_SUB(@now, INTERVAL 30 HOUR),          DATE_SUB(@now, INTERVAL 27 HOUR)
) t;

INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at)
SELECT sw.wid, t.oid, t.tp, t.amt, t.bal, t.frz,
       CASE
         WHEN t.wr_st IS NOT NULL AND t.tp = 'WITHDRAW_REQUESTED' THEN
           CONCAT('Lệnh rút #', (SELECT wr.request_id FROM withdraw_requests wr WHERE wr.wallet_id = sw.wid AND wr.status = t.wr_st ORDER BY wr.request_id DESC LIMIT 1), ': ', t.dsc)
         WHEN t.wr_st IS NOT NULL AND t.tp = 'WITHDRAW_REFUNDED' THEN
           CONCAT('Hoàn lại số dư lệnh rút #', (SELECT wr.request_id FROM withdraw_requests wr WHERE wr.wallet_id = sw.wid AND wr.status = t.wr_st ORDER BY wr.request_id DESC LIMIT 1), ' (Tài khoản nhận tiền tạm khóa giao dịch)')
         ELSE t.dsc
       END,
       t.at_time
FROM (
    SELECT @w_shop1 AS wid
    UNION ALL SELECT @w_shop7
    UNION ALL SELECT @w_shop9
) sw
CROSS JOIN (
    SELECT 5              AS oid, 'SHOP_INCOME_HOLD'            AS tp,    94500 AS amt,       0 AS bal,  94500 AS frz, NULL        AS wr_st, 'Đơn #5: tạm giữ tiền hàng 94.500đ (105.000đ trừ 10% phí dịch vụ)'            AS dsc, DATE_SUB(@now, INTERVAL 72 HOUR)   AS at_time
    UNION ALL SELECT 5,           'HOLD_RELEASED',                       -94500,             0,              0,        NULL,                 'Đơn #5 hoàn tất: giải ngân tiền hàng tạm giữ sang ví chính',                         DATE_SUB(@now, INTERVAL 60 HOUR)
    UNION ALL SELECT 5,           'SHOP_INCOME',                          94500,         94500,              0,        NULL,                 'Đơn #5: nhận tiền hàng thực nhận 94.500đ về ví chính',                               DATE_SUB(@now, INTERVAL 3599 MINUTE)
    UNION ALL SELECT NULL,        'CAMPAIGN_FARM_INCOME',               2500000,       2594500,              0,        NULL,                 'Quyết toán lô nông sản chiến dịch giải cứu nông sản TP.HCM',                         DATE_SUB(@now, INTERVAL 48 HOUR)
    UNION ALL SELECT 4,           'SHOP_RETURN_SHIPPING_DEDUCT',         -25000,       2569500,              0,        NULL,                 'Đơn #4: thanh toán cước vận chuyển hoàn hàng về vườn',                               DATE_SUB(@now, INTERVAL 36 HOUR)
    UNION ALL SELECT 4,           'SHOP_RETURN_SHIPPING_REFUND',          25000,       2594500,              0,        NULL,                 'Đơn #4: hoàn lại cước ship hoàn do hủy yêu cầu trả hàng',                            DATE_SUB(@now, INTERVAL 34 HOUR)
    UNION ALL SELECT NULL,        'WITHDRAW_REQUESTED',                 -400000,       2194500,              0,        'REJECTED',           'rút 400.000đ về Vietcombank',                                                        DATE_SUB(@now, INTERVAL 30 HOUR)
    UNION ALL SELECT NULL,        'WITHDRAW_REFUNDED',                   400000,       2594500,              0,        'REJECTED',           'Hoàn lại 400.000đ',                                                                  DATE_SUB(@now, INTERVAL 27 HOUR)
    UNION ALL SELECT NULL,        'WITHDRAW_REQUESTED',                -1000000,       1594500,              0,        'COMPLETED',          'rút 1.000.000đ về Vietcombank',                                                      DATE_SUB(@now, INTERVAL 18 HOUR)
    UNION ALL SELECT @ord_delivered, 'SHOP_INCOME_HOLD',                 134100,       1594500,         134100,        NULL,                 'Tạm giữ tiền hàng đơn mới giao chờ khách xác nhận hoàn tất',                         DATE_SUB(@now, INTERVAL 3 HOUR)
    UNION ALL SELECT NULL,        'WITHDRAW_REQUESTED',                 -500000,       1094500,         134100,        'PENDING',            'rút 500.000đ về Vietcombank',                                                        DATE_SUB(@now, INTERVAL 20 MINUTE)
) t;

-- ------------------------------------------------------------------------------
-- 6. VÍ BUYER (buyer1, buyer2)
--    Số dư khớp từng đồng: 0 -> 1.500.000 -> ... -> Ví chính 1.245.000đ
-- ------------------------------------------------------------------------------
UPDATE wallets
SET total_balance = 1245000,
    frozen_balance = 0,
    cod_reserved = 0,
    total_revenue_all_time = 199000,
    total_withdrawn = 200000,
    update_at = @now
WHERE wallet_id IN (@w_buyer1, @w_buyer2);

INSERT INTO withdraw_requests (
    wallet_id, admin_id, status, amount, fee, receive_amount,
    bank_name, bank_account_number, bank_account_holder, reason, admin_note, created_at, processed_at
)
SELECT bw.wid, t.aid, t.st, t.amt, 0, t.amt, 'Techcombank', bw.acc, bw.holder, t.rsn, t.anote, t.cat, t.pat
FROM (
    SELECT @w_buyer1 AS wid, '1903668899001' AS acc, 'NGO GIA SANG'         AS holder
    UNION ALL SELECT @w_buyer2, '1903668899002', 'NGUYEN THI MINH CHAU'
) bw
CROSS JOIN (
    SELECT NULL     AS aid, 'PENDING'   AS st, 100000 AS amt, 'Rút tiền hoàn đơn và hoa hồng' AS rsn, NULL                                     AS anote, DATE_SUB(@now, INTERVAL 20 MINUTE) AS cat, NULL                             AS pat
    UNION ALL SELECT @u_admin, 'COMPLETED',    200000,        'Rút hoa hồng tiếp thị',                'Đã chuyển khoản qua Techcombank',                 DATE_SUB(@now, INTERVAL 6 HOUR),           DATE_SUB(@now, INTERVAL 3 HOUR)
    UNION ALL SELECT @u_admin, 'REJECTED',     100000,        'Rút số dư hoàn đơn',                   'Số tài khoản ngân hàng chưa chính xác',           DATE_SUB(@now, INTERVAL 14 HOUR),          DATE_SUB(@now, INTERVAL 12 HOUR)
) t;

INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at)
SELECT bw.wid, t.oid, t.tp, t.amt, t.bal, 0,
       CASE
         WHEN t.wr_st IS NOT NULL AND t.tp = 'WITHDRAW_REQUESTED' THEN
           CONCAT('Lệnh rút #', (SELECT wr.request_id FROM withdraw_requests wr WHERE wr.wallet_id = bw.wid AND wr.status = t.wr_st ORDER BY wr.request_id DESC LIMIT 1), ': ', t.dsc)
         WHEN t.wr_st IS NOT NULL AND t.tp = 'WITHDRAW_REFUNDED' THEN
           CONCAT('Hoàn lại số dư lệnh rút #', (SELECT wr.request_id FROM withdraw_requests wr WHERE wr.wallet_id = bw.wid AND wr.status = t.wr_st ORDER BY wr.request_id DESC LIMIT 1), ' (Số tài khoản ngân hàng chưa chính xác)')
         ELSE t.dsc
       END,
       t.at_time
FROM (
    SELECT @w_buyer1 AS wid
    UNION ALL SELECT @w_buyer2
) bw
CROSS JOIN (
    SELECT NULL        AS oid, 'TOP_UP'                       AS tp, 1500000 AS amt, 1500000 AS bal, NULL        AS wr_st, 'Nạp tiền vào ví CapNong qua PayOS'                           AS dsc, DATE_SUB(@now, INTERVAL 96 HOUR)   AS at_time
    UNION ALL SELECT @ord_wallet, 'ORDER_WALLET_PAYMENT',             -84000,        1416000,        NULL,                 'Thanh toán đơn hàng nông sản bằng ví CapNong',                       DATE_SUB(@now, INTERVAL 72 HOUR)
    UNION ALL SELECT 4,        'ORDER_WALLET_REFUND',                  95000,        1511000,        NULL,                 'Hoàn lại tiền đơn #4 giao không thành công vào ví',                  DATE_SUB(@now, INTERVAL 54 HOUR)
    UNION ALL SELECT 5,        'BUYER_REFUND',                         35000,        1546000,        NULL,                 'Hoàn tiền một phần đơn hàng #5 được nhà vườn chấp thuận',            DATE_SUB(@now, INTERVAL 48 HOUR)
    UNION ALL SELECT NULL,     'REFERRAL_COMMISSION',                  24000,        1570000,        NULL,                 'Hoa hồng tiếp thị liên kết 2% từ đơn hàng bạn bè đặt mua',           DATE_SUB(@now, INTERVAL 36 HOUR)
    UNION ALL SELECT NULL,     'REFERRAL_COMMISSION',                  45000,        1615000,        NULL,                 'Hoa hồng tiếp thị liên kết 2% từ chiến dịch giải cứu nông sản',      DATE_SUB(@now, INTERVAL 24 HOUR)
    UNION ALL SELECT NULL,     'CAMPAIGN_DEPOSIT_WALLET_PAID',        -70000,        1545000,        NULL,                 'Đặt cọc đơn giải cứu nông sản bằng ví CapNong',                      DATE_SUB(@now, INTERVAL 18 HOUR)
    UNION ALL SELECT NULL,     'WITHDRAW_REQUESTED',                 -100000,        1445000,        'REJECTED',           'rút 100.000đ về Techcombank',                                        DATE_SUB(@now, INTERVAL 14 HOUR)
    UNION ALL SELECT NULL,     'WITHDRAW_REFUNDED',                   100000,        1545000,        'REJECTED',           'Hoàn lại 100.000đ',                                                  DATE_SUB(@now, INTERVAL 12 HOUR)
    UNION ALL SELECT NULL,     'WITHDRAW_REQUESTED',                 -200000,        1345000,        'COMPLETED',          'rút 200.000đ về Techcombank',                                        DATE_SUB(@now, INTERVAL 6 HOUR)
    UNION ALL SELECT NULL,     'WITHDRAW_REQUESTED',                 -100000,        1245000,        'PENDING',            'rút 100.000đ về Techcombank',                                        DATE_SUB(@now, INTERVAL 20 MINUTE)
) t;

-- ------------------------------------------------------------------------------
-- 7. VÍ SÀN / ADMIN (PLATFORM — admin@gmail.com)
--    Số dư khớp từng đồng: Ví chính 556.250đ | Tạm giữ (Escrow + Phí sàn): 2.015.650đ
-- ------------------------------------------------------------------------------
UPDATE wallets
SET total_balance = 556250,
    frozen_balance = 2015650,
    commission_wallet = 11250,
    total_revenue_all_time = 581250,
    update_at = @now
WHERE wallet_id = @w_platform;

INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at) VALUES
(@w_platform, NULL,           'CAMPAIGN_DEPOSIT_HOLD',       3500000,      0, 3500000, 'Tạm giữ tiền cọc chiến dịch giải cứu Khoai lang mật',                DATE_SUB(@now, INTERVAL 72 HOUR)),
(@w_platform, 5,              'PLATFORM_INCOME_HOLD',          11250,      0, 3511250, 'Đơn #5: tạm giữ phí dịch vụ sàn 11.250đ (nông dân 10% + shipper 3%)', DATE_SUB(@now, INTERVAL 60 HOUR)),
(@w_platform, 5,              'HOLD_RELEASED',                -11250,      0, 3500000, 'Đơn #5 hoàn tất: giải ngân phí dịch vụ sàn sang ví chính',           DATE_SUB(@now, INTERVAL 48 HOUR)),
(@w_platform, 5,              'PLATFORM_FARMER_FEE',           10500,  10500, 3500000, 'Đơn #5: thu phí dịch vụ nông dân (10% tiền hàng)',                   DATE_SUB(@now, INTERVAL 2879 MINUTE)),
(@w_platform, 5,              'PLATFORM_SHIPPER_FEE',            750,  11250, 3500000, 'Đơn #5: thu phí dịch vụ giao hàng (3% cước ship)',                   DATE_SUB(@now, INTERVAL 2878 MINUTE)),
(@w_platform, NULL,           'CAMPAIGN_DEPOSIT_RELEASED',  -1500000,  11250, 2000000, 'Giải ngân tiền cọc chiến dịch đợt 1 cho nhà vườn',                   DATE_SUB(@now, INTERVAL 40 HOUR)),
(@w_platform, NULL,           'CAMPAIGN_REMAINING_COLLECTED',2500000,2511250, 2000000, 'Thu phần thanh toán còn lại các đơn chiến dịch đã giao',             DATE_SUB(@now, INTERVAL 36 HOUR)),
(@w_platform, NULL,           'CAMPAIGN_FARM_PAYOUT',       -1750000, 761250, 2000000, 'Chi trả tiền hàng chiến dịch về ví nhà vườn',                        DATE_SUB(@now, INTERVAL 30 HOUR)),
(@w_platform, NULL,           'CAMPAIGN_SHIPPER_PAYOUT',     -180000, 581250, 2000000, 'Chi trả cước giao hàng chiến dịch cho đội ngũ tài xế',               DATE_SUB(@now, INTERVAL 28 HOUR)),
(@w_platform, 6,              'PLATFORM_VOUCHER_SUBSIDY',     -15000, 566250, 2000000, 'Đơn #6: sàn tài trợ mã giảm giá cho người mua',                      DATE_SUB(@now, INTERVAL 18 HOUR)),
(@w_platform, 6,              'PLATFORM_FREESHIP_SUBSIDY',    -10000, 556250, 2000000, 'Đơn #6: sàn tài trợ mã miễn phí vận chuyển',                         DATE_SUB(@now, INTERVAL 17 HOUR)),
(@w_platform, @ord_delivered, 'PLATFORM_INCOME_HOLD',          15650, 556250, 2015650, CONCAT('Đơn #', @ord_delivered, ': tạm giữ phí dịch vụ sàn chờ đơn hoàn tất'), DATE_SUB(@now, INTERVAL 2 HOUR));

SET SQL_SAFE_UPDATES = @old_safe;
