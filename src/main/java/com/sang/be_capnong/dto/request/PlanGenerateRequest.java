package com.sang.be_capnong.dto.request;

import com.sang.be_capnong.enums.MealType;
import jakarta.validation.constraints.DecimalMin;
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
public class PlanGenerateRequest {

    String planName;

    @NotNull(message = "Vui lòng chọn số ngày lên kế hoạch")
    @Min(value = 1, message = "Số ngày tối thiểu là 1")
    @Max(value = 14, message = "Số ngày tối đa là 14")
    @Builder.Default
    Integer numberOfDays = 7;

    @NotNull(message = "Vui lòng chọn số người ăn")
    @Min(value = 1, message = "Số người ăn tối thiểu là 1")
    @Max(value = 20, message = "Số người ăn tối đa là 20")
    @Builder.Default
    Integer numberOfPeople = 2;

    @DecimalMin(value = "0.0", message = "Ngân sách mục tiêu phải lớn hơn hoặc bằng 0")
    BigDecimal targetBudget;

    @NotEmpty(message = "Vui lòng chọn ít nhất một bữa ăn trong ngày")
    @com.fasterxml.jackson.annotation.JsonProperty("mealTypes")
    @com.fasterxml.jackson.annotation.JsonAlias({"preferredMealTypes", "mealTypes"})
    @Builder.Default
    List<MealType> mealTypes = List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER);

    String goal;

    String extraNotes;

    LocalDate startDate;

    @Builder.Default
    Boolean singleShopPreferred = true;
}
