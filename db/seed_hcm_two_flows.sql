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
--   admin@gmail.com           admin tổng
--   hub.q12@gmail.com, hub.govap@gmail.com, hub.tanbinh@gmail.com, hub.thuduc@gmail.com,
--   hub.q7@gmail.com, hub.binhthanh@gmail.com, hub.binhtan@gmail.com, hub.q10@gmail.com, hub.q9@gmail.com
--                             9 tài khoản trực Hub tương ứng với 9 hub tại TP.HCM (mật khẩu: Admin@123)
--   vanhanh1..4@gmail.com     4 nhân sự vận hành chiến dịch tự do (chưa gắn chiến dịch, sẵn sàng phân công)
--   shop1..shop6@gmail.com    cụm Hóc Môn - Củ Chi - Bình Chánh (cách điểm tập kết Hóc Môn dưới 10 km)
--   shop7..shop11@gmail.com   cụm Thủ Đức (quanh 20 Võ Văn Ngân)
--   shop12@gmail.com          shop tạm ngưng: không được hiện trong danh sách shop lân cận
--   buyer1..buyer10@gmail.com người mua, ví CapNong có 50.000.000đ để cọc không cần PayOS
--   (Tất cả các role: buyer, shop, tài xế/shipper, admin/platform đều có 50.000.000đ trong ví để demo)
--   taixe1..taixe9@gmail.com  tài xế xe ra hub, rải quanh điểm tập kết để thử bán kính:
--       trong 3 km: taixe1 (1 tấn), taixe2 (bán tải), taixe3 (1 tấn)
--       3 - 5 km: taixe4 (2 tấn) · 5 - 10 km: taixe5 (2 tấn), taixe6 (5 tấn)
--       10 - 20 km: taixe7 (5 tấn), taixe8 (1 tấn) · trên 20 km: taixe9 (5 tấn, chỉ hiện khi chọn "Tất cả")
--   giaohang1..4@gmail.com    shipper giao tận nhà (giaohang4 đi xe máy, chở tối đa 60 kg; giữ nguyên loại xe VAN cho giaohang1..3)
--                              - giaohang1@gmail.com: đang có 1 đơn SHIPPING (để test Khóa chéo / Map / Thu nhập / Lịch sử)
--                              - giaohang2@gmail.com: RẢNH HOÀN TOÀN (0 đơn đang giao), dùng để demo luồng nhận đơn thường:
--                                có sẵn 3 đơn READY gần khu vực Thủ Đức gồm 1 COD (shop9 -> buyer4) & 2 PayOS (shop8 -> buyer7, shop9 -> buyer1)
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
(1,2,'Khoai lang mật',22000,400),(1,1,'Cải ngọt',18000,150),(1,2,'Cà rốt',25000,180),(1,2,'Bắp ngọt',12000,200),(1,1,'Rau muống',12000,160),(1,4,'Nấm đùi gà',34000,90),(1,3,'Dứa (Thơm)',18000,150),(1,3,'Cà chua',20000,180),(1,1,'Đậu bắp',22000,140),(1,1,'Rau thơm',28000,90),(1,3,'Bí đỏ hồ lô',17000,160),
(2,2,'Khoai lang tím',24000,300),(2,3,'Bí đỏ hồ lô',16000,250),(2,1,'Cải bó xôi',22000,120),(2,4,'Bông cải xanh',38000,110),(2,3,'Cà chua bi',34000,130),(2,2,'Cà rốt',24000,160),(2,4,'Nấm đùi gà',35000,100),(2,2,'Bắp ngọt',13000,170),(2,3,'Ớt chuông đỏ',40000,90),(2,1,'Cải ngọt',18000,140),
(3,2,'Củ cải trắng',14000,200),(3,3,'Dưa leo',17000,180),(3,3,'Cà chua bi',35000,140),(3,1,'Xà lách mỡ',18000,130),(3,3,'Khổ qua',20000,110),(3,2,'Cà rốt',23000,150),(3,1,'Bắp cải trắng',16000,140),(3,3,'Chanh không hạt',18000,130),(3,1,'Rau thơm',29000,80),(3,1,'Đậu bắp',21000,130),
(4,1,'Rau muống',12000,160),(4,1,'Cải thìa',16000,120),(4,2,'Khoai tây vàng',30000,150),(4,3,'Bí đao',13000,180),(4,2,'Cà rốt',24000,140),(4,4,'Nấm đùi gà',33000,110),(4,1,'Đậu bắp',21000,130),(4,2,'Bí ngòi xanh',25000,120),(4,1,'Cải bẹ xanh',17000,120),(4,3,'Cà chua',20000,150),
(5,2,'Khoai mì',11000,500),(5,3,'Bí đao',13000,300),(5,1,'Rau ngót',10000,160),(5,1,'Mồng tơi',10000,180),(5,2,'Khoai lang mật',21000,200),(5,3,'Bí đỏ hồ lô',17000,160),(5,1,'Rau dền',14000,140),(5,2,'Khoai môn',34000,120),(5,4,'Nấm đùi gà',33000,100),(5,3,'Ớt chuông đỏ',41000,85),(5,1,'Đậu bắp',22000,130),(5,3,'Cà chua',20000,160),(5,3,'Cà chua bi',32000,110),
(8,2,'Khoai tây vàng',30000,150),(8,3,'Khổ qua',20000,140),(8,1,'Cải ngọt',18000,160),
(9,3,'Xoài cát Hòa Lộc',35000,200),(9,3,'Ổi nữ hoàng',22000,180),(9,3,'Cà chua bi',34000,120);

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

-- 9 tài khoản trực Hub tương ứng với từng Hub (Admin con gắn managed_hub_id, mật khẩu: Admin@123)
DROP TEMPORARY TABLE IF EXISTS tmp_hv_hub_mgr;
CREATE TEMPORARY TABLE tmp_hv_hub_mgr (
    n INT, email VARCHAR(100), full_name VARCHAR(100), hub_name VARCHAR(150)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_hub_mgr VALUES
(1, 'hub.q12@gmail.com',       'Trực Hub Quận 12',               'Hub Quận 12'),
(2, 'hub.govap@gmail.com',     'Trực Hub Gò Vấp',                'Hub Gò Vấp'),
(3, 'hub.tanbinh@gmail.com',   'Trực Hub Tân Bình',              'Hub Tân Bình'),
(4, 'hub.thuduc@gmail.com',    'Trực Hub Thủ Đức',               'Hub Thủ Đức'),
(5, 'hub.q7@gmail.com',        'Trực Hub Quận 7',                'Hub Quận 7'),
(6, 'hub.binhthanh@gmail.com', 'Trực Hub Bình Thạnh',            'Hub Bình Thạnh'),
(7, 'hub.binhtan@gmail.com',   'Trực Hub Bình Tân',              'Hub Bình Tân'),
(8, 'hub.q10@gmail.com',       'Trực Hub Quận 10',               'Hub Quận 10'),
(9, 'hub.q9@gmail.com',        'Trực Hub Quận 9 (Long Trường)',  'Hub Quận 9 (Long Trường)');

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, rating_average, description, managed_hub_id, create_at)
SELECT m.email, @pwd, 4, 'ACTIVE', m.full_name, CONCAT('0933200', LPAD(m.n, 3, '0')), h.address, 0, 5.0,
       CONCAT('Quản lý trực ', h.name), h.hub_id, @now
