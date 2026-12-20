package com.sang.be_capnong.service.mealplan;

import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.DietPreference;
import com.sang.be_capnong.enums.MealType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CandidateSelectorTest {

    private CandidateSelector selector;

    @BeforeEach
    void setUp() {
        selector = new CandidateSelector(new ConfigurableDietPolicyImpl(), new NutritionCalculator());
    }

    @Test
    void selectCandidates_allergenConflict_excludesComboDeterministically() {
        Allergen peanut = Allergen.builder().id(1).name("Đậu phộng").build();
        Product productWithPeanut = Product.builder().productId(101).productName("Bơ đậu phộng").build();
        ProductAllergen pa = ProductAllergen.builder().product(productWithPeanut).allergen(peanut).build();
        productWithPeanut.setProductAllergens(List.of(pa));

        Product cleanProduct = Product.builder().productId(102).productName("Khoai lang").build();
        cleanProduct.setProductAllergens(Collections.emptyList());

        User activeShop = User.builder().id(1).shopActive(true).build();

        BuildCombo comboAllergic = BuildCombo.builder()
                .comboId(1)
                .comboName("Combo Bơ Đậu Phộng")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .price(new BigDecimal("50000"))
                .mealType(MealType.BREAKFAST)
                .productCombos(List.of(ProductCombo.builder().product(productWithPeanut).build()))
                .build();

        BuildCombo comboClean = BuildCombo.builder()
                .comboId(2)
                .comboName("Combo Khoai Lang Luộc")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .price(new BigDecimal("30000"))
                .mealType(MealType.BREAKFAST)
                .productCombos(List.of(ProductCombo.builder().product(cleanProduct).build()))
                .build();

        List<CandidateComboDto> candidates = selector.selectCandidates(
                List.of(comboAllergic, comboClean),
                List.of(peanut),
                DietPreference.NON_VEGETARIAN,
                Set.of(MealType.BREAKFAST),
                Map.of(),
                50
        );

        assertEquals(1, candidates.size());
        assertEquals(2, candidates.get(0).getComboId(), "Must exclude combo containing peanut allergen");
    }

    @Test
    void selectCandidates_outOfStockOrInactive_excluded() {
        User activeShop = User.builder().id(1).shopActive(true).build();
        User inactiveShop = User.builder().id(2).shopActive(false).build();

        BuildCombo outOfStock = BuildCombo.builder()
                .comboId(1)
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(5)
                .soldQuantity(5)
                .build();

        BuildCombo inactiveShopCombo = BuildCombo.builder()
                .comboId(2)
                .status("ACTIVE")
                .shop(inactiveShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .build();

        BuildCombo inactiveStatusCombo = BuildCombo.builder()
                .comboId(3)
                .status("INACTIVE")
                .shop(activeShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .build();

        List<CandidateComboDto> candidates = selector.selectCandidates(
                List.of(outOfStock, inactiveShopCombo, inactiveStatusCombo),
                List.of(),
                DietPreference.NON_VEGETARIAN,
                null,
                Map.of(),
                50
        );

        assertTrue(candidates.isEmpty(), "Must exclude out-of-stock and inactive combos");
    }

    @Test
    void selectCandidates_whenExceedingMaxCandidates_balancesAcrossMealTypes() {
        User activeShop = User.builder().id(1).shopActive(true).build();
        java.util.List<BuildCombo> all = new java.util.ArrayList<>();
        // 8 LUNCH combos first, followed by 4 BREAKFAST combos at the tail
        for (int i = 1; i <= 8; i++) {
            all.add(BuildCombo.builder()
                    .comboId(i)
                    .comboName("Lunch " + i)
                    .status("ACTIVE")
                    .shop(activeShop)
                    .totalQuantity(10)
                    .soldQuantity(0)
                    .price(new BigDecimal("60000"))
                    .mealType(MealType.LUNCH)
                    .productCombos(Collections.emptyList())
                    .build());
        }
        for (int i = 9; i <= 12; i++) {
            all.add(BuildCombo.builder()
                    .comboId(i)
                    .comboName("Breakfast " + i)
                    .status("ACTIVE")
                    .shop(activeShop)
                    .totalQuantity(10)
                    .soldQuantity(0)
                    .price(new BigDecimal("45000"))
                    .mealType(MealType.BREAKFAST)
                    .productCombos(Collections.emptyList())
                    .build());
        }

        List<CandidateComboDto> candidates = selector.selectCandidates(
                all,
                List.of(),
                DietPreference.NON_VEGETARIAN,
                Set.of(MealType.BREAKFAST, MealType.LUNCH),
                Map.of(),
                6
        );

        assertEquals(6, candidates.size());
        long breakfastCount = candidates.stream().filter(c -> c.getMealType() == MealType.BREAKFAST).count();
        long lunchCount = candidates.stream().filter(c -> c.getMealType() == MealType.LUNCH).count();
        assertEquals(3, breakfastCount, "Balanced round-robin must preserve BREAKFAST candidates");
        assertEquals(3, lunchCount, "Balanced round-robin must preserve LUNCH candidates");
    }
}
