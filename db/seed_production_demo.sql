-- ==============================================================================
-- CAPNONG - DỮ LIỆU MẪU ĐẦY ĐỦ CHO PRODUCTION / DEMO (seed_production_demo.sql)
-- Nâng cấp chuẩn bảo vệ Đồ án tốt nghiệp theo ngày HÔM NAY (@today / @now):
--   - 6 danh mục nông sản khớp 100% icon & bộ lọc FE + AI Vision BE (giữ id=5 cho Combo & Túi mù):
--       1: Rau lá | 2: Củ | 3: Quả / Trái cây | 4: Nấm tươi & Đậu organic | 5: Combo & Túi mù | 6: Đặc sản vùng miền
--   - 12 Shop đặt tại Thủ Đức, Gò Vấp, Bình Thạnh — mỗi shop có logo riêng biệt và danh mục sản phẩm
--     ĐỘC LẬP 100% (64 sản phẩm nông sản VN, KHÔNG trùng sản phẩm & KHÔNG trùng ảnh giữa các shop).
--   - buyer1 (Thủ Đức) & buyer2 (Gò Vấp) đặt ngay gần cụm shop (~0.2 - 1.0 km); buyer3..10 giữ nguyên.
--   - Ví & sổ cái đồng bộ 100% giữa wallets / wallet_transactions / wallet_topups / withdraw_requests:
--       + Buyer & Shop: biến động thực tế lên xuống, số dư trong khoảng 1.000.000đ – 10.000.000đ.
--       + Shipper (tài xế & giao hàng): luôn đảm bảo > 5.000.000đ (5.450.000đ – 9.500.000đ).
--       + Admin (PLATFORM): vốn vận hành ban đầu 5.000.000đ + cộng/trừ đúng dòng tiền thực tế
--         (escrow cọc chiến dịch, thu hộ, chi trả nhà vườn/tài xế, phí dịch vụ sàn).
--   - 6 chiến dịch giải cứu phủ đầy đủ vòng đời, ảnh bìa chất lượng cao (không watermark) và
--     mỗi lô hàng nhà vườn dùng 1 ảnh riêng biệt đúng cùng loại nông sản:
--       CD-HCM-01 (THRESHOLD_MET - Khoai lang mật, chốt -3 ngày, mở điểm tập kết hôm nay 4 ngày, 2.890 kg / 21 đơn)
--       CD-HCM-02 (THRESHOLD_MET - Xoài cát Hòa Lộc, chốt -3 ngày, mở điểm tập kết hôm nay 4 ngày, 1.260 kg / 11 đơn)
--       CD-HCM-03 (ACTIVE - Cam sành Tiền Giang, đang mở bán + banner trang chủ cho Buyer đặt cọc ngay)
--       CD-HCM-04 (FULFILLING - Bưởi da xanh, giao xong >48h sẵn sàng bấm Hoàn tất & chi trả)
--       CD-HCM-05 (DRAFT đang kêu gọi nhà vườn - Thanh long ruột đỏ, có 1 lô PENDING chờ Admin duyệt)
--       CD-HCM-06 (COMPLETED - Dưa hấu ruột đỏ, lịch sử đã tất toán xong 70% nhà vườn / 30% sàn)
--   - Đề xuất chiến dịch: chỉ giữ DX-HCM-02 (DRAFT - shop7 mời shop8), đã xóa hẳn DX-HCM-01 của shop1.
--   - Đầy đủ đơn bán lẻ (PENDING, CONFIRMED, READY COD/PAYOS, SHIPPING, DELIVERED, COMPLETED, RETURNED_TO_SHOP)
--     và 7 yêu cầu hoàn trả (PENDING, ADMIN_APPROVED, DISPUTED, RETURN_SHIPPING, RETURN_PICKED_UP, RETURN_DELIVERED, COMPLETED).
--
-- !!! CẢNH BÁO: File này XÓA SẠCH dữ liệu cũ trong DB_CapNong rồi nạp lại toàn bộ dữ liệu mẫu.
-- Tài khoản đăng nhập (mật khẩu chung: Admin@123):
--   admin@gmail.com | hub.q12..hub.q9@gmail.com | vanhanh1..4@gmail.com
--   shop1..11@gmail.com (active - Thủ Đức / Gò Vấp / Bình Thạnh), shop12@gmail.com (tạm ngưng)
--   buyer1..10@gmail.com
--   taixe1..9@gmail.com (xe tải/bán tải ra Hub) | giaohang1..4@gmail.com (shipper giao nội thành)
-- ==============================================================================

CREATE DATABASE IF NOT EXISTS DB_CapNong CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE DB_CapNong;

SET NAMES utf8mb4;

-- ------------------------------------------------------------------------------
-- A. XÓA DỮ LIỆU CŨ (Cấu trúc bảng do BE Hibernate ddl-auto: update tự tạo)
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
-- B. BIẾN DÙNG CHUNG & ẢNH THẬT
-- ------------------------------------------------------------------------------
SET @now   := NOW();
SET @today := CURDATE();
SET @pwd   := '$2a$12$lU/EpH6mhkL4ERuMRO2cjeeT1CPHxqAyDHGwnDctIWzojS6k/oG/K';
SET @logo  := 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252594/brands/srflhqfol1ckwavsaa1n.jpg';
SET @logo2 := 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252337/brands/t9muel0yqmqfzfu3ndij.jpg';
SET @admin_avatar := 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252968/brands/vxm3b2gvixlqzf7xocoy.jpg';
SET @shipper_avatar := 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252921/brands/xu1pv9ty2njacb3bhozh.jpg';
SET @old_safe := @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

-- Ảnh minh chứng Shipper giao nhận & hoàn hàng thật (Unsplash / Flickr CDN — không bị giới hạn 429)
SET @proof_pickup_box   := 'https://images.unsplash.com/photo-1586528116311-ad8dd3c8310d?w=800&auto=format&fit=crop';
SET @proof_deliver_box  := 'https://images.unsplash.com/photo-1620455800201-7f00aeef12ed?w=800&auto=format&fit=crop';
SET @proof_return_box   := 'https://live.staticflickr.com/65535/55129040175_ee99fa627c.jpg';
SET @proof_fail_box     := 'https://images.unsplash.com/photo-1513672494107-cd9d848a383e?w=800&auto=format&fit=crop';

-- Ảnh bằng chứng hoàn hàng nông sản hư hỏng / dập / mốc thật (Flickr / Unsplash CDN)
SET @img_spoiled_strawberry := 'https://live.staticflickr.com/7623/16850104769_d20754dae8.jpg';
SET @img_spoiled_potato_1   := 'https://live.staticflickr.com/65535/54026481559_186acb33d1_b.jpg';
SET @img_spoiled_potato_2   := 'https://live.staticflickr.com/65535/54026481559_186acb33d1_b.jpg';
SET @img_spoiled_avocado    := 'https://live.staticflickr.com/65535/51419480968_9efc87e8cd_b.jpg';
SET @img_spoiled_produce    := 'https://live.staticflickr.com/7839/32304137437_56a759db40_b.jpg';
SET @img_spoiled_citrus     := 'https://images.unsplash.com/photo-1761491690552-ecf671b4124c?w=800&auto=format&fit=crop';

-- ------------------------------------------------------------------------------
-- 1. VAI TRÒ, 6 DANH MỤC NÔNG SẢN & ADMIN TỔNG
-- ------------------------------------------------------------------------------
INSERT INTO roles (id, name, description) VALUES
(1, 'BUYER',   'Role dành cho Người mua hàng'),
(2, 'SHOP',    'Role dành cho Cửa hàng / Nhà vườn CapNong'),
(3, 'SHIPPER', 'Role dành cho Người giao hàng'),
(4, 'ADMIN',   'Role dành cho Quản trị viên hệ thống');

-- 6 danh mục khớp 100% FE (Categories.tsx + FilterPanel.tsx) và giữ id=5 cho Combo & Túi mù (khớp BE GoogleVisionModerationServiceImpl)
INSERT INTO categories (category_id, name, description) VALUES
(1, 'Rau lá', 'Các loại rau xanh tươi sạch: rau muống, cải ngọt, xà lách, rau thơm thu hoạch sáng sớm.'),
(2, 'Củ', 'Các loại củ tươi ngon: khoai lang mật, cà rốt, khoai tây, củ cải, khoai môn thu hoạch trong ngày.'),
(3, 'Quả / Trái cây', 'Trái cây tươi đặc sản: xoài cát, bưởi da xanh, cam sành, dâu tây, thanh long mọng nước.'),
(4, 'Nấm tươi & Đậu organic', 'Các loại nấm tươi sạch giàu đạm thực vật và đậu hũ non, đậu cô ve organic tuyển chọn.'),
(5, 'Combo & Túi mù', 'Gói rau củ theo món ăn Việt và túi mù nông sản giải cứu tiết kiệm bảo vệ môi trường.'),
(6, 'Đặc sản vùng miền', 'Nông sản đặc sản theo mùa: hạt sen Đồng Tháp, bơ sáp Đắk Lắk, sầu riêng Ri6, mít Thái, nhãn lồng.');

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, logo_url, create_at)
VALUES ('admin@gmail.com', @pwd, 4, 'ACTIVE', 'Quản Trị Viên Hệ Thống', '0900000000', '1 Công Xã Paris, Quận 1, TP. Hồ Chí Minh', 0,
        'Vietcombank', '0011001234567', 'CAPNONG ADMIN', 5.0, 'Quản trị viên toàn hệ thống CapNong', @admin_avatar, @now);
SET @admin := LAST_INSERT_ID();