FROM tmp_hv_hub_mgr m
JOIN delivery_hubs h ON h.name = m.hub_name COLLATE utf8mb4_unicode_ci
ORDER BY m.n;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_hub_mgr;

-- 4 nhân sự vận hành chiến dịch tự do (chưa gắn chiến dịch nào, sẵn sàng để Admin phân công)
INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, rating_average, description, create_at) VALUES
('vanhanh1@gmail.com', @pwd, 4, 'LOCKED', 'Nguyễn Minh Tuấn',  '0933300001', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh2@gmail.com', @pwd, 4, 'LOCKED', 'Trần Thị Ngọc Lan', '0933300002', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh3@gmail.com', @pwd, 4, 'LOCKED', 'Lê Hoàng Nam',      '0933300003', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh4@gmail.com', @pwd, 4, 'LOCKED', 'Phạm Thu Hà',       '0933300004', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now);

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
 (code, title, product_name, description, category_id, season, cover_image_url, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('TEST-HV-01', 'Giải cứu khoai lang mật Hóc Môn', 'Khoai lang mật',
 '<p>Khoai lang mật Hóc Môn bước vào chính vụ thu hoạch với năng suất cao, củ thon dài, ruột vàng óng và rất giàu mật tự nhiên. Do thương lái thu mua chậm cuối vụ, hơn 4 tấn khoai đạt chuẩn tại các hộ nông dân xã Xuân Thới Sơn đang cần được tiêu thụ kịp thời.</p><h2>Điểm nổi bật của lô khoai lang mật vụ này</h2><ul><li><strong>Canh tác sạch theo quy trình VietGAP:</strong> Thu hoạch trực tiếp trong ngày, rũ sạch đất và tuyển chọn kỹ trước khi đóng thùng.</li><li><strong>Độ ngọt dẻo tự nhiên:</strong> Nướng hoặc hấp đều tươm mật thơm lừng, giữ tươi tốt từ 5–6 ngày ở nhiệt độ thường.</li><li><strong>Giá giải cứu tại vườn:</strong> Chỉ 15.000đ/kg, minh bạch 100% chi phí, đảm bảo thu nhập công bằng cho bà con nông dân.</li></ul><figure class="image"><img src="https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553872/products/l5k9ebhetz1ixfvmzhcf.jpg" alt="Khoai lang mật tươi thu hoạch tại vườn"><figcaption>Khoai lang mật ruột vàng thu hoạch trực tiếp từ cụm nhà vườn Hóc Môn</figcaption></figure><p>Toàn bộ lô hàng được tập kết kiểm tra chất lượng tại Điểm tập kết Nông sản Hóc Môn, đóng gói theo thùng tiêu chuẩn 5 kg – 10 kg – 20 kg – 50 kg và dán tem QR truy xuất nguồn gốc từng nhà vườn.</p>',
 2, 'Vụ Đông 2026', 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553872/products/l5k9ebhetz1ixfvmzhcf.jpg', 4500, 2000, 15000, 0.3000,
 @now - INTERVAL 11 DAY, @now - INTERVAL 7 DAY, @now - INTERVAL 4 DAY, @today - INTERVAL 3 DAY, @today, @today, @today,
 @site_name, @site_addr, @site_lat, @site_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 9 DAY, @now);

SET @camp := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp;

-- Chữ ký điện tử mẫu cho các lô chiến dịch đã duyệt
SET @seed_admin_sig := 'data:image/png;base64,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';
SET @seed_shop_sig := 'data:image/png;base64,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';

-- 4 nhà vườn đã được chia đủ 2.890 kg, chưa cân
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp, s.id, v.kg, @today - INTERVAL 4 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 6 DAY,
       @seed_admin_sig, @now - INTERVAL 6 DAY, @seed_shop_sig, @now - INTERVAL 6 DAY, 'Khoai lang mật',
       'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553872/products/l5k9ebhetz1ixfvmzhcf.jpg',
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
-- Xa mọi hub hơn 20 km (>50 km): chưa chia hub được, dùng để tạo hub mới hoặc gán vào hub có sẵn
(20, 1,'DELIVERY','25 Cách Mạng Tháng Tám, Phường Phước Hiệp, TP. Bà Rịa, Tỉnh Bà Rịa - Vũng Tàu', 'Phường Phước Hiệp', 10.4960,107.1680, 60),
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

-- Phí gốc theo km (dùng tính cước shipper), phí người mua trả cố định theo kg, cọc 30%
UPDATE pre_orders p
   SET p.shipping_base_fee = CASE WHEN p.shipping_distance_km IS NULL THEN 0
                                  WHEN p.shipping_distance_km < 5 THEN 15000 WHEN p.shipping_distance_km <= 10 THEN 20000
                                  WHEN p.shipping_distance_km <= 20 THEN 30000 ELSE 30000 + ROUND((p.shipping_distance_km - 20) * 3000) END,
       p.shipping_fee = IF(p.fulfillment_method = 'PICKUP' OR p.total_kg >= 50, 0, IF(p.total_kg >= 30, 50000, 70000))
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
 (code, title, product_name, description, category_id, season, cover_image_url, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('TEST-HV-02', 'Giải cứu xoài cát Thủ Đức', 'Xoài cát',
 '<p>Xoài cát chín rộ đồng loạt tại cụm nhà vườn Thủ Đức khiến lượng hàng tươi vượt quá sức tiêu thụ của thương lái địa phương. Xoài vỏ mỏng, thịt dày vàng ươm, thơm ngọt đậm đà và hoàn toàn chín cây tự nhiên.</p><h2>Chất lượng từng lô xoài được phân loại rõ ràng</h2><ul><li><strong>Lô chín cây (giữ tươi 2–3 ngày):</strong> Ưu tiên giao sớm ngay Đợt 1 để giữ trọn độ thơm ngon.</li><li><strong>Lô hườm già (giữ tươi 5–6 ngày):</strong> Thích hợp để chín dần trong tuần hoặc làm quà biếu.</li><li><strong>Kiểm định trực tiếp tại điểm tập kết Thủ Đức:</strong> Loại bỏ trái dập, cân đủ ký và đóng thùng có lót chống sốc.</li></ul><figure class="image"><img src="https://images.unsplash.com/photo-1553279768-865429fa0078?auto=format&fit=crop&w=1000&q=80" alt="Xoài cát chín vàng tại cụm nhà vườn Thủ Đức"><figcaption>Xoài cát chín cây mọng ngọt được tuyển chọn trực tiếp từ 4 nhà vườn Thủ Đức</figcaption></figure>',
 3, 'Vụ Đông 2026', 'https://images.unsplash.com/photo-1553279768-865429fa0078?auto=format&fit=crop&w=1000&q=80', 2000, 1000, 22000, 0.3000,
 @now - INTERVAL 7 DAY, @now - INTERVAL 3 DAY, @now - INTERVAL 1 DAY, @today, @today + INTERVAL 1 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 1 DAY,
 @site2_name, @site2_addr, @site2_lat, @site2_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 8 DAY, @now);

SET @camp2 := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp2;

-- 4 nhà vườn cụm Thủ Đức đã được chia đủ 1.200 kg với đủ 3 mức bảo quản (Gấp 2–3 ngày, Ưu tiên 3–4 ngày, Thường 5–6 ngày), chưa cân
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp2, s.id, v.kg, @today - INTERVAL 1 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 3 DAY,
       @seed_admin_sig, @now - INTERVAL 3 DAY, @seed_shop_sig, @now - INTERVAL 5 DAY, 'Xoài cát',
       'https://images.unsplash.com/photo-1553279768-865429fa0078?auto=format&fit=crop&w=1000&q=80,https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=800&q=80',
       22000, 22000, 1, v.tier, v.kg, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, @now - INTERVAL 5 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 450 AS kg, 'DAYS_2_3' AS tier
    UNION ALL SELECT 'shop8@gmail.com', 380, 'DAYS_3_4'
    UNION ALL SELECT 'shop9@gmail.com', 230, 'DAYS_5_6'
    UNION ALL SELECT 'shop10@gmail.com', 200, 'DAYS_5_6'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- 11 đơn đã cọc = 1.260 kg (9 đơn gần hub + 1 đơn xa mọi hub > 50 km chưa chia hub + 1 đơn tự đến lấy), gắn đúng lô bảo quản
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
(10, 9,'PICKUP',  NULL, NULL, NULL, NULL, 40,'shop10@gmail.com'),
-- Xa mọi hub hơn 20 km (>50 km): chưa chia hub được, dùng để tạo hub mới hoặc gán vào hub có sẵn
(11, 1,'DELIVERY','88 Hùng Vương, Phường 7, TP. Mỹ Tho, Tỉnh Tiền Giang', 'Phường 7', 10.3600,106.3600, 60,'shop10@gmail.com');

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
                                  WHEN p.shipping_distance_km <= 20 THEN 30000 ELSE 30000 + ROUND((p.shipping_distance_km - 20) * 3000) END,
       p.shipping_fee = IF(p.fulfillment_method = 'PICKUP' OR p.total_kg >= 50, 0, IF(p.total_kg >= 30, 50000, 70000))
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
 '<p>Vụ Thu Đông năm nay thời tiết thuận lợi giúp các nhà vườn trồng cam sành quanh khu vực Thủ Đức – Đồng Nai đạt sản lượng vượt trội. Tuy nhiên, lượng cung tăng mạnh cùng lúc khiến giá thu mua tại vườn sụt giảm sâu, hơn 2,5 tấn cam sành chín mọng đang cần chung tay tiêu thụ sớm để bà con kịp thu hồi vốn cho vụ sau.</p><figure class="image"><img src="https://images.unsplash.com/photo-1611080626919-7cf5a9dbab5b?auto=format&fit=crop&w=1000&q=80" alt="Cam sành chín mọng tại vườn"><figcaption>Cam sành vụ Thu Đông trái tròn đều, vỏ mỏng xanh bóng, tép vàng ươm mọng nước</figcaption></figure><h2>Vì sao nên ủng hộ đợt giải cứu Cam sành lần này?</h2><ul><li><strong>Tươi ngon cắt tại vườn trong ngày:</strong> Cam chỉ được hái khi chiến dịch chốt đơn đạt ngưỡng, không qua kho lạnh dài ngày, không chất bảo quản.</li><li><strong>Vị ngọt thanh giàu Vitamin C:</strong> Mỗi trái nặng trung bình 220–280g, mọng nước, rất thích hợp vắt nước giải khát cho cả gia đình hoặc quán nước.</li><li><strong>3 nhà vườn đã xác minh nguồn gốc:</strong> Toàn bộ sản lượng đến từ 3 nhà vườn đạt chuẩn VietGAP cụm Thủ Đức, được kiểm tra chất lượng và cân trực tiếp tại Điểm tập kết 20 Võ Văn Ngân.</li><li><strong>Đặt cọc linh hoạt chỉ 30%:</strong> Hỗ trợ thanh toán nhanh bằng ví CapNong hoặc chuyển khoản VietQR (PayOS). Phần 70% còn lại chỉ thanh toán khi nhận hàng tận tay.</li></ul><figure class="image"><img src="https://images.unsplash.com/photo-1547514701-42782101795e?auto=format&fit=crop&w=1000&q=80" alt="Tép cam sành vàng ươm mọng nước"><figcaption>Tép cam vàng tươi, độ ngọt dịu tự nhiên, dễ bảo quản 5–6 ngày ở nhiệt độ thoáng mát</figcaption></figure><h2>Quy cách đóng gói &amp; giao hàng</h2><p>Cam sành được phân loại đồng đều kích cỡ và đóng thùng thoáng khí các cỡ <strong>5 kg, 10 kg, 20 kg, 50 kg</strong>. Trên mỗi thùng đều dán <strong>mã QR truy xuất nguồn gốc</strong> hiển thị rõ tên nhà vườn, ngày thu hoạch và kết quả kiểm định tại điểm tập kết.</p><figure class="image"><img src="https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=1000&q=80" alt="Thu hoạch và đóng gói cam sành chuẩn bị giao khách"><figcaption>Cam được tuyển chọn kỹ từng trái và đóng thùng gọn gàng trước khi vận chuyển ra các Hub giao tới tay người mua</figcaption></figure><p>Đơn từ <strong>50 kg được miễn phí vận chuyển hoàn toàn</strong>, hoặc bạn có thể chọn tự đến nhận trực tiếp tại Điểm tập kết Thủ Đức (0đ phí giao). Hãy cùng CapNong chia sẻ mùa vụ trọn vẹn cùng bà con nhà vườn nhé!</p>',
 3, 'Vụ Thu Đông 2026', 'https://images.unsplash.com/photo-1611080626919-7cf5a9dbab5b?auto=format&fit=crop&w=1200&q=80',
 2500, 800, 0, 14000, 0.3000,
 @now - INTERVAL 2 DAY, @now + INTERVAL 3 DAY, @now + INTERVAL 5 DAY, @today + INTERVAL 6 DAY, @today + INTERVAL 7 DAY, @today + INTERVAL 9 DAY, @today + INTERVAL 7 DAY,
 'Điểm tập kết Thủ Đức - 20 Võ Văn Ngân', '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh', 10.8506, 106.7719,
 'CHỈ CỌC 30%', 'ĐẶT TRƯỚC NGAY', 'Giải cứu Cam sành Thủ Đức - Ngọt thanh chuẩn VietGAP',
 'Đang mở bán cho Buyer đặt trước theo thùng 5 / 10 / 15 / 20 kg.', 'EMERALD', 1,
 1, 'ACTIVE', @admin, @now - INTERVAL 3 DAY, @now, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);

SET @camp3 := LAST_INSERT_ID();

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp3, s.id, v.kg, @today + INTERVAL 5 DAY, 'Cam sành cắt vườn trong ngày, bao ngọt mọng nước', 'APPROVED', NULL, @now - INTERVAL 2 DAY,
       @seed_admin_sig, @now - INTERVAL 2 DAY, @seed_shop_sig, @now - INTERVAL 2 DAY, 'Cam sành',
       'https://images.unsplash.com/photo-1611080626919-7cf5a9dbab5b?auto=format&fit=crop&w=800&q=80,https://images.unsplash.com/photo-1547514701-42782101795e?auto=format&fit=crop&w=800&q=80',
       14000, 14000, 1, 'DAYS_5_6', v.kg, @now - INTERVAL 2 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 1000 AS kg
    UNION ALL SELECT 'shop8@gmail.com', 800
    UNION ALL SELECT 'shop9@gmail.com', 700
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
           WHEN p.product_name = 'Bắp cải trắng' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592085/products/ih5vkcw53ejlt7sna9cm.jpg'
           WHEN p.product_name = 'Bắp ngọt' THEN 'https://images.unsplash.com/photo-1551754655-cd27e38d2076?w=600&h=400&fit=crop'
           WHEN p.product_name = 'Bí đao' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554327/products/orfqidudnwfbb284knju.jpg'
           WHEN p.product_name = 'Bí đỏ hồ lô' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796555928/products/bfr8sph85uesaucfuw10.jpg'
           WHEN p.product_name = 'Bí ngòi xanh' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556487/products/y7bm73scd8m8pmt7zsfp.jpg'
           WHEN p.product_name = 'Bông cải xanh' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554038/products/vmo3yjeczzqr8htk6tvb.jpg'
           WHEN p.product_name = 'Cà chua' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554844/products/cyt2mjbkdbqysenwkvab.jpg'
           WHEN p.product_name = 'Cà chua bi' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554262/products/plnfaqu4kypybgjlfraj.jpg'
           WHEN p.product_name = 'Cà rốt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1794479974/products/ytpx2c1vcc5qs41nf62i.jpg'
           WHEN p.product_name = 'Cải bẹ xanh' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774249130/brands/vleciprlqifxmkwsmlxz.webp'
           WHEN p.product_name = 'Cải bó xôi' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774249130/brands/vleciprlqifxmkwsmlxz.webp'
           WHEN p.product_name = 'Cải ngọt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553851/products/pi34veeh7lqbulk9axhu.jpg'
           WHEN p.product_name = 'Cải thìa' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554485/products/wutlorqhq4jqxd7yaeud.jpg'
           WHEN p.product_name = 'Chanh không hạt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592111/products/huqjamwbg4aewbowajf5.jpg'
           WHEN p.product_name = 'Củ cải trắng' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773943219/brands/dysl261o6o2bapfwurmf.jpg'
           WHEN p.product_name = 'Dứa (Thơm)' THEN 'https://images.unsplash.com/photo-1550258987-190a2d41a8ba?w=600&h=400&fit=crop'
           WHEN p.product_name = 'Dưa leo' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554280/products/i0jvcgqlvpfdtnuylkj8.jpg'
           WHEN p.product_name = 'Đậu bắp' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590116/products/gbv5ksxc6lr85dyp3zfx.jpg'
           WHEN p.product_name = 'Khổ qua' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556195/products/mcl3i1xrznja1hcue8i4.jpg'
           WHEN p.product_name = 'Khoai lang mật' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553872/products/l5k9ebhetz1ixfvmzhcf.jpg'
           WHEN p.product_name = 'Khoai lang tím' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554119/products/edb3rtj6dnfcul2btxjs.jpg'
           WHEN p.product_name = 'Khoai mì' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553776/products/b7mofefntnrg7nycs3lm.jpg'
           WHEN p.product_name = 'Khoai môn' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592829/products/mi2ipuf6atvbu51kpx1n.jpg'
           WHEN p.product_name = 'Khoai tây vàng' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554388/products/v9v5ixxxzytgsa2gbpff.jpg'
           WHEN p.product_name = 'Mồng tơi' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553752/products/whd0msfogakxoaoqqu18.jpg'
           WHEN p.product_name = 'Nấm đùi gà' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554610/products/ri5jje4soqm1tu2id9fz.jpg'
           WHEN p.product_name = 'Ớt chuông đỏ' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554654/products/emasrbrftocjqo6twemz.jpg'
           WHEN p.product_name = 'Rau dền' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796555511/products/flqz5zzk8uo6yerzo0ol.jpg'
           WHEN p.product_name = 'Rau muống' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554501/products/bprmx6llpdeyldlbvprf.jpg'
           WHEN p.product_name = 'Rau ngót' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553808/products/mcrqcivgqcbe6ysvmyuw.jpg'
           WHEN p.product_name = 'Rau thơm' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774250212/brands/mtbfbygr3tmlctmfdg0x.jpg'
           WHEN p.product_name = 'Xà lách mỡ' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554234/products/nz0arqukhtwrjihqadtv.jpg'
           WHEN p.category_id = 1 THEN 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80'
           WHEN p.category_id = 2 THEN 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80'
           ELSE 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=800&q=80'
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
(@shop1, 'Canh Cải Ngọt Nấu Nấm', 55000, 'Cải ngọt xanh mướt nấu cùng nấm đùi gà thanh ngọt, phù hợp bữa sáng thanh đạm.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 2, 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh cải ngọt với nấm đùi gà, ăn kèm khoai lang mật luộc.'),
(@shop3, 'Súp Rau Củ Thanh Mát', 42000, 'Củ cải trắng, cà rốt ngọt thanh cùng dưa leo giòn mát cho bữa sáng nhẹ bụng.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu súp củ cải trắng cà rốt và làm gỏi dưa leo.'),
(@shop5, 'Canh Rau Ngót Thanh Đạm', 44000, 'Rau ngót, mồng tơi vườn Củ Chi nấu canh thanh mát cho bữa sáng nhẹ nhàng.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 2, 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh rau ngót hoặc canh mồng tơi ăn sáng.'),
(@shop9, 'Gỏi Xoài Xanh Ổi Giòn', 65000, 'Xoài cát Hòa Lộc giòn ngọt kết hợp ổi nữ hoàng giàu vitamin cho bữa sáng tươi mát.', 'Gỏi / Salad', 'BREAKFAST', 'MIEN_NAM', 35, 1, 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Thái lát xoài cát và ổi nữ hoàng trộn muối ớt hoặc ăn tươi buổi sáng.'),
(@shop2, 'Canh Bí Đỏ Thanh Ngọt', 68000, 'Bí đỏ hồ lô béo ngậy cùng khoai lang tím dẻo thơm cho mâm cơm trưa gia đình.', 'Món Canh / Súp', 'LUNCH', 'MIEN_NAM', 40, 3, 'https://images.unsplash.com/photo-1547592166-23ac45744acd?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh bí đỏ hầm rau củ hoặc hấp khoai lang tím.'),
(@shop4, 'Rau Muống Xào Tỏi', 45000, 'Rau muống, cải thìa và nấm đùi gà thu hoạch sáng sớm tại Hóc Môn, tươi giòn.', 'Món Xào', 'LUNCH', 'MIEN_NAM', 45, 5, 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Rau muống xào tỏi và cải thìa sốt nấm đùi gà.'),
(@shop5, 'Canh Bí Đao Thanh Nhiệt', 39000, 'Bí đao thanh nhiệt và khoai mì bở thơm cho bữa trưa tiết kiệm.', 'Món Canh / Súp', 'LUNCH', 'MIEN_NAM', 45, 3, 'https://images.unsplash.com/photo-1547592166-23ac45744acd?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh bí đao gừng và hấp khoai mì nước cốt dừa.'),
(@shop8, 'Canh Khổ Qua Giải Nhiệt', 58000, 'Khoai tây vàng bùi ngậy kết hợp khổ qua thanh mát giải nhiệt ngày nắng.', 'Món Canh / Súp', 'LUNCH', 'MIEN_NAM', 40, 2, 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh khổ qua thanh mát và khoai tây áp chảo ít dầu.'),
(@shop1, 'Lẩu Nấm Rau Củ Gia Đình', 165000, 'Nồi lẩu rau củ gia đình gồm nấm đùi gà, bắp ngọt, cải ngọt, cà chua và dứa tiết kiệm 25%.', 'Món Lẩu', 'DINNER', 'MIEN_NAM', 30, 2, 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu nước dùng dứa cà chua, nhúng nấm đùi gà, bắp ngọt và cải ngọt.'),
(@shop3, 'Gỏi Xà Lách Trộn Dầu Giấm', 62000, 'Xà lách mỡ giòn ngọt kết hợp cà chua bi, dưa leo và chanh tươi cho bữa tối nhẹ bụng.', 'Gỏi / Salad', 'DINNER', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1546069901-ba9599a7e63c?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Trộn gỏi xà lách cà chua bi dưa leo cùng sốt chanh dầu ô liu.'),
(@shop4, 'Canh Cải Bẹ Xanh Gừng', 52000, 'Cải bẹ xanh cay nồng nhẹ kết hợp bí ngòi và nấm đùi gà ấm bụng buổi tối.', 'Món Canh / Súp', 'DINNER', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1540420773420-3366772f4999?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nấu canh cải bẹ xanh gừng tươi ăn kèm bí ngòi áp chảo.'),
(@shop2, 'Bông Cải Xào Nấm Đùi Gà', 64000, 'Bông cải xanh giòn ngọt xào cùng ớt chuông đỏ và nấm đùi gà giàu chất xơ.', 'Món Xào', 'DINNER', 'MIEN_NAM', 40, 2, 'https://images.unsplash.com/photo-1546069901-ba9599a7e63c?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Xào nhanh bông cải xanh, ớt chuông đỏ và nấm đùi gà trên lửa lớn.'),
(@shop9, 'Hoa Quả Dầm Nhiệt Đới', 89000, 'Xoài cát Hòa Lộc thơm ngọt kết hợp ổi nữ hoàng giòn tan, giàu vitamin.', 'Tráng Miệng', 'SNACK', 'MIEN_NAM', 40, 4, 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Cắt miếng xoài cát và ổi nữ hoàng ướp lạnh ăn tráng miệng.'),
(@shop1, 'Cà Rốt Xào Dứa Chua Ngọt', 42000, 'Món ăn nhẹ giàu dinh dưỡng từ cà rốt giòn ngọt xào cùng dứa tươi chua dịu.', 'Món Xào', 'SNACK', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1598170845058-32b9d6a5da37?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Thái lát cà rốt và dứa tươi xào nhanh tay với chút gia vị chay.'),
(@shop3, 'Gỏi Dưa Leo Rau Thơm', 46000, 'Món gỏi thanh mát buổi chiều từ dưa leo giòn, chanh không hạt và rau thơm sạch.', 'Gỏi / Salad', 'SNACK', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Bóp gỏi dưa leo cùng nước cốt chanh và rau thơm cắt nhỏ.'),
(@shop2, 'Bí Đỏ Nướng Mật Ong', 54000, 'Khoai lang tím hấp dẻo và bí đỏ hồ lô nướng mật ong cho bữa phụ ít béo.', 'Món Hấp / Luộc', 'SNACK', 'MIEN_NAM', 35, 2, 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?auto=format&fit=crop&w=800&q=80', 'ACTIVE', 'Nướng nồi chiên không dầu hoặc hấp chín ăn xế.');

-- Liên kết ĐÚNG nguyên liệu của từng món ăn vào product_combo (BR-08)
DROP TEMPORARY TABLE IF EXISTS tmp_hv_combo_item;
CREATE TEMPORARY TABLE tmp_hv_combo_item (
    combo_name VARCHAR(200), product_name VARCHAR(150), qty INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_combo_item VALUES
('Canh Cải Ngọt Nấu Nấm', 'Cải ngọt', 2), ('Canh Cải Ngọt Nấu Nấm', 'Nấm đùi gà', 1),
('Súp Rau Củ Thanh Mát', 'Củ cải trắng', 1), ('Súp Rau Củ Thanh Mát', 'Cà rốt', 1), ('Súp Rau Củ Thanh Mát', 'Dưa leo', 1),
('Canh Rau Ngót Thanh Đạm', 'Rau ngót', 2), ('Canh Rau Ngót Thanh Đạm', 'Mồng tơi', 2),
('Gỏi Xoài Xanh Ổi Giòn', 'Xoài cát Hòa Lộc', 1), ('Gỏi Xoài Xanh Ổi Giòn', 'Ổi nữ hoàng', 1),
('Canh Bí Đỏ Thanh Ngọt', 'Bí đỏ hồ lô', 2), ('Canh Bí Đỏ Thanh Ngọt', 'Khoai lang tím', 1),
('Rau Muống Xào Tỏi', 'Rau muống', 2), ('Rau Muống Xào Tỏi', 'Cải thìa', 1), ('Rau Muống Xào Tỏi', 'Nấm đùi gà', 1),
('Canh Bí Đao Thanh Nhiệt', 'Bí đao', 2), ('Canh Bí Đao Thanh Nhiệt', 'Khoai mì', 1),
('Canh Khổ Qua Giải Nhiệt', 'Khổ qua', 2), ('Canh Khổ Qua Giải Nhiệt', 'Khoai tây vàng', 1),
('Lẩu Nấm Rau Củ Gia Đình', 'Nấm đùi gà', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Bắp ngọt', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Cải ngọt', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Cà chua', 1), ('Lẩu Nấm Rau Củ Gia Đình', 'Dứa (Thơm)', 1),
('Gỏi Xà Lách Trộn Dầu Giấm', 'Xà lách mỡ', 2), ('Gỏi Xà Lách Trộn Dầu Giấm', 'Cà chua bi', 1), ('Gỏi Xà Lách Trộn Dầu Giấm', 'Dưa leo', 1), ('Gỏi Xà Lách Trộn Dầu Giấm', 'Chanh không hạt', 1),
('Canh Cải Bẹ Xanh Gừng', 'Cải bẹ xanh', 2), ('Canh Cải Bẹ Xanh Gừng', 'Bí ngòi xanh', 1), ('Canh Cải Bẹ Xanh Gừng', 'Nấm đùi gà', 1),
('Bông Cải Xào Nấm Đùi Gà', 'Bông cải xanh', 1), ('Bông Cải Xào Nấm Đùi Gà', 'Ớt chuông đỏ', 1), ('Bông Cải Xào Nấm Đùi Gà', 'Nấm đùi gà', 1), ('Bông Cải Xào Nấm Đùi Gà', 'Cà rốt', 1),
('Hoa Quả Dầm Nhiệt Đới', 'Xoài cát Hòa Lộc', 1), ('Hoa Quả Dầm Nhiệt Đới', 'Ổi nữ hoàng', 2),
('Cà Rốt Xào Dứa Chua Ngọt', 'Cà rốt', 2), ('Cà Rốt Xào Dứa Chua Ngọt', 'Dứa (Thơm)', 1),
('Gỏi Dưa Leo Rau Thơm', 'Dưa leo', 1), ('Gỏi Dưa Leo Rau Thơm', 'Chanh không hạt', 1), ('Gỏi Dưa Leo Rau Thơm', 'Rau thơm', 1),
('Bí Đỏ Nướng Mật Ong', 'Bí đỏ hồ lô', 1), ('Bí Đỏ Nướng Mật Ong', 'Khoai lang tím', 1);

INSERT INTO product_combo (combo_id, product_id, product_quantity)
SELECT c.combo_id, p.product_id, m.qty
FROM tmp_hv_combo_item m
JOIN build_combos c ON c.combo_name COLLATE utf8mb4_unicode_ci = m.combo_name COLLATE utf8mb4_unicode_ci
JOIN products p ON p.shop_id = c.shop_id AND p.product_name COLLATE utf8mb4_unicode_ci = m.product_name COLLATE utf8mb4_unicode_ci;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_combo_item;

-- 8 Túi mù (Mystery Boxes) đang ACTIVE
INSERT INTO mystery_boxes (shop_id, box_type, image_url, price, description, note, is_active, total_quantity, sold_quantity) VALUES
(@shop1, 'Túi Mù Rau Củ', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 59000, 'Túi mù nông sản giải cứu gồm 2-3 loại rau củ tươi thu hoạch trong ngày tại Xuân Thới Sơn.', 'Giá trị thực tế cao hơn 30% giá bán', 1, 30, 5),
(@shop2, 'Túi Mù Củ Quả', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 75000, 'Ngẫu nhiên bí đỏ hồ lô, khoai lang tím và củ quả theo mùa từ nông trại Tân Xuân.', 'Giao trong ngày, đảm bảo tươi ngon', 1, 25, 3),
(@shop6, 'Túi Mù Rau Xanh', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 65000, 'Gồm xà lách, cà chua và rau ăn sống sạch chuẩn VietGAP cho gia đình.', 'Thu hoạch buổi sáng, đóng gói cẩn thận', 1, 20, 2),
(@shop9, 'Túi Mù Hoa Quả', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 95000, 'Trải nghiệm túi mù trái cây vườn gồm xoài cát, ổi nữ hoàng chín cây tự nhiên.', 'Cam kết đủ cân, không dập nát', 1, 25, 6),
(@shop3, 'Túi Mù Rau Củ Quả', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 49000, 'Túi mù gồm củ cải trắng, dưa leo và rau củ tươi cắt buổi sáng tại Hóc Môn.', 'Tiết kiệm 30% so với mua lẻ', 1, 30, 4),
(@shop5, 'Túi Mù Nông Sản', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 55000, 'Túi mù trọng lượng lớn gồm khoai mì, bí đao đồng quê từ vườn Củ Chi.', 'Phù hợp gia đình nấu cơm tuần', 1, 35, 5),
(@shop7, 'Túi Mù Rau Sạch', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 52000, 'Ngẫu nhiên rau dền, cà rốt và rau lá xanh chuẩn hữu cơ tại Thủ Đức.', 'Thu hoạch sáng sớm, giao ngay', 1, 25, 2),
(@shop8, 'Túi Mù Củ Quả Dinh Dưỡng', 'https://images.unsplash.com/photo-1542838132-92c53300491e?auto=format&fit=crop&w=800&q=80', 69000, 'Túi mù gồm khoai tây, khổ qua và củ quả giàu dinh dưỡng.', 'Đảm bảo tươi mới 100%', 1, 25, 3);

-- Liên kết sản phẩm vào product_mystery (bỏ qua sản phẩm tồn kho thấp < 50kg)
INSERT INTO product_mystery (mystery_id, product_id, product_quantity)
SELECT m.mystery_id, p.product_id, 2
FROM mystery_boxes m
JOIN products p ON p.shop_id = m.shop_id AND p.stock_quantity >= 50;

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
SET @buyer4 := (SELECT id FROM users WHERE email = 'buyer4@gmail.com' LIMIT 1);
SET @buyer7 := (SELECT id FROM users WHERE email = 'buyer7@gmail.com' LIMIT 1);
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

SET @b4_name := (SELECT full_name FROM users WHERE id = @buyer4 LIMIT 1);
SET @b4_phone := (SELECT phone_number FROM users WHERE id = @buyer4 LIMIT 1);
SET @b4_addr := (SELECT address FROM saved_addresses WHERE user_id = @buyer4 LIMIT 1);
SET @b4_lat := (SELECT latitude FROM saved_addresses WHERE user_id = @buyer4 LIMIT 1);
SET @b4_lng := (SELECT longitude FROM saved_addresses WHERE user_id = @buyer4 LIMIT 1);

SET @b7_name := (SELECT full_name FROM users WHERE id = @buyer7 LIMIT 1);
SET @b7_phone := (SELECT phone_number FROM users WHERE id = @buyer7 LIMIT 1);
SET @b7_addr := (SELECT address FROM saved_addresses WHERE user_id = @buyer7 LIMIT 1);
SET @b7_lat := (SELECT latitude FROM saved_addresses WHERE user_id = @buyer7 LIMIT 1);
SET @b7_lng := (SELECT longitude FROM saved_addresses WHERE user_id = @buyer7 LIMIT 1);

SET @s1_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 1 LIMIT 1);
SET @s1_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 1 LIMIT 1);
SET @s5_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 5 LIMIT 1);
SET @s5_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 5 LIMIT 1);
SET @s8_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 8 LIMIT 1);
SET @s8_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 8 LIMIT 1);
SET @s9_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 9 LIMIT 1);
SET @s9_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 9 LIMIT 1);

SET @p_s1_1 := (SELECT product_id FROM products WHERE shop_id = @shop1 AND stock_quantity >= 50 ORDER BY product_id LIMIT 1);
SET @p_s1_2 := (SELECT product_id FROM products WHERE shop_id = @shop1 AND stock_quantity >= 50 ORDER BY product_id LIMIT 1, 1);
SET @p_s5_1 := (SELECT product_id FROM products WHERE shop_id = @shop5 ORDER BY product_id LIMIT 1);
SET @p_s8_1 := (SELECT product_id FROM products WHERE shop_id = @shop8 AND product_name = 'Khoai tây vàng' ORDER BY product_id LIMIT 1);
SET @p_s8_2 := (SELECT product_id FROM products WHERE shop_id = @shop8 AND product_name = 'Khổ qua' ORDER BY product_id LIMIT 1);
SET @p_s9_1 := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name LIKE '%Xoài%' ORDER BY product_id LIMIT 1);
SET @p_s9_2 := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name LIKE '%Ổi%' ORDER BY product_id LIMIT 1);
SET @p_s9_3 := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name = 'Cà chua bi' ORDER BY product_id LIMIT 1);
SET @combo_s1 := (SELECT combo_id FROM build_combos WHERE shop_id = @shop1 ORDER BY combo_id LIMIT 1);
SET @box_s1 := (SELECT mystery_id FROM mystery_boxes WHERE shop_id = @shop1 ORDER BY mystery_id LIMIT 1);

-- 9.1 Đơn hàng bán lẻ mẫu (luồng Shipper nhận đơn mới: giaohang2@gmail.com | luồng đang giao/lịch sử: giaohang1@gmail.com)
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

-- Đơn 3: READY (COD) - Shop 9 (Thủ Đức) -> buyer4 (Thủ Đức), sẵn sàng ở tab Đơn mới cho giaohang2@gmail.com (~1.2 km)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, cod_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer4, @shop9, NULL, 18000, @b4_name, @b4_phone, @b4_addr, 'Đơn COD sẵn sàng chờ tài xế nhận (giao nhanh Thủ Đức)', 'READY', 110000, 110000, 'COD', 0, 0, @b4_lat, @b4_lng, @s9_lat, @s9_lng, DATE_SUB(@now, INTERVAL 10 MINUTE), DATE_SUB(@now, INTERVAL 30 MINUTE));
SET @ord_ready_cod := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_cod, @p_s9_1, 2, 35000, 'PRODUCT'),
(@ord_ready_cod, @p_s9_2, 1, 22000, 'PRODUCT');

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

-- Đơn 7: READY (PAYOS) - Shop 8 (Thủ Đức) -> buyer7 (Bình Thạnh), sẵn sàng ở tab Đơn mới cho giaohang2@gmail.com (~0.8 km)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer7, @shop8, NULL, 20000, @b7_name, @b7_phone, @b7_addr, 'Đơn PayOS đã thanh toán, giao trong giờ hành chính', 'READY', 100000, 'PAYOS', 0, 0, @b7_lat, @b7_lng, @s8_lat, @s8_lng, DATE_SUB(@now, INTERVAL 8 MINUTE), DATE_SUB(@now, INTERVAL 20 MINUTE));
SET @ord_ready_payos := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_payos, @p_s8_1, 2, 30000, 'PRODUCT'),
(@ord_ready_payos, @p_s8_2, 1, 20000, 'PRODUCT');

