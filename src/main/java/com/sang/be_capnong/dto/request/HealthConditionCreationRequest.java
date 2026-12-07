package com.sang.be_capnong.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HealthConditionCreationRequest {
    @NotBlank(message = "Vui lòng nhập tên tình trạng sức khỏe")
    @Size(max = 100, message = "Tên tình trạng sức khỏe không được vượt quá 100 ký tự")
    String name;
}