-- ------------------------------------------------------------------------------
-- 2. SHOP / NHÀ VƯỜN (Khu vực Thủ Đức, Gò Vấp, Bình Thạnh — 12 logo riêng biệt)
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_shop;
CREATE TEMPORARY TABLE tmp_hv_shop (
    n INT, owner VARCHAR(100), shop VARCHAR(150), address VARCHAR(255), lat DOUBLE, lon DOUBLE, active TINYINT, logo_url VARCHAR(500)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_shop VALUES
-- Cụm Thủ Đức (shop1, 7, 8, 9, 10 active; shop12 tạm ngưng)
( 1,'Trần Văn Kiệt', 'Vườn Nông Sản Linh Chiểu',   '22 Hoàng Diệu 2, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh',       10.8540, 106.7695, 1, 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252594/brands/srflhqfol1ckwavsaa1n.jpg'),
-- Cụm Gò Vấp (shop2, 3, 4)
( 2,'Lê Thị Hoa',    'Nông Trại Sạch Quang Trung', '128 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',               10.8338, 106.6675, 1, 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774252337/brands/t9muel0yqmqfzfu3ndij.jpg'),
( 3,'Phạm Minh Tâm', 'Vườn Củ Quả Nguyễn Oanh',    '86 Nguyễn Oanh, Phường 17, Quận Gò Vấp, TP. Hồ Chí Minh',                10.8395, 106.6765, 1, 'https://live.staticflickr.com/8667/15991803021_6fe9936610_b.jpg'),
( 4,'Võ Thị Lan',    'Hợp Tác Xã Lê Đức Thọ',      '310 Lê Đức Thọ, Phường 16, Quận Gò Vấp, TP. Hồ Chí Minh',                10.8445, 106.6680, 1, 'https://live.staticflickr.com/3062/2981033468_a369a8e204_b.jpg'),
-- Cụm Bình Thạnh (shop5, 6, 11)
( 5,'Huỳnh Văn Phúc','Nông Trại Xanh Bình Quới',   '185 Bình Quới, Phường 27, Quận Bình Thạnh, TP. Hồ Chí Minh',             10.8160, 106.7240, 1, 'https://live.staticflickr.com/2925/13896460838_58d61c19bc_b.jpg'),
( 6,'Đỗ Thị Mai',    'Vườn Đặc Sản Hàng Xanh',     '142 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh',     10.8032, 106.7112, 1, 'https://live.staticflickr.com/5496/10741094784_deba5b1f05_b.jpg'),
-- Cụm Thủ Đức (tiếp)
( 7,'Nguyễn Thị Thu','Vườn Rau Sạch Linh Trung',   '12 Đường số 9, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh',         10.8650, 106.7820, 1, 'https://live.staticflickr.com/8339/8164229551_10fa1c44f3_b.jpg'),
( 8,'Trần Văn Lộc',  'Nông Trại Hiệp Phú',         '45 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh',          10.8475, 106.7765, 1, 'https://live.staticflickr.com/277/19164052889_9ece8fd43f_b.jpg'),
( 9,'Lý Thị Hạnh',   'Vườn Trái Cây Bình Thọ',     '8 Đặng Văn Bi, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh',           10.8465, 106.7660, 1, 'https://live.staticflickr.com/3514/3983821049_72e7cc5450_b.jpg'),
(10,'Bùi Văn Sơn',   'Nông Sản Long Trường',       '120 Nguyễn Duy Trinh, Phường Long Trường, TP. Thủ Đức, TP. Hồ Chí Minh', 10.8180, 106.8050, 1, 'https://live.staticflickr.com/2041/2287826810_2ccfe5aaca_b.jpg'),
(11,'Ngô Thị Yến',   'Vườn Sạch Phan Văn Trị',     '245 Phan Văn Trị, Phường 11, Quận Bình Thạnh, TP. Hồ Chí Minh',          10.8185, 106.6950, 1, 'https://live.staticflickr.com/7198/6821751874_71d07234ce_b.jpg'),
(12,'Lý Văn Nam',    'Vườn Rau Tạm Ngưng',         '30 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh',          10.8490, 106.7740, 0, 'https://live.staticflickr.com/3846/15048580551_ded9979568_b.jpg');

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_name, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, logo_url, shop_latitude, shop_longitude, create_at)
SELECT CONCAT('shop', t.n, '@gmail.com'), @pwd, 2, 'ACTIVE', t.owner, CONCAT('0933', LPAD(t.n, 6, '0')), t.address, t.shop, t.active,
       'Vietcombank', CONCAT('0071', LPAD(t.n, 9, '0')), UPPER(CONCAT('NHA VUON ', t.n)), 4.8,
       'Nhà vườn nông sản sạch TP. Hồ Chí Minh, thu hoạch sáng sớm và giao tươi trong ngày.',
       t.logo_url, t.lat, t.lon, @now
FROM tmp_hv_shop t ORDER BY t.n;

-- Ví Shop: khởi tạo 0đ, sẽ tính & ghi sổ cái thực tế (1M - 10M) ở Mục 10B sau khi tạo đủ đơn & chiến dịch
INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'SHOP', 0, 0, 0, 0, 0, 0, @now, @now
FROM users u WHERE u.role_id = 2;

-- 64 sản phẩm nông sản VN ĐỘC LẬP 100% — KHÔNG trùng sản phẩm & KHÔNG trùng ảnh giữa các shop
DROP TEMPORARY TABLE IF EXISTS tmp_hv_product;
CREATE TEMPORARY TABLE tmp_hv_product (
    shop INT, category INT, name VARCHAR(150), origin VARCHAR(100), price INT, stock INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_product VALUES
-- Shop 1 (Linh Chiểu - Thủ Đức): Củ quả ngọt, nấm đùi gà, đậu hũ & đặc sản bơ/dâu
( 1,2,'Khoai lang mật','Đà Lạt, Lâm Đồng',22000,400),
( 1,1,'Cải ngọt','Thủ Đức, TP.HCM',18000,150),
( 1,2,'Bắp ngọt','Tiền Giang',12000,200),
( 1,4,'Nấm đùi gà','Đà Lạt, Lâm Đồng',34000,90),
( 1,4,'Đậu hũ non organic','TP. Hồ Chí Minh',15000,120),
( 1,3,'Dứa (Thơm)','Tiền Giang',18000,150),
( 1,6,'Bơ sáp Đắk Lắk','Đắk Lắk',45000,110),
-- Shop 2 (Quang Trung - Gò Vấp): Rau củ Đà Lạt, nấm kim châm & hạt sen
( 2,2,'Khoai lang tím','Vĩnh Long',24000,300),
( 2,3,'Bí đỏ hồ lô','Lâm Đồng',16000,250),
( 2,1,'Cải bó xôi','Đà Lạt, Lâm Đồng',22000,120),
( 2,1,'Bông cải xanh','Đà Lạt, Lâm Đồng',38000,110),
( 2,3,'Ớt chuông đỏ','Đà Lạt, Lâm Đồng',40000,90),
( 2,4,'Nấm kim châm tươi','Đà Lạt, Lâm Đồng',26000,110),
( 2,6,'Hạt sen tươi Đồng Tháp','Đồng Tháp',48000,85),
-- Shop 3 (Nguyễn Oanh - Gò Vấp): Rau củ tươi giòn & gia vị xanh
( 3,2,'Củ cải trắng','Lâm Đồng',14000,200),
( 3,2,'Cà rốt Đà Lạt','Đà Lạt, Lâm Đồng',24000,160),
( 3,3,'Dưa leo','Gò Vấp, TP.HCM',17000,180),
( 3,1,'Bắp cải trắng','Đà Lạt, Lâm Đồng',16000,140),
( 3,3,'Chanh không hạt','Long An',18000,130),
( 3,1,'Rau thơm','Gò Vấp, TP.HCM',29000,80),
-- Shop 4 (Lê Đức Thọ - Gò Vấp): Rau xào, cà chua vườn & nấm bào ngư
( 4,1,'Rau muống','Gò Vấp, TP.HCM',12000,160),
( 4,1,'Cải thìa','Gò Vấp, TP.HCM',16000,120),
( 4,1,'Cải bẹ xanh','Gò Vấp, TP.HCM',17000,120),
( 4,3,'Cà chua chín cây','Đà Lạt, Lâm Đồng',20000,150),
( 4,1,'Đậu bắp','Long An',21000,130),
( 4,2,'Bí ngòi xanh','Đà Lạt, Lâm Đồng',25000,120),
( 4,4,'Nấm bào ngư xám','Đồng Nai',32000,100),
-- Shop 5 (Bình Quới - Bình Thạnh): Rau canh đồng quê & củ miền Tây
( 5,2,'Khoai mì','Tây Ninh',11000,500),
( 5,3,'Bí đao','Bình Thạnh, TP.HCM',13000,300),
( 5,1,'Rau ngót','Bình Thạnh, TP.HCM',10000,160),
( 5,1,'Mồng tơi','Bình Thạnh, TP.HCM',10000,180),
( 5,2,'Khoai môn','Tiền Giang',34000,120),
( 5,4,'Nấm rơm tươi','Đồng Nai',30000,100),
-- Shop 6 (Hàng Xanh - Bình Thạnh): Salad sạch & trái cây đặc sản
( 6,1,'Xà lách mỡ','Đà Lạt, Lâm Đồng',18000,130),
( 6,3,'Dưa hấu ruột đỏ','Long An',15000,260),
( 6,3,'Cà chua bi','Đà Lạt, Lâm Đồng',34000,140),
( 6,6,'Sầu riêng Ri6 Tiền Giang','Tiền Giang',85000,75),
( 6,3,'Dưa lưới vàng','Bình Dương',48000,95),
-- Shop 7 (Linh Trung - Thủ Đức): Rau hữu cơ, nấm hương & củ dền
( 7,1,'Rau dền','Thủ Đức, TP.HCM',14000,140),
( 7,6,'Mít Thái siêu sớm','Tiền Giang',28000,140),
( 7,1,'Cải thảo Đà Lạt','Đà Lạt, Lâm Đồng',19000,130),
( 7,4,'Nấm hương tươi','Lâm Đồng',42000,95),
( 7,2,'Củ dền đỏ','Đà Lạt, Lâm Đồng',26000,120),
-- Shop 8 (Hiệp Phú - Thủ Đức): Củ quả hầm canh & đậu organic
( 8,2,'Khoai tây vàng','Đà Lạt, Lâm Đồng',30000,150),
( 8,3,'Khổ qua','Thủ Đức, TP.HCM',20000,140),
( 8,4,'Đậu cô ve xanh','Đà Lạt, Lâm Đồng',23000,110),
( 8,3,'Su su Đà Lạt','Đà Lạt, Lâm Đồng',16000,130),
( 8,4,'Đậu que Nhật (Edamame)','Lâm Đồng',38000,85),
-- Shop 9 (Bình Thọ - Thủ Đức): Trái cây miệt vườn miền Tây
( 9,3,'Xoài cát Hòa Lộc','Tiền Giang',35000,200),
( 9,3,'Ổi nữ hoàng','Tiền Giang',22000,180),
( 9,3,'Bưởi da xanh Bến Tre','Bến Tre',45000,160),
( 9,3,'Cam sành Tiền Giang','Tiền Giang',24000,210),
( 9,6,'Nhãn lồng chín cây','Bến Tre',38000,110),
-- Shop 10 (Long Trường - Thủ Đức): Trái cây nhiệt đới & bắp nếp
(10,3,'Thanh long ruột đỏ','Bình Thuận',23000,190),
(10,3,'Chôm chôm nhãn','Đồng Nai',32000,130),
(10,6,'Măng cụt Lái Thiêu','Bình Dương',65000,80),
(10,3,'Chuối sứ chín cây','Đồng Nai',19000,150),
(10,2,'Bắp nếp dẻo','Thủ Đức, TP.HCM',18000,120),
-- Shop 11 (Phan Văn Trị - Bình Thạnh): Gia vị củ tươi & rau quả sạch
(11,2,'Hành tây Đà Lạt','Đà Lạt, Lâm Đồng',22000,170),
(11,2,'Gừng sẻ tươi','Tây Nguyên',36000,100),
(11,3,'Đu đủ ruột đỏ','Long An',21000,130),
(11,3,'Cà tím dài','Đồng Nai',19000,140),
(11,1,'Rau cần tây','Đà Lạt, Lâm Đồng',27000,110);

INSERT INTO products (shop_id, category_id, product_name, unit, origin, selling_price, stock_quantity, description, status, updated_at, discount_percent)
SELECT u.id, t.category, t.name, 'kg', t.origin, t.price, t.stock,
       CONCAT(t.name, ' tươi ngon xuất xứ ', t.origin, ', thu hoạch sáng sớm và tuyển chọn tại vườn.'), 'ACTIVE', @now, 0
FROM tmp_hv_product t
JOIN users u ON u.email = CONCAT('shop', t.shop, '@gmail.com') COLLATE utf8mb4_unicode_ci;

-- Sản phẩm tồn kho thấp (2 kg) của Shop 1 để demo trường hợp tranh chấp tồn kho
SET @shop1 := (SELECT id FROM users WHERE email = 'shop1@gmail.com' LIMIT 1);
INSERT INTO products (shop_id, category_id, product_name, unit, origin, selling_price, stock_quantity, description, status, updated_at, discount_percent)
VALUES (@shop1, 3, 'Dâu tây Đà Lạt Organic (Cuối ngày)', 'kg', 'Đà Lạt, Lâm Đồng', 45000, 2,
        'Dâu tây organic giải cứu cuối ngày, số lượng giới hạn chỉ còn 2 kg.', 'ACTIVE', @now, 20);

-- Ảnh sản phẩm 100% ĐỒNG NHẤT & KHÔNG TRÙNG LẶP giữa tất cả 64 sản phẩm (không watermark)
INSERT INTO product_images (product_id, image_url, is_primary, display_order, is_approved, is_flagged, created_at)
SELECT p.product_id,
       CASE
           WHEN p.product_name LIKE '%Dâu tây%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773943061/brands/qtspypfmdjcxtsbme7xi.jpg'
           WHEN p.product_name = 'Bắp cải trắng' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592085/products/ih5vkcw53ejlt7sna9cm.jpg'
           WHEN p.product_name = 'Bắp ngọt' THEN 'https://images.unsplash.com/photo-1551754655-cd27e38d2076?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Bắp nếp dẻo' THEN 'https://live.staticflickr.com/8422/7534450500_5763178571_b.jpg'
           WHEN p.product_name = 'Bí đao' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554327/products/orfqidudnwfbb284knju.jpg'
           WHEN p.product_name = 'Bí đỏ hồ lô' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917463/brands/xjz74sedvolg7woxywpo.jpg'
           WHEN p.product_name = 'Bí ngòi xanh' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556487/products/y7bm73scd8m8pmt7zsfp.jpg'
           WHEN p.product_name = 'Bông cải xanh' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554038/products/vmo3yjeczzqr8htk6tvb.jpg'
           WHEN p.product_name LIKE '%Bưởi da xanh%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917344/brands/c2i9gkbkl8vx7iwulwsz.png'
           WHEN p.product_name LIKE '%Cam sành%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773916481/brands/s5ld5232nl4s4fwczawr.jpg'
           WHEN p.product_name LIKE '%Dưa hấu%' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917373/brands/h0mivuwgipa6hssaawfi.jpg'
           WHEN p.product_name = 'Dưa lưới vàng' THEN 'https://live.staticflickr.com/1893/43051936170_afc56c07e3_b.jpg'
           WHEN p.product_name = 'Cà chua chín cây' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554844/products/cyt2mjbkdbqysenwkvab.jpg'
           WHEN p.product_name = 'Cà chua bi' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554262/products/plnfaqu4kypybgjlfraj.jpg'
           WHEN p.product_name = 'Cà rốt Đà Lạt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1794479974/products/ytpx2c1vcc5qs41nf62i.jpg'
           WHEN p.product_name = 'Cà tím dài' THEN 'https://live.staticflickr.com/1133/1331121861_6e8507be48_b.jpg'
           WHEN p.product_name = 'Cải bẹ xanh' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774249130/brands/vleciprlqifxmkwsmlxz.webp'
           WHEN p.product_name = 'Cải bó xôi' THEN 'https://images.unsplash.com/photo-1576045057995-568f588f82fb?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Cải ngọt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553851/products/pi34veeh7lqbulk9axhu.jpg'
           WHEN p.product_name = 'Cải thảo Đà Lạt' THEN 'https://live.staticflickr.com/7577/16062872356_1cce4889de_b.jpg'
           WHEN p.product_name = 'Cải thìa' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554485/products/wutlorqhq4jqxd7yaeud.jpg'
           WHEN p.product_name = 'Chanh không hạt' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592111/products/huqjamwbg4aewbowajf5.jpg'
           WHEN p.product_name = 'Chôm chôm nhãn' THEN 'https://live.staticflickr.com/4371/37154930695_527b25862f_b.jpg'
           WHEN p.product_name = 'Chuối sứ chín cây' THEN 'https://live.staticflickr.com/8092/8462993806_a1861baa20_b.jpg'
           WHEN p.product_name = 'Củ cải trắng' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773943219/brands/dysl261o6o2bapfwurmf.jpg'
           WHEN p.product_name = 'Củ dền đỏ' THEN 'https://live.staticflickr.com/8497/8378584778_4e52674558_b.jpg'
           WHEN p.product_name = 'Dứa (Thơm)' THEN 'https://images.unsplash.com/photo-1550258987-190a2d41a8ba?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Dưa leo' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554280/products/i0jvcgqlvpfdtnuylkj8.jpg'
           WHEN p.product_name = 'Đậu bắp' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796590116/products/gbv5ksxc6lr85dyp3zfx.jpg'
           WHEN p.product_name = 'Đu đủ ruột đỏ' THEN 'https://live.staticflickr.com/8691/28451020785_0331e15181_b.jpg'
           WHEN p.product_name = 'Gừng sẻ tươi' THEN 'https://live.staticflickr.com/3458/3933588244_a17ce69700_b.jpg'
           WHEN p.product_name = 'Hành tây Đà Lạt' THEN 'https://live.staticflickr.com/2160/2253636008_554ef7d02a_b.jpg'
           WHEN p.product_name = 'Khổ qua' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796556195/products/mcl3i1xrznja1hcue8i4.jpg'
           WHEN p.product_name = 'Khoai lang mật' THEN 'https://live.staticflickr.com/4563/38150136024_400c2aea6c_b.jpg'
           WHEN p.product_name = 'Khoai lang tím' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554119/products/edb3rtj6dnfcul2btxjs.jpg'
           WHEN p.product_name = 'Khoai mì' THEN 'https://live.staticflickr.com/3351/4627298692_194f622e18_b.jpg'
           WHEN p.product_name = 'Khoai môn' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796592829/products/mi2ipuf6atvbu51kpx1n.jpg'
           WHEN p.product_name = 'Khoai tây vàng' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554388/products/v9v5ixxxzytgsa2gbpff.jpg'
           WHEN p.product_name = 'Măng cụt Lái Thiêu' THEN 'https://live.staticflickr.com/3846/14850725985_7d3606cdd4_b.jpg'
           WHEN p.product_name = 'Mồng tơi' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553752/products/whd0msfogakxoaoqqu18.jpg'
           WHEN p.product_name = 'Nấm bào ngư xám' THEN 'https://live.staticflickr.com/1154/4725310779_3e71417b63_b.jpg'
           WHEN p.product_name = 'Nấm đùi gà' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554610/products/ri5jje4soqm1tu2id9fz.jpg'
           WHEN p.product_name = 'Nấm hương tươi' THEN 'https://live.staticflickr.com/8821/18428742842_15f9949e99_b.jpg'
           WHEN p.product_name = 'Nấm rơm tươi' THEN 'https://images.unsplash.com/photo-1504544750208-dc0358e63f7f?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Nấm kim châm tươi' THEN 'https://live.staticflickr.com/105/298314651_16b7149529_b.jpg'
           WHEN p.product_name = 'Đậu hũ non organic' THEN 'https://images.unsplash.com/photo-1722635940350-d1b2e5129379?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Đậu cô ve xanh' THEN 'https://images.unsplash.com/photo-1658869348777-623651207982?w=800&auto=format&fit=crop'
           WHEN p.product_name = 'Đậu que Nhật (Edamame)' THEN 'https://live.staticflickr.com/4016/4576771009_f997021884_b.jpg'
           WHEN p.product_name = 'Ớt chuông đỏ' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554654/products/emasrbrftocjqo6twemz.jpg'
           WHEN p.product_name = 'Rau cần tây' THEN 'https://live.staticflickr.com/5028/5620713183_59a63772fe_b.jpg'
           WHEN p.product_name = 'Rau dền' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796555511/products/flqz5zzk8uo6yerzo0ol.jpg'
           WHEN p.product_name = 'Rau muống' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554501/products/bprmx6llpdeyldlbvprf.jpg'
           WHEN p.product_name = 'Rau ngót' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553808/products/mcrqcivgqcbe6ysvmyuw.jpg'
           WHEN p.product_name = 'Rau thơm' THEN 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774250212/brands/mtbfbygr3tmlctmfdg0x.jpg'
           WHEN p.product_name = 'Su su Đà Lạt' THEN 'https://live.staticflickr.com/53/147792519_20b7117f0d_b.jpg'
           WHEN p.product_name = 'Xà lách mỡ' THEN 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554234/products/nz0arqukhtwrjihqadtv.jpg'
           WHEN p.product_name LIKE '%Xoài cát%' THEN 'https://live.staticflickr.com/4061/4477570032_f941b440a3_b.jpg'
           WHEN p.product_name LIKE '%Ổi nữ hoàng%' THEN 'https://live.staticflickr.com/2494/3969765624_0eb87f1efd_b.jpg'
           WHEN p.product_name LIKE '%Thanh long%' THEN 'https://live.staticflickr.com/4782/40753781562_60e3cdcff0_b.jpg'
           WHEN p.product_name LIKE '%Hạt sen%' THEN 'https://live.staticflickr.com/65535/50456511192_406cff8e08.jpg'
           WHEN p.product_name LIKE '%Bơ sáp%' THEN 'https://images.unsplash.com/photo-1523049673857-eb18f1d7b578?w=800&auto=format&fit=crop'
           WHEN p.product_name LIKE '%Sầu riêng%' THEN 'https://live.staticflickr.com/3252/2899018104_60fd9ff997_b.jpg'
           WHEN p.product_name LIKE '%Mít Thái%' THEN 'https://images.unsplash.com/photo-1693838310776-eaca5013b8ec?w=800&auto=format&fit=crop'
           WHEN p.product_name LIKE '%Nhãn lồng%' THEN 'https://live.staticflickr.com/65535/55093028092_14db7b96a8.jpg'
           ELSE 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553851/products/pi34veeh7lqbulk9axhu.jpg'
       END,
       1, 1, 1, 0, @now
FROM products p;

-- ------------------------------------------------------------------------------
-- 3. 9 HUB TẠI TP. HỒ CHÍ MINH & NHÂN SỰ TRỰC HUB / VẬN HÀNH CHIẾN DỊCH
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

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, rating_average, description, create_at) VALUES
('vanhanh1@gmail.com', @pwd, 4, 'LOCKED', 'Nguyễn Minh Tuấn',  '0933300001', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh2@gmail.com', @pwd, 4, 'LOCKED', 'Trần Thị Ngọc Lan', '0933300002', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh3@gmail.com', @pwd, 4, 'LOCKED', 'Lê Hoàng Nam',      '0933300003', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now),
('vanhanh4@gmail.com', @pwd, 4, 'LOCKED', 'Phạm Thu Hà',       '0933300004', 'TP. Hồ Chí Minh', 0, 5.0, 'Nhân sự vận hành chiến dịch (chờ phân công)', @now);

-- ------------------------------------------------------------------------------
-- 4. NGƯỜI MUA (buyer1 gần cụm Thủ Đức, buyer2 gần cụm Gò Vấp; buyer3..10 giữ nguyên)
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_buyer;
CREATE TEMPORARY TABLE tmp_hv_buyer (
    n INT, full_name VARCHAR(100), address VARCHAR(255), lat DOUBLE, lon DOUBLE
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_buyer VALUES
-- buyer1 gần shop1/shop9 (Thủ Đức, ~0.6 km), buyer2 gần shop2/shop3/shop4 (Gò Vấp, ~0.2 - 1.0 km)
( 1,'Ngô Gia Sang',          '88 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh',    10.8515, 106.7645),
( 2,'Nguyễn Thị Minh Châu',  '115 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',         10.8342, 106.6685),
( 3,'Trần Quốc Bảo',         '101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh',      10.7390, 106.7100),
( 4,'Lê Hoàng Yến',          '12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh',    10.8585, 106.7755),
( 5,'Đỗ Minh Khoa',          '55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh',           10.8330, 106.6660),
( 6,'Bùi Thu Trang',         '9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh',       10.8030, 106.6480),
( 7,'Hoàng Gia Huy',         '25 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh',     10.8488, 106.7815),
( 8,'Trịnh Ngọc Ánh',        '20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh',           10.8520, 106.6200),
( 9,'Lý Thanh Tùng',         '45 Tên Lửa, Phường An Lạc A, Quận Bình Tân, TP. Hồ Chí Minh',       10.7500, 106.6140),
(10,'Đặng Mỹ Linh',          '285 Cách Mạng Tháng Tám, Phường 12, Quận 10, TP. Hồ Chí Minh',      10.7790, 106.6750);

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, rating_average, description, create_at)
SELECT CONCAT('buyer', t.n, '@gmail.com'), @pwd, 1, 'ACTIVE', t.full_name, CONCAT('0911', LPAD(t.n, 6, '0')), t.address, 0, 5.0,
       'Khách hàng thân thiết CapNong', @now
FROM tmp_hv_buyer t ORDER BY t.n;

INSERT INTO saved_addresses (user_id, label, recipient_name, phone, address, latitude, longitude, is_default, is_active, created_at, updated_at)
SELECT u.id, 'Nhà', u.full_name, u.phone_number, t.address, t.lat, t.lon, 1, 1, @now, @now
FROM tmp_hv_buyer t
JOIN users u ON u.email = CONCAT('buyer', t.n, '@gmail.com') COLLATE utf8mb4_unicode_ci;

-- Ví Buyer: khởi tạo 0đ, sẽ tính & ghi sổ cái thực tế (1M - 10M) ở Mục 10B sau khi tạo đủ đơn & cọc
INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'BUYER', 0, 0, 0, 0, 0, 0, @now, @now
FROM users u WHERE u.role_id = 1;

-- ------------------------------------------------------------------------------
-- 5. TÀI XẾ XE RA HUB VÀ SHIPPER GIAO TẬN NHÀ (Ví > 5.000.000đ, biến động thực tế)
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
-- Shipper giao tận nhà bám sát cụm Thủ Đức (giaohang1..3) và Gò Vấp - Bình Thạnh (giaohang4)
('giaohang1@gmail.com', 'Bùi Anh Giao (Thủ Đức)',          '0944000011', '59D-110.11', 'VAN',       'B2', 10.8495, 106.7735),
('giaohang2@gmail.com', 'Hồ Nhật Phát (Thủ Đức)',          '0944000012', '59D-120.12', 'VAN',       'B2', 10.8510, 106.7720),
('giaohang3@gmail.com', 'Mai Thanh Nhanh (Hiệp Phú)',      '0944000013', '59D-130.13', 'VAN',       'B2', 10.8468, 106.7745),
('giaohang4@gmail.com', 'Cao Văn Lẹ (Xe máy, Gò Vấp)',     '0944000014', '59-X1 140.14', 'MOTORBIKE','A1', 10.8315, 106.6780);

INSERT INTO users (email, password, role_id, status, full_name, phone_number, address, shop_active, bank_name, bank_account,
                   bank_account_holder, rating_average, description, logo_url, license, license_class, vehicle_number, vehicle_type, create_at)
SELECT t.email, @pwd, 3, 'ACTIVE', t.full_name, t.phone, 'TP. Hồ Chí Minh', 0, 'VietinBank', CONCAT('1019', t.phone),
       'TAI XE CAPNONG', 4.9, 'Tài xế giao nông sản chuyên nghiệp, thùng giữ tươi tiêu chuẩn', @shipper_avatar,
       CONCAT('79', t.phone), t.lclass, t.plate, t.vtype, @now
FROM tmp_hv_ship t;

-- Ví Shipper: khởi tạo 0đ, sẽ tính & ghi sổ cái thực tế (> 5.000.000đ) ở Mục 10B
INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
SELECT u.id, 'ACTIVE', 'SHIPPER', 0, 0, 0, 0, 0, 0, @now, @now
FROM users u JOIN tmp_hv_ship t ON u.email = t.email COLLATE utf8mb4_unicode_ci;

INSERT INTO shipper_locations (order_id, shipper_id, latitude, longitude, updated_at, delivery_phase, online, last_seen_at)
SELECT NULL, u.id, t.lat, t.lon, @now, NULL, 1, @now
FROM users u JOIN tmp_hv_ship t ON u.email = t.email COLLATE utf8mb4_unicode_ci;

-- ------------------------------------------------------------------------------
-- 6. CHIẾN DỊCH GIẢI CỨU (6 CHIẾN DỊCH PHỦ ĐẦY ĐỦ VÒNG ĐỜI THEO NGÀY HÔM NAY)
-- ------------------------------------------------------------------------------
SET @site_name := 'Điểm tập kết Hóc Môn - HTX Nông Sản Xuân Thới';
SET @site_addr := 'Đường Nguyễn Ảnh Thủ, Xã Tân Xuân, Huyện Hóc Môn, TP. Hồ Chí Minh';
SET @site_lat  := 10.8890;
SET @site_lon  := 106.5940;

SET @site2_name := 'Điểm tập kết Thủ Đức - Chợ Đầu Mối Nông Sản Thủ Đức';
SET @site2_addr := '20 Võ Văn Ngân, Phường Linh Chiểu, TP. Thủ Đức, TP. Hồ Chí Minh';
SET @site2_lat  := 10.8506;
SET @site2_lon  := 106.7719;

-- Chữ ký điện tử hợp đồng mẫu
SET @seed_admin_sig := 'data:image/png;base64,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';
SET @seed_shop_sig  := 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAPAAAABQCAYAAAAnSfh8AAAAAXNSR0IArs4c6QAAAARnQU1BAACxjwv8YQUAAAAJcEhZcwAADsMAAA7DAcdvqGQAAAbGSURBVHhe7Z29yxxVFIfzZ9hZ2gkWYiNW6VKpTWwCIoIiKCiINrExhSgWwUItFCGFIihioTapTCEGC0mhWAREi4AgioXarPwWzubkOrs7H/fr7DwPHPJmZ9/NzOz93fN17+TMBgDCciZ9AQDigIABAoOAAQKDgAECg4ABAoOAAQKDgAECg4ABAoOAAQKDgAECg4ABAoOAAQKDgAECg4ABAoOAAQKDgAECE1LA1769sbn83iebn3+9lR4CWBWhBHzrt9835y68vLnrvkd39sHHX6VvA1gNYQQsb3v/uad3wvU/yyMDrJEQAv77n383Z8+/sBXrPQ9d2ApWr5k31jGANRJCwJcuX9kK9e4Hzm+uf//j7vUbP9zceeGr176743cA1kD3AvYifffK5+nhzePPv7Y99twrb6WHAE6e7gVsofMjT15MD2359Muvd95ZYXVLlKdrkvni6jdUyKEKXQtYFWbzvvLEQ0i0yov1HgmnBToHRQB2rmYvXnqn+aQCp023AlbL6N6zT2yFcPGN99PDd2DiaRFG//HnX7soQfbgw89uzf7+2DOvImIoRrcClmglAIlYIjmEhdF6b028eBXC6zwMHz2oCAdQgi4FLO8rQWjwf/jZ1fTw/9D7TSz7Qu0SKC838Q79u6+//VGT85qLKvzK4VXRV6vup5u/pG+BzuhSwOZ9p/R3bWHHUKW6BNbakh1qYZnIp1xLTTSxKPWwCTM11Rf0fVCU65PuBOy975SilOXB+6rVOZFgbYAfmzB8G2zK9ZRG4b+KbKlgNdH4HN6bWna+Dw/t6U7Ac7yv8O2kkqggZcU1FajGYEKRMHooaOle2TXINOnptfTcJHLl8n7ZqkzRR/peaENXAp7rfYVCPBtgJfNNE6NCS53vGPx1HfPYJZHobOGLTCL2hbdDKOrwG0n0u4dSB6hDVwK2vFKeag6l82AVdmwAT90FNTeyyIUmON/uUspxrLo/hIqK1neXqVAH7ehGwD40nStAy4PlZXKj87PccE6erYquDfqp0cVSFJHYvVUkMKayfwhFFEof7Hp0v+dMBrCcbgQs0doAGxuapthnlOgH+w0VcyuyFr4qFK2FQmQL3+U5cxah7H7LNLnRdqpPNwK28PfYqqtD+IrvXJENoc8yEehJIHPxIXjJPN3wi0kksJz3xNA1WUitP2tcF9ymCwErpLSBtnQWt8G0NEz0mOfUJLO0+mp5aIkw3+MXkSjcLRni+octaKKjuFWPLgScc1Dn3l7ovWaO3NVPVnNThWP4jRVPvfTm4klnDL5Ili4rhXI0F7APe3OEXwpxzVvmwAbl2J7vMXyxbkm6METaJlLLqyby8rbyTJYzCoJhmgvYBlyu9or3mEs9nC+s5ZhcDP+5ubxjKp5W7R1dj69QL6kZwHGaCtgvcMgVcmkAzV0M4pmynXEqOVpmHp2r7/G29ny6PoXurSeTNdBUwH7LYC5PJMwTLRHelO2MczAvPGVF1xBpAWnJpJUbn4vXDufXQjMBey+UO8yyCuzcsNzn5VNXXI0lRy6ctnB6fLyuF7F+zjlRQ0MBW49yycKNfVgerM+e4z1rbQFccg98j1ceOGeOnhvf0tIiljnfCQzTTMCWs5UKreY+J8u3eWqIwu7D2OWZ8mB+G6AEMVX8LdCEo4kqR6sQbtNEwFrOV1okc56T5cPaKb+3BF81P/boHb3X79WNFpLqu8b75qWJgK11lKu3OoR5UnnisczZKpgD/3SPIRHrXHx/V5ajeg3xqS7gJXt+p+DbSWOKO94TtmjD+GKPvKyErNwxFa4mvaXLTeF0qC7gmvtix7aTJHZrxZSMCo7hPXFqCu1LTngQk6oCruV9DXlS/VsKiQ/liq1C5yHkXeV5NfnIdG417hXEpLqAFSrW8L5CorVq9L6c0VedW4TOAEuoKuAWHFrtpaqoCZz2BkTk5AXsw3afC6uVZeLt5WmRAFM5eQELvxJIIbyv+Kp4VeJJFQA1WIWARdqOkWkVE+KFyKxGwEJFKlV25YGp7JZFK67UW99n2j6qyIjvYRmrEvDaUJEuFY437QKTiPaZtbKGzD/kfYnVWrJ6qiDggoz1QvtMgzsVjjf/36NEMZ2zv4bcW0nXxskLOIIXqm067/RavKX3wJvuV3oPvZXanALDdCNgffHpYJGtwQulpmtO74M3ee5UON7Y8bMeuhGwLXusZXghOAW6EbAeBo4XAphGNwIGgOkgYIDAIGCAwCBggMAgYIDAIGCAwCBggMAgYIDAIGCAwCBggMAgYIDAIGCAwCBggMAgYIDAIGCAwCBggMAgYIDAIGCAwPwHwz70uxGrvLcAAAAASUVORK5CYII=';

-- 6.1 CD-HCM-01: THRESHOLD_MET (Chốt đơn -3 ngày, mở điểm tập kết HÔM NAY trong 4 ngày, 2.890 kg / 21 đơn, 4 ảnh lô hàng riêng biệt)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('CD-HCM-01', 'Giải cứu Khoai lang mật Hóc Môn', 'Khoai lang mật',
 '<p>Khoai lang mật bước vào chính vụ thu hoạch với năng suất cao, củ thon dài, ruột vàng óng và rất giàu mật tự nhiên. Hơn 4 tấn khoai đạt chuẩn tại các nhà vườn đối tác đang cần được tiêu thụ kịp thời.</p><ul><li><strong>Thu hoạch trực tiếp trong ngày:</strong> Rũ sạch đất, tuyển chọn kỹ trước khi đóng thùng.</li><li><strong>Độ ngọt dẻo tự nhiên:</strong> Nướng hoặc hấp đều tươm mật, bảo quản tốt 5–6 ngày.</li></ul><figure class="image"><img src="https://images.pexels.com/photos/9798970/pexels-photo-9798970.jpeg?auto=compress&cs=tinysrgb&w=1200" alt="Khoai lang mật tươi thu hoạch tại vườn"><figcaption>Khoai lang mật ruột vàng thu hoạch trực tiếp từ cụm nhà vườn đối tác CapNong</figcaption></figure>',
 2, 'Vụ Đông 2026', 'https://images.pexels.com/photos/9798970/pexels-photo-9798970.jpeg?auto=compress&cs=tinysrgb&w=1200', 4500, 2000, 15000, 0.3000,
 @now - INTERVAL 10 DAY, @now - INTERVAL 6 DAY, @now - INTERVAL 3 DAY, @today, @today + INTERVAL 3 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 3 DAY,
 @site_name, @site_addr, @site_lat, @site_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 11 DAY, @now);

SET @camp := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp;

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp, s.id, v.kg, @today - INTERVAL 1 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 5 DAY,
       @seed_admin_sig, @now - INTERVAL 5 DAY, @seed_shop_sig, @now - INTERVAL 5 DAY, 'Khoai lang mật',
       v.img_url,
       15000, 15000, 1, 'DAYS_5_6', v.kg, @now - INTERVAL 6 DAY, @now
FROM users s
JOIN (
    SELECT 'shop1@gmail.com' AS email, 1000 AS kg, 'https://images.pexels.com/photos/7456548/pexels-photo-7456548.jpeg?auto=compress&cs=tinysrgb&w=1200' AS img_url
    UNION ALL SELECT 'shop2@gmail.com', 800,  'https://images.pexels.com/photos/13059602/pexels-photo-13059602.jpeg?auto=compress&cs=tinysrgb&w=1200'
    UNION ALL SELECT 'shop5@gmail.com', 600,  'https://live.staticflickr.com/4582/24993837278_007388b6a1_b.jpg'
    UNION ALL SELECT 'shop3@gmail.com', 490,  'https://live.staticflickr.com/5263/5639921029_f20851d9bf_b.jpg'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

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
(14, 4,'DELIVERY','12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Trung', 10.8585,106.7755,240),
(15, 7,'DELIVERY','88 Phạm Văn Đồng, Phường Linh Đông, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Đông', 10.8440,106.7600,150),
(16, 5,'DELIVERY','1 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Bình Thọ', 10.8510,106.7680,110),
(17, 3,'DELIVERY','101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Phú', 10.7390,106.7100,250),
(18, 6,'DELIVERY','30 Nguyễn Hữu Thọ, Phường Tân Hưng, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Hưng', 10.7350,106.7040,250),
(19, 9,'DELIVERY','8 Huỳnh Tấn Phát, Phường Phú Thuận, Quận 7, TP. Hồ Chí Minh', 'Phường Phú Thuận', 10.7420,106.7280,150),
(20, 1,'DELIVERY','25 Cách Mạng Tháng Tám, Phường Phước Hiệp, TP. Bà Rịa, Tỉnh Bà Rịa - Vũng Tàu', 'Phường Phước Hiệp', 10.4960,107.1680, 60),
(21, 5,'PICKUP',  NULL, NULL, NULL, NULL, 30);

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('CD01-PO-', LPAD(t.n, 2, '0')), @camp, b.id,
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
FROM pre_orders p WHERE p.campaign_id = @camp;

UPDATE campaigns c
   SET c.booked_volume_kg = (SELECT COALESCE(SUM(p.total_kg), 0) FROM pre_orders p WHERE p.campaign_id = c.campaign_id)
 WHERE c.campaign_id = @camp;

-- 6.2 CD-HCM-02: THRESHOLD_MET (Chốt đơn -3 ngày, mở điểm tập kết Thủ Đức HÔM NAY trong 4 ngày, 1.260 kg xoài cát, 4 ảnh lô hàng riêng biệt)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url, target_volume_kg, min_threshold_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, booked_volume_kg, created_by, created_at, updated_at)
VALUES
('CD-HCM-02', 'Giải cứu Xoài cát Hòa Lộc Thủ Đức', 'Xoài cát Hòa Lộc',
 '<p>Xoài cát chín rộ đồng loạt tại cụm nhà vườn Thủ Đức. Xoài vỏ mỏng, thịt dày vàng ươm, thơm ngọt đậm đà và hoàn toàn chín cây tự nhiên.</p><figure class="image"><img src="https://images.unsplash.com/photo-1553279768-865429fa0078?w=1200&q=85&auto=format&fit=crop" alt="Xoài cát chín vàng"><figcaption>Xoài cát chín cây mọng ngọt tuyển chọn từ cụm nhà vườn Thủ Đức</figcaption></figure>',
 3, 'Vụ Đông 2026', 'https://images.unsplash.com/photo-1553279768-865429fa0078?w=1200&q=85&auto=format&fit=crop',
 2000, 1000, 22000, 0.3000,
 @now - INTERVAL 10 DAY, @now - INTERVAL 6 DAY, @now - INTERVAL 3 DAY, @today, @today + INTERVAL 3 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 3 DAY,
 @site2_name, @site2_addr, @site2_lat, @site2_lon, 1, 'THRESHOLD_MET', 0, @admin, @now - INTERVAL 11 DAY, @now);

SET @camp2 := LAST_INSERT_ID();
UPDATE campaigns SET evaluated_at = cutoff_at, call_posted_at = publish_at, published_at = publish_at WHERE campaign_id = @camp2;

INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp2, s.id, v.kg, @today - INTERVAL 1 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 5 DAY,
       @seed_admin_sig, @now - INTERVAL 5 DAY, @seed_shop_sig, @now - INTERVAL 5 DAY, 'Xoài cát Hòa Lộc',
       v.img_url,
       22000, 22000, 1, v.tier, v.kg, @now - INTERVAL 6 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 450 AS kg, 'DAYS_2_3' AS tier, 'https://live.staticflickr.com/5328/9022584661_4508fac536_b.jpg' AS img_url
    UNION ALL SELECT 'shop8@gmail.com', 380, 'DAYS_3_4', 'https://live.staticflickr.com/3640/3370661487_9dc6bed65d_b.jpg'
    UNION ALL SELECT 'shop9@gmail.com', 230, 'DAYS_5_6', 'https://live.staticflickr.com/161/408528028_b0722f91cf_b.jpg'
    UNION ALL SELECT 'shop10@gmail.com', 200, 'DAYS_5_6', 'https://live.staticflickr.com/126/421313383_8c1594d151_b.jpg'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

DROP TEMPORARY TABLE IF EXISTS tmp_hv_po2;
CREATE TEMPORARY TABLE tmp_hv_po2 (
    n INT, buyer INT, method VARCHAR(10), address VARCHAR(300), ward VARCHAR(150), lat DOUBLE, lon DOUBLE, kg INT, shop_email VARCHAR(100)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_po2 VALUES
( 1, 4,'DELIVERY','12 Đường số 7, Phường Linh Trung, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Linh Trung', 10.8585,106.7755,180,'shop7@gmail.com'),
( 2, 7,'DELIVERY','25 Lê Văn Việt, Phường Hiệp Phú, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Hiệp Phú', 10.8488,106.7815,150,'shop7@gmail.com'),
( 3, 5,'DELIVERY','1 Võ Văn Ngân, Phường Bình Thọ, TP. Thủ Đức, TP. Hồ Chí Minh', 'Phường Bình Thọ', 10.8510,106.7680,120,'shop7@gmail.com'),
( 4, 2,'DELIVERY','208 Xô Viết Nghệ Tĩnh, Phường 21, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 21', 10.8040,106.7110,140,'shop8@gmail.com'),
( 5, 1,'DELIVERY','55 Quang Trung, Phường 10, Quận Gò Vấp, TP. Hồ Chí Minh', 'Phường 10', 10.8330,106.6660,120,'shop9@gmail.com'),
( 6, 3,'DELIVERY','101 Nguyễn Thị Thập, Phường Tân Phú, Quận 7, TP. Hồ Chí Minh', 'Phường Tân Phú', 10.7390,106.7100,150,'shop8@gmail.com'),
( 7, 6,'DELIVERY','9 Hoàng Hoa Thám, Phường 13, Quận Tân Bình, TP. Hồ Chí Minh', 'Phường 13', 10.8030,106.6480,110,'shop9@gmail.com'),
( 8, 8,'DELIVERY','20 Tô Ký, Phường Trung Mỹ Tây, Quận 12, TP. Hồ Chí Minh', 'Phường Trung Mỹ Tây', 10.8520,106.6200,100,'shop10@gmail.com'),
( 9,10,'DELIVERY','100 Điện Biên Phủ, Phường 25, Quận Bình Thạnh, TP. Hồ Chí Minh', 'Phường 25', 10.8000,106.7150, 90,'shop8@gmail.com'),
(10, 9,'PICKUP',  NULL, NULL, NULL, NULL, 40,'shop10@gmail.com'),
(11, 1,'DELIVERY','88 Hùng Vương, Phường 7, TP. Mỹ Tho, Tỉnh Tiền Giang', 'Phường 7', 10.3600,106.3600, 60,'shop10@gmail.com');

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount, deposit_amount, remaining_amount,
  recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('CD02-PO-', LPAD(t.n, 2, '0')), @camp2, b.id, reg.registration_id,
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
FROM pre_orders p WHERE p.campaign_id = @camp2;

UPDATE campaigns c
   SET c.booked_volume_kg = (SELECT COALESCE(SUM(p.total_kg), 0) FROM pre_orders p WHERE p.campaign_id = c.campaign_id)
 WHERE c.campaign_id = @camp2;

-- 6.3 CD-HCM-03: ACTIVE (Đang mở bán đặt trước & cọc hôm nay + hiển thị Banner trang chủ, 3 ảnh lô hàng riêng biệt)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  banner_badge, banner_cta_text, banner_headline, banner_subline, banner_theme, banner_on_home,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at)
VALUES
('CD-HCM-03', 'Giải cứu Cam sành Tiền Giang - Thủ Đức', 'Cam sành',
 '<p>Hơn 2,5 tấn cam sành chín mọng tép vàng đang vào độ ngọt ngon nhất vụ Thu Đông cần chung tay tiêu thụ kịp thời để bà con kịp xoay vòng vốn.</p><figure class="image"><img src="https://live.staticflickr.com/8857/28246112352_67e39f050e_b.jpg" alt="Cam sành chín mọng"><figcaption>Cam sành vỏ mỏng, mọng nước, ngọt thanh giàu vitamin C</figcaption></figure><ul><li><strong>Đặt cọc linh hoạt chỉ 30%:</strong> Hỗ trợ ví CapNong hoặc PayOS VietQR.</li><li><strong>Miễn phí vận chuyển</strong> cho đơn từ 50 kg trở lên.</li></ul>',
 3, 'Vụ Thu Đông 2026', 'https://live.staticflickr.com/8857/28246112352_67e39f050e_b.jpg',
 2500, 800, 0, 14000, 0.3000,
 @now - INTERVAL 2 DAY, @now + INTERVAL 3 DAY, @now + INTERVAL 5 DAY, @today + INTERVAL 8 DAY, @today + INTERVAL 11 DAY, @today + INTERVAL 12 DAY, @today + INTERVAL 11 DAY,
 @site2_name, @site2_addr, @site2_lat, @site2_lon,
 'CHỈ CỌC 30%', 'ĐẶT TRƯỚC NGAY', 'Giải cứu Cam sành Tiền Giang - Mọng nước giá tại vườn',
 'Đang mở bán cho khách đặt trước theo thùng 5 / 10 / 20 / 50 kg.', 'EMERALD', 1,
 1, 'ACTIVE', @admin, @now - INTERVAL 3 DAY, @now, @now - INTERVAL 2 DAY, @now - INTERVAL 2 DAY);

SET @camp3 := LAST_INSERT_ID();
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  created_at, updated_at)
SELECT @camp3, s.id, v.kg, @today + INTERVAL 7 DAY, 'Cam sành cắt vườn trong ngày, bao ngọt mọng nước', 'APPROVED', NULL, @now - INTERVAL 2 DAY,
       @seed_admin_sig, @now - INTERVAL 2 DAY, @seed_shop_sig, @now - INTERVAL 2 DAY, 'Cam sành',
       v.img_url,
       14000, 14000, 1, 'DAYS_5_6', v.kg, @now - INTERVAL 2 DAY, @now
FROM users s
JOIN (
    SELECT 'shop7@gmail.com' AS email, 1000 AS kg, 'https://live.staticflickr.com/65535/55691651292_b665d3f891_b.jpg' AS img_url
    UNION ALL SELECT 'shop8@gmail.com', 800, 'https://live.staticflickr.com/7715/16538157884_285bef0e4b_b.jpg'
    UNION ALL SELECT 'shop9@gmail.com', 700, 'https://live.staticflickr.com/4642/39516851912_540407c99e_b.jpg'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

-- 6.4 CD-HCM-04: FULFILLING (Đã giao hết >48h, Admin có thể bấm Hoàn tất & chi trả ngay hôm nay, 2 ảnh lô hàng riêng biệt)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at, evaluated_at, shipper_called_at)
VALUES
('CD-HCM-04', 'Giải cứu Bưởi da xanh Bến Tre', 'Bưởi da xanh',
 '<p>Toàn bộ 400 kg bưởi da xanh đã được giao thành công tới tay người mua quá 48 giờ, không có khiếu nại chờ xử lý. Admin có thể bấm Hoàn tất &amp; chi trả ngay.</p>',
 3, 'Vụ Thu Đông 2026', 'https://live.staticflickr.com/36/111983146_250495501a_b.jpg',
 500, 300, 400, 20000, 0.3000,
 @now - INTERVAL 14 DAY, @now - INTERVAL 10 DAY, @now - INTERVAL 8 DAY, @today - INTERVAL 5 DAY, @today - INTERVAL 3 DAY, @today, @today - INTERVAL 3 DAY,
 @site_name, @site_addr, @site_lat, @site_lon,
 1, 'FULFILLING', @admin, @now - INTERVAL 15 DAY, @now, @now - INTERVAL 14 DAY, @now - INTERVAL 14 DAY, @now - INTERVAL 8 DAY, @now - INTERVAL 5 DAY);

SET @camp4 := LAST_INSERT_ID();
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, review_note, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp4, s.id, v.kg, @today - INTERVAL 6 DAY, NULL, 'APPROVED', NULL, @now - INTERVAL 7 DAY,
       @seed_admin_sig, @now - INTERVAL 7 DAY, @seed_shop_sig, @now - INTERVAL 9 DAY, 'Bưởi da xanh',
       v.img_url,
       20000, 20000, 1, v.tier, v.kg, v.kg, 0, v.kg, 1, 'Đạt chuẩn, đủ kg', @now - INTERVAL 4 DAY, NULL, NULL, @now - INTERVAL 9 DAY, @now
FROM users s
JOIN (
    SELECT 'shop4@gmail.com' AS email, 250 AS kg, 'DAYS_5_6' AS tier, 'https://live.staticflickr.com/4515/38400962782_b5e9694423_b.jpg' AS img_url
    UNION ALL SELECT 'shop6@gmail.com', 150, 'DAYS_3_4', 'https://live.staticflickr.com/8514/8472634420_a75fe22ea7_b.jpg'
) v ON s.email = v.email COLLATE utf8mb4_unicode_ci;

SET @hub_gv := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Gò Vấp' LIMIT 1);
SET @hub_tb := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Tân Bình' LIMIT 1);
SET @hub_td := (SELECT hub_id FROM delivery_hubs WHERE name = 'Hub Thủ Đức' LIMIT 1);
SET @giaohang1 := (SELECT id FROM users WHERE email = 'giaohang1@gmail.com' LIMIT 1);
SET @giaohang2 := (SELECT id FROM users WHERE email = 'giaohang2@gmail.com' LIMIT 1);
SET @giaohang3 := (SELECT id FROM users WHERE email = 'giaohang3@gmail.com' LIMIT 1);
SET @tx1 := (SELECT id FROM users WHERE email = 'taixe1@gmail.com' LIMIT 1);

INSERT INTO pre_orders
 (code, campaign_id, buyer_id, source_registration_id, crate_size, crate_quantity, crate_weights, total_kg, unit_price, total_amount,
  deposit_amount, remaining_amount, recipient_name, recipient_phone, shipping_address, shipping_latitude, shipping_longitude, fulfillment_method,
  delivery_ward, shipping_distance_km, shipping_base_fee, shipping_fee, shipping_discount_amount, retry_count,
  hub_id, shipper_id, hub_received_at, picked_up_at, delivered_at, status, deposit_paid_at, created_at, updated_at)
SELECT CONCAT('CD04-PO-0', t.n), @camp4, b.id, reg.registration_id, 'KG_50', 2, '50,50', 100, 20000, 2000000,
       600000, 1400000, b.full_name, b.phone_number, t.addr, t.lat, t.lon, 'DELIVERY',
       t.ward, 8.5, 20000, 0, 0, 0,
       IF(t.n <= 2, @hub_gv, @hub_tb), @giaohang1, @now - INTERVAL 4 DAY, @now - INTERVAL 3 DAY - INTERVAL 2 HOUR, @now - INTERVAL 3 DAY,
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

-- 6.5 CD-HCM-05: DRAFT đang đăng lời kêu gọi nhà vườn (Shop test nộp đăng ký lô, Admin test duyệt lô & mở bán)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, call_posted_at)
VALUES
('CD-HCM-05', 'Kêu gọi nhà vườn giải cứu Thanh long ruột đỏ', 'Thanh long ruột đỏ',
 '<p>CapNong đang kêu gọi các nhà vườn đối tác khu vực TP.HCM đăng ký góp lô Thanh long ruột đỏ chín cây. Hạn nộp đăng ký còn 2 ngày.</p><figure class="image"><img src="https://live.staticflickr.com/4773/26925914398_cc6f03eb4c_b.jpg" alt="Thanh long ruột đỏ"><figcaption>Thanh long ruột đỏ tươi ngon cần kêu gọi góp lô từ các nhà vườn</figcaption></figure>',
 3, 'Vụ Đông 2026', 'https://live.staticflickr.com/4773/26925914398_cc6f03eb4c_b.jpg',
 1500, 600, 0, 16000, 0.3000,
 @now + INTERVAL 3 DAY, @now + INTERVAL 2 DAY, @now + INTERVAL 7 DAY, @today + INTERVAL 10 DAY, @today + INTERVAL 13 DAY, @today + INTERVAL 14 DAY, @today + INTERVAL 13 DAY,
 @site_name, @site_addr, @site_lat, @site_lon,
 1, 'DRAFT', @admin, @now - INTERVAL 1 DAY, @now, @now - INTERVAL 1 DAY);