-- Đơn 8: READY (PAYOS) - Shop 9 (Thủ Đức) -> buyer1 (Quận 1), đơn dự phòng để test giao thất bại & hoàn hàng về shop9
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer1, @shop9, NULL, 17000, @b1_name, @b1_phone, @b1_addr, 'Đơn PayOS dự phòng - test giao thất bại & hoàn hàng về shop9', 'READY', 85000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s9_lat, @s9_lng, DATE_SUB(@now, INTERVAL 5 MINUTE), DATE_SUB(@now, INTERVAL 15 MINUTE));
SET @ord_ready_payos_2 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_payos_2, @p_s9_3, 2, 34000, 'PRODUCT');

-- Biến động ví mẫu cho Shipper giaohang1@gmail.com (cước đơn đã giao)
SET @w_gh1 := (SELECT wallet_id FROM wallets WHERE user_id = @giaohang1 LIMIT 1);
INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_after, frozen_after, description, created_at) VALUES
(@w_gh1, @ord_deliv_1, 'SHIPPER_INCOME', 24250.00, 50024250.00, 0.00, CONCAT('Cước giao đơn #', @ord_deliv_1, ' (đã trừ 3% phí sàn)'), DATE_SUB(@now, INTERVAL 1 DAY)),
(@w_gh1, @ord_comp_1,  'SHIPPER_INCOME', 17460.00, 50041710.00, 0.00, CONCAT('Cước giao đơn #', @ord_comp_1,  ' (đã trừ 3% phí sàn)'), DATE_SUB(@now, INTERVAL 2 DAY));
UPDATE wallets SET total_balance = 50041710.00, total_revenue_all_time = 41710.00 WHERE wallet_id = @w_gh1;

