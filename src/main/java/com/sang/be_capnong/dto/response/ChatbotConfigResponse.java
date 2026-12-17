package com.sang.be_capnong.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatbotConfigResponse {
    String persona;
    String assistantTitle;
    String assistantSubtitle;
    String roleBadge;
    String welcomeMessage;
    String inputPlaceholder;
    String vehicleType;
    String scopedEntityName;
    List<SuggestionItem> suggestions;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class SuggestionItem {
        String id;
        String label;
        String prompt;
        String category;
    }
}
