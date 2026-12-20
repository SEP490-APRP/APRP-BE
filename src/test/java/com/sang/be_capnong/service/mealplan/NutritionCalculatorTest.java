package com.sang.be_capnong.service.mealplan;

import com.sang.be_capnong.entity.BuildCombo;
import com.sang.be_capnong.entity.NutritionInfo;
import com.sang.be_capnong.entity.Product;
import com.sang.be_capnong.entity.ProductCombo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NutritionCalculatorTest {

    private NutritionCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new NutritionCalculator();
    }

    @Test
    void calculateComboNutrition_allComplete_calculatesCorrectly() {
        Product p1 = Product.builder().productId(1).productName("Gạo lứt").build();
        Product p2 = Product.builder().productId(2).productName("Ức gà").build();

        // p1: 100g, 150 kcal, 3g protein, 30g carbs, 1g fat
        NutritionInfo n1 = NutritionInfo.builder()
                .product(p1)
                .calories(new BigDecimal("150.0"))
                .proteinG(new BigDecimal("3.0"))
                .carbsG(new BigDecimal("30.0"))
                .fatG(new BigDecimal("1.0"))
                .build();

        // p2: 200g (2x), 120 kcal/100g -> 240 kcal, 25g/100g protein -> 50g
        NutritionInfo n2 = NutritionInfo.builder()
                .product(p2)
                .calories(new BigDecimal("120.0"))
                .proteinG(new BigDecimal("25.0"))
                .carbsG(new BigDecimal("0.0"))
                .fatG(new BigDecimal("2.5"))
                .build();

        ProductCombo pc1 = ProductCombo.builder().product(p1).productQuantity(100).build();
        ProductCombo pc2 = ProductCombo.builder().product(p2).productQuantity(200).build();

        BuildCombo combo = BuildCombo.builder()
                .comboId(10)
                .comboName("Combo Cơm Gà Eat Clean")
                .productCombos(List.of(pc1, pc2))
                .build();

        Map<Integer, NutritionInfo> map = Map.of(1, n1, 2, n2);
        NutritionSummary summary = calculator.calculateComboNutrition(combo, map);

        assertFalse(summary.isIncomplete());
        // 150 + 240 = 390
        assertEquals(new BigDecimal("390.0"), summary.getCalories());
        // 3 + 50 = 53
        assertEquals(new BigDecimal("53.0"), summary.getProteinG());
        // 30 + 0 = 30
        assertEquals(new BigDecimal("30.0"), summary.getCarbsG());
        // 1 + 5 = 6
        assertEquals(new BigDecimal("6.0"), summary.getFatG());
    }

    @Test
    void calculateComboNutrition_missingComponentNutrition_marksIncomplete() {
        Product p1 = Product.builder().productId(1).productName("Rau cải").build();
        Product p2 = Product.builder().productId(2).productName("Thịt bò").build();

        ProductCombo pc1 = ProductCombo.builder().product(p1).productQuantity(100).build();
        ProductCombo pc2 = ProductCombo.builder().product(p2).productQuantity(150).build();

        BuildCombo combo = BuildCombo.builder()
                .comboId(20)
                .productCombos(List.of(pc1, pc2))
                .build();

        // Only p1 has nutrition, p2 is missing
        NutritionInfo n1 = NutritionInfo.builder()
                .product(p1)
                .calories(new BigDecimal("30.0"))
                .build();

        Map<Integer, NutritionInfo> map = Map.of(1, n1);
        NutritionSummary summary = calculator.calculateComboNutrition(combo, map);

        assertTrue(summary.isIncomplete(), "Must mark incomplete if any component has no nutrition");
    }
}