-- 9.2 Đánh giá mẫu (Reviews)
INSERT INTO reviews (buyer_id, shop_id, order_detail_id, product_id, rating_star, comment, create_at, reply_from_shop) VALUES
(@buyer1, @shop5, @od_deliv_1, @p_s5_1, 5, 'Khoai mì bở thơm ngọt tự nhiên, đóng gói cẩn thận và giao rất nhanh!', DATE_SUB(@now, INTERVAL 12 HOUR), 'Cảm ơn bạn đã ủng hộ Vườn Bí Củ Chi ạ!'),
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
(@shop9, 'Mùa xoài cát & ổi nữ hoàng Thủ Đức: Tươi giòn trong 24 giờ', 'Nông sản được thu hái vào sáng sớm, phân loại tại vườn và vận chuyển theo tuyến Hub giúp giữ trọn hương vị tươi ngon đến tay người tiêu dùng TP.HCM.', 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?w=900&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 2 DAY), 'PUBLISHED', 'STORY', 290),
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

-- ------------------------------------------------------------------------------
-- 10. CHIẾN DỊCH SẴN SÀNG HOÀN TẤT & CHI TRẢ (FULFILLING, đã giao hết > 48h)
-- ------------------------------------------------------------------------------
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at, evaluated_at, shipper_called_at)
VALUES
('TEST-HV-04', 'Giải cứu Bưởi da xanh Củ Chi', 'Bưởi da xanh',
 '<p>Toàn bộ 400 kg bưởi da xanh đã được giao thành công tới tay người mua quá 48 giờ, không có khiếu nại chờ xử lý. Admin có thể bấm Hoàn tất & chi trả ngay.</p>',
 3, 'Vụ Thu Đông 2026', 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917344/brands/c2i9gkbkl8vx7iwulwsz.png',
 500, 300, 400, 20000, 0.3000,
 @now - INTERVAL 12 DAY, @now - INTERVAL 8 DAY, @now - INTERVAL 6 DAY, @today - INTERVAL 5 DAY, @today - INTERVAL 4 DAY, @today, @today - INTERVAL 3 DAY,
 @site_name, @site_addr, @site_lat, @site_lon,
 1, 'FULFILLING', @admin, @now - INTERVAL 13 DAY, @now, @now - INTERVAL 12 DAY, @now - INTERVAL 12 DAY, @now - INTERVAL 6 DAY, @now - INTERVAL 5 DAY);

