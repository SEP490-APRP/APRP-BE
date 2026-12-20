package com.sang.be_capnong.service.mealplan;

import com.sang.be_capnong.enums.MealType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PlanValidatorTest {

    private PlanValidator validator;

    @BeforeEach
    void setUp() {
        validator = new PlanValidator();
    }

    @Test
    void validate_validPlan_returnsValid() {
        CandidateComboDto c1 = CandidateComboDto.builder()
                .comboId(10)
                .name("Combo Phở Gà")
                .mealType(MealType.BREAKFAST)
                .price(new BigDecimal("45000"))
                .stockLeft(10)
                .build();

        CandidateComboDto c2 = CandidateComboDto.builder()
                .comboId(20)
                .name("Combo Cơm Sườn")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("50000"))
                .stockLeft(10)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(10, c1, 20, c2);

        GeneratedPlan.GeneratedMeal m1 = GeneratedPlan.GeneratedMeal.builder()
                .mealType("BREAKFAST")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(10).quantity(2).build()))
                .build();

        GeneratedPlan.GeneratedMeal m2 = GeneratedPlan.GeneratedMeal.builder()
                .mealType("LUNCH")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(20).quantity(2).build()))
                .build();

        GeneratedPlan.GeneratedDay day1 = GeneratedPlan.GeneratedDay.builder()
                .dayIndex(1)
                .meals(List.of(m1, m2))
                .build();

        GeneratedPlan plan = GeneratedPlan.builder().days(List.of(day1)).build();

        ValidationResult result = validator.validate(plan, map, 1, new BigDecimal("200000"), List.of());

        assertTrue(result.isValid());
        assertEquals(0, result.getErrors().size());
        // 45000*2 + 50000*2 = 190,000
        assertEquals(new BigDecimal("190000"), result.getComputedTotalCost());
    }

    @Test
    void validate_unknownComboId_returnsError() {
        CandidateComboDto c1 = CandidateComboDto.builder()
                .comboId(10)
                .mealType(MealType.BREAKFAST)
                .price(new BigDecimal("45000"))
                .stockLeft(10)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(10, c1);

        GeneratedPlan.GeneratedMeal m1 = GeneratedPlan.GeneratedMeal.builder()
                .mealType("BREAKFAST")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(999).quantity(1).build()))
                .build();

        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(m1)).build()))
                .build();

        ValidationResult result = validator.validate(plan, map, 1, null, List.of());
        assertFalse(result.isValid());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("not among approved candidate combos")));
    }

    @Test
    void validate_mealTypeMismatch_returnsError() {
        CandidateComboDto dinnerCombo = CandidateComboDto.builder()
                .comboId(30)
                .name("Lẩu Hải Sản")
                .mealType(MealType.DINNER)
                .price(new BigDecimal("150000"))
                .stockLeft(5)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(30, dinnerCombo);

        GeneratedPlan.GeneratedMeal breakfastSlot = GeneratedPlan.GeneratedMeal.builder()
                .mealType("BREAKFAST")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(30).quantity(1).build()))
                .build();

        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(breakfastSlot)).build()))
                .build();

        ValidationResult result = validator.validate(plan, map, 1, null, List.of());
        assertFalse(result.isValid());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("does not match meal slot")));
    }

    @Test
    void validate_lunchComboInDinnerSlot_isAllowed() {
        CandidateComboDto lunchCombo = CandidateComboDto.builder()
                .comboId(40)
                .name("Combo Cơm Gia Đình")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("65000"))
                .stockLeft(5)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(40, lunchCombo);

        GeneratedPlan.GeneratedMeal dinnerSlot = GeneratedPlan.GeneratedMeal.builder()
                .mealType("DINNER")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(40).quantity(1).build()))
                .build();

        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(dinnerSlot)).build()))
                .build();

        ValidationResult result = validator.validate(plan, map, 1, new BigDecimal("100000"), List.of());
        assertTrue(result.isValid(), "LUNCH and DINNER combos must be interchangeable for main meal slots");
        assertEquals(0, result.getErrors().size());
    }

    @Test
    void validate_wrongNumberOfDays_returnsError() {
        CandidateComboDto lunchCombo = CandidateComboDto.builder()
                .comboId(40)
                .name("Combo Cơm Gia Đình")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("65000"))
                .stockLeft(5)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(40, lunchCombo);
        GeneratedPlan.GeneratedMeal lunchSlot = GeneratedPlan.GeneratedMeal.builder()
                .mealType("LUNCH")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(40).quantity(1).build()))
                .build();
        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(lunchSlot)).build()))
                .build();

        ValidationResult result = validator.validate(plan, map, 3, new BigDecimal("300000"), List.of());
        assertFalse(result.isValid(), "Returning 1 day when 3 days were requested must fail validation");
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("Expected 3 days")));
    }

    @Test
    void validate_invalidMealTypeString_returnsError() {
        CandidateComboDto lunchCombo = CandidateComboDto.builder()
                .comboId(40)
                .name("Combo Cơm Gia Đình")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("65000"))
                .stockLeft(5)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(40, lunchCombo);
        GeneratedPlan.GeneratedMeal badSlot = GeneratedPlan.GeneratedMeal.builder()
                .mealType("MIDNIGHT_FEAST")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(40).quantity(1).build()))
                .build();
        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(badSlot)).build()))
                .build();

        ValidationResult result = validator.validate(plan, map, 1, new BigDecimal("100000"), List.of());
        assertFalse(result.isValid(), "Unknown mealType string must fail validation instead of crashing persistence");
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("invalid mealType")));
    }

    @Test
    void validate_cumulativeStockOverAllocationAcrossDays_returnsError() {
        CandidateComboDto limitedCombo = CandidateComboDto.builder()
                .comboId(50)
                .name("Combo Rau Rừng Hiếm")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("60000"))
                .stockLeft(2)
                .build();

        Map<Integer, CandidateComboDto> map = Map.of(50, limitedCombo);
        GeneratedPlan.GeneratedMeal meal = GeneratedPlan.GeneratedMeal.builder()
                .mealType("LUNCH")
                .items(List.of(GeneratedPlan.GeneratedItem.builder().comboId(50).quantity(1).build()))
                .build();

        GeneratedPlan plan = GeneratedPlan.builder()
                .days(List.of(
                        GeneratedPlan.GeneratedDay.builder().dayIndex(1).meals(List.of(meal)).build(),
                        GeneratedPlan.GeneratedDay.builder().dayIndex(2).meals(List.of(meal)).build(),
                        GeneratedPlan.GeneratedDay.builder().dayIndex(3).meals(List.of(meal)).build()
                ))
                .build();

        ValidationResult result = validator.validate(plan, map, 3, new BigDecimal("300000"), List.of());
        assertFalse(result.isValid(), "Allocating 3 total units across 3 days for a combo with stockLeft=2 must fail validation");
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("Cumulative quantity")));
    }
}
