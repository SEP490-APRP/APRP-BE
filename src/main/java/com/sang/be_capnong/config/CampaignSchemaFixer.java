package com.sang.be_capnong.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Cho phép một nhà vườn đăng ký nhiều lô hàng vào cùng một chiến dịch:
 * Hibernate ddl-auto=update không tự xoá unique index cũ uk_campaign_farm(campaign_id, shop_id),
 * nên bỏ nó ở đây. Tạo index thường (campaign_id, shop_id) trước để khoá ngoại campaign_id vẫn có index.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CampaignSchemaFixer implements ApplicationRunner {

    private static final String TABLE = "campaign_farm_registrations";

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        dropCrateSizeChecks();
        migrateShelfLifeTiers();
        migrateShippingStatus();
        ensureHubTripTrackingColumns();
        try {
            if (!indexExists("uk_campaign_farm")) {
                return;
            }
            if (!indexExists("idx_cfr_campaign_shop")) {
                jdbcTemplate.execute("CREATE INDEX idx_cfr_campaign_shop ON " + TABLE + " (campaign_id, shop_id)");
            }
            jdbcTemplate.execute("ALTER TABLE " + TABLE + " DROP INDEX uk_campaign_farm");
            log.info("[CampaignSchema] Dropped unique index uk_campaign_farm: shops may now register multiple lots per campaign");
        } catch (Exception e) {
            log.warn("[CampaignSchema] Could not drop uk_campaign_farm: {}", e.getMessage());
        }
    }

    /** Hibernate tạo CHECK (crate_size in (...)) cho enum; thêm thùng 3/5 kg cần bỏ ràng buộc cũ */
    private void dropCrateSizeChecks() {
        try {
            for (String name : jdbcTemplate.queryForList(
                    "SELECT tc.CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS tc "
                            + "JOIN information_schema.CHECK_CONSTRAINTS cc ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
                            + "WHERE tc.TABLE_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'pre_orders' AND tc.CONSTRAINT_TYPE = 'CHECK' "
                            + "AND cc.CHECK_CLAUSE LIKE '%crate_size%'", String.class)) {
                try {
                    jdbcTemplate.execute("ALTER TABLE pre_orders DROP CHECK `" + name + "`");
                    log.info("[CampaignSchema] Dropped check constraint {} on pre_orders", name);
                } catch (Exception ex) {
                    log.warn("[CampaignSchema] Could not drop check {}: {}", name, ex.getMessage());
                }
            }
            var colInfo = jdbcTemplate.queryForList(
                    "SELECT DATA_TYPE, CHARACTER_MAXIMUM_LENGTH, IS_NULLABLE FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pre_orders' AND COLUMN_NAME = 'crate_size'");
            if (!colInfo.isEmpty()) {
                var row = colInfo.get(0);
                String dataType = String.valueOf(row.get("DATA_TYPE"));
                Number maxLen = (Number) row.get("CHARACTER_MAXIMUM_LENGTH");
                String isNullable = String.valueOf(row.get("IS_NULLABLE"));
                if (!"varchar".equalsIgnoreCase(dataType) || maxLen == null || maxLen.intValue() < 16 || "YES".equalsIgnoreCase(isNullable)) {
                    jdbcTemplate.execute("ALTER TABLE pre_orders MODIFY COLUMN crate_size VARCHAR(16) NOT NULL");
                }
            }
        } catch (Exception e) {
            log.warn("[CampaignSchema] Cannot fix pre_orders.crate_size: {}", e.getMessage());
        }
    }

    /** Mức bảo quản đổi từ 1–2 ngày sang 2–3 ngày (tính từ ngày chốt): bỏ CHECK enum cũ và đổi dữ liệu DAYS_1_2 -> DAYS_2_3 */
    private void migrateShelfLifeTiers() {
        try {
            for (String name : jdbcTemplate.queryForList(
                    "SELECT tc.CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS tc JOIN information_schema.CHECK_CONSTRAINTS cc "
                            + "ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
                            + "WHERE tc.TABLE_SCHEMA = DATABASE() AND tc.TABLE_NAME = '" + TABLE + "' AND tc.CONSTRAINT_TYPE = 'CHECK' "
                            + "AND cc.CHECK_CLAUSE LIKE '%DAYS_%'", String.class)) {
                jdbcTemplate.execute("ALTER TABLE " + TABLE + " DROP CHECK `" + name + "`");
                log.info("[CampaignSchema] Dropped check constraint {} on {}", name, TABLE);
            }
            int n = jdbcTemplate.update("UPDATE " + TABLE + " SET shelf_life_tier = 'DAYS_2_3' WHERE shelf_life_tier = 'DAYS_1_2'");
            if (n > 0) log.info("[CampaignSchema] Migrated {} lots DAYS_1_2 -> DAYS_2_3", n);
        } catch (Exception e) {
            log.warn("[CampaignSchema] Cannot migrate shelf_life_tier: {}", e.getMessage());
        }
    }

    /** Thêm trạng thái SHIPPING: đơn shipper đã lấy khỏi hub (READY + picked_up_at) chuyển sang SHIPPING */
    private void migrateShippingStatus() {
        try {
            int n = jdbcTemplate.update("UPDATE pre_orders SET status = 'SHIPPING' WHERE status = 'READY' AND picked_up_at IS NOT NULL");
            if (n > 0) log.info("[CampaignSchema] Migrated {} pre-orders READY -> SHIPPING", n);
        } catch (Exception e) {
            log.warn("[CampaignSchema] Cannot migrate pre_orders SHIPPING status: {}", e.getMessage());
        }
    }

    /** Bổ sung cột arrived_at_site_at trên hub_trips và hub_trip_id, gps_off trên shipper_locations nếu chưa có */
    private void ensureHubTripTrackingColumns() {
        try {
            if (!columnExists("hub_trips", "arrived_at_site_at")) {
                jdbcTemplate.execute("ALTER TABLE hub_trips ADD COLUMN arrived_at_site_at DATETIME NULL");
                log.info("[CampaignSchema] Added column hub_trips.arrived_at_site_at");
            }
            var statusCol = jdbcTemplate.queryForList(
                    "SELECT DATA_TYPE, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hub_trips' AND COLUMN_NAME = 'status'");
            if (!statusCol.isEmpty()) {
                var row = statusCol.get(0);
                String dataType = String.valueOf(row.get("DATA_TYPE"));
                Number maxLen = (Number) row.get("CHARACTER_MAXIMUM_LENGTH");
                if ("enum".equalsIgnoreCase(dataType) || !"varchar".equalsIgnoreCase(dataType) || maxLen == null || maxLen.intValue() < 20) {
                    jdbcTemplate.execute("ALTER TABLE hub_trips MODIFY COLUMN status VARCHAR(20) NOT NULL");
                    log.info("[CampaignSchema] Migrated hub_trips.status to VARCHAR(20) NOT NULL");
                }
            }
            for (String name : jdbcTemplate.queryForList(
                    "SELECT tc.CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS tc "
                            + "JOIN information_schema.CHECK_CONSTRAINTS cc ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
                            + "WHERE tc.TABLE_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'hub_trips' AND tc.CONSTRAINT_TYPE = 'CHECK' "
                            + "AND cc.CHECK_CLAUSE LIKE '%IN_TRANSIT%'", String.class)) {
                jdbcTemplate.execute("ALTER TABLE hub_trips DROP CHECK `" + name + "`");
                log.info("[CampaignSchema] Dropped legacy check constraint {} on hub_trips", name);
            }
            if (!columnExists("shipper_locations", "hub_trip_id")) {
                jdbcTemplate.execute("ALTER TABLE shipper_locations ADD COLUMN hub_trip_id INT NULL");
                log.info("[CampaignSchema] Added column shipper_locations.hub_trip_id");
            }
            if (!indexExistsOnTable("shipper_locations", "idx_shipper_loc_hub_trip")) {
                jdbcTemplate.execute("CREATE INDEX idx_shipper_loc_hub_trip ON shipper_locations (hub_trip_id)");
            }
            if (!columnExists("shipper_locations", "gps_off")) {
                jdbcTemplate.execute("ALTER TABLE shipper_locations ADD COLUMN gps_off BOOLEAN NULL");
                log.info("[CampaignSchema] Added column shipper_locations.gps_off");
            }
        } catch (Exception e) {
            log.warn("[CampaignSchema] Cannot ensure hub trip tracking columns: {}", e.getMessage());
        }
    }

    private boolean columnExists(String table, String column) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        return n != null && n > 0;
    }

    private boolean indexExistsOnTable(String table, String name) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                Integer.class, table, name);
        return n != null && n > 0;
    }

    private boolean indexExists(String name) {
        return indexExistsOnTable(TABLE, name);
    }
}
