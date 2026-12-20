package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ChatbotHelpersTest {

    @Test
    @DisplayName("Số lượng: giữ nguyên khi đúng đơn vị bán hoặc khách không nói đơn vị")
    void quantityGiuNguyen() {
        assertEquals(2, ChatbotQuantityResolver.resolve(2d, "kg", "kg"));
        assertEquals(2, ChatbotQuantityResolver.resolve(2d, "ký", "kg"));
        assertEquals(3, ChatbotQuantityResolver.resolve(3d, null, "bó"));
        assertEquals(1, ChatbotQuantityResolver.resolve(null, null, "kg"));
        assertEquals(2, ChatbotQuantityResolver.resolve(2d, "hộp", "hộp"));
    }

    @Test
    @DisplayName("Số lượng: quy đổi gam và lạng sang kg khi ra số nguyên")
    void quantityQuyDoi() {
        assertEquals(2, ChatbotQuantityResolver.resolve(2000d, "g", "kg"));
        assertEquals(1, ChatbotQuantityResolver.resolve(10d, "lạng", "kg"));
    }

    @Test
    @DisplayName("Số lượng: từ chối thay vì thêm 500 kg khi khách gõ 500g")
    void quantityTuChoi() {
        assertNull(ChatbotQuantityResolver.resolve(500d, "g", "kg"));
        assertNull(ChatbotQuantityResolver.resolve(1.5d, "kg", "kg"));
        assertNull(ChatbotQuantityResolver.resolve(0d, null, "kg"));
        assertNull(ChatbotQuantityResolver.resolve(1000d, "kg", "kg"));
    }

    @Test
    @DisplayName("Số lượng: từ chối khi đơn vị khách nói khác đơn vị bán")
    void quantitySaiDonVi() {
        assertNull(ChatbotQuantityResolver.resolve(1d, "bó", "kg"));
        assertNull(ChatbotQuantityResolver.resolve(2d, "kg", "bó"));
    }

    @Test
    @DisplayName("Chọn món: nhận các cách nói vị trí trong danh sách")
    void selectionNhanBiet() {
        assertEquals(2, ChatbotSelectionParser.parse("2"));
        assertEquals(2, ChatbotSelectionParser.parse("số 2"));
        assertEquals(3, ChatbotSelectionParser.parse("lấy cái thứ 3 nhé"));
        assertEquals(1, ChatbotSelectionParser.parse("Lấy cái đầu tiên"));
        assertEquals(2, ChatbotSelectionParser.parse("chọn loại thứ hai."));
        assertEquals(-1, ChatbotSelectionParser.parse("món cuối cùng"));
    }

    @Test
    @DisplayName("Chọn món: không nhầm với câu mua hàng hoặc câu hỏi khác")
    void selectionKhongNham() {
        assertNull(ChatbotSelectionParser.parse("mua 2 kg cà chua"));
        assertNull(ChatbotSelectionParser.parse("đơn hàng 2 tới đâu rồi"));
        assertNull(ChatbotSelectionParser.parse("0"));
        assertNull(ChatbotSelectionParser.parse(null));
    }

    @Test
    @DisplayName("Mua hàng khi không có AI: tách nhiều món và giữ đơn vị khách nói")
    void buyCommandsNhieuMon() {
        List<AiDetectedIntent.ItemBuyCommand> commands =
                GeminiChatbotAiClient.parseBuyCommands("mua 2kg cà chua, 1 bó rau muống và 500g gừng nhé");

        assertEquals(3, commands.size());
        assertEquals("cà chua", commands.get(0).getName());
        assertEquals("kg", commands.get(0).getUnit());
        assertEquals("rau muống", commands.get(1).getName());
        assertEquals("bó", commands.get(1).getUnit());
        assertEquals("gừng", commands.get(2).getName());
        assertEquals(500d, commands.get(2).getQuantity());
        assertEquals("g", commands.get(2).getUnit());
    }

    @Test
    @DisplayName("Mua hàng khi không có AI: không có đơn vị thì để trống, không tự gán kg")
    void buyCommandsKhongDonVi() {
        List<AiDetectedIntent.ItemBuyCommand> commands = GeminiChatbotAiClient.parseBuyCommands("lấy 2 hộp bí ẩn");
        assertEquals("hộp", commands.get(0).getUnit());
        assertEquals("cà chua", GeminiChatbotAiClient.parseBuyCommands("mua 2 cà chua").get(0).getName());
        assertNull(GeminiChatbotAiClient.parseBuyCommands("mua 2 cà chua").get(0).getUnit());
        assertTrue(GeminiChatbotAiClient.parseBuyCommands("có bán cà chua không").isEmpty());
    }

    @Test
    @DisplayName("API key Gemini: chỉ loại key khi Google báo key sai")
    void geminiKey() {
        assertTrue(GeminiChatbotAiClient.isInvalidKeyError(401, ""));
        assertTrue(GeminiChatbotAiClient.isInvalidKeyError(400, "{\"reason\":\"API_KEY_INVALID\"}"));
        assertFalse(GeminiChatbotAiClient.isInvalidKeyError(400, "{\"message\":\"Invalid JSON payload\"}"));
        assertFalse(GeminiChatbotAiClient.isInvalidKeyError(429, "quota 400 requests per minute"));
    }

    @Test
    @DisplayName("Giới hạn tần suất: chặn khi vượt ngưỡng và mở lại ở phút sau")
    void rateLimit() {
        AtomicLong now = new AtomicLong(0);
        ChatbotRateLimiter limiter = new ChatbotRateLimiter(now::get);

        for (int i = 0; i < ChatbotRateLimiter.GUEST_LIMIT_PER_MINUTE; i++) {
            limiter.check(null, "1.1.1.1");
        }
        AppException ex = assertThrows(AppException.class, () -> limiter.check(null, "1.1.1.1"));
        assertEquals(ErrorCode.CHATBOT_RATE_LIMITED, ex.getErrorCode());

        limiter.check(null, "2.2.2.2");
        limiter.check(7, "1.1.1.1");

        now.set(60_000);
        limiter.check(null, "1.1.1.1");
    }
}
