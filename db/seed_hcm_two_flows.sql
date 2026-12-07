-- ==============================================================================
-- CAPNONG - DỮ LIỆU TEST TẠI TP. HỒ CHÍ MINH CHO 2 LUỒNG TẠO CHIẾN DỊCH (seed_hcm_two_flows.sql)
-- Dựa trên sep_minimal.sql (cùng 4 vai trò, danh mục và mật khẩu), thêm hub, shop lân cận, người mua, tài xế.
--
-- !!! CẢNH BÁO: file này XOÁ SẠCH dữ liệu hiện có trong mọi bảng của DB_CapNong rồi nạp lại dữ liệu test.
-- Cấu trúc bảng do BE (Hibernate ddl-auto: update) tự tạo khi khởi động.
--
-- Cách dùng:
--   1. Chạy BE ít nhất 1 lần để Hibernate tự tạo/cập nhật toàn bộ bảng trong DB_CapNong (nếu chạy mới).
--   2. Chạy cả file này trong MySQL Workbench để xoá dữ liệu cũ và nạp dữ liệu test.
--   3. Đăng xuất và đăng nhập lại trên web / app.
--
-- Tài khoản (mật khẩu: Admin@123)
--   admin@gmail.com
--   shop1..shop6@gmail.com    cụm Hóc Môn - Củ Chi - Bình Chánh (cách điểm tập kết Hóc Môn dưới 10 km)
--   shop7..shop11@gmail.com   cụm Thủ Đức (quanh 20 Võ Văn Ngân)
--   shop12@gmail.com          shop tạm ngưng: không được hiện trong danh sách shop lân cận
--   buyer1..buyer10@gmail.com người mua, ví CapNong có 50.000.000đ để cọc không cần PayOS
--   (Tất cả các role: buyer, shop, tài xế/shipper, admin/platform đều có 50.000.000đ trong ví để demo)
--   taixe1..taixe9@gmail.com  tài xế xe ra hub, rải quanh điểm tập kết để thử bán kính:
--       trong 3 km: taixe1 (1 tấn), taixe2 (bán tải), taixe3 (1 tấn)
--       3 - 5 km: taixe4 (2 tấn) · 5 - 10 km: taixe5 (2 tấn), taixe6 (5 tấn)
--       10 - 20 km: taixe7 (5 tấn), taixe8 (1 tấn) · trên 20 km: taixe9 (5 tấn, chỉ hiện khi chọn "Tất cả")
--   giaohang1..4@gmail.com    shipper giao tận nhà (giaohang4 đi xe máy, chở tối đa 60 kg)
--
-- Đơn TEST-HV-PO-20 (Long Thành, 60 kg) xa mọi hub hơn 20 km nên CHƯA chia hub: còn đơn này thì chưa gọi xe được.
-- Mở tab Bản đồ hub để thêm hub mới ở Long Thành, hoặc gán đơn vào một hub có sẵn, rồi đổi cỡ xe để so số xe.
--
-- Luồng 1 - Admin tạo chiến dịch
--   admin > Chiến dịch giải cứu > Tạo chiến dịch (điểm tập kết gõ "Hóc Môn" hoặc "Võ Văn Ngân")
--   > Mời shop lân cận > shop đăng ký số kg > admin duyệt > Mở bán > buyer đặt đơn.
-- Luồng 2 - Shop tạo chiến dịch
--   shop1 > Kênh Nhà Vườn > đề xuất chiến dịch (thu hoạch từ ít nhất 3 ngày nữa) > mời shop lân cận
--   > shop được mời đồng ý số kg (tổng từ 200 kg) > gửi duyệt > admin duyệt và đăng chiến dịch.
-- Chiến dịch có sẵn (đều ở trạng thái THRESHOLD_MET, HÔM NAY mở điểm tập kết để gom hàng):
--   1. "TEST-HV-01" Khoai lang mật (Hóc Môn): 2.890 kg / 21 đơn (đơn PO-20 ở Long Thành xa hub > 20 km).
--   2. "TEST-HV-02" Xoài cát (Thủ Đức): 1.200 kg / 10 đơn (tất cả đơn đều gần 5 hub, gom hàng & gọi xe ngay).
--   Làm tiếp: admin Dự toán & gọi xe > taixe nhận > Gom hàng > cân lô > đóng gói > Chốt ra hub.
-- ==============================================================================

CREATE DATABASE IF NOT EXISTS DB_CapNong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE DB_CapNong;

SET NAMES utf8mb4;

-- ------------------------------------------------------------------------------
-- A. XOÁ DỮ LIỆU CŨ (nếu đã có — cấu trúc bảng do BE tự tạo khi chạy dự án)
-- ------------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS sp_clear_all_tables;
DELIMITER $$
CREATE PROCEDURE sp_clear_all_tables()
BEGIN
    DECLARE done INT DEFAULT 0;
    DECLARE tbl VARCHAR(255);
    DECLARE cur CURSOR FOR
        SELECT table_name FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE';
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

    SET FOREIGN_KEY_CHECKS = 0;
    OPEN cur;
    read_loop: LOOP
        FETCH cur INTO tbl;
        IF done THEN LEAVE read_loop; END IF;
        SET @q = CONCAT('TRUNCATE TABLE `', tbl, '`');
        PREPARE stmt FROM @q;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END LOOP;
    CLOSE cur;
    SET FOREIGN_KEY_CHECKS = 1;
END$$
DELIMITER ;
CALL sp_clear_all_tables();
DROP PROCEDURE IF EXISTS sp_clear_all_tables;

-- ------------------------------------------------------------------------------
-- B. DỮ LIỆU TEST
-- ------------------------------------------------------------------------------
SET @now   := NOW();
SET @today := CURDATE();
SET @pwd   := '$2a$12$lU/EpH6mhkL4ERuMRO2cjeeT1CPHxqAyDHGwnDctIWzojS6k/oG/K';
SET @logo  := 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252594/brands/srflhqfol1ckwavsaa1n.jpg';
SET @old_safe := @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

-- ------------------------------------------------------------------------------
-- 1. VAI TRÒ, DANH MỤC, ADMIN
-- ------------------------------------------------------------------------------
INSERT INTO roles (id, name, description) VALUES
(1, 'BUYER',   'Role dành cho Người mua hàng'),
(2, 'SHOP',    'Role dành cho Cửa hàng / Nhà vườn CapNong'),
(3, 'SHIPPER', 'Role dành cho Người giao hàng'),
(4, 'ADMIN',   'Role dành cho Quản trị viên hệ thống');

INSERT INTO categories (category_id, name, description) VALUES
(1, 'Rau lá', 'Các loại rau xanh tươi sạch: rau muống, cải, xà lách, rau thơm thu hoạch sáng sớm.'),
(2, 'Củ', 'Các loại củ tươi ngon: cà rốt, khoai tây, khoai lang, củ cải, hành tỏi Đà Lạt.'),
(3, 'Quả / Trái cây', 'Trái cây tươi đặc sản: chuối, bưởi da xanh, xoài cát, cam sành, dâu tây mọng nước.'),
(4, 'Nông sản hữu cơ VietGAP', 'Nông sản canh tác tự nhiên đạt chuẩn chứng nhận an toàn thực phẩm.'),
(5, 'Combo & Túi mù', 'Gói rau củ theo món ăn và túi mù nông sản tiết kiệm bảo vệ môi trường.');

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, create_at)
VALUES ('admin@gmail.com', @pwd, 4, 'ACTIVE', 'Quản Trị Viên Hệ Thống', '0900000000', '1 Công Xã Paris, Quận 1, TP. Hồ Chí Minh', 0,
        'Vietcombank', '0011001234567', 'CAPNONG ADMIN', 5.0, 'Quản trị viên toàn hệ thống CapNong', @now);
SET @admin := LAST_INSERT_ID();

-- ------------------------------------------------------------------------------
-- 2. SHOP / NHÀ VƯỜN (toạ độ thật để tìm shop lân cận)
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_shop;
CREATE TEMPORARY TABLE tmp_hv_shop (
    n INT, owner VARCHAR(100), shop VARCHAR(150), address VARCHAR(255), lat DOUBLE, lon DOUBLE, active TINYINT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_shop VALUES
-- Cụm Hóc Môn - Củ Chi - Bình Chánh
( 1,'Trần Văn Kiệt', 'Vườn Rau Xuân Thới Sơn',     'Xã Xuân Thới Sơn, Huyện Hóc Môn, TP. Hồ Chí Minh',     10.8800, 106.5700, 1),
( 2,'Lê Thị Hoa',    'Nông Trại Tân Xuân',         'Xã Tân Xuân, Huyện Hóc Môn, TP. Hồ Chí Minh',           10.8855, 106.6010, 1),
( 3,'Phạm Minh Tâm', 'Vườn Củ Quả Bà Điểm',        'Xã Bà Điểm, Huyện Hóc Môn, TP. Hồ Chí Minh',            10.8420, 106.5960, 1),
( 4,'Võ Thị Lan',    'Hợp Tác Xã Nhị Bình',        'Xã Nhị Bình, Huyện Hóc Môn, TP. Hồ Chí Minh',           10.9010, 106.6710, 1),
( 5,'Huỳnh Văn Phúc','Vườn Bí Củ Chi',             'Xã Tân Phú Trung, Huyện Củ Chi, TP. Hồ Chí Minh',       10.9560, 106.5560, 1),
( 6,'Đỗ Thị Mai',    'Vườn Nhà Mai Vĩnh Lộc',      'Xã Vĩnh Lộc A, Huyện Bình Chánh, TP. Hồ Chí Minh',      10.8230, 106.5780, 1),
-- Cụm Thủ Đức
( 7,'Nguyễn Thị Thu','Vườn Rau Sạch Linh Trung',   '12 Đường số 9, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh',   10.8700, 106.8030, 1),
( 8,'Trần Văn Lộc',  'Nông Trại Hiệp Phú',         '45 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh',    10.8470, 106.7770, 1),
( 9,'Lý Thị Hạnh',   'Vườn Trái Cây Bình Thọ',     '8 Đặng Văn Bi, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh',     10.8460, 106.7650, 1),
(10,'Bùi Văn Sơn',   'Nông Sản Long Trường',       '120 Nguyễn Duy Trinh, Phường Long Trường, TP. Thủ Đức, TP. Hồ Chí Minh', 10.8080, 106.8170, 1),
(11,'Ngô Thị Yến',   'Vườn Tam Bình',              '30 Gò Dưa, Phường Tam Bình, TP. Thủ Đức, TP. Hồ Chí Minh',         10.8720, 106.7400, 1),
(12,'Lý Văn Nam',    'Vườn Rau Tạm Ngưng',         '30 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh',    10.8490, 106.7740, 0);

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_name, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, logo_url, shop_latitude, shop_longitude, create_at)
SELECT CONCAT('shop', t.n, '@gmail.com'), @pwd, 2, 'ACTIVE', t.owner, CONCAT('0933', LPAD(t.n, 6, '0')), t.address, t.shop, t.active,
       'Vietcombank', CONCAT('0071', LPAD(t.n, 9, '0')), UPPER(CONCAT('NHA VUON ', t.n)), 4.8,
       'Nhà vườn TP. Hồ Chí Minh dùng để test chiến dịch giải cứu.', @logo, t.lat, t.lon, @now
FROM tmp_hv_shop t ORDER BY t.n;

INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'SHOP', 50000000, 0, 0, 0, 0, 0, @now, @now
FROM users u WHERE u.role_id = 2;

-- Mỗi shop bán vài mặt hàng ở các danh mục khác nhau (để lọc "cùng danh mục" khi mời shop)
DROP TEMPORARY TABLE IF EXISTS tmp_hv_product;
CREATE TEMPORARY TABLE tmp_hv_product (
    shop INT, category INT, name VARCHAR(150), price INT, stock INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_product VALUES
-- Shop 1 (Hóc Môn - 11 sản phẩm): Khoai lang mật, Cải ngọt, Cà rốt, Bắp ngọt, Rau muống, Nấm đùi gà, Dứa (Thơm), Cà chua, Đậu bắp, Rau thơm, Bí đỏ hồ lô
(1,2,'Khoai lang mật',22000,400),(1,1,'Cải ngọt',18000,150),(1,2,'Cà rốt',25000,180),(1,2,'Bắp ngọt',12000,200),(1,1,'Rau muống',12000,160),(1,4,'Nấm đùi gà',34000,90),(1,3,'Dứa (Thơm)',18000,150),(1,3,'Cà chua',20000,180),(1,1,'Đậu bắp',22000,140),(1,1,'Rau thơm',28000,90),(1,3,'Bí đỏ hồ lô',17000,160),
-- Shop 2 (Hóc Môn - 10 sản phẩm): Khoai lang tím, Bí đỏ hồ lô, Cải bó xôi, Bông cải xanh, Cà chua bi, Cà rốt, Nấm đùi gà, Bắp ngọt, Ớt chuông đỏ, Cải ngọt
(2,2,'Khoai lang tím',24000,300),(2,3,'Bí đỏ hồ lô',16000,250),(2,1,'Cải bó xôi',22000,120),(2,4,'Bông cải xanh',38000,110),(2,3,'Cà chua bi',34000,130),(2,2,'Cà rốt',24000,160),(2,4,'Nấm đùi gà',35000,100),(2,2,'Bắp ngọt',13000,170),(2,3,'Ớt chuông đỏ',40000,90),(2,1,'Cải ngọt',18000,140),
-- Shop 3 (Hóc Môn - 10 sản phẩm): Củ cải trắng, Dưa leo, Cà chua bi, Xà lách mỡ, Khổ qua, Cà rốt, Bắp cải trắng, Chanh không hạt, Rau thơm, Đậu bắp
(3,2,'Củ cải trắng',14000,200),(3,3,'Dưa leo',17000,180),(3,3,'Cà chua bi',35000,140),(3,1,'Xà lách mỡ',18000,130),(3,3,'Khổ qua',20000,110),(3,2,'Cà rốt',23000,150),(3,1,'Bắp cải trắng',16000,140),(3,3,'Chanh không hạt',18000,130),(3,1,'Rau thơm',29000,80),(3,1,'Đậu bắp',21000,130),
-- Shop 4 (Hóc Môn - 10 sản phẩm): Rau muống, Cải thìa, Khoai tây vàng, Bí đao, Cà rốt, Nấm đùi gà, Đậu bắp, Bí ngòi xanh, Cải bẹ xanh, Cà chua
(4,1,'Rau muống',12000,160),(4,1,'Cải thìa',16000,120),(4,2,'Khoai tây vàng',30000,150),(4,3,'Bí đao',13000,180),(4,2,'Cà rốt',24000,140),(4,4,'Nấm đùi gà',33000,110),(4,1,'Đậu bắp',21000,130),(4,2,'Bí ngòi xanh',25000,120),(4,1,'Cải bẹ xanh',17000,120),(4,3,'Cà chua',20000,150),
-- Shop 5 (Củ Chi - 12 sản phẩm): Khoai mì, Bí đao, Rau ngót, Mồng tơi, Khoai lang mật, Bí đỏ hồ lô, Rau dền, Khoai môn, Nấm đùi gà, Ớt chuông đỏ, Đậu bắp, Cà chua, Cà chua bi
(5,2,'Khoai mì',11000,500),(5,3,'Bí đao',13000,300),(5,1,'Rau ngót',10000,160),(5,1,'Mồng tơi',10000,180),(5,2,'Khoai lang mật',21000,200),(5,3,'Bí đỏ hồ lô',17000,160),(5,1,'Rau dền',14000,140),(5,2,'Khoai môn',34000,120),(5,4,'Nấm đùi gà',33000,100),(5,3,'Ớt chuông đỏ',41000,85),(5,1,'Đậu bắp',22000,130),(5,3,'Cà chua',20000,160),(5,3,'Cà chua bi',32000,110);

INSERT INTO products (shop_id, category_id, product_name, unit, origin, selling_price, stock_quantity, description, status, updated_at, discount_percent)
SELECT u.id, t.category, t.name, 'kg', 'TP. Hồ Chí Minh', t.price, t.stock,
       CONCAT(t.name, ' thu hoạch trong ngày tại vườn.'), 'ACTIVE', @now, 0
FROM tmp_hv_product t
JOIN users u ON u.email = CONCAT('shop', t.shop, '@gmail.com') COLLATE utf8mb4_unicode_ci;

-- ------------------------------------------------------------------------------
-- 3. HUB TẠI TP. HỒ CHÍ MINH (9 hub trọng điểm để test chia & gộp xe nhiều tuyến)
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_hub;
CREATE TEMPORARY TABLE tmp_hv_hub (
    n INT, name VARCHAR(150), address VARCHAR(500), lat DOUBLE, lon DOUBLE
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_hub VALUES
( 1,'Hub Quận 12',          '1 Nguyễn Văn Quá, Phường Đông Hưng Thuận, Quận 12, TP. Hồ Chí Minh',    10.8420, 106.6270),
( 2,'Hub Gò Vấp',           '200 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',              10.8350, 106.6700),
( 3,'Hub Tân Bình',         '364 Cộng Hòa, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh',               10.8010, 106.6440),
( 4,'Hub Thủ Đức',          '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh',       10.8506, 106.7719),
( 5,'Hub Quận 7',           '15 Nguyễn Thị Thập, Phường Tân Phong, Quận 7, TP. Hồ Chí Minh',         10.7380, 106.7150),
( 6,'Hub Bình Thạnh',       '152 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh',    10.8025, 106.7105),
( 7,'Hub Bình Tân',         '50 Tên Lửa, Phường An Lạc A, Quận Bình Tân, TP. Hồ Chí Minh',           10.7485, 106.6135),
( 8,'Hub Quận 10',          '280 Cách Mạng Tháng Tám, Phường 12, Quận 10, TP. Hồ Chí Minh',          10.7795, 106.6745),
( 9,'Hub Quận 9 (Long Trường)','100 Nguyễn Duy Trinh, Phường Long Trường, TP. Thủ Đức, TP. Hồ Chí Minh', 10.8090, 106.8150);

INSERT INTO delivery_hubs (name, address, latitude, longitude, phone, open_hours, note, active, created_at, updated_at)
SELECT t.name, t.address, t.lat, t.lon, CONCAT('0933100', LPAD(t.n, 3, '0')), '6:00 – 20:00', NULL, 1, @now, @now
FROM tmp_hv_hub t ORDER BY t.n;

-- ------------------------------------------------------------------------------
-- 4. NGƯỜI MUA (kèm sổ địa chỉ và ví để cọc)
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_buyer;
CREATE TEMPORARY TABLE tmp_hv_buyer (
    n INT, full_name VARCHAR(100), address VARCHAR(255), lat DOUBLE, lon DOUBLE
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_buyer VALUES
( 1,'Ngô Gia Sang',          '45 Lê Lợi, Phường Bến Nghé, Quận 1, TP. Hồ Chí Minh',              10.7730, 106.7010),
( 2,'Nguyễn Thị Minh Châu',  '120 Võ Văn Tần, Phường Võ Thị Sáu, Quận 3, TP. Hồ Chí Minh',       10.7760, 106.6880),
( 3,'Trần Quốc Bảo',         '101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh',      10.7390, 106.7100),
( 4,'Lê Hoàng Yến',          '12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh',    10.8620, 106.7760),
( 5,'Đỗ Minh Khoa',          '55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',           10.8330, 106.6660),
( 6,'Bùi Thu Trang',         '9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh',       10.8030, 106.6480),
( 7,'Hoàng Gia Huy',         '208 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh',10.8040, 106.7110),
( 8,'Trịnh Ngọc Ánh',        '20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh',           10.8520, 106.6200),
( 9,'Lý Thanh Tùng',         '45 Tên Lửa, Phường An Lạc A, Quận Bình Tân, TP. Hồ Chí Minh',       10.7500, 106.6140),
(10,'Đặng Mỹ Linh',          '285 Cách Mạng Tháng Tám, Phường 12, Quận 10, TP. Hồ Chí Minh',      10.7790, 106.6750);

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, rating_average, description, create_at)
SELECT CONCAT('buyer', t.n, '@gmail.com'), @pwd, 1, 'ACTIVE', t.full_name, CONCAT('0911', LPAD(t.n, 6, '0')), t.address, 0, 5.0,
       'Người mua dùng để test chiến dịch', @now
FROM tmp_hv_buyer t ORDER BY t.n;

INSERT INTO saved_addresses (user_id, label, recipient_name, phone, address, latitude, longitude, is_default, is_active, created_at, updated_at)
SELECT u.id, 'Nhà', u.full_name, u.phone_number, t.address, t.lat, t.lon, 1, 1, @now, @now
FROM tmp_hv_buyer t
JOIN users u ON u.email = CONCAT('buyer', t.n, '@gmail.com') COLLATE utf8mb4_unicode_ci;

INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'BUYER', 50000000, 0, 0, 0, 0, 0, @now, @now
FROM users u WHERE u.role_id = 1;

-- ------------------------------------------------------------------------------
-- 5. TÀI XẾ XE RA HUB VÀ SHIPPER GIAO TẬN NHÀ
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_ship;
CREATE TEMPORARY TABLE tmp_hv_ship (
    email VARCHAR(100), full_name VARCHAR(100), phone VARCHAR(20), plate VARCHAR(20), vtype VARCHAR(20), lclass VARCHAR(10), lat DOUBLE, lon DOUBLE
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_ship VALUES
-- Xe ra hub, khoảng cách tính từ điểm tập kết Hóc Môn
('taixe1@gmail.com',    'Nguyễn Văn Tải (1 tấn, 1 km)',    '0944000001', '51C-100.01', 'TRUCK_1T',  'C',  10.8930, 106.5990),
('taixe2@gmail.com',    'Võ Thành Gom (Bán tải, 2 km)',    '0944000002', '51D-050.02', 'VAN',       'B2', 10.8760, 106.5860),
('taixe3@gmail.com',    'Trần Minh Chở (1 tấn, 2,5 km)',   '0944000003', '51C-100.03', 'TRUCK_1T',  'B2', 10.8700, 106.6050),
('taixe4@gmail.com',    'Lê Quốc Vận (2 tấn, 4 km)',       '0944000004', '51C-200.04', 'TRUCK_2T',  'C',  10.8530, 106.6030),
('taixe5@gmail.com',    'Đỗ Hữu Đức (2 tấn, 8 km)',        '0944000005', '51C-200.05', 'TRUCK_2T',  'C',  10.8300, 106.6300),
('taixe6@gmail.com',    'Phạm Đức Hàng (5 tấn, 9 km)',     '0944000006', '51C-500.06', 'TRUCK_5T',  'C',  10.8200, 106.5500),
('taixe7@gmail.com',    'Hồ Văn Mạnh (5 tấn, 14 km)',      '0944000007', '51C-500.07', 'TRUCK_5T',  'CE', 10.7700, 106.6300),
('taixe8@gmail.com',    'Ngô Tấn Lộc (1 tấn, 16 km)',      '0944000008', '51C-100.08', 'TRUCK_1T',  'C',  10.8000, 106.7100),
('taixe9@gmail.com',    'Lâm Quốc Thái (5 tấn, 25 km)',    '0944000009', '51C-500.09', 'TRUCK_5T',  'C',  10.8500, 106.8200),
-- Shipper giao tận nhà
('giaohang1@gmail.com', 'Bùi Anh Giao (Quận 7)',           '0944000011', '59D-110.11', 'VAN',       'B2', 10.7385, 106.7155),
('giaohang2@gmail.com', 'Hồ Nhật Phát (Thủ Đức)',          '0944000012', '59D-120.12', 'VAN',       'B2', 10.8510, 106.7725),
('giaohang3@gmail.com', 'Mai Thanh Nhanh (Tân Bình)',      '0944000013', '59D-130.13', 'VAN',       'B2', 10.8012, 106.6445),
('giaohang4@gmail.com', 'Cao Văn Lẹ (Xe máy, Gò Vấp)',     '0944000014', '59-X1 140.14', 'MOTORBIKE','A1', 10.8352, 106.6705);

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, license, license_class, vehicle_number, vehicle_type, create_at)
SELECT t.email, @pwd, 3, 'ACTIVE', t.full_name, t.phone, 'TP. Hồ Chí Minh', 0, 'VietinBank', CONCAT('1019', t.phone),
       'TAI XE TEST', 4.8, 'Tài xế dùng để test chiến dịch', CONCAT('79', t.phone), t.lclass, t.plate, t.vtype, @now
FROM tmp_hv_ship t;

INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'SHIPPER', 50000000, 0, 0, 0, 0, 0, @now, @now
FROM users u JOIN tmp_hv_ship t ON u.email = t.email COLLATE utf8mb4_unicode_ci;

INSERT INTO shipper_locations (order_id, shipper_id, latitude, longitude, updated_at, delivery_phase, online, last_seen_at)
SELECT NULL, u.id, t.lat, t.lon, @now, NULL, 1, @now
FROM users u JOIN tmp_hv_ship t ON u.email = t.email COLLATE utf8mb4_unicode_ci;

-- ------------------------------------------------------------------------------
-- 6. CHIẾN DỊCH ĐÃ TỚI NGÀY MỞ ĐIỂM TẬP KẾT (thu hoạch xong, hôm nay gom hàng)
-- ------------------------------------------------------------------------------
SET @site_name := 'Điểm tập kết Hóc Môn - HTX Nông Sản Xuân Thới';
SET @site_addr := 'Đường Nguyễn Ảnh Thủ, Xã Tân Xuân, Huyện Hóc Môn, TP. Hồ Chí Minh';
SET @site_lat  := 10.8890;
SET @site_lon  := 106.5940;

INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('TEST-HV-01', 'Giải cứu khoai lang mật Hóc Môn', 'Khoai lang mật',
 '<p>Khoai lang mật Hóc Môn trúng mùa, đã đủ người đặt. Hôm nay nhà vườn mang hàng tới điểm tập kết.</p>',
 2, 'Vụ Đông 2026', 4500, 2000, 15000, 0.3000,
 @now - INTERVAL 8 DAY, @now - INTERVAL 4 DAY, @now - INTERVAL 1 DAY, @today, @today, @today + INTERVAL 3 DAY, @today,
 @site_name, @site_addr, @site_lat, @site_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 9 DAY, @now);

SET @camp := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp;

-- 4 nhà vườn đã được chia đủ 2.890 kg, chưa cân
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp, s.id, v.kg, @today - INTERVAL 1 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 3 DAY, 'Khoai lang mật', '',
       15000, 15000, 1, 'DAYS_5_6', v.kg, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, @now - INTERVAL 6 DAY, @now
FROM users s
JOIN (
    SELECT 'shop1@gmail.com' AS email, 1000 AS kg
    UNION ALL SELECT 'shop2@gmail.com', 800
    UNION ALL SELECT 'shop5@gmail.com', 600
    UNION ALL SELECT 'shop3@gmail.com', 490
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- 21 đơn đã cọc = 2.890 kg (20 đơn giao tận nơi, trong đó 1 đơn xa mọi hub; 1 đơn tự đến lấy). Cỡ thùng: 20, 15, 10 hoặc 5 kg
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po;
CREATE TEMPORARY TABLE tmp_hv_po (
    n INT, buyer INT, method VARCHAR(10), address VARCHAR(300), ward VARCHAR(150), lat DOUBLE, lon DOUBLE, kg INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_po VALUES
( 1, 8,'DELIVERY','20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh', 'Phường Trung Mỹ Tây', 10.8520,106.6200,150),
( 2, 2,'DELIVERY','66 Trường Chinh, Phường Đông Hưng Thuận, Quận 12, TP. Hồ Chí Minh', 'Phường Đông Hưng Thuận', 10.8390,106.6250,100),
( 3, 5,'DELIVERY','55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 10', 10.8330,106.6660,150),
( 4, 1,'DELIVERY','14 Nguyễn Oanh, Phường 17, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 17', 10.8400,106.6780,130),
( 5, 4,'DELIVERY','120 Phan Huy Ích, Phường 12, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 12', 10.8380,106.6580, 70),
( 6, 6,'DELIVERY','9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 13', 10.8030,106.6480,200),
( 7, 3,'DELIVERY','210 Cộng Hòa, Phường 12, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 12', 10.8040,106.6400, 90),
( 8,10,'DELIVERY','18 Út Tịch, Phường 4, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 4', 10.7985,106.6500, 60),
( 9, 9,'DELIVERY','45 Tên Lửa, Phường An Lạc A, Quận Bình Tân, TP. Hồ Chí Minh', 'Phường An Lạc A', 10.7500,106.6140,180),
(10, 8,'DELIVERY','12 Hồ Học Lãm, Phường An Lạc, Quận Bình Tân, TP. Hồ Chí Minh', 'Phường An Lạc', 10.7390,106.6110,120),
(11, 7,'DELIVERY','208 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 21', 10.8040,106.7110,180),
(12, 2,'DELIVERY','30 Nơ Trang Long, Phường 14, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 14', 10.8100,106.6980,130),
(13,10,'DELIVERY','100 Điện Biên Phủ, Phường 25, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 25', 10.8000,106.7150, 90),
(14, 4,'DELIVERY','12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Trung', 10.8620,106.7760,240),
(15, 7,'DELIVERY','88 Phạm Văn Đồng, Phường Linh Đông, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Đông', 10.8440,106.7600,150),
(16, 5,'DELIVERY','1 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Bình Thọ', 10.8510,106.7680,110),
(17, 3,'DELIVERY','101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Phú', 10.7390,106.7100,250),
(18, 6,'DELIVERY','30 Nguyễn Hữu Thọ, Phường Tân Hưng, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Hưng', 10.7350,106.7040,250),
(19, 9,'DELIVERY','8 Huỳnh Tấn Phát, Phường Phú Thuận, Quận 7, TP. Hồ Chí Minh', 'Phường Phú Thuận', 10.7420,106.7280,150),
-- Xa mọi hub hơn 20 km: chưa chia hub được, dùng để tạo hub mới hoặc gán vào hub có sẵn
(20, 1,'DELIVERY','5 Lê Duẩn, Thị trấn Long Thành, Tỉnh Đồng Nai', 'Thị trấn Long Thành', 10.7800,106.9500, 60),
(21, 5,'PICKUP',  NULL, NULL, NULL, NULL, 30);

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('TEST-HV-PO-', LPAD(t.n, 2, '0')), @camp, b.id,
       CASE WHEN t.kg >= 50 THEN 'KG_50' WHEN t.kg >= 20 THEN 'KG_20' WHEN t.kg >= 10 THEN 'KG_10' ELSE 'KG_5' END,
       (t.kg DIV 50) + ((t.kg % 50) DIV 20) + (((t.kg % 50) % 20) DIV 10) + ((((t.kg % 50) % 20) % 10) DIV 5),
       CONCAT_WS(',',
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('50,', t.kg DIV 50)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('20,', (t.kg % 50) DIV 20)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('10,', ((t.kg % 50) % 20) DIV 10)), ''),
         NULLIF(TRIM(TRAILING ',' FROM REPEAT('5,', (((t.kg % 50) % 20) % 10) DIV 5)), '')
       ),
       t.kg, 15000, 15000 * t.kg, 0, 0,
       b.full_name, b.phone_number,
       IF(t.method = 'PICKUP', CONCAT('Nhận tại ', @site_name, ': ', @site_addr), t.address),
       IF(t.method = 'PICKUP', @site_lat, t.lat), IF(t.method = 'PICKUP', @site_lon, t.lon), t.method,
       t.ward,
       IF(t.method = 'PICKUP', NULL, ROUND(ST_Distance_Sphere(POINT(@site_lon, @site_lat), POINT(t.lon, t.lat)) / 1000 * 1.25, 1)),
       0, 0, 0, 0,
       'DEPOSIT_PAID', @now - INTERVAL (50 - t.n) HOUR, @now - INTERVAL (51 - t.n) HOUR, @now
FROM tmp_hv_po t
JOIN users b ON b.email = CONCAT('buyer', t.buyer, '@gmail.com') COLLATE utf8mb4_unicode_ci;

-- Phí gốc theo km (dùng tính cước shipper), phí người mua trả theo mốc kg (<30kg: 35k, 30-49kg: 25k, >=50kg: 0đ) + phụ phí tuyến xa (>300km: 2đ/kg/km), cọc 30%
UPDATE pre_orders p
   SET p.shipping_base_fee = CASE WHEN p.shipping_distance_km IS NULL THEN 0
                                  WHEN p.shipping_distance_km < 5 THEN 15000 WHEN p.shipping_distance_km <= 10 THEN 20000
                                  WHEN p.shipping_distance_km <= 20 THEN 30000 ELSE 30000 + CEIL(p.shipping_distance_km - 20) * 3000 END,
       p.shipping_fee = IF(p.fulfillment_method = 'PICKUP', 0,
                           IF(p.total_kg >= 50, 0, IF(p.total_kg >= 30, 25000, 35000))
                           + IF(p.shipping_distance_km IS NOT NULL AND p.shipping_distance_km > 300,
                                ROUND(((p.shipping_distance_km - 300) * p.total_kg * 2) / 1000) * 1000, 0))
 WHERE p.campaign_id = @camp;
UPDATE pre_orders p
   SET p.deposit_amount = ROUND((p.total_amount + p.shipping_fee) * 0.3),
       p.remaining_amount = p.total_amount + p.shipping_fee - ROUND((p.total_amount + p.shipping_fee) * 0.3)
 WHERE p.campaign_id = @camp;

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT p.pre_order_id, p.deposit_amount, 'HELD_IN_ESCROW', p.deposit_paid_at, p.created_at, p.updated_at
FROM pre_orders p
WHERE p.campaign_id = @camp;

UPDATE campaigns c
   SET c.booked_volume_kg = (SELECT COALESCE(SUM(p.total_kg), 0) FROM pre_orders p WHERE p.campaign_id = c.campaign_id)
 WHERE c.campaign_id = @camp;

-- ------------------------------------------------------------------------------
-- 7. CHIẾN DỊCH THỨ 2 ĐÃ TỚI NGÀY MỞ ĐIỂM TẬP KẾT (Thủ Đức, hôm nay gom hàng)
-- ------------------------------------------------------------------------------
SET @site2_name := 'Điểm tập kết Thủ Đức - Chợ Đầu Mối Nông Sản Thủ Đức';
SET @site2_addr := '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh';
SET @site2_lat  := 10.8506;
SET @site2_lon  := 106.7719;

INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('TEST-HV-02', 'Giải cứu xoài cát Thủ Đức', 'Xoài cát',
 '<p>Xoài cát chín rộ tại cụm nhà vườn Thủ Đức, đã đạt ngưỡng giải cứu. Mở điểm tập kết 2 ngày (hôm nay nhận lô gấp 2–3 ngày, ngày mai chốt phần còn lại).</p>',
 3, 'Vụ Đông 2026', 2000, 1000, 22000, 0.3000,
 @now - INTERVAL 7 DAY, @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY, @today, @today + INTERVAL 1 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 1 DAY,
 @site2_name, @site2_addr, @site2_lat, @site2_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 8 DAY, @now);

SET @camp2 := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp2;

-- 4 nhà vườn cụm Thủ Đức đã được chia đủ 1.200 kg với đủ 3 mức bảo quản (Gấp 2–3 ngày, Ưu tiên 3–4 ngày, Thường 5–6 ngày), chưa cân
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp2, s.id, v.kg, @today - INTERVAL 1 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 3 DAY, 'Xoài cát', '',
       22000, 22000, 1, v.tier, v.kg, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, @now - INTERVAL 5 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 450 AS kg, 'DAYS_2_3' AS tier
    UNION ALL SELECT 'shop8@gmail.com', 380, 'DAYS_3_4'
    UNION ALL SELECT 'shop9@gmail.com', 230, 'DAYS_5_6'
    UNION ALL SELECT 'shop10@gmail.com', 140, 'DAYS_5_6'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- 10 đơn đã cọc = 1.200 kg (9 đơn giao tận nơi đều gần 5 hub + 1 đơn tự đến lấy), gắn đúng lô bảo quản
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po2;
CREATE TEMPORARY TABLE tmp_hv_po2 (
    n INT, buyer INT, method VARCHAR(10), address VARCHAR(300), ward VARCHAR(150), lat DOUBLE, lon DOUBLE, kg INT, shop_email VARCHAR(100)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_po2 VALUES
( 1, 4,'DELIVERY','12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Trung', 10.8620,106.7760,180,'shop7@gmail.com'),
( 2, 7,'DELIVERY','88 Phạm Văn Đồng, Phường Linh Đông, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Đông', 10.8440,106.7600,150,'shop7@gmail.com'),
( 3, 5,'DELIVERY','1 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Bình Thọ', 10.8510,106.7680,120,'shop7@gmail.com'),
( 4, 2,'DELIVERY','208 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 21', 10.8040,106.7110,140,'shop8@gmail.com'),
( 5, 1,'DELIVERY','55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 10', 10.8330,106.6660,120,'shop9@gmail.com'),
( 6, 3,'DELIVERY','101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Phú', 10.7390,106.7100,150,'shop8@gmail.com'),
( 7, 6,'DELIVERY','9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 13', 10.8030,106.6480,110,'shop9@gmail.com'),
( 8, 8,'DELIVERY','20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh', 'Phường Trung Mỹ Tây', 10.8520,106.6200,100,'shop10@gmail.com'),
( 9,10,'DELIVERY','100 Điện Biên Phủ, Phường 25, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 25', 10.8000,106.7150, 90,'shop8@gmail.com'),
(10, 9,'PICKUP',  NULL, NULL, NULL, NULL, 40,'shop10@gmail.com');

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('TEST-HV2-PO-', LPAD(t.n, 2, '0')), @camp2, b.id, reg.registration_id,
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
       IF(t.method = 'PICKUP', CONCAT('Nhận tại ', @site2_name, ': ', @site2_addr), t.address),
       IF(t.method = 'PICKUP', @site2_lat, t.lat), IF(t.method = 'PICKUP', @site2_lon, t.lon), t.method,
       t.ward,
       IF(t.method = 'PICKUP', NULL, ROUND(ST_Distance_Sphere(POINT(@site2_lon, @site2_lat), POINT(t.lon, t.lat)) / 1000 * 1.25, 1)),
       0, 0, 0, 0,
       'DEPOSIT_PAID', @now - INTERVAL (30 - t.n) HOUR, @now - INTERVAL (31 - t.n) HOUR, @now
FROM tmp_hv_po2 t
JOIN users b ON b.email = CONCAT('buyer', t.buyer, '@gmail.com') COLLATE utf8mb4_unicode_ci
JOIN users s ON s.email = t.shop_email COLLATE utf8mb4_unicode_ci
JOIN campaign_farm_registrations reg ON reg.campaign_id = @camp2 AND reg.shop_id = s.id;

UPDATE pre_orders p
   SET p.shipping_base_fee = CASE WHEN p.shipping_distance_km IS NULL THEN 0
                                  WHEN p.shipping_distance_km < 5 THEN 15000 WHEN p.shipping_distance_km <= 10 THEN 20000
                                  WHEN p.shipping_distance_km <= 20 THEN 30000 ELSE 30000 + CEIL(p.shipping_distance_km - 20) * 3000 END,
       p.shipping_fee = IF(p.fulfillment_method = 'PICKUP', 0,
                           IF(p.total_kg >= 50, 0, IF(p.total_kg >= 30, 25000, 35000))
                           + IF(p.shipping_distance_km IS NOT NULL AND p.shipping_distance_km > 300,
                                ROUND(((p.shipping_distance_km - 300) * p.total_kg * 2) / 1000) * 1000, 0))
 WHERE p.campaign_id = @camp2;
UPDATE pre_orders p
   SET p.deposit_amount = ROUND((p.total_amount + p.shipping_fee) * 0.3),
       p.remaining_amount = p.total_amount + p.shipping_fee - ROUND((p.total_amount + p.shipping_fee) * 0.3)
 WHERE p.campaign_id = @camp2;

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT p.pre_order_id, p.deposit_amount, 'HELD_IN_ESCROW', p.deposit_paid_at, p.created_at, p.updated_at
FROM pre_orders p
WHERE p.campaign_id = @camp2;

UPDATE campaigns c
   SET c.booked_volume_kg = (SELECT COALESCE(SUM(p.total_kg), 0) FROM pre_orders p WHERE p.campaign_id = c.campaign_id)
 WHERE c.campaign_id = @camp2;

-- Ví sàn đang tạm giữ đúng số tiền cọc của các đơn trên
INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT @admin, 'ACTIVE', 'PLATFORM', 50000000, (SELECT COALESCE(SUM(amount), 0) FROM campaign_deposits), 0, 0, 0, 0, @now, @now;

-- ------------------------------------------------------------------------------
-- 7. CHIẾN DỊCH ĐANG MỞ BÁN (ACTIVE) ĐỂ BUYER DEMO ĐẶT TRƯỚC & CỌC NGAY
-- ------------------------------------------------------------------------------
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  banner_badge, banner_cta_text, banner_headline, banner_subline, banner_theme, banner_on_home,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at)
VALUES
('TEST-HV-03', 'Giải cứu Cam sành Thủ Đức - Vụ Thu Đông', 'Cam sành',
 '<p>Cam sành mọng nước từ các nhà vườn cụm Thủ Đức đang vào vụ rộ. Chỉ cần đặt cọc 30% bằng ví CapNong hoặc PayOS.</p>',
 3, 'Vụ Thu Đông 2026', 'https://images.unsplash.com/photo-1611080626919-7cf5a9dbab5b?auto=format&fit=crop&w=800&q=80',
 2500, 800, 0, 14000, 0.3000,
 @now - INTERVAL 2 DAY, @now + INTERVAL 3 DAY, @now + INTERVAL 5 DAY, @today + INTERVAL 6 DAY, @today + INTERVAL 7 DAY, @today + INTERVAL 9 DAY, @today + INTERVAL 7 DAY,
 'Điểm tập kết Thủ Đức - 20 Võ Văn Ngân', '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh', 10.8506, 106.7719,
 'CHỈ CỌC 30%', 'ĐẶT TRƯỚC NGAY', 'Giải cứu Cam sành Thủ Đức - Ngọt thanh chuẩn VietGAP',
 'Đang mở bán cho Buyer đặt trước theo thùng 5 / 10 / 15 / 20 kg.', 'EMERALD', 1,
 1, 'ACTIVE', @admin, @now - INTERVAL 3 DAY, @now, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);

SET @camp3 := LAST_INSERT_ID();

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp3, s.id, v.kg, @today + INTERVAL 5 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 2 DAY, 'Cam sành', '',
       14000, 14000, 1, 'DAYS_5_6', v.kg, @now - INTERVAL 2 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 1000 AS kg
    UNION ALL SELECT 'shop8@gmail.com', 800
    UNION ALL SELECT 'shop9@gmail.com', 700
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- Chiến dịch ACTIVE thứ 2 (TEST-HV-04): điểm tập kết ở Đà Lạt (> 300 km tới TP.HCM) để demo phụ phí tuyến xa 2đ/kg/km
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  banner_badge, banner_cta_text, banner_headline, banner_subline, banner_theme, banner_on_home,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at)
VALUES
('TEST-HV-04', 'Giải cứu Cà rốt & Củ Đà Lạt - Tuyến đường dài', 'Cà rốt Đà Lạt',
 '<p>Cà rốt Đà Lạt chính vụ thu hoạch tại Lâm Đồng. Tuyến vận chuyển Đà Lạt – TP.HCM (> 300 km), sàn hỗ trợ 50% phụ phí tuyến xa.</p>',
 2, 'Vụ Thu Đông 2026', 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80',
 5000, 1500, 0, 12000, 0.3000,
 @now - INTERVAL 2 DAY, @now + INTERVAL 3 DAY, @now + INTERVAL 5 DAY, @today + INTERVAL 6 DAY, @today + INTERVAL 7 DAY, @today + INTERVAL 9 DAY, @today + INTERVAL 7 DAY,
 'Điểm tập kết Đà Lạt - Chợ Nông Sản Đà Lạt', 'Phường 12, Thành phố Đà Lạt, Tỉnh Lâm Đồng', 11.9404, 108.4583,
 'TUYẾN XA > 300KM', 'ĐẶT TRƯỚC NGAY', 'Giải cứu Cà rốt Đà Lạt - Tươi giòn từ cao nguyên',
 'Demo tính phụ phí tuyến xa (> 300 km, 2đ/kg/km) khi Buyer tại TP.HCM đặt hàng.', 'AMBER', 1,
 1, 'ACTIVE', @admin, @now - INTERVAL 3 DAY, @now, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);

SET @camp4 := LAST_INSERT_ID();

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp4, s.id, v.kg, @today + INTERVAL 5 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 2 DAY, 'Cà rốt Đà Lạt', '',
       12000, 12000, 1, 'DAYS_5_6', v.kg, @now - INTERVAL 2 DAY, @now
FROM users s
JOIN (
    SELECT 'shop1@gmail.com' AS email, 2000 AS kg
    UNION ALL SELECT 'shop2@gmail.com', 1500
    UNION ALL SELECT 'shop5@gmail.com', 1500
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- ------------------------------------------------------------------------------
-- 8. ẢNH SẢN PHẨM, COMBO, TÚI MÙ (MYSTERY BOX) VÀ VOUCHER ĐỂ DEMO ĐẦY ĐỦ LUỒNG MUA HÀNG
-- ------------------------------------------------------------------------------
SET @shop1 := (SELECT id FROM users WHERE email = 'shop1@gmail.com' LIMIT 1);

-- Sản phẩm tồn kho thấp (2 kg) để demo Exception Case: 2 người cùng mua, A thanh toán trước -> B báo hết hàng
INSERT INTO products (shop_id, category_id, product_name, unit, origin, selling_price, stock_quantity, description, status, updated_at, discount_percent)
VALUES (@shop1, 3, 'Dâu tây Đà Lạt Organic (Cuối ngày)', 'kg', 'Đà Lạt', 45000, 2,
        'Dâu tây organic giải cứu cuối ngày, số lượng giới hạn chỉ còn 2 kg để demo tranh chấp tồn kho.', 'ACTIVE', @now, 20);

INSERT INTO product_images (product_id, image_url, is_primary, display_order, is_approved, is_flagged, created_at)
SELECT p.product_id,
       CASE
           WHEN p.product_name LIKE '%Dâu tây%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773943061/brands/qtspypfmdjcxtsbme7xi.jpg'
           WHEN p.product_name LIKE '%Khoai lang tím%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554119/products/edb3rtj6dnfcul2btxjs.jpg'
           WHEN p.product_name LIKE '%Khoai lang%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553872/products/l5k9ebhetz1ixfvmzhcf.jpg'
           WHEN p.product_name LIKE '%Khoai tây%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554388/products/v9v5ixxxzytgsa2gbpff.jpg'
           WHEN p.product_name LIKE '%Khoai mì%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553776/products/b7mofefntnrg7nycs3lm.jpg'
           WHEN p.product_name LIKE '%Cà rốt%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1794479974/products/ytpx2c1vcc5qs41nf62i.jpg'
           WHEN p.product_name LIKE '%Rau muống%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554501/products/bprmx6llpdeyldlbvprf.jpg'
           WHEN p.product_name LIKE '%Cải ngọt%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553851/products/pi34veeh7lqbulk9axhu.jpg'
           WHEN p.product_name LIKE '%Cải thìa%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554485/products/wutlorqhq4jqxd7yaeud.jpg'
           WHEN p.product_name LIKE '%Cải bó xôi%' OR p.product_name LIKE '%Cải bẹ%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774249130/brands/vleciprlqifxmkwsmlxz.webp'
           WHEN p.product_name LIKE '%Xà lách mỡ%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554234/products/nz0arqukhtwrjihqadtv.jpg'
           WHEN p.product_name LIKE '%Xà lách%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554887/products/suz8h1yqixrtybvdhvlf.jpg'
           WHEN p.product_name LIKE '%Rau ngót%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553808/products/mcrqcivgqcbe6ysvmyuw.jpg'
           WHEN p.product_name LIKE '%Mồng tơi%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553752/products/whd0msfogakxoaoqqu18.jpg'
           WHEN p.product_name LIKE '%Rau dền%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796555511/products/flqz5zzk8uo6yerzo0ol.jpg'
           WHEN p.product_name LIKE '%Rau thơm%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774250212/brands/mtbfbygr3tmlctmfdg0x.jpg'
           WHEN p.product_name LIKE '%Bí đỏ%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796555928/products/bfr8sph85uesaucfuw10.jpg'
           WHEN p.product_name LIKE '%Bí đao%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554327/products/orfqidudnwfbb284knju.jpg'
           WHEN p.product_name LIKE '%Củ cải%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773943219/brands/dysl261o6o2bapfwurmf.jpg'
           WHEN p.product_name LIKE '%Cà chua bi%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554262/products/plnfaqu4kypybgjlfraj.jpg'
           WHEN p.product_name LIKE '%Cà chua%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554844/products/cyt2mjbkdbqysenwkvab.jpg'
           WHEN p.product_name LIKE '%Dưa hấu%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553936/products/oaxaoji4va6zbi6ec2xz.jpg'
           WHEN p.product_name LIKE '%Dưa leo%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554280/products/i0jvcgqlvpfdtnuylkj8.jpg'
           WHEN p.product_name LIKE '%Khổ qua%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556195/products/mcl3i1xrznja1hcue8i4.jpg'
           WHEN p.product_name LIKE '%Bưởi%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553709/products/mawsnacgsfq12boow9ir.jpg'
           WHEN p.product_name LIKE '%Cam sành%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554195/products/oz4fgcbgecpqq7sipqmq.jpg'
           WHEN p.product_name LIKE '%Chanh%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592111/products/huqjamwbg4aewbowajf5.jpg'
           WHEN p.product_name LIKE '%Xoài%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556519/products/apdi3fmhotmrdsxdybb5.jpg'
           WHEN p.product_name LIKE '%Ổi%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556487/products/y7bm73scd8m8pmt7zsfp.jpg'
           WHEN p.product_name LIKE '%Bơ sáp%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556580/products/q0g09vrnwjrjq2w13su1.jpg'
           WHEN p.product_name LIKE '%Chuối%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554362/products/wzyyx1yabxqdsxugvtvk.jpg'
           WHEN p.product_name LIKE '%Bông cải%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554038/products/vmo3yjeczzqr8htk6tvb.jpg'
           WHEN p.product_name LIKE '%Nấm%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554610/products/ri5jje4soqm1tu2id9fz.jpg'
           WHEN p.product_name LIKE '%Ớt chuông%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554654/products/emasrbrftocjqo6twemz.jpg'
           WHEN p.product_name LIKE '%Dứa%' THEN 'https://images.unsplash.com/photo-1550258987-190a2d41a8ba?w=600&h=400&fit=crop'
           WHEN p.product_name LIKE '%Chôm chôm%' THEN 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?w=600&h=400&fit=crop'
           WHEN p.product_name LIKE '%Thanh long%' THEN 'https://images.unsplash.com/photo-1527325678964-54921661f888?w=600&h=400&fit=crop'
           WHEN p.product_name LIKE '%Đu đủ%' OR p.product_name LIKE '%Mít%' THEN 'https://images.unsplash.com/photo-1517282009859-f000ec3b26fe?w=600&h=400&fit=crop'
           WHEN p.product_name LIKE '%Bắp cải%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592085/products/ih5vkcw53ejlt7sna9cm.jpg'
           WHEN p.product_name LIKE '%Đậu bắp%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590116/products/gbv5ksxc6lr85dyp3zfx.jpg'
           WHEN p.product_name LIKE '%Khoai môn%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592829/products/mi2ipuf6atvbu51kpx1n.jpg'
           WHEN p.product_name LIKE '%Bắp%' THEN 'https://images.unsplash.com/photo-1551754655-cd27e38d2076?w=600&h=400&fit=crop'
           WHEN p.product_name LIKE '%Bí ngòi%' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556487/products/y7bm73scd8m8pmt7zsfp.jpg'
           WHEN p.category_id = 1 THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554501/products/bprmx6llpdeyldlbvprf.jpg'
           WHEN p.category_id = 2 THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1794479974/products/ytpx2c1vcc5qs41nf62i.jpg'
           ELSE 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556344/products/uz217wgty2uglnfi1mri.jpg'
       END,
       1, 1, 1, 0, @now
FROM products p;

-- 16 Combo theo các bữa (BREAKFAST, LUNCH, DINNER, SNACK) phục vụ cả mua trực tiếp & AI Meal Plan
SET @shop2 := (SELECT id FROM users WHERE email = 'shop2@gmail.com' LIMIT 1);
SET @shop3 := (SELECT id FROM users WHERE email = 'shop3@gmail.com' LIMIT 1);
SET @shop4 := (SELECT id FROM users WHERE email = 'shop4@gmail.com' LIMIT 1);
SET @shop5 := (SELECT id FROM users WHERE email = 'shop5@gmail.com' LIMIT 1);
SET @shop6 := (SELECT id FROM users WHERE email = 'shop6@gmail.com' LIMIT 1);
SET @shop7 := (SELECT id FROM users WHERE email = 'shop7@gmail.com' LIMIT 1);
SET @shop8 := (SELECT id FROM users WHERE email = 'shop8@gmail.com' LIMIT 1);
SET @shop9 := (SELECT id FROM users WHERE email = 'shop9@gmail.com' LIMIT 1);
SET @shop10 := (SELECT id FROM users WHERE email = 'shop10@gmail.com' LIMIT 1);
SET @shop11 := (SELECT id FROM users WHERE email = 'shop11@gmail.com' LIMIT 1);

INSERT INTO build_combos (shop_id, combo_name, price, description, type, meal_type, region, total_quantity, sold_quantity, image_url, status, cooking_suggestion) VALUES
-- Shop 1 (4 combos)
(@shop1,  'Nguyên liệu nấu súp bắp ngọt', 65000, 'Bộ nguyên liệu gồm bắp ngọt, cà rốt và nấm đùi gà để nấu món súp nóng thanh ngọt.', 'Món Súp', 'BREAKFAST', 'MIEN_NAM', 30, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590083/combos/mwrvmjt2dklkybcywkqy.jpg', 'ACTIVE', 'Hầm bắp ngọt, cà rốt thái hạt lựu cùng nấm đùi gà thành món súp nóng.'),
(@shop1,  'Nguyên liệu nấu canh chua', 54000, 'Bộ nguyên liệu chuẩn vị miền Nam gồm dứa (thơm), cà chua, đậu bắp và rau thơm.', 'Món Canh', 'LUNCH', 'MIEN_NAM', 30, 4, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590039/combos/ncd9fnlqr2byfzidpxd1.jpg', 'ACTIVE', 'Nấu canh chua cá hoặc đậu hũ với dứa (thơm), cà chua, đậu bắp và rau thơm.'),
(@shop1,  'Nguyên liệu làm rau xào thập cẩm (Gia đình)', 95000, 'Set nguyên liệu lớn gồm cải ngọt, cà rốt, nấm đùi gà và rau muống cho bữa cơm gia đình.', 'BULK', 'DINNER', 'MIEN_NAM', 15, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796589985/combos/axvnjlg2kpnl9dm9sneh.jpg', 'ACTIVE', 'Xào cải ngọt, cà rốt, nấm đùi gà với tỏi phi và rau muống giòn.'),
(@shop1,  'Nguyên liệu nấu canh cải ngọt', 58000, 'Bộ nguyên liệu gồm cải ngọt, cà rốt và nấm đùi gà nấu canh thanh mát.', 'Món Canh', 'SNACK', 'MIEN_NAM', 30, 1, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796589943/combos/vh4bgrwbqgxs9sudktfl.jpg', 'ACTIVE', 'Nấu canh cải ngọt thịt bằm hoặc nấm đùi gà nhanh gọn.'),
-- Shop 2 (3 combos)
(@shop2,  'Nguyên liệu nấu canh bí đỏ', 68000, 'Bộ nguyên liệu gồm bí đỏ hồ lô, cà rốt và nấm đùi gà để nấu canh bí đỏ bổ dưỡng.', 'Món Canh', 'LUNCH', 'MIEN_NAM', 25, 3, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796591181/combos/bbmpuvyx2wrxc9rcus61.jpg', 'ACTIVE', 'Nấu canh bí đỏ hầm xương hoặc hầm nấm đùi gà cùng cà rốt.'),
(@shop2,  'Nguyên liệu nấu chè khoai bí đỏ', 42000, 'Bộ nguyên liệu gồm khoai lang tím và bí đỏ hồ lô nấu món chè dẻo thơm ăn xế.', 'Món Chè', 'SNACK', 'MIEN_NAM', 25, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590621/combos/pim5l3ifcmtm2xa5qxkl.jpg', 'ACTIVE', 'Hầm chín khoai lang tím và bí đỏ hồ lô rồi nấu cùng nước cốt dừa.'),
(@shop2,  'Nguyên liệu làm bông cải xào ngũ sắc', 76000, 'Bộ nguyên liệu gồm bông cải xanh, bắp ngọt, cà rốt và ớt chuông đỏ làm món xào ngũ sắc.', 'Món Xào', 'DINNER', 'MIEN_NAM', 30, 1, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590560/combos/rwastjg3thgpgfdxpnun.jpg', 'ACTIVE', 'Xào bông cải xanh với bắp ngọt, cà rốt và ớt chuông đỏ trên lửa lớn.'),
-- Shop 3 (3 combos)
(@shop3,  'Nguyên liệu nấu canh củ cải hầm', 45000, 'Bộ nguyên liệu gồm củ cải trắng, cà rốt và bắp cải trắng nấu canh hầm ngọt nước.', 'Món Canh', 'BREAKFAST', 'MIEN_NAM', 35, 1, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592276/combos/qjl8ihvrmpi1su8ael8l.jpg', 'ACTIVE', 'Hầm củ cải trắng với cà rốt và bắp cải trắng cho nước dùng ngọt tự nhiên.'),
(@shop3,  'Nguyên liệu nấu canh khổ qua', 49000, 'Bộ nguyên liệu gồm khổ qua, củ cải trắng và cà chua bi nấu canh khổ qua thanh nhiệt.', 'Món Canh', 'DINNER', 'MIEN_NAM', 30, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592252/combos/nritb3oox7hv9nrfctvn.jpg', 'ACTIVE', 'Nấu canh khổ qua nhồi thịt hầm cùng củ cải trắng cho nước ngọt thanh.'),
(@shop3,  'Nguyên liệu làm salad dầu giấm', 64000, 'Bộ nguyên liệu gồm xà lách mỡ, dưa leo, cà chua bi, chanh không hạt và rau thơm trộn salad.', 'Salad Eat Clean', 'BREAKFAST', 'MIEN_NAM', 25, 0, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592185/combos/g8bstnjcztqpo1j6kajm.jpg', 'ACTIVE', 'Trộn xà lách mỡ, dưa leo, cà chua bi và rau thơm với nước cốt chanh không hạt.'),
-- Shop 4 (3 combos)
(@shop4,  'Nguyên liệu nấu canh bí đao', 56000, 'Bộ nguyên liệu gồm bí đao, cà rốt và nấm đùi gà nấu canh bí đao thanh nhiệt.', 'Món Canh', 'LUNCH', 'MIEN_NAM', 40, 5, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592449/combos/je3ukqgzsgbdckwbzpn9.jpg', 'ACTIVE', 'Nấu canh bí đao thanh mát cùng cà rốt tỉa hoa và nấm đùi gà.'),
(@shop4,  'Nguyên liệu nấu cà ri rau củ', 69000, 'Bộ nguyên liệu gồm khoai tây vàng, cà rốt và đậu bắp để nấu món cà ri rau củ hoặc cà ri gà.', 'Món Hầm', 'SNACK', 'MIEN_NAM', 25, 1, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592404/combos/q65njo7ykhod54w3h9y7.jpg', 'ACTIVE', 'Hầm khoai tây vàng, cà rốt và đậu bắp cùng nước cốt dừa và bột cà ri.'),
(@shop4,  'Nguyên liệu làm cải thìa xào nấm', 62000, 'Bộ nguyên liệu gồm cải thìa, nấm đùi gà và cà rốt làm món cải thìa xào dầu hào.', 'Món Xào', 'DINNER', 'MIEN_NAM', 35, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592364/combos/fzbgrmsbctl4nev0zluk.jpg', 'ACTIVE', 'Chần sơ cải thìa rồi xào nhanh cùng nấm đùi gà và cà rốt sốt dầu hào.'),
-- Shop 5 (3 combos)
(@shop5,  'Nguyên liệu nấu canh tập tàng', 42000, 'Bộ nguyên liệu gồm rau ngót, mồng tơi, rau dền và bí đỏ nấu canh tập tàng đồng quê.', 'Món Canh', 'LUNCH', 'MIEN_NAM', 40, 3, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796593203/combos/djoxjxwd18i49mlorgl6.jpg', 'ACTIVE', 'Nấu canh tập tàng rau ngót, mồng tơi, rau dền cùng tôm tươi.'),
(@shop5,  'Nguyên liệu nấu canh khoai môn', 68000, 'Bộ nguyên liệu gồm khoai môn, bí đỏ hồ lô và cà chua bi nấu canh khoai môn dẻo bùi.', 'Món Canh', 'BREAKFAST', 'MIEN_NAM', 30, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796593101/combos/y4fi1q8zr6fmbvja5iun.jpg', 'ACTIVE', 'Nấu canh khoai môn hầm sườn hoặc nấu chay cùng bí đỏ hồ lô.'),
(@shop5,  'Nguyên liệu làm rau củ xào thập cẩm', 82000, 'Bộ nguyên liệu gồm nấm đùi gà, ớt chuông đỏ, đậu bắp và cà chua cho món xào thập cẩm.', 'Món Xào', 'DINNER', 'MIEN_NAM', 25, 1, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796593071/combos/udamn8rfxdkqpnqkvzmz.jpg', 'ACTIVE', 'Xào nấm đùi gà cùng ớt chuông đỏ, đậu bắp và cà chua sốt tỏi.');

-- Liên kết đúng nguyên liệu nấu của từng món ăn vào product_combo
DROP TEMPORARY TABLE IF EXISTS tmp_combo_items;
CREATE TEMPORARY TABLE tmp_combo_items (
    combo_name VARCHAR(200), product_name VARCHAR(150), qty INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_combo_items VALUES
('Nguyên liệu nấu súp bắp ngọt', 'Bắp ngọt', 1),
('Nguyên liệu nấu súp bắp ngọt', 'Cà rốt', 1),
('Nguyên liệu nấu súp bắp ngọt', 'Nấm đùi gà', 1),
('Nguyên liệu nấu canh chua', 'Dứa (Thơm)', 1),
('Nguyên liệu nấu canh chua', 'Cà chua', 1),
('Nguyên liệu nấu canh chua', 'Đậu bắp', 1),
('Nguyên liệu nấu canh chua', 'Rau thơm', 1),
('Nguyên liệu làm rau xào thập cẩm (Gia đình)', 'Cải ngọt', 2),
('Nguyên liệu làm rau xào thập cẩm (Gia đình)', 'Cà rốt', 2),
('Nguyên liệu làm rau xào thập cẩm (Gia đình)', 'Nấm đùi gà', 1),
('Nguyên liệu làm rau xào thập cẩm (Gia đình)', 'Rau muống', 2),
('Nguyên liệu nấu canh cải ngọt', 'Cải ngọt', 1),
('Nguyên liệu nấu canh cải ngọt', 'Cà rốt', 1),
('Nguyên liệu nấu canh cải ngọt', 'Nấm đùi gà', 1),
('Nguyên liệu nấu canh bí đỏ', 'Bí đỏ hồ lô', 1),
('Nguyên liệu nấu canh bí đỏ', 'Cà rốt', 1),
('Nguyên liệu nấu canh bí đỏ', 'Nấm đùi gà', 1),
('Nguyên liệu nấu chè khoai bí đỏ', 'Khoai lang tím', 1),
('Nguyên liệu nấu chè khoai bí đỏ', 'Bí đỏ hồ lô', 1),
('Nguyên liệu làm bông cải xào ngũ sắc', 'Bông cải xanh', 1),
('Nguyên liệu làm bông cải xào ngũ sắc', 'Bắp ngọt', 1),
('Nguyên liệu làm bông cải xào ngũ sắc', 'Cà rốt', 1),
('Nguyên liệu làm bông cải xào ngũ sắc', 'Ớt chuông đỏ', 1),
('Nguyên liệu nấu canh củ cải hầm', 'Củ cải trắng', 1),
('Nguyên liệu nấu canh củ cải hầm', 'Cà rốt', 1),
('Nguyên liệu nấu canh củ cải hầm', 'Bắp cải trắng', 1),
('Nguyên liệu nấu canh khổ qua', 'Khổ qua', 1),
('Nguyên liệu nấu canh khổ qua', 'Củ cải trắng', 1),
('Nguyên liệu nấu canh khổ qua', 'Cà chua bi', 1),
('Nguyên liệu làm salad dầu giấm', 'Xà lách mỡ', 1),
('Nguyên liệu làm salad dầu giấm', 'Dưa leo', 1),
('Nguyên liệu làm salad dầu giấm', 'Cà chua bi', 1),
('Nguyên liệu làm salad dầu giấm', 'Chanh không hạt', 1),
('Nguyên liệu làm salad dầu giấm', 'Rau thơm', 1),
('Nguyên liệu nấu canh bí đao', 'Bí đao', 1),
('Nguyên liệu nấu canh bí đao', 'Cà rốt', 1),
('Nguyên liệu nấu canh bí đao', 'Nấm đùi gà', 1),
('Nguyên liệu nấu cà ri rau củ', 'Khoai tây vàng', 1),
('Nguyên liệu nấu cà ri rau củ', 'Cà rốt', 1),
('Nguyên liệu nấu cà ri rau củ', 'Đậu bắp', 1),
('Nguyên liệu làm cải thìa xào nấm', 'Cải thìa', 1),
('Nguyên liệu làm cải thìa xào nấm', 'Nấm đùi gà', 1),
('Nguyên liệu làm cải thìa xào nấm', 'Cà rốt', 1),
('Nguyên liệu nấu canh tập tàng', 'Rau ngót', 1),
('Nguyên liệu nấu canh tập tàng', 'Mồng tơi', 1),
('Nguyên liệu nấu canh tập tàng', 'Rau dền', 1),
('Nguyên liệu nấu canh tập tàng', 'Bí đỏ hồ lô', 1),
('Nguyên liệu nấu canh khoai môn', 'Khoai môn', 1),
('Nguyên liệu nấu canh khoai môn', 'Bí đỏ hồ lô', 1),
('Nguyên liệu nấu canh khoai môn', 'Cà chua bi', 1),
('Nguyên liệu làm rau củ xào thập cẩm', 'Nấm đùi gà', 1),
('Nguyên liệu làm rau củ xào thập cẩm', 'Ớt chuông đỏ', 1),
('Nguyên liệu làm rau củ xào thập cẩm', 'Đậu bắp', 1),
('Nguyên liệu làm rau củ xào thập cẩm', 'Cà chua', 1);

INSERT INTO product_combo (combo_id, product_id, product_quantity)
SELECT c.combo_id, p.product_id, ci.qty
FROM tmp_combo_items ci
JOIN build_combos c ON c.combo_name = ci.combo_name COLLATE utf8mb4_unicode_ci
JOIN products p ON p.shop_id = c.shop_id AND p.product_name = ci.product_name COLLATE utf8mb4_unicode_ci;
DROP TEMPORARY TABLE IF EXISTS tmp_combo_items;

-- 10 Túi mù (Mystery Boxes) dồn cho 5 shop đầu (mỗi shop 2 túi mù) - random sản phẩm có trong từng shop
INSERT INTO mystery_boxes (shop_id, box_type, image_url, price, description, note, is_active, total_quantity, sold_quantity) VALUES
(@shop1, 'Túi Mù Rau Củ Hóc Môn 3kg', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 59000, 'Túi mù nông sản nấu ăn ngẫu nhiên 3-4 loại rau củ tươi thu hoạch trong ngày tại Xuân Thới Sơn.', 'Giá trị thực tế cao hơn 30% giá bán', 1, 30, 5),
(@shop1, 'Túi Mù Nấu Canh & Xào Hóc Môn 5kg', 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80', 89000, 'Ngẫu nhiên từ 11 loại nông sản nấu ăn của Vườn Rau Xuân Thới Sơn cho cả tuần.', 'Đủ rau lá, củ và nấm tươi', 1, 20, 3),
(@shop2, 'Túi Mù Củ Quả Bồi Bổ 3kg', 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80', 65000, 'Chọn ngẫu nhiên từ bí đỏ hồ lô, khoai lang tím, bông cải, nấm đùi gà... tại nông trại Tân Xuân.', 'Giao trong ngày, đảm bảo tươi ngon', 1, 25, 3),
(@shop2, 'Túi Mù Rau Củ Hữu Cơ Tân Xuân 5kg', 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?auto=format&fit=crop&w=800&q=80', 99000, 'Túi mù cỡ lớn random bông cải xanh, ớt chuông đỏ, cải bó xôi, cà chua bi.', 'Tiết kiệm 30% so với mua lẻ', 1, 20, 2),
(@shop3, 'Túi Mù Củ Quả Bà Điểm 3kg', 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?auto=format&fit=crop&w=800&q=80', 49000, 'Túi mù random từ củ cải trắng, dưa leo, khổ qua, bắp cải trắng cắt buổi sáng tại Hóc Môn.', 'Tiết kiệm 30% so với mua lẻ', 1, 30, 4),
(@shop3, 'Túi Mù Salad & Canh Mát Bà Điểm 4.5kg', 'https://images.unsplash.com/photo-1546069901-ba9599a7e63c?auto=format&fit=crop&w=800&q=80', 74000, 'Ngẫu nhiên xà lách mỡ, dưa leo, cà chua bi, khổ qua, chanh không hạt, rau thơm.', 'Tươi giòn chuẩn sạch mỗi sáng', 1, 25, 2),
(@shop4, 'Túi Mù Rau Xanh & Củ Nhị Bình 3kg', 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80', 55000, 'Ngẫu nhiên rau muống, cải thìa, bí đao, khoai tây vàng, nấm đùi gà từ HTX Nhị Bình.', 'Thu hoạch buổi sáng, đóng gói cẩn thận', 1, 30, 4),
(@shop4, 'Túi Mù Cơm Gia Đình Nhị Bình 5kg', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 85000, 'Túi mù cỡ lớn random bí ngòi xanh, cải bẹ xanh, đậu bắp, cà chua, cà rốt.', 'Đảm bảo tươi mới 100%', 1, 20, 1),
(@shop5, 'Túi Mù Nông Sản Củ Chi 3.5kg', 'https://images.unsplash.com/photo-1547592166-23ac45744acd?auto=format&fit=crop&w=800&q=80', 52000, 'Túi mù random khoai mì, bí đao, rau ngót, mồng tơi, rau dền từ vườn Củ Chi.', 'Phù hợp gia đình nấu canh mỗi ngày', 1, 35, 5),
(@shop5, 'Túi Mù Rau Củ Tổng Hợp Củ Chi 5.5kg', 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80', 88000, 'Túi mù cỡ đại ngẫu nhiên từ khoai môn, nấm đùi gà, ớt chuông đỏ, đậu bắp, bí đỏ.', 'Giá trị thực tế vượt 35% giá bán', 1, 25, 3);

-- Liên kết ngẫu nhiên các sản phẩm trong từng shop vào product_mystery
INSERT INTO product_mystery (mystery_id, product_id, product_quantity)
SELECT m.mystery_id, p.product_id, 1
FROM mystery_boxes m
JOIN products p ON p.shop_id = m.shop_id AND p.stock_quantity >= 50
ORDER BY m.mystery_id, RAND();

-- 4 Voucher mẫu để test lúc Checkout
INSERT INTO vouchers (shop_id, voucher_code, discount_value, max_discount, min_order_value, usage_limit, used_count, per_user_limit, claim_limit, claimed_count, expiry_date, voucher_type, voucher_scope, voucher_target, active, create_at) VALUES
(@admin, 'CAPNONG20K',  20000, 20000, 100000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'FREESHIP15K', 15000, 15000,  50000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FREE_SHIPPING', 'PLATFORM', 'SHIPPING', 1, @now),
(@shop1, 'SHOP1GIAM10',    10, 30000,  80000, 100, 0, 3, 100, 0, @now + INTERVAL 30 DAY, 'PERCENTAGE',    'SHOP',     'ORDER',    1, @now),
(@shop9, 'TRAICAY15K',  15000, 15000,  70000, 100, 0, 3, 100, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'SHOP',     'ORDER',    1, @now),
(@admin, 'GIAM10K',     10000, 10000,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'FREESHIP20K', 20000, 20000,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FREE_SHIPPING', 'PLATFORM', 'SHIPPING', 1, @now),
(@shop2, 'SHOP2GIAM10K',10000, 10000,  30000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'SHOP',     'ORDER',    1, @now),
(@admin, 'SAN5K',        5000,  null,  50000, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'SAN10K',      10000,  null, 100000, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'SANSHIP10K',  10000,  null, 100000, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FREE_SHIPPING', 'PLATFORM', 'SHIPPING', 1, @now),
(@admin, 'WELCOME15K',  15000,  null,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'WELCOME',  'ORDER',    1, @now),
(@admin, 'SHIPCO10K',   10000,  null, 100000, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'SHIPPING', 1, @now),
(@admin, 'SHIP50PT',       50, 10000, 100000, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'PERCENTAGE',    'PLATFORM', 'SHIPPING', 1, @now);

-- Cấp sẵn toàn bộ voucher vào ví voucher của tất cả Buyer (role_id = 1) để áp dụng ngay khi thanh toán
INSERT INTO voucher_users (user_id, voucher_id, quantity, quantity_used, claim_at)
SELECT u.id, v.voucher_id, 5, 0, @now
FROM users u
CROSS JOIN vouchers v
WHERE u.role_id = 1 AND v.active = 1;

-- ------------------------------------------------------------------------------
-- 9. ĐƠN HÀNG BÁN LẺ, ĐÁNH GIÁ, DINH DƯỠNG AI, BLOGS & THÔNG BÁO (MERGE TỪ sep.sql)
-- ------------------------------------------------------------------------------
SET @buyer1 := (SELECT id FROM users WHERE email = 'buyer1@gmail.com' LIMIT 1);
SET @buyer2 := (SELECT id FROM users WHERE email = 'buyer2@gmail.com' LIMIT 1);
SET @giaohang1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);

SET @b1_name := (SELECT full_name FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_phone := (SELECT phone_number FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_addr := (SELECT address FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);
SET @b1_lat := (SELECT latitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);
SET @b1_lng := (SELECT longitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);

SET @b2_name := (SELECT full_name FROM users WHERE id = @buyer2 LIMIT 1);
SET @b2_phone := (SELECT phone_number FROM users WHERE id = @buyer2 LIMIT 1);
SET @b2_addr := (SELECT address FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1);
SET @b2_lat := (SELECT latitude FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1);
SET @b2_lng := (SELECT longitude FROM saved_addresses WHERE user_id = @buyer2 LIMIT 1);

SET @s1_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 1 LIMIT 1);
SET @s1_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 1 LIMIT 1);
SET @s3_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 3 LIMIT 1);
SET @s3_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 3 LIMIT 1);
SET @s5_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 5 LIMIT 1);
SET @s5_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 5 LIMIT 1);

SET @p_s1_1 := (SELECT product_id FROM products WHERE shop_id = @shop1 AND stock_quantity >= 50 ORDER BY product_id LIMIT 1);
SET @p_s1_2 := (SELECT product_id FROM products WHERE shop_id = @shop1 AND stock_quantity >= 50 ORDER BY product_id LIMIT 1, 1);
SET @p_s3_1 := (SELECT product_id FROM products WHERE shop_id = @shop3 ORDER BY product_id LIMIT 1);
SET @p_s5_1 := (SELECT product_id FROM products WHERE shop_id = @shop5 ORDER BY product_id LIMIT 1);
SET @combo_s1 := (SELECT combo_id FROM build_combos WHERE shop_id = @shop1 ORDER BY combo_id LIMIT 1);
SET @box_s1 := (SELECT mystery_id FROM mystery_boxes WHERE shop_id = @shop1 ORDER BY mystery_id LIMIT 1);

-- 9.1 Đơn hàng bán lẻ mẫu (đủ luồng Farmer -> Shipper giaohang1@gmail.com -> Buyer)
-- Đơn 1: PENDING (COD) - Shop 1 -> Test Farmer xác nhận đơn
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer1, @shop1, NULL, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao rau củ tươi buổi sáng', 'PENDING', 80000, 'COD', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 1 HOUR));
SET @ord_pending := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_pending, @p_s1_1, 2, 22000, 'PRODUCT'),
(@ord_pending, @p_s1_2, 1, 18000, 'PRODUCT');

-- Đơn 2: CONFIRMED (PAYOS) - Shop 1 -> Test Farmer bấm Sẵn sàng giao (READY)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer1, @shop1, NULL, 18000, @b1_name, @b1_phone, @b1_addr, 'Đơn PayOS chờ đóng gói', 'CONFIRMED', 77000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 45 MINUTE));
SET @ord_confirmed := LAST_INSERT_ID();
INSERT INTO order_details (order_id, mystery_id, quantity, unit_price, item_type) VALUES
(@ord_confirmed, @box_s1, 1, 59000, 'MYSTERY_BOX');

-- Đơn 3: READY (COD) - Shop 3 -> Có sẵn ở tab Đơn mới cho Shipper nhận đơn & ký quỹ COD
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer2, @shop3, NULL, 25000, @b2_name, @b2_phone, @b2_addr, 'Đơn COD sẵn sàng chờ tài xế nhận', 'READY', 67000, 'COD', 0, 0, @b2_lat, @b2_lng, @s3_lat, @s3_lng, DATE_SUB(@now, INTERVAL 10 MINUTE), DATE_SUB(@now, INTERVAL 30 MINUTE));
SET @ord_ready_cod := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_cod, @p_s3_1, 3, 14000, 'PRODUCT');

-- Đơn 4: SHIPPING (PAYOS) - Đã gán giaohang1@gmail.com -> Có sẵn ở tab Đang giao để mở Map, Fake GPS, lấy hàng & giao hàng
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Gọi trước khi đến 10 phút', 'SHIPPING', 95000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 25 MINUTE));
SET @ord_shipping := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, mystery_id, combo_id, quantity, unit_price, item_type) VALUES
(@ord_shipping, @p_s1_1, NULL, NULL, 1, 22000, 'PRODUCT'),
(@ord_shipping, NULL, NULL, @combo_s1, 1, 55000, 'BUILD_COMBO');

UPDATE shipper_locations SET order_id = @ord_shipping, delivery_phase = 'TO_SHOP', online = 1, last_seen_at = @now WHERE shipper_id = @giaohang1;

-- Đơn 5: DELIVERED (COD) - giaohang1@gmail.com đã giao -> Hiện trong Thu nhập, Lịch sử & cho Buyer test Đánh giá / Hoàn trả
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, cod_amount, cod_reserved_amount, cod_settled, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivered_at, shipper_paid_at, rescued_weight, created_at)
VALUES (@buyer1, @shop5, @giaohang1, 25000, @b1_name, @b1_phone, @b1_addr, 'Giao hàng thành công', 'DELIVERED', 58000, 58000, 0, 1, 'COD', 0, 0, @b1_lat, @b1_lng, @s5_lat, @s5_lng, DATE_SUB(@now, INTERVAL 1 DAY), DATE_SUB(@now, INTERVAL 1 DAY), 3.00, DATE_SUB(@now, INTERVAL 1 DAY));
SET @ord_deliv_1 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_deliv_1, @p_s5_1, 3, 11000, 'PRODUCT');
SET @od_deliv_1 := LAST_INSERT_ID();

-- Đơn 6: COMPLETED (PAYOS) - giaohang1@gmail.com đã hoàn tất -> Có dữ liệu Thu nhập & Ví tiền
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivered_at, completed_at, settled_at, shipper_paid_at, rescued_weight, created_at)
VALUES (@buyer2, @shop1, @giaohang1, 18000, @b2_name, @b2_phone, @b2_addr, 'Để ở bàn lễ tân', 'COMPLETED', 84000, 'PAYOS', 0, 0, @b2_lat, @b2_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), 3.00, DATE_SUB(@now, INTERVAL 2 DAY));
SET @ord_comp_1 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_comp_1, @p_s1_1, 3, 22000, 'PRODUCT');
SET @od_comp_1 := LAST_INSERT_ID();

-- Biến động ví mẫu cho Shipper giaohang1@gmail.com (cước đơn đã giao)
SET @w_gh1 := (SELECT wallet_id FROM wallets WHERE user_id = @giaohang1 LIMIT 1);
INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at) VALUES
(@w_gh1, @ord_deliv_1, 'SHIPPER_INCOME', 24250.00, 50024250.00, 0.00, CONCAT('Cước giao đơn #', @ord_deliv_1, ' (đã trừ 3% phí sàn)'), DATE_SUB(@now, INTERVAL 1 DAY)),
(@w_gh1, @ord_comp_1,  'SHIPPER_INCOME', 17460.00, 50041710.00, 0.00, CONCAT('Cước giao đơn #', @ord_comp_1,  ' (đã trừ 3% phí sàn)'), DATE_SUB(@now, INTERVAL 2 DAY));
UPDATE wallets SET total_balance = 50041710.00, total_revenue_all_time = 41710.00 WHERE wallet_id = @w_gh1;

-- 9.2 Đánh giá mẫu (Reviews)
INSERT INTO reviews (buyer_id, shop_id, order_detail_id, product_id, rating_star, comment, create_at, reply_from_shop) VALUES
(@buyer1, @shop5, @od_deliv_1, @p_s5_1, 5, 'Khoai mì Củ Chi bở thơm, đóng gói sạch sẽ và giao nhanh!', DATE_SUB(@now, INTERVAL 12 HOUR), 'Cảm ơn bạn đã ủng hộ Vườn Bí Củ Chi ạ!'),
(@buyer2, @shop1, @od_comp_1, @p_s1_1, 5, 'Khoai lang mật dẻo ngọt tự nhiên, sẽ tiếp tục đặt giải cứu cùng CapNong.', DATE_SUB(@now, INTERVAL 1 DAY), NULL);

-- 9.3 Dinh dưỡng, Dị ứng & Bệnh lý (phục vụ AI Meal Plan & cảnh báo)
INSERT INTO nutrition_info (product_id, calories, protein_g, carbs_g, fat_g)
SELECT p.product_id,
       CASE
           WHEN p.category_id = 1 THEN 22.0
           WHEN p.category_id = 2 THEN 78.0
           ELSE 52.0
       END,
       CASE
           WHEN p.category_id = 1 THEN 2.2
           WHEN p.category_id = 2 THEN 1.8
           ELSE 0.9
       END,
       CASE
           WHEN p.category_id = 1 THEN 3.8
           WHEN p.category_id = 2 THEN 17.5
           ELSE 12.8
       END,
       0.3
FROM products p;

INSERT INTO allergens (name) VALUES
('Đậu nành'), ('Hạt sen'), ('Nấm các loại'), ('Trái cây có múi (Cam/Bưởi)'), ('Cà chua / Họ cà');

INSERT INTO health_conditions (name) VALUES
('Tiểu đường'), ('Cao huyết áp'), ('Dạ dày / Trào ngược'), ('Giảm cân / Eat Clean');

SET @al_citrus := (SELECT id FROM allergens WHERE name LIKE 'Trái cây có múi%' LIMIT 1);
SET @hc_eatclean := (SELECT id FROM health_conditions WHERE name LIKE 'Giảm cân%' LIMIT 1);
INSERT IGNORE INTO user_allergies (buyer_id, allergen_id) VALUES (@buyer1, @al_citrus);
INSERT IGNORE INTO user_health_conditions (buyer_id, condition_id) VALUES (@buyer1, @hc_eatclean);

-- 9.4 Kiến thức Chatbot & Chuyện nhà nông (Blogs)
INSERT INTO bot_knowledge (type, title, content, keywords, active) VALUES
('GUIDE', 'Hướng dẫn mua nông sản giải cứu', 'Chọn sản phẩm hoặc Chiến dịch giải cứu trên CapNong, thêm vào giỏ và thanh toán qua PayOS, Ví CapNong hoặc COD.', 'mua hàng, giải cứu, thanh toán, cod, payos', 1),
('GUIDE', 'Chính sách giao hàng & đồng kiểm', 'Đơn bán lẻ giao trong ngày bằng Shipper nội thành TP.HCM; đơn chiến dịch gom hàng về 5 Hub trọng điểm để tối ưu cước.', 'giao hàng, ship, hub, chiến dịch, shipper', 1),
('POLICY', 'Chính sách hoàn trả hàng tươi sống', 'Nếu nông sản dập nát hoặc hư hỏng khi nhận, Buyer gửi yêu cầu hoàn trả kèm ảnh/video trong vòng 24 giờ.', 'hoàn trả, đổi trả, khiếu nại, hoàn tiền', 1);

INSERT INTO blogs (shop_id, title, content, picture_url, create_at, status, category, views) VALUES
(@shop1, 'Khoai lang mật Hóc Môn và câu chuyện giữ vụ của bà con Xuân Thới', 'Những củ khoai lang mật dẻo ngọt đôi khi không đều kích thước nhưng giữ nguyên độ ngọt tự nhiên. Nhờ CapNong kết nối trực tiếp từ vườn đến bàn ăn, nông dân tiêu thụ ổn định và giảm lãng phí sau thu hoạch.', 'https://images.unsplash.com/photo-1540420773420-3366772f4999?w=900&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 1 DAY), 'PUBLISHED', 'STORY', 385),
(@shop9, 'Mùa dứa thơm & rau củ Thủ Đức: Tươi giòn trong 24 giờ', 'Nông sản được thu hái vào sáng sớm, phân loại tại vườn và vận chuyển theo tuyến Hub giúp giữ trọn hương vị tươi ngon đến tay người tiêu dùng TP.HCM.', 'https://images.unsplash.com/photo-1540420773420-3366772f4999?w=900&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 2 DAY), 'PUBLISHED', 'STORY', 290),
(@shop7, 'Mẹo bảo quản rau củ hữu cơ tươi lâu suốt cả tuần', 'Không rửa rau trước khi cho vào ngăn mát, bọc giấy thấm ẩm và tách riêng trái cây sinh khí ethylene như chuối, xoài để rau giữ độ giòn lâu nhất.', 'https://images.unsplash.com/photo-1542838132-92c53300491e?w=900&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 3 DAY), 'PUBLISHED', 'CAM_NANG', 215);

-- 9.5 Thông báo mẫu cho Buyer & Shipper
INSERT INTO notifications (admin_id, title, message, evidence, create_at, receiver_type) VALUES
(@admin, CONCAT('Đơn hàng #', @ord_deliv_1, ' đã giao thành công'), 'Đơn hàng nông sản của bạn đã được giao hoàn tất bởi tài xế. Hãy kiểm tra và gửi đánh giá nhé!', NULL, DATE_SUB(@now, INTERVAL 30 MINUTE), 'BUYER'),
(@admin, CONCAT('Tài xế đang giao đơn #', @ord_shipping), 'Shipper đang trên đường đến nhà vườn lấy đơn hàng của bạn. Mở bản đồ để theo dõi hành trình realtime.', NULL, DATE_SUB(@now, INTERVAL 15 MINUTE), 'BUYER'),
(@admin, CONCAT('Bạn đang nhận đơn #', @ord_shipping), 'Đơn hàng đang chờ lấy tại Nhà vườn. Mở tab Đang giao hoặc Bản đồ để dẫn đường và đối soát mã đơn.', NULL, DATE_SUB(@now, INTERVAL 15 MINUTE), 'SHIPPER');
SET @n1 := LAST_INSERT_ID();
INSERT INTO user_notifications (user_id, notification_id, is_read, is_deleted) VALUES
(@buyer1, @n1, 0, 0),
(@buyer1, @n1 + 1, 0, 0),
(@giaohang1, @n1 + 2, 0, 0);

DROP TEMPORARY TABLE IF EXISTS tmp_hv_shop;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_product;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_hub;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_buyer;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_ship;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po2;

SET SQL_SAFE_UPDATES = @old_safe;

-- Kết quả mong đợi: 5 hub, 12 shop, 10 người mua, 13 tài xế / shipper, 2 chiến dịch gom hàng (21 đơn 2.890 kg + 10 đơn 1.200 kg), 6 combo, 4 túi mù, voucher
SELECT (SELECT COUNT(*) FROM delivery_hubs) AS so_hub,
       (SELECT COUNT(*) FROM users WHERE role_id = 2) AS so_shop,
       (SELECT COUNT(*) FROM users WHERE role_id = 1) AS so_nguoi_mua,
       (SELECT COUNT(*) FROM users WHERE role_id = 3) AS so_tai_xe,
       (SELECT COUNT(*) FROM build_combos) AS so_combo,
       (SELECT COUNT(*) FROM mystery_boxes) AS so_tui_mu,
       (SELECT COUNT(*) FROM vouchers) AS so_voucher,
       (SELECT COUNT(*) FROM campaigns) AS so_chien_dich,
       (SELECT COUNT(*) FROM pre_orders) AS so_don,
       (SELECT booked_volume_kg FROM campaigns WHERE code = 'TEST-HV-01') AS tong_kg_cd1,
       (SELECT booked_volume_kg FROM campaigns WHERE code = 'TEST-HV-02') AS tong_kg_cd2;