SET @camp4 := LAST_INSERT_ID();

-- 2 lô nhà vườn đã cân đạt chuẩn 400 kg, chưa chi trả (paid_out_at = NULL)
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp4, s.id, v.kg, @today - INTERVAL 6 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 7 DAY,
       @seed_admin_sig, @now - INTERVAL 7 DAY, @seed_shop_sig, @now - INTERVAL 9 DAY, 'Bưởi da xanh',
       'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917344/brands/c2i9gkbkl8vx7iwulwsz.png',
       20000, 20000, 1, v.tier, v.kg, v.kg, 0, v.kg, 1, 'Đạt chuẩn, đủ kg', @now - INTERVAL 4 DAY, NULL, NULL, @now - INTERVAL 9 DAY, @now
FROM users s
JOIN (
    SELECT 'shop4@gmail.com' AS email, 250 AS kg, 'DAYS_5_6' AS tier
    UNION ALL SELECT 'shop6@gmail.com', 150, 'DAYS_3_4'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- 4 đơn đã giao thành công quá 48h (@now - 3 ngày) -> đủ điều kiện bấm "Hoàn tất & chi trả"
SET @hub_gv := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Gò Vấp' LIMIT 1);
SET @hub_tb := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Tân Bình' LIMIT 1);
SET @ship_gh1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);
SET @tx1 := (SELECT id FROM users WHERE email = 'taixe1@gmail.com' LIMIT 1);

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, shipper_id, hub_received_at, picked_up_at, delivered_at, status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('TEST-HV4-PO-0', t.n), @camp4, b.id, reg.registration_id, 'KG_50', 2, '50,50', 100, 20000, 2000000,
       600000, 1400000, b.full_name, b.phone_number, t.addr, t.lat, t.lon, 'DELIVERY',
       t.ward, 8.5, 20000, 0, 0, 0,
       IF(t.n <= 2, @hub_gv, @hub_tb), @ship_gh1, @now - INTERVAL 4 DAY, @now - INTERVAL 3 DAY - INTERVAL 2 HOUR, @now - INTERVAL 3 DAY,
       'DELIVERED', @now - INTERVAL 7 DAY, @now - INTERVAL 7 DAY, @now - INTERVAL 3 DAY
