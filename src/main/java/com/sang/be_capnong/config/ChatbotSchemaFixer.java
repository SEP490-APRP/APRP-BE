package com.sang.be_capnong.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Đảm bảo các cột mở rộng phục vụ chatbot đa role và lưu thẻ tương tác (Rich Cards)
 * được bổ sung an toàn trên DB hiện có mà không làm hỏng dữ liệu cũ.
 * Phải chạy TRƯỚC BotKnowledgeSeeder (@Order(50)) để câu lệnh INSERT/SELECT không lỗi Unknown column.
 */
@Component
@Order(10)
@RequiredArgsConstructor
@Slf4j
public class ChatbotSchemaFixer implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensureColumn("chat_bot", "response_type", "VARCHAR(50) NULL");
        ensureColumn("chat_bot", "payload_json", "MEDIUMTEXT NULL");
        ensureMediumText("chat_bot", "payload_json");
        ensureColumn("bot_knowledge", "target_roles", "VARCHAR(255) NULL");
        ensureColumn("bot_knowledge", "category", "VARCHAR(80) NULL");
        ensureColumn("bot_knowledge", "priority", "INT NULL DEFAULT 10");
    }

    private void ensureColumn(String table, String column, String definition) {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    Integer.class, table, column);
            if (count == null || count == 0) {
                jdbcTemplate.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
                log.info("[ChatbotSchema] Added column {}.{}", table, column);
            }
        } catch (Exception e) {
            log.warn("[ChatbotSchema] Could not ensure column {}.{}: {}", table, column, e.getMessage());
        }
    }

    private void ensureMediumText(String table, String column) {
        try {
            String dataType = jdbcTemplate.queryForObject(
                    "SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    String.class, table, column);
            if ("text".equalsIgnoreCase(dataType)) {
                jdbcTemplate.execute("ALTER TABLE " + table + " MODIFY COLUMN " + column + " MEDIUMTEXT NULL");
                log.info("[ChatbotSchema] Upgraded {}.{} from TEXT to MEDIUMTEXT", table, column);
            }
        } catch (Exception e) {
            log.warn("[ChatbotSchema] Could not upgrade {}.{} to MEDIUMTEXT: {}", table, column, e.getMessage());
        }
    }
}
