package com.sang.be_capnong.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReplaceMealItemRequest {

    @NotNull(message = "Vui lòng chọn combo thay thế")
    Integer newComboId;

    @Min(value = 1, message = "Số lượng tối thiểu là 1")
    Integer quantity; // Optional, defaults to old quantity if null
}
