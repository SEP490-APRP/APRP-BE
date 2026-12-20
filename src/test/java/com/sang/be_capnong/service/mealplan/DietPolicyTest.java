package com.sang.be_capnong.service.mealplan;

import com.sang.be_capnong.entity.BuildCombo;
import com.sang.be_capnong.entity.Product;
import com.sang.be_capnong.entity.ProductCombo;
import com.sang.be_capnong.enums.DietPreference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DietPolicyTest {

    private DietPolicy dietPolicy;

    @BeforeEach
    void setUp() {
        dietPolicy = new ConfigurableDietPolicyImpl();
    }

    @Test
    void nonVegetarian_allowsAll() {
        Product p = Product.builder().productName("Thịt bò Úc").build();
        ProductCombo pc = ProductCombo.builder().product(p).build();
        BuildCombo combo = BuildCombo.builder().productCombos(List.of(pc)).build();

        assertTrue(dietPolicy.isCompatible(combo, DietPreference.NON_VEGETARIAN));
        assertTrue(dietPolicy.isCompatible(combo, null));
    }

    @Test
    void vegetarian_rejectsMeatAndSeafood() {
        Product meat = Product.builder().productName("Thịt heo nạc").build();
        Product fish = Product.builder().productName("Cá hồi phi lê").build();
        Product veg = Product.builder().productName("Đậu phụ non").build();

        BuildCombo comboMeat = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(meat).build())).build();
        BuildCombo comboFish = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(fish).build())).build();
        BuildCombo comboTofu = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(veg).build())).build();

        assertFalse(dietPolicy.isCompatible(comboMeat, DietPreference.VEGETARIAN));
        assertFalse(dietPolicy.isCompatible(comboFish, DietPreference.VEGETARIAN));
        assertTrue(dietPolicy.isCompatible(comboTofu, DietPreference.VEGETARIAN));
    }

    @Test
    void vegan_rejectsDairyAndEggs() {
        Product egg = Product.builder().productName("Trứng gà ta").build();
        Product milk = Product.builder().productName("Phô mai lát").build();
        Product spinach = Product.builder().productName("Rau bina").build();

        BuildCombo comboEgg = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(egg).build())).build();
        BuildCombo comboMilk = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(milk).build())).build();
        BuildCombo comboSpinach = BuildCombo.builder().productCombos(List.of(ProductCombo.builder().product(spinach).build())).build();

        assertFalse(dietPolicy.isCompatible(comboEgg, DietPreference.VEGAN));
        assertFalse(dietPolicy.isCompatible(comboMilk, DietPreference.VEGAN));
        assertTrue(dietPolicy.isCompatible(comboSpinach, DietPreference.VEGAN));
    }
}