SET @camp5 := LAST_INSERT_ID();
-- Có sẵn 1 lô PENDING của shop5 (Bình Quới) để Admin test duyệt lô, ảnh riêng biệt so với ảnh cover
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status,
  shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, price_committed, shelf_life_tier, created_at, updated_at)
SELECT @camp5, id, 450, @today + INTERVAL 9 DAY, 'Thanh long ruột đỏ ngọt, loại 1, thu hoạch sáng sớm', 'PENDING',
       @seed_shop_sig, @now - INTERVAL 4 HOUR, 'Thanh long ruột đỏ',
       'https://live.staticflickr.com/4681/39411588672_6f63046bd3_b.jpg',
       16000, 1, 'DAYS_5_6', @now - INTERVAL 4 HOUR, @now - INTERVAL 4 HOUR
FROM users WHERE email = 'shop5@gmail.com' LIMIT 1;

-- 6.6 CD-HCM-06: COMPLETED (Lịch sử chiến dịch đã hoàn tất & chi trả xong 70% cho nhà vườn, 30% phí dịch vụ sàn)
INSERT INTO campaigns
 (code, title, product_name, description, category_id, season, cover_image_url,
  target_volume_kg, min_threshold_kg, booked_volume_kg, rescue_price_per_kg, deposit_percent,
  publish_at, farm_cutoff_at, cutoff_at, start_date, end_date, finish_date, delivery_date,
  collection_site_name, collection_site_address, collection_site_latitude, collection_site_longitude,
  pickup_enabled, status, created_by, created_at, updated_at, published_at, call_posted_at, evaluated_at, shipper_called_at, completed_at)
