package com.sang.be_capnong.dto.request;

import com.sang.be_capnong.enums.MealType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ManualPlanCreateRequest {

    String planName;

    @NotNull(message = "Vui lòng chọn số ngày lên kế hoạch")
    @Min(value = 1, message = "Số ngày tối thiểu là 1")
    @Max(value = 14, message = "Số ngày tối đa là 14")
    Integer numberOfDays;

    @NotNull(message = "Vui lòng chọn số người ăn")
    @Min(value = 1, message = "Số người ăn tối thiểu là 1")
    @Max(value = 20, message = "Số người ăn tối đa là 20")
    Integer numberOfPeople;

    @NotEmpty(message = "Vui lòng chọn ít nhất một bữa ăn trong ngày")
    List<MealType> mealTypes;

    BigDecimal targetBudget;

    String mealType; // Style/goal (e.g. FAMILY, VEGAN, DIET)

    LocalDate startDate;
}
