package com.sang.be_capnong.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HealthProfileExtractRequest {

    @NotBlank(message = "Vui lòng nhập nội dung mô tả tình trạng sức khỏe")
    String text;
}