VALUES
('CD-HCM-06', 'Giải cứu Dưa hấu ruột đỏ Long An', 'Dưa hấu ruột đỏ',
 '<p>Chiến dịch đã hoàn tất giải cứu thành công 600 kg dưa hấu ruột đỏ và chi trả đầy đủ doanh thu về ví nhà vườn.</p>',
 3, 'Vụ Thu Đông 2026', 'https://live.staticflickr.com/65535/48349252272_89598d3b19_b.jpg',
 600, 400, 600, 12000, 0.3000,
 @now - INTERVAL 22 DAY, @now - INTERVAL 18 DAY, @now - INTERVAL 16 DAY, @today - INTERVAL 13 DAY, @today - INTERVAL 10 DAY, @today - INTERVAL 9 DAY, @today - INTERVAL 10 DAY,
 @site_name, @site_addr, @site_lat, @site_lon,
 1, 'COMPLETED', @admin, @now - INTERVAL 23 DAY, @now - INTERVAL 9 DAY, @now - INTERVAL 22 DAY, @now - INTERVAL 22 DAY, @now - INTERVAL 16 DAY, @now - INTERVAL 13 DAY, @now - INTERVAL 9 DAY);

SET @camp6 := LAST_INSERT_ID();
INSERT INTO campaign_farm_registrations
 (campaign_id, shop_id, surplus_volume_kg, harvest_date, note, status, reviewed_at,
  admin_signature, admin_signed_at, shop_signature, shop_signed_at, product_name, product_image_urls,
  proposed_price_per_kg, agreed_price_per_kg, price_committed, shelf_life_tier, allocated_volume_kg,
  received_weight_kg, rejected_weight_kg, accepted_weight_kg, quality_passed, intake_note, intake_at,
  payout_amount, paid_out_at, created_at, updated_at)
SELECT @camp6, id, 600, @today - INTERVAL 14 DAY, 'Dưa hấu đỏ vỏ mỏng ngọt thanh', 'APPROVED', @now - INTERVAL 18 DAY,
       @seed_admin_sig, @now - INTERVAL 18 DAY, @seed_shop_sig, @now - INTERVAL 19 DAY, 'Dưa hấu ruột đỏ',
       'https://live.staticflickr.com/65535/55607277443_eba71370c5_b.jpg',
       12000, 12000, 1, 'DAYS_5_6', 600, 600, 0, 600, 1, 'Đạt chuẩn 100%', @now - INTERVAL 13 DAY,
       5040000, @now - INTERVAL 9 DAY, @now - INTERVAL 19 DAY, @now - INTERVAL 9 DAY
FROM users WHERE email = 'shop6@gmail.com' LIMIT 1;

-- 6.7 Đề xuất chiến dịch từ Shop (đã xóa hẳn DX-HCM-01 Cà rốt tươi Hóc Môn của shop1; giữ DX-HCM-02 DRAFT để test lời mời)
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
SET @shop12 := (SELECT id FROM users WHERE email = 'shop12@gmail.com' LIMIT 1);

-- Đề xuất DRAFT (shop7 mời shop8 -> để shop8 đăng nhập thấy lời mời PENDING và test đồng ý)
INSERT INTO campaign_proposals
 (code, initiator_shop_id, category_id, product_name, story, photo_urls, desired_price_per_kg, market_price_per_kg,
  shelf_life_tier, harvest_from, harvest_to, proposed_open_date, proposed_close_date,
  site_name, site_address, site_latitude, site_longitude, status, created_at, updated_at)
VALUES
('DX-HCM-02', @shop7, 1, 'Cải thảo hữu cơ Thủ Đức',
 'Cải thảo thu hoạch rộ tại cụm nhà vườn Thủ Đức, mời các vườn lân cận cùng góp lô giải cứu cuối tuần.',
 'https://live.staticflickr.com/7577/16062872356_1cce4889de_b.jpg',
 12000, 19000, 'DAYS_2_3', @today + INTERVAL 3 DAY, @today + INTERVAL 4 DAY, @today + INTERVAL 1 DAY, @today + INTERVAL 3 DAY,
 @site2_name, @site2_addr, @site2_lat, @site2_lon, 'DRAFT', @now - INTERVAL 2 HOUR, @now - INTERVAL 2 HOUR);
SET @prop2 := LAST_INSERT_ID();

INSERT INTO campaign_proposal_members
 (proposal_id, shop_id, role, status, estimated_kg, distance_km, message, invited_at, responded_at, expires_at)
VALUES
(@prop2, @shop7, 'INITIATOR', 'ACCEPTED', 180, 0.0, 'Vườn Linh Trung góp 180 kg cải thảo', @now - INTERVAL 2 HOUR, @now - INTERVAL 2 HOUR, @now + INTERVAL 70 HOUR),
(@prop2, @shop8, 'INVITED',   'PENDING',  150, 2.0, 'Mời Nông Trại Hiệp Phú cùng góp lô cải thảo', @now - INTERVAL 2 HOUR, NULL, @now + INTERVAL 70 HOUR);

-- Ví sàn Platform: khởi tạo 0đ, sẽ tính đúng vốn ban đầu + toàn bộ dòng tiền ra/vào ở Mục 10B
INSERT INTO wallets (user_id, status, type, total_balance, frozen_balance, total_revenue_all_time, total_withdrawn, commission_wallet, cod_reserved, create_at, update_at)
VALUES (@admin, 'ACTIVE', 'PLATFORM', 0, 0, 0, 0, 0, 0, @now, @now);

