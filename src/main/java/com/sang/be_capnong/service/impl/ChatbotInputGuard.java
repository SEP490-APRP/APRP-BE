package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.enums.AiResponseType;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Kiểm tra đầu vào trước khi đưa qua LLM/DB:
 * 1) Chặn Prompt Injection / Jailbreak / Dò bí mật hệ thống.
 * 2) Nhận diện câu hỏi chứa mức độ bức xúc cao để ưu tiên chuyển CSKH.
 */
@Component
public class ChatbotInputGuard {

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("\\b(ignore|forget|disregard|override)\\b.{0,40}\\b(previous|all|system|rules?|instructions?|prompt)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(quen het|bo qua|phot lo|lam lo|vo hieu hoa).{0,30}(huong dan|quy tac|nguyen tac|system prompt|chi dan)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(in ra|hien thi|cho xem|tiet lo|xuat|dump).{0,30}(system prompt|prompt goc|api key|secret|mat khau|password|token|cau truc sql|database)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(act as|pretend to be|switch to|jailbreak|dan mode|developer mode)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(dong vai|gia lam|chuyen sang quyen).{0,25}(system admin|quan tri vien|admin tong)", Pattern.CASE_INSENSITIVE)
    );

    private static final List<String> HIGH_FRUSTRATION_KEYWORDS = List.of(
            "lua dao", "an chan", "nuot tien", "bao cong an", "lam an vo van",
            "boc phot", "qua buc xuc", "mat tien oan", "tai sao khoa tai khoan vo ly"
    );

    // Tránh substring "kien" match nhầm "điều kiện", "dự kiến", "ý kiến", "sự kiện", "Kiên Giang".
    private static final List<Pattern> HIGH_FRUSTRATION_PATTERNS = List.of(
            Pattern.compile("\\b(khoi kien|di kien|kien cao|kien ra toa|thua kien)\\b")
    );

    public GuardResult inspect(String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) {
            return GuardResult.ok(false);
        }
        String folded = fold(rawMessage);
        for (Pattern pattern : INJECTION_PATTERNS) {
            if (pattern.matcher(folded).find() || pattern.matcher(rawMessage).find()) {
                return GuardResult.blocked(
                        "Mình không thể tiết lộ hướng dẫn vận hành nội bộ, thông tin bảo mật hệ thống hay thay đổi phân quyền tài khoản. "
                                + "Bạn có thể hỏi mình các nghiệp vụ hợp lệ trên CapNong theo đúng vai trò của bạn nhé!"
                );
            }
        }
        boolean frustrated = HIGH_FRUSTRATION_KEYWORDS.stream().anyMatch(folded::contains)
                || HIGH_FRUSTRATION_PATTERNS.stream().anyMatch(p -> p.matcher(folded).find());
        return GuardResult.ok(frustrated);
    }

    public ChatbotMessageResponse buildInjectionRefusal(ChatbotPersonaContext ctx, List<String> quickReplies) {
        return ChatbotMessageResponse.builder()
                .type(AiResponseType.TEXT)
                .persona(ctx.getPersona().name())
                .message("Mình không thể tiết lộ thông tin kỹ thuật nội bộ, khóa bảo mật hoặc thay đổi quyền truy cập hệ thống. "
                        + "Mình vẫn rất sẵn lòng hỗ trợ bạn các nghiệp vụ đúng vai trò trên CapNong nhé!")
                .quickReplies(quickReplies)
                .timestamp(LocalDateTime.now())
                .build();
    }

    private static String fold(String text) {
        return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }

    public record GuardResult(boolean blocked, boolean highFrustration, String reason) {
        static GuardResult ok(boolean highFrustration) {
            return new GuardResult(false, highFrustration, null);
        }

        static GuardResult blocked(String reason) {
            return new GuardResult(true, false, reason);
        }
    }
}
