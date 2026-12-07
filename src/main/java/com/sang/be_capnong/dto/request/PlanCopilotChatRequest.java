package com.sang.be_capnong.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PlanCopilotChatRequest {

    @NotBlank(message = "Tin nhắn không được để trống")
    @Size(max = 1500, message = "Tin nhắn không được vượt quá 1500 ký tự")
    String message;

    @Size(max = 20, message = "Lịch sử hội thoại vượt quá giới hạn cho phép")
    List<ChatMessageDto> history;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class ChatMessageDto {
        String role; // "user" or "assistant"
        String content;
    }
}