-- ------------------------------------------------------------------------------
-- 7. 16 COMBO MÓN VIỆT (100% type TIẾNG VIỆT khớp ComboBuilder.tsx & đúng sản phẩm từng Shop)
-- ------------------------------------------------------------------------------
INSERT INTO build_combos (shop_id, combo_name, price, description, type, meal_type, region, total_quantity, sold_quantity, image_url, status, cooking_suggestion) VALUES
(@shop1, 'Canh Cải Ngọt Nấu Nấm Đùi Gà', 55000, 'Cải ngọt xanh mướt nấu cùng nấm đùi gà thanh ngọt, phù hợp bữa sáng thanh đạm.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 2, 'https://images.unsplash.com/photo-1547592166-23ac45744acd?w=800&auto=format&fit=crop', 'ACTIVE', 'Nấu canh cải ngọt với nấm đùi gà, ăn kèm khoai lang mật luộc.'),
(@shop3, 'Súp Rau Củ Cà Rốt Thanh Mát', 42000, 'Củ cải trắng, cà rốt Đà Lạt ngọt thanh cùng dưa leo tươi cho bữa sáng nhẹ bụng.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 1, 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773916721/brands/uj1eoinkwvthfjvtpvpq.jpg', 'ACTIVE', 'Nấu súp củ cải trắng cà rốt và làm gỏi dưa leo.'),
(@shop5, 'Canh Rau Ngót Mồng Tơi Thanh Đạm', 44000, 'Rau ngót, mồng tơi vườn Bình Quới nấu canh thanh mát cho bữa sáng nhẹ nhàng.', 'Món Canh / Súp', 'BREAKFAST', 'MIEN_NAM', 40, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796553808/products/mcrqcivgqcbe6ysvmyuw.jpg', 'ACTIVE', 'Nấu canh rau ngót hoặc canh mồng tơi ăn sáng.'),
(@shop9, 'Gỏi Xoài Xanh Ổi Giòn', 65000, 'Xoài cát Hòa Lộc giòn ngọt kết hợp ổi nữ hoàng giàu vitamin cho bữa sáng tươi mát.', 'Gỏi / Salad', 'BREAKFAST', 'MIEN_TAY', 35, 1, 'https://live.staticflickr.com/3048/2599979215_a1ddee6d14.jpg', 'ACTIVE', 'Thái lát xoài cát và ổi nữ hoàng trộn nước mắm chua ngọt.'),
(@shop2, 'Canh Bí Đỏ Hạt Sen Thanh Ngọt', 68000, 'Bí đỏ hồ lô béo ngậy hầm cùng hạt sen tươi Đồng Tháp và khoai lang tím dẻo thơm.', 'Món Kho / Hầm', 'LUNCH', 'MIEN_TAY', 40, 3, 'https://images.unsplash.com/photo-1505576399279-565b52d4ac71?w=800&auto=format&fit=crop', 'ACTIVE', 'Hầm bí đỏ với hạt sen tươi, nêm nhẹ cho mâm cơm trưa bổ dưỡng.'),
(@shop4, 'Rau Muống Xào Tỏi & Cải Thìa Nấm', 45000, 'Rau muống, cải thìa và nấm bào ngư xám thu hoạch sáng sớm tại Gò Vấp, xanh giòn tự nhiên.', 'Món Xào', 'LUNCH', 'MIEN_NAM', 45, 5, 'https://live.staticflickr.com/7401/8752702404_ac85029455_b.jpg', 'ACTIVE', 'Rau muống xào tỏi lửa lớn và cải thìa sốt nấm bào ngư.'),
(@shop5, 'Canh Chua Rau Củ Nam Bộ', 49000, 'Bí đao, khoai môn bùi dẻo và nấm rơm tươi nấu canh thanh nhiệt bữa trưa.', 'Món Canh / Súp', 'LUNCH', 'MIEN_NAM', 45, 3, 'https://live.staticflickr.com/1856/43470202924_e9f095c3cd_b.jpg', 'ACTIVE', 'Nấu canh bí đao nấm rơm và khoai môn thanh mát cho bữa cơm gia đình.'),
(@shop8, 'Canh Khổ Qua Giải Nhiệt', 58000, 'Khổ qua xanh vườn Thủ Đức kết hợp khoai tây vàng và đậu cô ve thanh mát ngày nắng.', 'Món Canh / Súp', 'LUNCH', 'MIEN_NAM', 40, 2, 'https://live.staticflickr.com/163/420646196_42d336c8b9_b.jpg', 'ACTIVE', 'Nấu canh khổ qua nhồi nấm/thịt bằm và khoai tây áp chảo.'),
(@shop1, 'Lẩu Nấm Rau Củ Gia Đình', 165000, 'Set lẩu rau củ sum vầy gồm nấm đùi gà, đậu hũ non organic, bắp ngọt, cải ngọt và dứa thơm.', 'Món Lẩu', 'DINNER', 'MIEN_NAM', 30, 2, 'https://live.staticflickr.com/6096/6299164010_2cfc529b09_b.jpg', 'ACTIVE', 'Nấu nước dùng dứa bắp ngọt, nhúng nấm đùi gà, đậu hũ non và cải ngọt.'),
(@shop6, 'Gỏi Xà Lách Trộn Dầu Giấm', 62000, 'Xà lách mỡ giòn ngọt kết hợp cà chua bi và dưa lưới vàng thanh mát cho bữa tối nhẹ bụng.', 'Gỏi / Salad', 'DINNER', 'MIEN_TRUNG', 40, 1, 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1773917431/brands/yif2icgotbydg5qvzvbf.jpg', 'ACTIVE', 'Trộn gỏi xà lách cà chua bi cùng dầu ô liu, dùng kèm dưa lưới tráng miệng.'),
(@shop4, 'Cải Bẹ Xanh & Cà Chua Đậu Bắp Sốt', 54000, 'Cà chua chín cây sốt đậu bắp, bí ngòi xanh ăn kèm canh cải bẹ xanh gừng ấm bụng.', 'Món Chay', 'DINNER', 'MIEN_BAC', 40, 1, 'https://images.unsplash.com/photo-1546069901-ba9599a7e63c?w=800&auto=format&fit=crop', 'ACTIVE', 'Xào bí ngòi đậu bắp sốt cà chua, nấu canh cải bẹ xanh gừng tươi.'),
(@shop2, 'Bông Cải Xào Ớt Chuông & Nấm Kim Châm', 66000, 'Bông cải xanh giòn ngọt xào cùng ớt chuông đỏ và nấm kim châm tươi giàu chất xơ.', 'Món Xào', 'DINNER', 'MIEN_TRUNG', 40, 2, 'https://images.unsplash.com/photo-1543339308-43e59d6b73a6?w=800&auto=format&fit=crop', 'ACTIVE', 'Xào nhanh bông cải xanh, ớt chuông đỏ và nấm kim châm trên lửa lớn.'),
(@shop9, 'Đĩa Trái Cây Miền Tây Tươi Mát', 89000, 'Xoài cát Hòa Lộc thơm ngọt kết hợp bưởi da xanh, ổi nữ hoàng và nhãn lồng chín cây.', 'Tráng Miệng', 'SNACK', 'MIEN_TAY', 40, 4, 'https://images.unsplash.com/photo-1519996529931-28324d5a630e?w=800&auto=format&fit=crop', 'ACTIVE', 'Cắt miếng trái cây ướp lạnh ăn tráng miệng giàu vitamin C.'),
(@shop1, 'Sinh Tố Bơ Sáp & Dứa Tươi Mát', 58000, 'Bộ nguyên liệu xay sinh tố bơ sáp Đắk Lắk béo mịn kèm nước ép dứa tươi và khoai lang mật.', 'Nước Ép / Sinh Tố', 'SNACK', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1523049673857-eb18f1d7b578?w=800&auto=format&fit=crop', 'ACTIVE', 'Xay sinh tố bơ sáp sữa tươi hoặc ép dứa uống mát chiều.'),
(@shop3, 'Gỏi Dưa Leo Chanh Rau Thơm', 46000, 'Món gỏi thanh mát buổi chiều từ dưa leo giòn, chanh không hạt và rau thơm vườn sạch.', 'Gỏi / Salad', 'SNACK', 'MIEN_NAM', 40, 1, 'https://images.unsplash.com/photo-1512621776951-a57141f2eefd?w=800&auto=format&fit=crop', 'ACTIVE', 'Bóp gỏi dưa leo cùng nước cốt chanh và rau thơm cắt nhỏ.'),
(@shop2, 'Bí Đỏ & Khoai Lang Tím Hấp Mật', 54000, 'Khoai lang tím hấp dẻo bùi và bí đỏ hồ lô nướng mật ong cho bữa phụ ít béo.', 'Món Hấp / Luộc', 'SNACK', 'MIEN_TRUNG', 35, 2, 'https://res.cloudinary.com/dkfolzb8m/image/upload/v1796554119/products/edb3rtj6dnfcul2btxjs.jpg', 'ACTIVE', 'Hấp chín hoặc nướng nồi chiên không dầu 15 phút ăn xế.');

DROP TEMPORARY TABLE IF EXISTS tmp_hv_combo_item;
CREATE TEMPORARY TABLE tmp_hv_combo_item (
    combo_name VARCHAR(200), product_name VARCHAR(150), qty INT
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_combo_item VALUES
('Canh Cải Ngọt Nấu Nấm Đùi Gà', 'Cải ngọt', 2), ('Canh Cải Ngọt Nấu Nấm Đùi Gà', 'Nấm đùi gà', 1),
('Súp Rau Củ Cà Rốt Thanh Mát', 'Củ cải trắng', 1), ('Súp Rau Củ Cà Rốt Thanh Mát', 'Cà rốt Đà Lạt', 1), ('Súp Rau Củ Cà Rốt Thanh Mát', 'Dưa leo', 1),
('Canh Rau Ngót Mồng Tơi Thanh Đạm', 'Rau ngót', 2), ('Canh Rau Ngót Mồng Tơi Thanh Đạm', 'Mồng tơi', 2),
('Gỏi Xoài Xanh Ổi Giòn', 'Xoài cát Hòa Lộc', 1), ('Gỏi Xoài Xanh Ổi Giòn', 'Ổi nữ hoàng', 1),
('Canh Bí Đỏ Hạt Sen Thanh Ngọt', 'Bí đỏ hồ lô', 2), ('Canh Bí Đỏ Hạt Sen Thanh Ngọt', 'Hạt sen tươi Đồng Tháp', 1), ('Canh Bí Đỏ Hạt Sen Thanh Ngọt', 'Khoai lang tím', 1),
('Rau Muống Xào Tỏi & Cải Thìa Nấm', 'Rau muống', 2), ('Rau Muống Xào Tỏi & Cải Thìa Nấm', 'Cải thìa', 1), ('Rau Muống Xào Tỏi & Cải Thìa Nấm', 'Nấm bào ngư xám', 1),
('Canh Chua Rau Củ Nam Bộ', 'Bí đao', 2), ('Canh Chua Rau Củ Nam Bộ', 'Nấm rơm tươi', 1), ('Canh Chua Rau Củ Nam Bộ', 'Khoai môn', 1),
('Canh Khổ Qua Giải Nhiệt', 'Khổ qua', 2), ('Canh Khổ Qua Giải Nhiệt', 'Khoai tây vàng', 1), ('Canh Khổ Qua Giải Nhiệt', 'Đậu cô ve xanh', 1),
('Lẩu Nấm Rau Củ Gia Đình', 'Nấm đùi gà', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Đậu hũ non organic', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Bắp ngọt', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Cải ngọt', 2), ('Lẩu Nấm Rau Củ Gia Đình', 'Dứa (Thơm)', 1),
('Gỏi Xà Lách Trộn Dầu Giấm', 'Xà lách mỡ', 2), ('Gỏi Xà Lách Trộn Dầu Giấm', 'Cà chua bi', 1), ('Gỏi Xà Lách Trộn Dầu Giấm', 'Dưa lưới vàng', 1),
('Cải Bẹ Xanh & Cà Chua Đậu Bắp Sốt', 'Cải bẹ xanh', 2), ('Cải Bẹ Xanh & Cà Chua Đậu Bắp Sốt', 'Cà chua chín cây', 2), ('Cải Bẹ Xanh & Cà Chua Đậu Bắp Sốt', 'Đậu bắp', 1), ('Cải Bẹ Xanh & Cà Chua Đậu Bắp Sốt', 'Bí ngòi xanh', 1),
('Bông Cải Xào Ớt Chuông & Nấm Kim Châm', 'Bông cải xanh', 1), ('Bông Cải Xào Ớt Chuông & Nấm Kim Châm', 'Ớt chuông đỏ', 1), ('Bông Cải Xào Ớt Chuông & Nấm Kim Châm', 'Nấm kim châm tươi', 1),
('Đĩa Trái Cây Miền Tây Tươi Mát', 'Xoài cát Hòa Lộc', 1), ('Đĩa Trái Cây Miền Tây Tươi Mát', 'Bưởi da xanh Bến Tre', 1), ('Đĩa Trái Cây Miền Tây Tươi Mát', 'Ổi nữ hoàng', 1), ('Đĩa Trái Cây Miền Tây Tươi Mát', 'Nhãn lồng chín cây', 1),
('Sinh Tố Bơ Sáp & Dứa Tươi Mát', 'Bơ sáp Đắk Lắk', 1), ('Sinh Tố Bơ Sáp & Dứa Tươi Mát', 'Dứa (Thơm)', 1), ('Sinh Tố Bơ Sáp & Dứa Tươi Mát', 'Khoai lang mật', 1),
('Gỏi Dưa Leo Chanh Rau Thơm', 'Dưa leo', 2), ('Gỏi Dưa Leo Chanh Rau Thơm', 'Chanh không hạt', 1), ('Gỏi Dưa Leo Chanh Rau Thơm', 'Rau thơm', 1),
('Bí Đỏ & Khoai Lang Tím Hấp Mật', 'Bí đỏ hồ lô', 1), ('Bí Đỏ & Khoai Lang Tím Hấp Mật', 'Khoai lang tím', 2);

INSERT INTO product_combo (combo_id, product_id, product_quantity)
SELECT c.combo_id, p.product_id, m.qty
FROM tmp_hv_combo_item m
JOIN build_combos c ON c.combo_name COLLATE utf8mb4_unicode_ci = m.combo_name COLLATE utf8mb4_unicode_ci
JOIN products p ON p.shop_id = c.shop_id AND p.product_name COLLATE utf8mb4_unicode_ci = m.product_name COLLATE utf8mb4_unicode_ci;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_combo_item;

-- 8 Túi mù nông sản (8 ảnh THẬT khác nhau hoàn toàn trên CDN tốc độ cao, khớp vị trí Thủ Đức / Gò Vấp / Bình Thạnh)
INSERT INTO mystery_boxes (shop_id, box_type, image_url, price, description, note, is_active, total_quantity, sold_quantity) VALUES
(@shop1, 'Túi Mù Rau Củ Linh Chiểu', 'https://images.unsplash.com/photo-1542838132-92c53300491e?w=800&auto=format&fit=crop', 59000, 'Túi mù nông sản giải cứu gồm 3–4 loại rau củ tươi thu hoạch trong ngày tại Linh Chiểu, Thủ Đức.', 'Giá trị thực tế cao hơn 30% giá bán', 1, 30, 5),
(@shop2, 'Túi Mù Củ Quả & Nấm Gò Vấp', 'https://res.cloudinary.com/dfp44sbsj/image/upload/v1774253772/brands/sftnvmjw2mvym1plcpql.jpg', 75000, 'Ngẫu nhiên bí đỏ hồ lô, khoai lang tím và nấm tươi theo mùa từ nông trại Quang Trung, Gò Vấp.', 'Giao trong ngày, đảm bảo tươi ngon', 1, 25, 3),
(@shop6, 'Túi Mù Rau Xanh & Đặc Sản', 'https://images.unsplash.com/photo-1597362925123-77861d3fbac7?w=800&auto=format&fit=crop', 65000, 'Gồm xà lách mỡ, cà chua bi và trái cây tươi tại vườn Hàng Xanh, Bình Thạnh cho bữa ăn gia đình.', 'Thu hoạch buổi sáng, đóng gói cẩn thận', 1, 20, 2),
(@shop9, 'Túi Mù Trái Cây Miệt Vườn', 'https://images.unsplash.com/photo-1619566636858-adf3ef46400b?w=800&auto=format&fit=crop', 95000, 'Trải nghiệm túi mù trái cây miền Tây gồm xoài cát, bưởi da xanh, ổi nữ hoàng chín cây tại Bình Thọ.', 'Cam kết đủ cân, không dập nát', 1, 25, 6),
(@shop3, 'Túi Mù Rau Củ Nguyễn Oanh', 'https://images.unsplash.com/photo-1488459716781-31db52582fe9?w=800&auto=format&fit=crop', 49000, 'Túi mù gồm củ cải trắng, cà rốt, dưa leo và rau củ tươi cắt buổi sáng tại Gò Vấp.', 'Tiết kiệm 30% so với mua lẻ', 1, 30, 4),
(@shop5, 'Túi Mù Nông Sản Bình Quới 5kg', 'https://images.unsplash.com/photo-1540420773420-3366772f4999?w=800&auto=format&fit=crop', 55000, 'Túi mù trọng lượng lớn gồm khoai mì, bí đao, rau đồng quê và nấm rơm từ vườn Bình Quới.', 'Phù hợp gia đình nấu cơm tuần', 1, 35, 5),
(@shop7, 'Túi Mù Rau Sạch Linh Trung', 'https://images.unsplash.com/photo-1573246123716-6b1782bfc499?w=800&auto=format&fit=crop', 52000, 'Ngẫu nhiên rau dền, cải thảo, nấm hương và củ dền đỏ sạch tại Linh Trung, Thủ Đức.', 'Thu hoạch sáng sớm, giao ngay', 1, 25, 2),
(@shop8, 'Túi Mù Củ Quả Hiệp Phú', 'https://images.unsplash.com/photo-1610832958506-aa56368176cf?w=800&auto=format&fit=crop', 69000, 'Túi mù gồm khoai tây vàng, khổ qua, đậu cô ve và su su Đà Lạt giàu dinh dưỡng.', 'Đảm bảo tươi mới 100%', 1, 25, 3);

INSERT INTO product_mystery (mystery_id, product_id, product_quantity)
SELECT m.mystery_id, p.product_id, 2
FROM mystery_boxes m
JOIN products p ON p.shop_id = m.shop_id AND p.stock_quantity >= 50;

-- ------------------------------------------------------------------------------
-- 8. VOUCHER MẪU & CẤP SẴN CHO TẤT CẢ BUYER
-- ------------------------------------------------------------------------------
INSERT INTO vouchers (shop_id, voucher_code, discount_value, max_discount, min_order_value, usage_limit, used_count, per_user_limit, claim_limit, claimed_count, expiry_date, voucher_type, voucher_scope, voucher_target, active, create_at) VALUES
(@admin, 'CAPNONG20K',  20000, 20000, 100000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'FREESHIP15K', 15000, 15000,  50000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FREE_SHIPPING', 'PLATFORM', 'SHIPPING', 1, @now),
(@shop1, 'SHOP1GIAM10',    10, 30000,  80000, 100, 0, 3, 100, 0, @now + INTERVAL 30 DAY, 'PERCENTAGE',    'SHOP',     'ORDER',    1, @now),
(@shop9, 'TRAICAY15K',  15000, 15000,  70000, 100, 0, 3, 100, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'SHOP',     'ORDER',    1, @now),
(@admin, 'GIAM10K',     10000, 10000,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'PLATFORM', 'ORDER',    1, @now),
(@admin, 'FREESHIP20K', 20000, 20000,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FREE_SHIPPING', 'PLATFORM', 'SHIPPING', 1, @now),
(@shop2, 'SHOP2GIAM10K',10000, 10000,  30000, 200, 0, 5, 200, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'SHOP',     'ORDER',    1, @now),
(@admin, 'WELCOME15K',  15000,  NULL,      0, 500, 0, 5, 500, 0, @now + INTERVAL 30 DAY, 'FIXED_AMOUNT',  'WELCOME',  'ORDER',    1, @now);

INSERT INTO voucher_users (user_id, voucher_id, quantity, quantity_used, claim_at)
SELECT u.id, v.voucher_id, 5, 0, @now
FROM users u
CROSS JOIN vouchers v
WHERE u.role_id = 1 AND v.active = 1;

-- ------------------------------------------------------------------------------
-- 9. ĐƠN HÀNG BÁN LẺ (CỤM THỦ ĐỨC GẦN NHAU ~0.8 - 1.8 KM), HOÀN TRẢ & ĐÁNH GIÁ
-- ------------------------------------------------------------------------------
SET @buyer1 := (SELECT id FROM users WHERE email = 'buyer1@gmail.com' LIMIT 1);
SET @buyer2 := (SELECT id FROM users WHERE email = 'buyer2@gmail.com' LIMIT 1);
SET @buyer4 := (SELECT id FROM users WHERE email = 'buyer4@gmail.com' LIMIT 1);
SET @buyer7 := (SELECT id FROM users WHERE email = 'buyer7@gmail.com' LIMIT 1);

SET @b1_name := (SELECT full_name FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_phone := (SELECT phone_number FROM users WHERE id = @buyer1 LIMIT 1);
SET @b1_addr := (SELECT address FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);
SET @b1_lat := (SELECT latitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);
SET @b1_lng := (SELECT longitude FROM saved_addresses WHERE user_id = @buyer1 LIMIT 1);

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
SET @s7_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 7 LIMIT 1);
SET @s7_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 7 LIMIT 1);
SET @s8_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 8 LIMIT 1);
SET @s8_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 8 LIMIT 1);
SET @s9_lat := (SELECT lat FROM tmp_hv_shop WHERE n = 9 LIMIT 1);
SET @s9_lng := (SELECT lon FROM tmp_hv_shop WHERE n = 9 LIMIT 1);

SET @p_s1_khoai := (SELECT product_id FROM products WHERE shop_id = @shop1 AND product_name = 'Khoai lang mật' LIMIT 1);
SET @p_s1_cai   := (SELECT product_id FROM products WHERE shop_id = @shop1 AND product_name = 'Cải ngọt' LIMIT 1);
SET @p_s1_dau   := (SELECT product_id FROM products WHERE shop_id = @shop1 AND product_name LIKE 'Dâu tây%' LIMIT 1);
SET @p_s1_bo    := (SELECT product_id FROM products WHERE shop_id = @shop1 AND product_name = 'Bơ sáp Đắk Lắk' LIMIT 1);
SET @p_s8_ktay  := (SELECT product_id FROM products WHERE shop_id = @shop8 AND product_name = 'Khoai tây vàng' LIMIT 1);
SET @p_s8_kqua  := (SELECT product_id FROM products WHERE shop_id = @shop8 AND product_name = 'Khổ qua' LIMIT 1);
SET @p_s9_xoai  := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name = 'Xoài cát Hòa Lộc' LIMIT 1);
SET @p_s9_oi    := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name = 'Ổi nữ hoàng' LIMIT 1);
SET @p_s9_cam   := (SELECT product_id FROM products WHERE shop_id = @shop9 AND product_name = 'Cam sành Tiền Giang' LIMIT 1);
SET @combo_s1   := (SELECT combo_id FROM build_combos WHERE shop_id = @shop1 ORDER BY combo_id LIMIT 1);
SET @combo_s8   := (SELECT combo_id FROM build_combos WHERE shop_id = @shop8 ORDER BY combo_id LIMIT 1);
SET @box_s1     := (SELECT mystery_id FROM mystery_boxes WHERE shop_id = @shop1 ORDER BY mystery_id LIMIT 1);

-- 9.1 Đơn 1: PENDING (COD) - Shop 1 -> Test Shop xác nhận đơn
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer1, @shop1, NULL, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao rau củ tươi buổi sáng', 'PENDING', 80000, 'COD', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 35 MINUTE));
SET @ord_pending := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_pending, @p_s1_khoai, 2, 22000, 'PRODUCT'),
(@ord_pending, @p_s1_cai, 1, 18000, 'PRODUCT');

-- 9.2 Đơn 2: CONFIRMED (PAYOS) - Shop 1 -> Test Shop bấm Đóng gói / Sẵn sàng giao
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer1, @shop1, NULL, 18000, @b1_name, @b1_phone, @b1_addr, 'Đơn PayOS chờ đóng gói', 'CONFIRMED', 77000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, DATE_SUB(@now, INTERVAL 25 MINUTE));
SET @ord_confirmed := LAST_INSERT_ID();
INSERT INTO order_details (order_id, mystery_id, quantity, unit_price, item_type) VALUES
(@ord_confirmed, @box_s1, 1, 59000, 'MYSTERY_BOX');

-- 9.3 Đơn 3: READY (COD) - Shop 9 (Bình Thọ) -> buyer4 (Linh Trung), cách ~1.6 km (chờ giaohang2 nhận)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, cod_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer4, @shop9, NULL, 15000, @b4_name, @b4_phone, @b4_addr, 'Đơn COD gần Thủ Đức (~1.6 km), giao trong sáng nay', 'READY', 107000, 107000, 'COD', 0, 0, @b4_lat, @b4_lng, @s9_lat, @s9_lng, DATE_SUB(@now, INTERVAL 10 MINUTE), DATE_SUB(@now, INTERVAL 22 MINUTE));
SET @ord_ready_cod := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_cod, @p_s9_xoai, 2, 35000, 'PRODUCT'),
(@ord_ready_cod, @p_s9_oi, 1, 22000, 'PRODUCT');