FROM (
    SELECT 1 AS n, 1 AS buyer, '55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh' AS addr, 'Phường 10' AS ward, 10.8330 AS lat, 106.6660 AS lon, 'shop4@gmail.com' AS shop_email
    UNION ALL SELECT 2, 2, '14 Nguyễn Oanh, Phường 17, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 17', 10.8400, 106.6780, 'shop4@gmail.com'
    UNION ALL SELECT 3, 3, '9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 13', 10.8030, 106.6480, 'shop6@gmail.com'
    UNION ALL SELECT 4, 4, '210 Cộng Hòa, Phường 12, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 12', 10.8040, 106.6400, 'shop6@gmail.com'
) t
JOIN users b ON b.email = CONCAT('buyer', t.buyer, '@gmail.com') COLLATE utf8mb4_unicode_ci
JOIN users s ON s.email = t.shop_email COLLATE utf8mb4_unicode_ci
JOIN campaign_farm_registrations reg ON reg.campaign_id = @camp4 AND reg.shop_id = s.id;

INSERT INTO campaign_deposits (pre_order_id, amount, status, held_at, created_at, updated_at)
SELECT p.pre_order_id, p.deposit_amount, 'HELD_IN_ESCROW', p.deposit_paid_at, p.created_at, p.updated_at
FROM pre_orders p WHERE p.campaign_id = @camp4;

INSERT INTO hub_trips
 (campaign_id, trip_no, pickup_date, total_kg, vehicle_kg, status, confirmed, driver_id, accepted_at, started_at, delivered_at, created_at, updated_at)
VALUES
(@camp4, 1, @today - INTERVAL 4 DAY, 400, 1000, 'DELIVERED', 1, @tx1, @now - INTERVAL 5 DAY, @now - INTERVAL 4 DAY, @now - INTERVAL 4 DAY, @now - INTERVAL 5 DAY, @now - INTERVAL 4 DAY);

-- Đồng bộ lại số dư ký quỹ ví sàn để đủ chi trả cho cả TEST-HV-04
UPDATE wallets
   SET frozen_balance = (SELECT COALESCE(SUM(amount), 0) FROM campaign_deposits WHERE status = 'HELD_IN_ESCROW'),
       total_balance = total_balance + 10000000
 WHERE type = 'PLATFORM';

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
