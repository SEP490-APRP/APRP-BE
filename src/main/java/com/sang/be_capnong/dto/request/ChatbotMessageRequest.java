package com.sang.be_capnong.dto.request;

import com.sang.be_capnong.enums.AiItemType;
import com.sang.be_capnong.enums.ChatbotClient;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ChatbotMessageRequest {

    @Size(max = 2000, message = "Tin nhắn không được vượt quá 2000 ký tự")
    String message;

    String sessionId;

    Integer selectedOptionId;
    AiItemType selectedOptionType;
    @Min(value = 1, message = "Số lượng chọn tối thiểu là 1")
    @Max(value = 999, message = "Số lượng chọn tối đa là 999")
    Integer selectedQuantity;

    /** Không gửi thì coi là WEB, để client cũ vẫn chạy như trước. */
    ChatbotClient client;

    /** Route hiện tại của người dùng trên Web/Mobile để AI hiểu ngữ cảnh trang đang đứng. */
    @Size(max = 300, message = "Đường dẫn hiện tại không hợp lệ")
    String currentPath;
}