-- 9.4 Đơn 4: READY (PAYOS) - Shop 8 (Hiệp Phú) -> buyer7 (Hiệp Phú), cách ~0.6 km (chờ giaohang2 nhận cực gần)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer7, @shop8, NULL, 15000, @b7_name, @b7_phone, @b7_addr, 'Đơn PayOS cực gần (~0.6 km) để demo Shipper nhận & di chuyển', 'READY', 95000, 'PAYOS', 0, 0, @b7_lat, @b7_lng, @s8_lat, @s8_lng, DATE_SUB(@now, INTERVAL 8 MINUTE), DATE_SUB(@now, INTERVAL 18 MINUTE));
SET @ord_ready_payos := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_payos, @p_s8_ktay, 2, 30000, 'PRODUCT'),
(@ord_ready_payos, @p_s8_kqua, 1, 20000, 'PRODUCT');

-- 9.5 Đơn 5: READY (PAYOS) - Shop 9 (Bình Thọ) -> buyer1 (Bình Thọ), cách ~0.6 km (dự phòng test giao thất bại)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, ready_at, created_at)
VALUES (@buyer1, @shop9, NULL, 15000, @b1_name, @b1_phone, @b1_addr, 'Đơn PayOS gần Bình Thọ (~0.6 km) - gọi trước khi đến', 'READY', 63000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s9_lat, @s9_lng, DATE_SUB(@now, INTERVAL 5 MINUTE), DATE_SUB(@now, INTERVAL 15 MINUTE));
SET @ord_ready_payos_2 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ready_payos_2, @p_s9_cam, 2, 24000, 'PRODUCT');

-- 9.6 Đơn 6: SHIPPING (PAYOS) - Đã gán giaohang1 (cách shop8 ~0.4 km, shop8 -> buyer4 ~1.2 km để demo Map & Fake GPS cực mượt!)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, created_at)
VALUES (@buyer4, @shop8, @giaohang1, 15000, @b4_name, @b4_phone, @b4_addr, 'Gọi trước khi giao 5 phút (tuyến gần Thủ Đức)', 'SHIPPING', 103000, 'PAYOS', 0, 0, @b4_lat, @b4_lng, @s8_lat, @s8_lng, DATE_SUB(@now, INTERVAL 20 MINUTE));
SET @ord_shipping := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, combo_id, quantity, unit_price, item_type) VALUES
(@ord_shipping, @p_s8_ktay, NULL, 1, 30000, 'PRODUCT'),
(@ord_shipping, NULL, @combo_s8, 1, 58000, 'BUILD_COMBO');
UPDATE shipper_locations SET order_id = @ord_shipping, delivery_phase = 'TO_SHOP', online = 1, last_seen_at = @now WHERE shipper_id = @giaohang1;

-- 9.7 Đơn 7: DELIVERED (COD) - giaohang1 đã giao (có ảnh Shipper chụp thật pickup & delivery) -> Buyer test Đánh giá / Hoàn trả
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, cod_amount, cod_reserved_amount, cod_settled, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, pickup_proof_urls, delivery_proof_urls, picked_up_at, delivered_at, shipper_paid_at, rescued_weight, created_at)
VALUES (@buyer1, @shop9, @giaohang1, 15000, @b1_name, @b1_phone, @b1_addr, 'Đã giao tận tay người nhận', 'DELIVERED', 85000, 85000, 0, 1, 'COD', 0, 0, @b1_lat, @b1_lng, @s9_lat, @s9_lng,
        CONCAT('["', @proof_pickup_box, '"]'), CONCAT('["', @proof_deliver_box, '"]'),
        DATE_SUB(@now, INTERVAL 6 HOUR), DATE_SUB(@now, INTERVAL 5 HOUR), DATE_SUB(@now, INTERVAL 5 HOUR), 2.00, DATE_SUB(@now, INTERVAL 7 HOUR));
SET @ord_deliv := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_deliv, @p_s9_xoai, 2, 35000, 'PRODUCT');

-- 9.8 Đơn 8: COMPLETED (PAYOS) - có ảnh giao hàng thật & đánh giá 5 sao
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, pickup_proof_urls, delivery_proof_urls, picked_up_at, delivered_at, completed_at, settled_at, shipper_paid_at, rescued_weight, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Để ở sảnh chung cư', 'COMPLETED', 84000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng,
        CONCAT('["', @proof_pickup_box, '"]'), CONCAT('["', @proof_deliver_box, '"]'),
        DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), DATE_SUB(@now, INTERVAL 2 DAY), 3.00, DATE_SUB(@now, INTERVAL 2 DAY));
SET @ord_comp := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_comp, @p_s1_khoai, 3, 22000, 'PRODUCT');
SET @od_comp := LAST_INSERT_ID();

-- 9.9 Đơn 9: RETURNED_TO_SHOP (Giao thất bại hoàn về vườn - có ảnh Shipper chụp thật bàn giao hoàn hàng cho Shop1 xác nhận hoàn kho)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, pickup_proof_urls, fail_reason, fail_note, fail_call_attempts, fail_proof_urls, failed_at, returned_to_shop_at, return_to_shop_proof_urls, wallet_paid_amount, picked_up_at, created_at)
VALUES (@buyer1, @shop1, @giaohang2, 18000, @b1_name, @b1_phone, @b1_addr, 'Khách không nghe máy sau 3 lần gọi, đã hoàn thùng về vườn', 'RETURNED_TO_SHOP', 62000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng,
        CONCAT('["', @proof_pickup_box, '"]'), 'KHONG_LIEN_LAC_DUOC', 'Gọi 3 lần khách không nghe máy, đã bàn giao lại tại vườn', 3,
        CONCAT('["', @proof_fail_box, '"]'), DATE_SUB(@now, INTERVAL 3 HOUR), DATE_SUB(@now, INTERVAL 45 MINUTE),
        CONCAT('["', @proof_return_box, '"]'), 62000, DATE_SUB(@now, INTERVAL 5 HOUR), DATE_SUB(@now, INTERVAL 6 HOUR));
SET @ord_ret_shop := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type) VALUES
(@ord_ret_shop, @p_s1_khoai, 2, 22000, 'PRODUCT');

-- ------------------------------------------------------------------------------
-- 10. 7 YÊU CẦU HOÀN TRẢ (RETURN_REQUESTS) ĐỦ MỌI TRẠNG THÁI + ẢNH HƯ/MỐC THẬT
-- ------------------------------------------------------------------------------
-- Case 1: PENDING (Dâu tây mốc thật -> chờ Shop1 duyệt hoặc từ chối)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao hộp dâu tây', 'DELIVERED', 108000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 18 HOUR), DATE_SUB(@now, INTERVAL 16 HOUR), 108000, DATE_SUB(@now, INTERVAL 20 HOUR));
SET @o_ret1 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret1, @p_s1_dau, 2, 45000, 'PRODUCT', 1);
SET @od_ret1 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, created_at, updated_at)
VALUES (@od_ret1, @shop1, @buyer1, NULL, 'Dâu tây bị mốc trắng và chảy nước nhiều trái khi mở hộp', 'PENDING', 90000, 1, 18000, 'WALLET', b'0', DATE_SUB(@now, INTERVAL 2 HOUR), DATE_SUB(@now, INTERVAL 2 HOUR));
SET @ret1 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_strawberry, 'PHOTO', @ret1);

-- Case 2: ADMIN_APPROVED (Khoai bị thối ruột thật -> Admin đã duyệt, chờ Shop1 chọn phương án thu hồi)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao khoai lang mật', 'DELIVERED', 84000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 36 HOUR), DATE_SUB(@now, INTERVAL 34 HOUR), 84000, DATE_SUB(@now, INTERVAL 38 HOUR));
SET @o_ret2 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret2, @p_s1_khoai, 3, 22000, 'PRODUCT', 1);
SET @od_ret2 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, shop_response, admin_remark, created_at, updated_at)
VALUES (@od_ret2, @shop1, @buyer1, NULL, 'Nhiều củ khoai bị thâm đen và hư hỏng bên trong ruột', 'ADMIN_APPROVED', 66000, 1, 18000, 'WALLET', b'0',
        'Vườn đã chọn kỹ bên ngoài trước khi đóng thùng', 'Admin xác nhận ảnh bằng chứng hư hỏng hợp lệ. Yêu cầu Shop chọn phương án thu hồi hoặc hoàn tiền.',
        DATE_SUB(@now, INTERVAL 18 HOUR), DATE_SUB(@now, INTERVAL 3 HOUR));
SET @ret2 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_potato_1, 'PHOTO', @ret2);

-- Case 3: DISPUTED (Bơ sáp hư thối thật -> Shop từ chối, chờ Admin hòa giải)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao bơ sáp Đắk Lắk', 'DELIVERED', 108000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 40 HOUR), DATE_SUB(@now, INTERVAL 38 HOUR), 108000, DATE_SUB(@now, INTERVAL 42 HOUR));
SET @o_ret3 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret3, @p_s1_bo, 2, 45000, 'PRODUCT', 1);
SET @od_ret3 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, shop_response, created_at, updated_at)
VALUES (@od_ret3, @shop1, @buyer1, NULL, 'Bơ bổ ra bị đen sượng và thối toàn bộ phần thịt', 'DISPUTED', 90000, 1, 18000, 'WALLET', b'0',
        'Bơ lúc gửi còn xanh cứng, có thể do khách ủ kín bị hầm hơi', DATE_SUB(@now, INTERVAL 12 HOUR), DATE_SUB(@now, INTERVAL 5 HOUR));
SET @ret3 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_avocado, 'PHOTO', @ret3);

-- Case 4: RETURN_SHIPPING (Cụm Thủ Đức gần ~1.2 km: buyer4 -> shop8, chờ giaohang2 nhận đơn hoàn!)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer4, @shop8, @giaohang1, 15000, @b4_name, @b4_phone, @b4_addr, 'Giao khoai tây vàng Thủ Đức', 'DELIVERED', 75000, 'PAYOS', 0, 0, @b4_lat, @b4_lng, @s8_lat, @s8_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 26 HOUR), DATE_SUB(@now, INTERVAL 24 HOUR), 75000, DATE_SUB(@now, INTERVAL 28 HOUR));
SET @o_ret4 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret4, @p_s8_ktay, 2, 30000, 'PRODUCT', 1);
SET @od_ret4 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, shop_response, created_at, updated_at)
VALUES (@od_ret4, @shop8, @buyer4, NULL, 'Khoai tây bị hư sượng và mốc vỏ khi mở túi', 'RETURN_SHIPPING', 60000, 1, 18000, 'WALLET', b'1',
        'Nông trại đồng ý thu hồi hoàn hàng về kiểm tra lại lô khoai', DATE_SUB(@now, INTERVAL 8 HOUR), DATE_SUB(@now, INTERVAL 2 HOUR));
SET @ret4 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_potato_2, 'PHOTO', @ret4);

-- Case 5: RETURN_PICKED_UP (giaohang3 đã lấy hàng hoàn từ buyer7 đang mang về shop8 cách ~0.6 km)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer7, @shop8, @giaohang3, 15000, @b7_name, @b7_phone, @b7_addr, 'Giao khổ qua Thủ Đức', 'DELIVERED', 55000, 'PAYOS', 0, 0, @b7_lat, @b7_lng, @s8_lat, @s8_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 30 HOUR), DATE_SUB(@now, INTERVAL 28 HOUR), 55000, DATE_SUB(@now, INTERVAL 32 HOUR));
SET @o_ret5 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret5, @p_s8_kqua, 2, 20000, 'PRODUCT', 1);
SET @od_ret5 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, picked_up_at, shop_response, created_at, updated_at)
VALUES (@od_ret5, @shop8, @buyer7, @giaohang3, 'Khổ qua bị dập vàng nhiều trái', 'RETURN_PICKED_UP', 40000, 1, 18000, 'WALLET', b'1', DATE_SUB(@now, INTERVAL 40 MINUTE),
        'Đồng ý nhận hàng hoàn về đối soát', DATE_SUB(@now, INTERVAL 10 HOUR), DATE_SUB(@now, INTERVAL 40 MINUTE));
SET @ret5 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_produce, 'PHOTO', @ret5);

-- Case 6: RETURN_DELIVERED (giaohang3 đã trả hàng về shop9 -> chờ xác nhận nhận hàng hoàn)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, wallet_paid_amount, created_at)
VALUES (@buyer1, @shop9, @giaohang3, 15000, @b1_name, @b1_phone, @b1_addr, 'Giao cam sành Thủ Đức', 'DELIVERED', 63000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s9_lat, @s9_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 50 HOUR), DATE_SUB(@now, INTERVAL 48 HOUR), 63000, DATE_SUB(@now, INTERVAL 52 HOUR));
SET @o_ret6 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret6, @p_s9_cam, 2, 24000, 'PRODUCT', 1);
SET @od_ret6 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, picked_up_at, returned_at, shop_response, created_at, updated_at)
VALUES (@od_ret6, @shop9, @buyer1, @giaohang3, 'Cam bị mốc xanh vỏ một vài trái trong thùng', 'RETURN_DELIVERED', 48000, 1, 18000, 'WALLET', b'1', DATE_SUB(@now, INTERVAL 4 HOUR), DATE_SUB(@now, INTERVAL 30 MINUTE),
        'Đồng ý nhận hàng hoàn', DATE_SUB(@now, INTERVAL 16 HOUR), DATE_SUB(@now, INTERVAL 30 MINUTE));
SET @ret6 := LAST_INSERT_ID();
INSERT INTO images (image_url, media_type, return_id) VALUES (@img_spoiled_citrus, 'PHOTO', @ret6);

