package com.sang.be_capnong.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sang.be_capnong.enums.AiResponseType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatHistoryResponse {
    int id;
    String role;
    String content;
    LocalDateTime createdAt;
    AiResponseType responseType;
    ChatbotMessageResponse payload;

    public ChatHistoryResponse(int id, String role, String content, LocalDateTime createdAt) {
        this.id = id;
        this.role = role;
        this.content = content;
        this.createdAt = createdAt;
    }
}
