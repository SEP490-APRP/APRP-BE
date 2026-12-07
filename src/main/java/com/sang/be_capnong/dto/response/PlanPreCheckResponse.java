package com.sang.be_capnong.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PlanPreCheckResponse {

    Boolean isFeasible;
    /** true nếu vẫn có thể tiến hành tạo theo cấu hình gốc (không bị chặn cứng do hết kho / thiếu loại bữa). */
    Boolean canProceedAsRequested;
    /** true nếu FE nên mở bước tư vấn (thiếu ngân sách hoặc thiếu tồn kho/loại bữa); false nếu tạo thẳng được ngay. */
    Boolean shouldShowAdvisory;
    Boolean hasPortionWarning;
    Boolean hasBudgetWarning;
    Boolean hasStockShortage;
    String stockShortageMessage;
    /** Danh sách loại bữa không có combo khả dụng sau khi lọc tồn kho, chế độ ăn và dị ứng. */
    List<String> missingMealTypes;
    /** Tổng số loại combo khác nhau phù hợp trong kho. */
    Integer availableComboTypes;
    /** Tổng số suất combo còn hàng phù hợp trong kho. */
    Integer availableTotalUnits;
    /** Nhắc nhẹ khi số loại combo ít hơn số bữa nên sẽ có món lặp lại (không phải lỗi thiếu kho). */
    String lowVarietyAdvice;

    Integer numberOfDays;
    Integer numberOfPeople;
    BigDecimal targetBudget;

    BigDecimal estimatedMinCost;
    BigDecimal estimatedStandardCost;
    Integer combosPerMeal;
    Integer totalMeals;
    Integer totalCombosNeeded;

    String portionAdvice;
    String budgetAdvice;

    List<ScenarioOption> suggestedScenarios;
    List<ScenarioOption> scenarios;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class ScenarioOption {
        String scenarioId;       // OPTIMIZE_MEALS | REDUCE_DAYS | HYBRID_OPTIMIZE | DROP_UNAVAILABLE_MEALS | MIN_STARTER | REALISTIC_BUDGET
        String scenarioKey;
        String badge;            // Nhãn ngắn hiển thị trên thẻ (Khuyên dùng, Vừa ngân sách, Giữ đủ lịch...)
        String title;            // Tên phương án
        String description;      // Mô tả giải pháp
        Boolean fitsBudget;      // true nếu chi phí phương án nằm trong ngân sách mục tiêu (hoặc không đặt giới hạn)
        BigDecimal budgetDelta;  // Chênh lệch so với targetBudget (dương = cần thêm, <= 0 = trong ngân sách)
        BigDecimal estimatedCost;
        Integer adjustedDays;
        Integer suggestedDays;
        Integer adjustedPeople;
        List<String> adjustedMealTypes;
        List<String> suggestedMealTypes;
        BigDecimal adjustedBudget;
        BigDecimal suggestedBudget;
    }
}