-- Case 7: COMPLETED (Đã hoàn tiền trực tiếp xong cho khách - lịch sử)
INSERT INTO orders (buyer_id, shop_id, shipper_id, shipping_fee, recipient_name, recipient_phone, shipping_address, note, status, total_amount, payment_method, shipping_discount_amount, batch_discount_amount, shipping_latitude, shipping_longitude, shop_latitude, shop_longitude, delivery_proof_urls, picked_up_at, delivered_at, completed_at, wallet_paid_amount, created_at)
VALUES (@buyer1, @shop1, @giaohang1, 18000, @b1_name, @b1_phone, @b1_addr, 'Giao cải ngọt', 'DELIVERED', 54000, 'PAYOS', 0, 0, @b1_lat, @b1_lng, @s1_lat, @s1_lng, CONCAT('["', @proof_deliver_box, '"]'), DATE_SUB(@now, INTERVAL 5 DAY), DATE_SUB(@now, INTERVAL 5 DAY), DATE_SUB(@now, INTERVAL 4 DAY), 54000, DATE_SUB(@now, INTERVAL 5 DAY));
SET @o_ret7 := LAST_INSERT_ID();
INSERT INTO order_details (order_id, product_id, quantity, unit_price, item_type, is_requested_return) VALUES (@o_ret7, @p_s1_cai, 2, 18000, 'PRODUCT', 1);
SET @od_ret7 := LAST_INSERT_ID();
INSERT INTO return_requests (order_detail_id, shop_id, buyer_id, shipper_id, reason, status, refund_amount, is_return_goods, return_shipping_fee, shipping_payment_method, is_shipping_fee_paid, shop_response, created_at, updated_at)
VALUES (@od_ret7, @shop1, @buyer1, NULL, 'Rau bị dập phần lá ngoài do vận chuyển', 'COMPLETED', 36000, 0, 0, 'WALLET', b'0',
        'Vườn hỗ trợ hoàn tiền trực tiếp không cần thu hồi hàng', DATE_SUB(@now, INTERVAL 4 DAY), DATE_SUB(@now, INTERVAL 4 DAY));

-- ------------------------------------------------------------------------------
-- 10B. SỔ CÁI & BIẾN ĐỘNG VÍ THỰC TẾ (100% KHỚP ĐÚNG DÒNG TIỀN CHO CẢ 4 VAI TRÒ)
--   - Buyer (10 ví): nạp ban đầu khác nhau, trừ cọc pre_orders & đơn ví, cộng hoàn tiền -> 1M – 10M
--   - Shop (12 ví): nạp ban đầu, cộng doanh thu bán lẻ & CD-HCM-06 (70%), trừ hoàn tiền/cước hoàn,
--                   rút tiền về ngân hàng -> 1M – 10M
--   - Shipper (13 ví): nạp ký quỹ ban đầu + thu nhập giao hàng -> luôn đảm bảo > 5.000.000đ (5.45M – 9.5M)
--   - Admin / PLATFORM: vốn vận hành ban đầu 5.000.000đ + cộng/trừ từng bút toán thật (escrow, thu hộ,
--                       chi trả nhà vườn/tài xế, phí dịch vụ sàn) -> khớp từng đồng với wallet_transactions
-- ------------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_hv_wtx;
CREATE TEMPORARY TABLE tmp_hv_wtx (
    seq INT AUTO_INCREMENT PRIMARY KEY,
    wallet_id INT NOT NULL,
    order_id INT DEFAULT NULL,
    tx_type VARCHAR(40) NOT NULL,
    balance_delta DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    frozen_delta DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    revenue_delta DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    withdrawn_delta DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    description VARCHAR(500),
    created_at DATETIME NOT NULL
) DEFAULT CHARSET = utf8mb4;

-- 10B.1 Nạp tiền ban đầu khác nhau (TOP_UP) cho Buyer, Shop, Shipper và vốn vận hành Sàn (PLATFORM)
DROP TEMPORARY TABLE IF EXISTS tmp_hv_topup_seed;
CREATE TEMPORARY TABLE tmp_hv_topup_seed (
    email VARCHAR(100), wtype VARCHAR(20), amount DECIMAL(15,2), code VARCHAR(32), days_ago INT, note VARCHAR(300)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_topup_seed VALUES
-- Vốn vận hành ban đầu Ví Sàn (Admin)
('admin@gmail.com',     'PLATFORM', 5000000.00, 'TOPUP-ADM-0001', 25, 'Nạp vốn vận hành ban đầu cho ví Sàn CapNong'),
-- 10 Buyer (mỗi người nạp 1 mức khác nhau, sau khi trừ cọc & đơn bán lẻ đều nằm trong 1M – 10M)
('buyer1@gmail.com',    'BUYER',    8500000.00, 'TOPUP-BUY-0001', 14, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer2@gmail.com',    'BUYER',    6000000.00, 'TOPUP-BUY-0002', 14, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer3@gmail.com',    'BUYER',    9500000.00, 'TOPUP-BUY-0003', 13, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer4@gmail.com',    'BUYER',    7200000.00, 'TOPUP-BUY-0004', 13, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer5@gmail.com',    'BUYER',    4500000.00, 'TOPUP-BUY-0005', 12, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer6@gmail.com',    'BUYER',   10000000.00, 'TOPUP-BUY-0006', 12, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer7@gmail.com',    'BUYER',    5500000.00, 'TOPUP-BUY-0007', 11, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer8@gmail.com',    'BUYER',    3500000.00, 'TOPUP-BUY-0008', 11, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer9@gmail.com',    'BUYER',    8000000.00, 'TOPUP-BUY-0009', 10, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
('buyer10@gmail.com',   'BUYER',    9800000.00, 'TOPUP-BUY-0010', 10, 'Nạp tiền vào ví CapNong qua PayOS VietQR'),
-- 12 Shop (nạp số dư vận hành khác nhau, có cộng doanh thu & rút tiền -> 1.25M – 9.2M)
('shop1@gmail.com',     'SHOP',     4200000.00, 'TOPUP-SHP-0001', 15, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop2@gmail.com',     'SHOP',     5800000.00, 'TOPUP-SHP-0002', 15, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop3@gmail.com',     'SHOP',     2850000.00, 'TOPUP-SHP-0003', 14, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop4@gmail.com',     'SHOP',     6400000.00, 'TOPUP-SHP-0004', 14, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop5@gmail.com',     'SHOP',     3600000.00, 'TOPUP-SHP-0005', 14, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop6@gmail.com',     'SHOP',     2500000.00, 'TOPUP-SHP-0006', 20, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop7@gmail.com',     'SHOP',     7500000.00, 'TOPUP-SHP-0007', 13, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop8@gmail.com',     'SHOP',     4900000.00, 'TOPUP-SHP-0008', 13, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop9@gmail.com',     'SHOP',     8600000.00, 'TOPUP-SHP-0009', 12, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop10@gmail.com',    'SHOP',     9200000.00, 'TOPUP-SHP-0010', 12, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop11@gmail.com',    'SHOP',     1850000.00, 'TOPUP-SHP-0011', 11, 'Nạp số dư vận hành nhà vườn qua PayOS'),
('shop12@gmail.com',    'SHOP',     1250000.00, 'TOPUP-SHP-0012', 15, 'Nạp số dư vận hành nhà vườn qua PayOS'),
-- 13 Shipper (luôn đảm bảo > 5.000.000đ để ký quỹ COD & chuyến xe Hub mượt mà)
('taixe1@gmail.com',    'SHIPPER',  8200000.00, 'TOPUP-SHP-0101', 18, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe2@gmail.com',    'SHIPPER',  6400000.00, 'TOPUP-SHP-0102', 17, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe3@gmail.com',    'SHIPPER',  7150000.00, 'TOPUP-SHP-0103', 17, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe4@gmail.com',    'SHIPPER',  5800000.00, 'TOPUP-SHP-0104', 16, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe5@gmail.com',    'SHIPPER',  6900000.00, 'TOPUP-SHP-0105', 16, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe6@gmail.com',    'SHIPPER',  9100000.00, 'TOPUP-SHP-0106', 15, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe7@gmail.com',    'SHIPPER',  8750000.00, 'TOPUP-SHP-0107', 15, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe8@gmail.com',    'SHIPPER',  5450000.00, 'TOPUP-SHP-0108', 14, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('taixe9@gmail.com',    'SHIPPER',  9500000.00, 'TOPUP-SHP-0109', 14, 'Nạp tiền ký quỹ tài xế xe tải qua PayOS'),
('giaohang1@gmail.com', 'SHIPPER',  6200000.00, 'TOPUP-SHP-0111', 15, 'Nạp tiền ký quỹ COD shipper qua PayOS'),
('giaohang2@gmail.com', 'SHIPPER',  7400000.00, 'TOPUP-SHP-0112', 15, 'Nạp tiền ký quỹ COD shipper qua PayOS'),
('giaohang3@gmail.com', 'SHIPPER',  5650000.00, 'TOPUP-SHP-0113', 14, 'Nạp tiền ký quỹ COD shipper qua PayOS'),
('giaohang4@gmail.com', 'SHIPPER',  6100000.00, 'TOPUP-SHP-0114', 14, 'Nạp tiền ký quỹ COD shipper qua PayOS');

INSERT INTO wallet_topups (wallet_id, amount, payos_order_code, checkout_url, status, created_at, paid_at)
SELECT w.wallet_id, t.amount, t.code, CONCAT('https://pay.payos.vn/web/', t.code), 'PAID',
       DATE_SUB(@now, INTERVAL t.days_ago DAY), DATE_SUB(@now, INTERVAL t.days_ago DAY)
FROM tmp_hv_topup_seed t
JOIN users u ON u.email = t.email COLLATE utf8mb4_unicode_ci
JOIN wallets w ON w.user_id = u.id AND w.type = t.wtype COLLATE utf8mb4_unicode_ci;

INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT w.wallet_id, NULL, 'TOP_UP', t.amount, 0.00, 0.00, 0.00, t.note, DATE_SUB(@now, INTERVAL t.days_ago DAY)
FROM tmp_hv_topup_seed t
JOIN users u ON u.email = t.email COLLATE utf8mb4_unicode_ci
JOIN wallets w ON w.user_id = u.id AND w.type = t.wtype COLLATE utf8mb4_unicode_ci;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_topup_seed;

-- 10B.2 Dòng tiền thật của Ví Sàn (PLATFORM)
SET @w_platform := (SELECT wallet_id FROM wallets WHERE user_id = @admin AND type = 'PLATFORM' LIMIT 1);
SET @w_shop1    := (SELECT wallet_id FROM wallets WHERE user_id = @shop1 AND type = 'SHOP' LIMIT 1);
SET @w_shop2    := (SELECT wallet_id FROM wallets WHERE user_id = @shop2 AND type = 'SHOP' LIMIT 1);
SET @w_shop4    := (SELECT wallet_id FROM wallets WHERE user_id = @shop4 AND type = 'SHOP' LIMIT 1);
SET @w_shop6    := (SELECT wallet_id FROM wallets WHERE user_id = @shop6 AND type = 'SHOP' LIMIT 1);
SET @w_shop7    := (SELECT wallet_id FROM wallets WHERE user_id = @shop7 AND type = 'SHOP' LIMIT 1);
SET @w_shop8    := (SELECT wallet_id FROM wallets WHERE user_id = @shop8 AND type = 'SHOP' LIMIT 1);
SET @w_shop9    := (SELECT wallet_id FROM wallets WHERE user_id = @shop9 AND type = 'SHOP' LIMIT 1);
SET @w_buyer1   := (SELECT wallet_id FROM wallets WHERE user_id = @buyer1 AND type = 'BUYER' LIMIT 1);
SET @w_tx1      := (SELECT wallet_id FROM wallets WHERE user_id = @tx1 AND type = 'SHIPPER' LIMIT 1);
SET @w_gh1      := (SELECT wallet_id FROM wallets WHERE user_id = @giaohang1 AND type = 'SHIPPER' LIMIT 1);

-- Chiến dịch CD-HCM-06 (COMPLETED - 600 kg x 12.000đ = 7.200.000đ; 30% cọc = 2.160.000đ, 70% còn lại = 5.040.000đ; trả shop6 70% = 5.040.000đ, sàn thu 30% = 2.160.000đ)
INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at) VALUES
(@w_platform, NULL, 'CAMPAIGN_DEPOSIT_HOLD',        0.00,        2160000.00, 0.00,       0.00, 'Tạm giữ tiền cọc 30% chiến dịch CD-HCM-06 (600 kg Dưa hấu ruột đỏ)',          DATE_SUB(@now, INTERVAL 17 DAY)),
(@w_platform, NULL, 'CAMPAIGN_REMAINING_COLLECTED', 5040000.00,  0.00,       0.00,       0.00, 'Thu 70% tiền hàng còn lại chiến dịch CD-HCM-06 khi giao hàng hoàn tất',       DATE_SUB(@now, INTERVAL 11 DAY)),
(@w_platform, NULL, 'CAMPAIGN_DEPOSIT_RELEASED',    2160000.00, -2160000.00, 2160000.00, 0.00, 'Giải ngân tiền cọc chiến dịch CD-HCM-06 (phí dịch vụ sàn 30% = 2.160.000đ)', DATE_SUB(@now, INTERVAL 9 DAY)),
(@w_platform, NULL, 'CAMPAIGN_FARM_PAYOUT',        -5040000.00,  0.00,       0.00,       0.00, CONCAT('Chi trả nhà vườn #', @shop6, ' chiến dịch CD-HCM-06 (600 kg đạt chuẩn)'), DATE_SUB(@now, INTERVAL 9 DAY)),
(@w_shop6,    NULL, 'CAMPAIGN_FARM_INCOME',         5040000.00,  0.00,       5040000.00, 0.00, 'Tiền hàng chiến dịch CD-HCM-06 (600 kg Dưa hấu ruột đỏ, đã trừ 30% phí sàn)', DATE_SUB(@now, INTERVAL 9 DAY));

-- Chiến dịch CD-HCM-04 (FULFILLING - 4 đơn đã giao: 4 x 1.400.000đ = 5.600.000đ đã thu về Sàn, trả cước xe ra Hub taixe1 = 485.000đ; cọc 2.400.000đ đang chờ bấm Hoàn tất)
INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT @w_platform, NULL, 'CAMPAIGN_REMAINING_COLLECTED', p.remaining_amount, 0.00, 0.00, 0.00,
       CONCAT('Thu phần còn lại đơn đặt trước ', p.code, ' khi giao hàng (chiến dịch CD-HCM-04)'), p.delivered_at
FROM pre_orders p
WHERE p.campaign_id = @camp4 AND p.status = 'DELIVERED';

INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at) VALUES
(@w_platform, NULL, 'CAMPAIGN_SHIPPER_PAYOUT', -485000.00, 0.00, 0.00,      0.00, 'Trả cước xe tải tuyến Farm-to-Hub chiến dịch CD-HCM-04 (chuyến #1)',          DATE_SUB(@now, INTERVAL 4 DAY)),
(@w_tx1,      NULL, 'SHIPPER_INCOME',           485000.00, 0.00, 485000.00, 0.00, 'Cước vận chuyển xe tải tuyến Farm-to-Hub chiến dịch CD-HCM-04 (400 kg)',      DATE_SUB(@now, INTERVAL 4 DAY));

-- Toàn bộ cọc HELD_IN_ESCROW của CD-HCM-01, CD-HCM-02, CD-HCM-04: ghi vào frozen_balance của Sàn VÀ trừ ví Buyer tương ứng
INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT @w_platform, NULL, 'CAMPAIGN_DEPOSIT_HOLD', 0.00, cd.amount, 0.00, 0.00,
       CONCAT('Tạm giữ tiền cọc đơn đặt trước ', p.code, ' (chiến dịch ', c.code, ')'), cd.held_at
FROM campaign_deposits cd
JOIN pre_orders p ON p.pre_order_id = cd.pre_order_id
JOIN campaigns c ON c.campaign_id = p.campaign_id
WHERE cd.status = 'HELD_IN_ESCROW';

INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT wb.wallet_id, NULL, 'CAMPAIGN_DEPOSIT_WALLET_PAID', -cd.amount, 0.00, 0.00, 0.00,
       CONCAT('Trả cọc đơn đặt trước ', p.code, ' bằng ví (chiến dịch ', c.code, ')'), cd.held_at
FROM campaign_deposits cd
JOIN pre_orders p ON p.pre_order_id = cd.pre_order_id
JOIN campaigns c ON c.campaign_id = p.campaign_id
JOIN wallets wb ON wb.user_id = p.buyer_id AND wb.type = 'BUYER'
WHERE cd.status = 'HELD_IN_ESCROW';

-- 10B.3 Dòng tiền đơn bán lẻ (Buyer thanh toán ví, Shop & Shipper & Platform nhận tiền/phí, hoàn tiền & cước hoàn hàng)
INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT wb.wallet_id, o.order_id, 'ORDER_WALLET_PAYMENT', -o.wallet_paid_amount, 0.00, 0.00, 0.00,
       CONCAT('Thanh toán đơn hàng #', o.order_id, ' bằng ví CapNong'), o.created_at
FROM orders o
JOIN wallets wb ON wb.user_id = o.buyer_id AND wb.type = 'BUYER'
WHERE o.wallet_paid_amount IS NOT NULL AND o.wallet_paid_amount > 0;

-- Đơn @ord_comp (COMPLETED: tiền hàng 66.000đ -> Shop1 90% = 59.400đ, Sàn 10% = 6.600đ; ship 18.000đ -> giaohang1 97% = 17.460đ, Sàn 3% = 540đ)
-- Đơn @ord_deliv (DELIVERED COD: ship 15.000đ -> giaohang1 97% = 14.550đ, Sàn 3% = 450đ)
-- Hoàn tiền @ret7 (COMPLETED: 36.000đ từ Shop1 hoàn về Buyer1) & cước hoàn hàng đã trả từ ví Shop (@ret4, @ret5 của Shop8; @ret6 của Shop9)
INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at) VALUES
(@w_shop1,    @ord_comp,  'SHOP_INCOME',                59400.00,  0.00, 59400.00, 0.00, CONCAT('Doanh thu đơn hàng #', @ord_comp, ' (đã trừ 10% phí dịch vụ nông dân)'), DATE_SUB(@now, INTERVAL 2 DAY)),
(@w_platform, @ord_comp,  'PLATFORM_FARMER_FEE',         6600.00,  0.00,  6600.00, 0.00, CONCAT('Phí dịch vụ nông dân 10% đơn hàng #', @ord_comp),                        DATE_SUB(@now, INTERVAL 2 DAY)),
(@w_gh1,      @ord_comp,  'SHIPPER_INCOME',             17460.00,  0.00, 17460.00, 0.00, CONCAT('Cước giao đơn #', @ord_comp, ' (đã trừ 3% phí sàn)'),                     DATE_SUB(@now, INTERVAL 2 DAY)),
(@w_platform, @ord_comp,  'PLATFORM_SHIPPER_FEE',         540.00,  0.00,   540.00, 0.00, CONCAT('Phí dịch vụ shipper 3% đơn hàng #', @ord_comp),                          DATE_SUB(@now, INTERVAL 2 DAY)),
(@w_gh1,      @ord_deliv, 'SHIPPER_INCOME',             14550.00,  0.00, 14550.00, 0.00, CONCAT('Cước giao đơn #', @ord_deliv, ' (đã trừ 3% phí sàn)'),                    DATE_SUB(@now, INTERVAL 5 HOUR)),
(@w_platform, @ord_deliv, 'PLATFORM_SHIPPER_FEE',         450.00,  0.00,   450.00, 0.00, CONCAT('Phí dịch vụ shipper 3% đơn hàng #', @ord_deliv),                         DATE_SUB(@now, INTERVAL 5 HOUR)),
(@w_shop1,    @o_ret7,    'SHOP_REFUND_DEDUCT',        -36000.00,  0.00,     0.00, 0.00, CONCAT('Trừ tiền hoàn trực tiếp cho khách đơn hàng #', @o_ret7),                 DATE_SUB(@now, INTERVAL 4 DAY)),
(@w_buyer1,   @o_ret7,    'BUYER_REFUND',               36000.00,  0.00,     0.00, 0.00, CONCAT('Nhận hoàn tiền trực tiếp từ nhà vườn cho đơn hàng #', @o_ret7),          DATE_SUB(@now, INTERVAL 4 DAY)),
(@w_shop8,    @o_ret4,    'SHOP_RETURN_SHIPPING_DEDUCT',-18000.00, 0.00,     0.00, 0.00, CONCAT('Trả cước vận chuyển thu hồi hàng hoàn đơn #', @o_ret4),                  DATE_SUB(@now, INTERVAL 2 HOUR)),
(@w_shop8,    @o_ret5,    'SHOP_RETURN_SHIPPING_DEDUCT',-18000.00, 0.00,     0.00, 0.00, CONCAT('Trả cước vận chuyển thu hồi hàng hoàn đơn #', @o_ret5),                  DATE_SUB(@now, INTERVAL 10 HOUR)),
(@w_shop9,    @o_ret6,    'SHOP_RETURN_SHIPPING_DEDUCT',-18000.00, 0.00,     0.00, 0.00, CONCAT('Trả cước vận chuyển thu hồi hàng hoàn đơn #', @o_ret6),                  DATE_SUB(@now, INTERVAL 16 HOUR));

