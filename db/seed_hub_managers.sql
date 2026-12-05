-- ==============================================================================
-- CAPNONG - DỮ LIỆU TEST NHÂN SỰ ADMIN HUB (seed_hub_managers.sql)
-- Chạy sau seed_hcm_two_flows.sql (hoặc chạy độc lập trên DB đã có delivery_hubs).
--
-- Tài khoản Admin Hub tạo sẵn (mật khẩu giống admin@gmail.com: Admin@123):
--   hub1@gmail.com -> Hub Quận 12
--   hub2@gmail.com -> Hub Gò Vấp
--   hub3@gmail.com -> Hub Tân Bình
--   hub4@gmail.com -> Hub Thủ Đức
--   hub5@gmail.com -> Hub Quận 7
--   hub6@gmail.com -> Hub Bình Thạnh
--   hub7@gmail.com -> Hub Bình Tân
-- (Cố ý để trống 2 hub: Hub Quận 10 và Hub Quận 9 để test cảnh báo "Hub chưa có người trực" và nút Phân công ngay)
-- ==============================================================================

USE DB_CapNong;
SET NAMES utf8mb4;

-- Đảm bảo cột managed_hub_id tồn tại kể cả khi chưa khởi động lại BE
SET @col_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'users'
      AND COLUMN_NAME = 'managed_hub_id'
);
SET @add_col_sql := IF(
    @col_exists = 0,
    'ALTER TABLE users ADD COLUMN managed_hub_id INT NULL, ADD CONSTRAINT fk_users_managed_hub FOREIGN KEY (managed_hub_id) REFERENCES delivery_hubs(hub_id)',
    'SELECT 1'
);
PREPARE stmt_col FROM @add_col_sql;
EXECUTE stmt_col;
DEALLOCATE PREPARE stmt_col;

SET @now := NOW();
SET @admin_role_id := (SELECT id FROM roles WHERE UPPER(name) = 'ADMIN' LIMIT 1);
SET @pwd := (SELECT password FROM users WHERE email = 'admin@gmail.com' LIMIT 1);

DROP TEMPORARY TABLE IF EXISTS tmp_hub_admins;
CREATE TEMPORARY TABLE tmp_hub_admins (
    n INT,
    email VARCHAR(100),
    full_name VARCHAR(150),
    phone VARCHAR(20),
    hub_name VARCHAR(150)
) DEFAULT CHARSET = utf8mb4;

INSERT INTO tmp_hub_admins VALUES
(1, 'hub1@gmail.com', 'Trực Hub Quận 12',   '0908100001', 'Hub Quận 12'),
(2, 'hub2@gmail.com', 'Trực Hub Gò Vấp',    '0908100002', 'Hub Gò Vấp'),
(3, 'hub3@gmail.com', 'Trực Hub Tân Bình',  '0908100003', 'Hub Tân Bình'),
(4, 'hub4@gmail.com', 'Trực Hub Thủ Đức',   '0908100004', 'Hub Thủ Đức'),
(5, 'hub5@gmail.com', 'Trực Hub Quận 7',    '0908100005', 'Hub Quận 7'),
(6, 'hub6@gmail.com', 'Trực Hub Bình Thạnh','0908100006', 'Hub Bình Thạnh'),
(7, 'hub7@gmail.com', 'Trực Hub Bình Tân',  '0908100007', 'Hub Bình Tân');

INSERT INTO users (
    email, password, role_id, managed_hub_id, status,
    full_name, phone_number, address, shop_active,
    rating_average, description, create_at, update_at
)
SELECT
    t.email, @pwd, @admin_role_id, h.hub_id, 'ACTIVE',
    t.full_name, t.phone, h.address, 0,
    5.0, CONCAT('Nhân sự Admin Hub phụ trách ', h.name), @now, @now
FROM tmp_hub_admins t
JOIN delivery_hubs h ON h.name = t.hub_name COLLATE utf8mb4_unicode_ci
WHERE NOT EXISTS (
    SELECT 1 FROM users u WHERE u.email = t.email COLLATE utf8mb4_unicode_ci
);

DROP TEMPORARY TABLE IF EXISTS tmp_hub_admins;

SELECT u.id, u.email, u.full_name, u.status, h.hub_id, h.name AS hub_name
FROM users u
JOIN delivery_hubs h ON h.hub_id = u.managed_hub_id
ORDER BY h.hub_id;
