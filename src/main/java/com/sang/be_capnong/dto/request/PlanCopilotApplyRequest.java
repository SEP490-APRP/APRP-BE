package com.sang.be_capnong.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PlanCopilotApplyRequest {

    @NotBlank(message = "Thiếu loại thao tác cần áp dụng")
    String actionType; // "REPLACE_COMBO", "UPDATE_QUANTITY"

    @NotNull(message = "Thiếu mã bữa ăn cần điều chỉnh")
    Integer targetMealId;

    @NotNull(message = "Thiếu mã món ăn cần điều chỉnh")
    Integer targetItemId;

    Integer newComboId;
    Integer quantity;
}