-- 10B.4 Lịch sử rút tiền đã hoàn tất (withdraw_requests + WITHDRAW_REQUESTED) để dòng tiền các Shop lên xuống thực tế
DROP TEMPORARY TABLE IF EXISTS tmp_hv_wd_seed;
CREATE TEMPORARY TABLE tmp_hv_wd_seed (
    shop_id INT, wallet_id INT, amount DECIMAL(15,2), days_ago INT, code VARCHAR(40)
) DEFAULT CHARSET = utf8mb4;
INSERT INTO tmp_hv_wd_seed VALUES
(@shop1, @w_shop1, 1000000.00, 6, 'WD-SHP1-001'),
(@shop2, @w_shop2, 1500000.00, 5, 'WD-SHP2-001'),
(@shop4, @w_shop4, 1200000.00, 5, 'WD-SHP4-001'),
(@shop6, @w_shop6, 2000000.00, 7, 'WD-SHP6-001'),
(@shop7, @w_shop7, 1000000.00, 4, 'WD-SHP7-001'),
(@shop9, @w_shop9, 1200000.00, 3, 'WD-SHP9-001');

INSERT INTO withdraw_requests
 (wallet_id, admin_id, amount, fee, receive_amount, status, payout_status, payout_provider, payout_order_code, payout_transaction_id,
  bank_name, bank_account_number, bank_account_holder, reason, admin_note, payout_message, created_at, processed_at, payout_at)
SELECT wd.wallet_id, @admin, wd.amount, 0.00, wd.amount, 'COMPLETED', 'SUCCESS', 'PAYOS', wd.code, CONCAT('TX-', wd.code),
       u.bank_name, u.bank_account, u.bank_account_holder, 'Rút doanh thu bán nông sản về ngân hàng', 'Đã đối soát và chuyển khoản thành công', 'Chuyển khoản thành công',
       DATE_SUB(@now, INTERVAL wd.days_ago DAY), DATE_SUB(@now, INTERVAL wd.days_ago DAY), DATE_SUB(@now, INTERVAL wd.days_ago DAY)
FROM tmp_hv_wd_seed wd
JOIN users u ON u.id = wd.shop_id;

INSERT INTO tmp_hv_wtx (wallet_id, order_id, tx_type, balance_delta, frozen_delta, revenue_delta, withdrawn_delta, description, created_at)
SELECT wd.wallet_id, NULL, 'WITHDRAW_REQUESTED', -wd.amount, 0.00, 0.00, wd.amount,
       CONCAT('Rút tiền về tài khoản ngân hàng (mã ', wd.code, ')'), DATE_SUB(@now, INTERVAL wd.days_ago DAY)
FROM tmp_hv_wd_seed wd;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_wd_seed;

-- 10B.5 Ghi sổ cái wallet_transactions theo thứ tự thời gian với balance_before / balance_after / frozen_after chính xác tuyệt đối
INSERT INTO wallet_transactions (wallet_id, order_id, type, amount, balance_before, balance_after, frozen_after, description, created_at)
SELECT t.wallet_id,
       t.order_id,
       t.tx_type,
       IF(t.balance_delta <> 0, t.balance_delta, t.frozen_delta) AS amount,
       t.running_balance - t.balance_delta AS balance_before,
       t.running_balance AS balance_after,
       GREATEST(t.running_frozen, 0.00) AS frozen_after,
       t.description,
       t.created_at
FROM (
    SELECT wtx.*,
           SUM(wtx.balance_delta) OVER (PARTITION BY wtx.wallet_id ORDER BY wtx.created_at ASC, wtx.seq ASC) AS running_balance,
           SUM(wtx.frozen_delta)  OVER (PARTITION BY wtx.wallet_id ORDER BY wtx.created_at ASC, wtx.seq ASC) AS running_frozen
    FROM tmp_hv_wtx wtx
) t
ORDER BY t.created_at ASC, t.seq ASC;

-- Đồng bộ số dư cuối cùng vào bảng wallets từ chính xác tổng sổ cái tmp_hv_wtx
UPDATE wallets w
JOIN (
    SELECT wallet_id,
           SUM(balance_delta)   AS net_bal,
           GREATEST(SUM(frozen_delta), 0.00) AS net_frozen,
           SUM(revenue_delta)   AS net_rev,
           SUM(withdrawn_delta) AS net_wd
    FROM tmp_hv_wtx
    GROUP BY wallet_id
) s ON s.wallet_id = w.wallet_id
SET w.total_balance          = s.net_bal,
    w.frozen_balance         = s.net_frozen,
    w.total_revenue_all_time = s.net_rev,
    w.total_withdrawn        = s.net_wd,
    w.update_at              = @now;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_wtx;

-- Đánh giá mẫu
INSERT INTO reviews (buyer_id, shop_id, order_detail_id, product_id, rating_star, comment, evidence, create_at, reply_from_shop) VALUES
(@buyer1, @shop1, @od_comp, @p_s1_khoai, 5.0,
 'Khoai lang mật ngọt dẻo, củ tươi không bị dập, shipper giao nhanh gọn đúng giờ!',
 'https://live.staticflickr.com/4563/38150136024_400c2aea6c_b.jpg',
 DATE_SUB(@now, INTERVAL 1 DAY),
 'Vườn Nông Sản Linh Chiểu cảm ơn anh Sang đã ủng hộ nông sản sạch ạ!');

-- ------------------------------------------------------------------------------
-- 11. DỮ LIỆU DINH DƯỠNG AI, BLOGS & THÔNG BÁO CHUẨN TYPE/REFERENCE_ID
-- ------------------------------------------------------------------------------
INSERT INTO nutrition_info (product_id, calories, protein_g, carbs_g, fat_g)
SELECT p.product_id,
       CASE
           WHEN p.category_id = 1 THEN 22.0
           WHEN p.category_id = 2 THEN 78.0
           WHEN p.category_id = 4 THEN 48.0
           WHEN p.category_id = 6 THEN 110.0
           ELSE 52.0
       END,
       CASE
           WHEN p.category_id = 1 THEN 2.2
           WHEN p.category_id = 2 THEN 1.8
           WHEN p.category_id = 4 THEN 5.2
           WHEN p.category_id = 6 THEN 2.6
           ELSE 0.9
       END,
       CASE
           WHEN p.category_id = 1 THEN 3.8
           WHEN p.category_id = 2 THEN 17.5
           WHEN p.category_id = 4 THEN 4.2
           WHEN p.category_id = 6 THEN 15.0
           ELSE 12.8
       END,
       CASE WHEN p.category_id = 6 THEN 4.5 ELSE 0.3 END
FROM products p;

INSERT IGNORE INTO allergens (name) VALUES
('Đậu phộng / Hạt'),
('Đậu nành'),
('Nấm các loại'),
('Trái cây có múi (Cam/Chanh/Bưởi)'),
('Cà chua / Họ cà');

INSERT IGNORE INTO health_conditions (name) VALUES
('Tiểu đường'),
('Cao huyết áp'),
('Giảm cân / Eat Clean'),
('Đau dạ dày / Trào ngược');

SET @al_citrus := (SELECT id FROM allergens WHERE name LIKE 'Trái cây có múi%' LIMIT 1);
SET @hc_eatclean := (SELECT id FROM health_conditions WHERE name LIKE 'Giảm cân%' LIMIT 1);
INSERT IGNORE INTO user_allergies (buyer_id, allergen_id) VALUES (@buyer1, @al_citrus);
INSERT IGNORE INTO user_health_conditions (buyer_id, condition_id) VALUES (@buyer1, @hc_eatclean);

INSERT INTO bot_knowledge (type, title, content, keywords, active) VALUES
('GUIDE', 'Hướng dẫn mua nông sản giải cứu', 'Chọn sản phẩm hoặc Chiến dịch giải cứu trên CapNong, thêm vào giỏ và thanh toán qua PayOS, Ví CapNong hoặc COD.', 'mua hàng, giải cứu, thanh toán, cod, payos', 1),
('GUIDE', 'Chính sách giao hàng & đồng kiểm', 'Đơn bán lẻ giao nhanh trong ngày bằng Shipper nội thành TP.HCM; đơn chiến dịch gom hàng về các Hub trọng điểm tối ưu cước.', 'giao hàng, ship, hub, chiến dịch, shipper', 1),
('POLICY', 'Chính sách hoàn trả hàng tươi sống', 'Nếu nông sản dập nát hoặc hư hỏng khi nhận, Buyer gửi yêu cầu hoàn trả kèm ảnh/video thực tế trong vòng 24 giờ.', 'hoàn trả, đổi trả, khiếu nại, hoàn tiền', 1);

INSERT INTO blogs (shop_id, title, content, picture_url, create_at, status, category, views) VALUES
(@shop1, 'Khoai lang mật và câu chuyện giữ vụ của các nhà vườn đối tác CapNong', 'Những củ khoai lang mật dẻo ngọt giữ nguyên vị tự nhiên. Nhờ CapNong kết nối trực tiếp từ vườn đến bàn ăn, nông dân tiêu thụ ổn định và giảm lãng phí sau thu hoạch.', 'https://live.staticflickr.com/4563/38150136024_400c2aea6c_b.jpg', DATE_SUB(@now, INTERVAL 1 DAY), 'PUBLISHED', 'STORY', 385),
(@shop9, 'Mùa xoài cát & bưởi da xanh miệt vườn: Tươi giòn trong 24 giờ', 'Nông sản được thu hái vào sáng sớm, phân loại tại vườn và vận chuyển theo tuyến Hub giúp giữ trọn hương vị tươi ngon đến tay người tiêu dùng TP.HCM.', 'https://images.unsplash.com/photo-1553279768-865429fa0078?w=1200&q=85&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 2 DAY), 'PUBLISHED', 'STORY', 290),
(@shop7, 'Mẹo bảo quản nấm tươi và rau xanh cả tuần không úa', 'Không rửa rau và nấm trước khi cất tủ mát, lót giấy thấm ẩm trong hộp thoáng khí và tách riêng trái cây chín để rau giữ độ giòn lâu nhất.', 'https://images.unsplash.com/photo-1542838132-92c53300491e?w=900&auto=format&fit=crop', DATE_SUB(@now, INTERVAL 3 DAY), 'PUBLISHED', 'CAM_NANG', 215);

-- Thông báo mẫu có đủ type + reference_id để bấm mở thẳng chi tiết trên cả Web & Mobile
INSERT INTO notifications (admin_id, title, message, evidence, create_at, receiver_type, type, reference_id) VALUES
(@admin, 'Đơn hàng đã giao thành công', CONCAT('Đơn hàng #', @ord_deliv, ' đã được giao thành công. Hãy kiểm tra và gửi đánh giá nhé!'), NULL, DATE_SUB(@now, INTERVAL 5 HOUR), 'BUYER', 'ORDER_STATUS', @ord_deliv),
(@admin, 'Tài xế đang giao đơn hàng', CONCAT('Tài xế đang trên đường lấy và giao đơn #', @ord_shipping, '. Mở bản đồ để theo dõi hành trình realtime.'), NULL, DATE_SUB(@now, INTERVAL 15 MINUTE), 'BUYER', 'ORDER_STATUS', @ord_shipping),
(@admin, 'Bạn đang nhận đơn giao hàng', CONCAT('Đơn hàng #', @ord_shipping, ' đang chờ lấy tại Nông Trại Hiệp Phú. Mở tab Đang giao để dẫn đường.'), NULL, DATE_SUB(@now, INTERVAL 15 MINUTE), 'SHIPPER', 'ORDER_STATUS', @ord_shipping),
(@admin, 'Bạn có đơn hàng mới!', CONCAT('Đơn hàng #', @ord_pending, ' đã được đặt và đang chờ xác nhận.'), NULL, DATE_SUB(@now, INTERVAL 35 MINUTE), 'SHOP', 'NEW_ORDER_OFFER', @ord_pending),
(@admin, 'Yêu cầu hoàn trả sản phẩm mới', CONCAT('Khách hàng Ngô Gia Sang đã yêu cầu hoàn trả cho sản phẩm "Dâu tây Đà Lạt Organic (Cuối ngày)" trong đơn hàng #', @o_ret1, '.'), @img_spoiled_strawberry, DATE_SUB(@now, INTERVAL 2 HOUR), 'SHOP', 'RETURN_REQUEST', @ret1),
(@admin, 'Admin đã duyệt yêu cầu hoàn trả', CONCAT('Khiếu nại hoàn trả cho đơn hàng #', @o_ret2, ' đã được Admin chấp thuận. Vui lòng chọn phương án thu hồi.'), @img_spoiled_potato_1, DATE_SUB(@now, INTERVAL 3 HOUR), 'SHOP', 'RETURN_REQUEST', @ret2),
(@admin, 'Tài xế đã trả hàng hoàn về vườn', CONCAT('Tài xế đã bàn giao hàng hoàn đơn #', @ord_ret_shop, '. Vui lòng kiểm tra và xác nhận đã nhận lại hàng.'), @proof_return_box, DATE_SUB(@now, INTERVAL 45 MINUTE), 'SHOP', 'ORDER_STATUS', @ord_ret_shop);

SET @n1 := LAST_INSERT_ID();
INSERT INTO user_notifications (user_id, notification_id, is_read, is_deleted) VALUES
(@buyer1,    @n1,     0, 0),
(@buyer4,    @n1 + 1, 0, 0),
(@giaohang1, @n1 + 2, 0, 0),
(@shop1,     @n1 + 3, 0, 0),
(@shop1,     @n1 + 4, 0, 0),
(@shop1,     @n1 + 5, 0, 0),
(@shop1,     @n1 + 6, 0, 0);

DROP TEMPORARY TABLE IF EXISTS tmp_hv_shop;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_product;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_hub;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_buyer;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_ship;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po;
DROP TEMPORARY TABLE IF EXISTS tmp_hv_po2;

SET SQL_SAFE_UPDATES = @old_safe;

-- Thống kê kiểm tra nhanh sau khi nạp
SELECT (SELECT COUNT(*) FROM categories) AS so_danh_muc,
       (SELECT COUNT(*) FROM delivery_hubs) AS so_hub,
       (SELECT COUNT(*) FROM users WHERE role_id = 2) AS so_shop,
       (SELECT COUNT(*) FROM users WHERE role_id = 1) AS so_nguoi_mua,
       (SELECT COUNT(*) FROM users WHERE role_id = 3) AS so_tai_xe,
       (SELECT COUNT(*) FROM products) AS so_san_pham,
       (SELECT COUNT(*) - COUNT(DISTINCT product_name) FROM products) AS sp_trung_ten,
       (SELECT COUNT(*) - COUNT(DISTINCT image_url) FROM product_images) AS anh_sp_trung,
       (SELECT COUNT(*) FROM build_combos) AS so_combo,
       (SELECT COUNT(*) FROM mystery_boxes) AS so_tui_mu,
       (SELECT COUNT(*) FROM campaigns) AS so_chien_dich,
       (SELECT COUNT(*) FROM campaign_proposals) AS so_de_xuat,
       (SELECT COUNT(*) FROM pre_orders) AS so_don_chien_dich,
       (SELECT COUNT(*) FROM orders) AS so_don_ban_le,
       (SELECT COUNT(*) FROM return_requests) AS so_hoan_tra,
       (SELECT COUNT(*) FROM wallet_transactions) AS so_but_toan_vi;

SELECT type AS loai_vi,
       COUNT(*) AS so_vi,
       MIN(total_balance) AS so_du_min,
       MAX(total_balance) AS so_du_max,
       SUM(frozen_balance) AS tong_tam_giu,
       SUM(total_revenue_all_time) AS tong_doanh_thu
FROM wallets
GROUP BY type;
