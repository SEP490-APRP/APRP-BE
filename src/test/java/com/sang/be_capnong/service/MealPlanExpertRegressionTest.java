package com.sang.be_capnong.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.AddMealItemRequest;
import com.sang.be_capnong.dto.request.CartAddRequest;
import com.sang.be_capnong.dto.request.PlanHeaderUpdateRequest;
import com.sang.be_capnong.dto.request.PlanPreCheckRequest;
import com.sang.be_capnong.dto.response.BuildPlanResponse;
import com.sang.be_capnong.dto.response.PlanPreCheckResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.DietPreference;
import com.sang.be_capnong.enums.MealType;
import com.sang.be_capnong.enums.PlanStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.BuildPlanMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.impl.BuildPlanServiceImpl;
import com.sang.be_capnong.service.mealplan.*;
import com.sang.be_capnong.service.mealplan.ai.FakeMealPlanAiClient;
import com.sang.be_capnong.service.mealplan.ai.GenerationInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MealPlanExpertRegressionTest {

    @Mock BuildPlanRepository buildPlanRepository;
    @Mock PlanDayRepository planDayRepository;
    @Mock PlanMealRepository planMealRepository;
    @Mock PlanMealItemRepository planMealItemRepository;
    @Mock BuildComboRepository buildComboRepository;
    @Mock UserRepository userRepository;
    @Mock PlanGenerationRequestRepository planGenerationRequestRepository;
    @Mock UserAllergyRepository userAllergyRepository;
    @Mock UserHealthConditionRepository userHealthConditionRepository;
    @Mock NutritionInfoRepository nutritionInfoRepository;
    @Mock CartService cartService;

    @Spy FakeMealPlanAiClient fakeAiClient = new FakeMealPlanAiClient();
    @Spy PlanValidator planValidator = new PlanValidator();
    @Spy ObjectMapper objectMapper = new ObjectMapper();
    @Spy BuildPlanMapper buildPlanMapper = Mappers.getMapper(BuildPlanMapper.class);

    BuildPlanServiceImpl service;
    User buyer;
    User activeShop;

    @BeforeEach
    void setUp() {
        ConfigurableDietPolicyImpl dietPolicy = new ConfigurableDietPolicyImpl();
        CandidateSelector realSelector = new CandidateSelector(dietPolicy, new NutritionCalculator());
        service = new BuildPlanServiceImpl(
                buildPlanRepository,
                planDayRepository,
                planMealRepository,
                planMealItemRepository,
                buildComboRepository,
                userRepository,
                buildPlanMapper,
                dietPolicy,
                realSelector,
                planValidator,
                fakeAiClient,
                fakeAiClient,
                planGenerationRequestRepository,
                userAllergyRepository,
                userHealthConditionRepository,
                nutritionInfoRepository,
                objectMapper,
                cartService
        );

        buyer = User.builder()
                .id(1)
                .email("buyer@capnong.vn")
                .dietPreference(DietPreference.NON_VEGETARIAN)
                .build();

        activeShop = User.builder()
                .id(10)
                .shopName("Vườn Đà Lạt")
                .shopActive(true)
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of(new SimpleGrantedAuthority("ROLE_BUYER")))
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void fakeAiClient_respectsCumulativeStockAcrossDays() {
        CandidateComboDto rareCombo = CandidateComboDto.builder()
                .comboId(1)
                .name("Combo Rau Lá Tươi")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("50000"))
                .stockLeft(1)
                .shopId(10)
                .build();
        CandidateComboDto abundantCombo = CandidateComboDto.builder()
                .comboId(2)
                .name("Combo Củ Quả Bền Tươi")
                .mealType(MealType.LUNCH)
                .price(new BigDecimal("55000"))
                .stockLeft(5)
                .shopId(10)
                .build();

        GenerationInput input = GenerationInput.builder()
                .constraints(GenerationInput.Constraints.builder()
                        .numberOfDays(3)
                        .numberOfPeople(2)
                        .mealTypes(List.of(MealType.LUNCH))
                        .build())
                .buyer(GenerationInput.BuyerContext.builder().build())
                .candidates(List.of(rareCombo, abundantCombo))
                .build();

        GeneratedPlan generated = fakeAiClient.generatePlan(input);
        ValidationResult validation = planValidator.validate(
                generated,
                Map.of(1, rareCombo, 2, abundantCombo),
                3,
                null,
                List.of()
        );

        assertTrue(validation.isValid(), "Generated plan must never exceed cumulative stock across days: " + validation.getErrors());
        long rareCount = generated.getDays().stream()
                .flatMap(d -> d.getMeals().stream())
                .flatMap(m -> m.getItems().stream())
                .filter(i -> i.getComboId() == 1)
                .count();
        assertTrue(rareCount <= 1, "Combo with stockLeft=1 must be allocated at most once");
    }

    @Test
    void buildPlanMapper_aggregatesTotalCostEstimatedPriceAndNutritionByQuantity() {
        BuildCombo activeCombo = BuildCombo.builder()
                .comboId(11)
                .comboName("Combo Rau Củ")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(10)
                .soldQuantity(2)
                .price(new BigDecimal("60000"))
                .mealType(MealType.LUNCH)
                .build();

        User inactiveShop = User.builder().id(20).shopName("Shop Tạm Ngưng").shopActive(false).build();
        BuildCombo inactiveShopCombo = BuildCombo.builder()
                .comboId(12)
                .comboName("Combo Shop Tạm Ngưng")
                .status("ACTIVE")
                .shop(inactiveShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .price(new BigDecimal("50000"))
                .mealType(MealType.DINNER)
                .build();

        BuildPlan plan = BuildPlan.builder()
                .planId(500)
                .buyer(buyer)
                .planName("Test Mapper")
                .numberOfDays(1)
                .numberOfPeople(4)
                .status(PlanStatus.AI_DRAFT)
                .build();

        PlanDay day = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal lunch = PlanMeal.builder().id(10).mealType(MealType.LUNCH).planDay(day).build();
        PlanMeal dinner = PlanMeal.builder().id(11).mealType(MealType.DINNER).planDay(day).build();
        PlanMealItem item1 = PlanMealItem.builder().id(100).planMeal(lunch).buildCombo(activeCombo).quantity(2).unitPriceSnapshot(new BigDecimal("60000")).build();
        PlanMealItem item2 = PlanMealItem.builder().id(101).planMeal(dinner).buildCombo(inactiveShopCombo).quantity(1).unitPriceSnapshot(new BigDecimal("50000")).build();
        lunch.setPlanMealItems(List.of(item1));
        dinner.setPlanMealItems(List.of(item2));
        day.setPlanMeals(List.of(lunch, dinner));
        plan.setPlanDays(List.of(day));

        BuildPlanResponse res = buildPlanMapper.toBuildPlanResponse(plan);

        assertEquals(new BigDecimal("170000"), res.getTotalCost());
        assertEquals(new BigDecimal("170000"), res.getTotalEstimatedPrice());
        // Baseline 250 kcal * (2 + 1) = 750 kcal
        assertEquals(750.0, res.getTotalCalories());
        assertTrue(res.getTotalProtein() > 0);
        // Inactive shop combo must report remainingStock = 0 and inStock = false
        var dinnerItem = res.getPlanDays().get(0).getPlanMeals().get(1).getPlanMealItems().get(0);
        assertEquals(0, dinnerItem.getRemainingStock());
        assertFalse(Boolean.TRUE.equals(dinnerItem.getInStock()));
    }

    @Test
    void addMealItem_whenComboContainsBuyerAllergen_throwsAllergenConflict() {
        Allergen shrimp = Allergen.builder().id(7).name("Tôm").build();
        Product shrimpProd = Product.builder().productId(701).productName("Tôm khô").build();
        shrimpProd.setProductAllergens(List.of(ProductAllergen.builder().product(shrimpProd).allergen(shrimp).build()));

        BuildCombo shrimpCombo = BuildCombo.builder()
                .comboId(77)
                .comboName("Combo Canh Bầu Tôm Khô")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(10)
                .soldQuantity(0)
                .price(new BigDecimal("65000"))
                .mealType(MealType.DINNER)
                .productCombos(List.of(ProductCombo.builder().product(shrimpProd).build()))
                .build();

        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).status(PlanStatus.AI_DRAFT).build();
        PlanDay day = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal dinner = PlanMeal.builder().id(300).mealType(MealType.DINNER).planDay(day).planMealItems(new ArrayList<>()).build();
        day.setPlanMeals(List.of(dinner));
        plan.setPlanDays(List.of(day));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(77)).thenReturn(Optional.of(shrimpCombo));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(List.of(UserAllergy.builder().buyer(buyer).allergen(shrimp).build()));

        AddMealItemRequest req = new AddMealItemRequest(77, 1);
        AppException ex = assertThrows(AppException.class, () -> service.addMealItem(100, 300, req));
        assertEquals(ErrorCode.ALLERGEN_CONFLICT, ex.getErrorCode());
    }

    @Test
    void addPlanToCart_partialStockAddsAvailableQuantity_andZeroStockThrows() {
        BuildCombo partialCombo = BuildCombo.builder()
                .comboId(88)
                .comboName("Combo Gần Hết")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(5)
                .soldQuantity(3) // stockAvailable = 2, plan needs 3
                .price(new BigDecimal("60000"))
                .mealType(MealType.LUNCH)
                .build();

        BuildPlan plan = BuildPlan.builder().planId(200).buyer(buyer).planName("Partial").status(PlanStatus.CONFIRMED).build();
        PlanDay day = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal lunch = PlanMeal.builder().id(10).mealType(MealType.LUNCH).planDay(day).build();
        PlanMealItem item = PlanMealItem.builder().id(1).planMeal(lunch).buildCombo(partialCombo).quantity(3).unitPriceSnapshot(new BigDecimal("60000")).build();
        lunch.setPlanMealItems(List.of(item));
        day.setPlanMeals(List.of(lunch));
        plan.setPlanDays(List.of(day));

        when(buildPlanRepository.findById(200)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(88)).thenReturn(Optional.of(partialCombo));

        service.addPlanToCart(200);

        ArgumentCaptor<CartAddRequest> captor = ArgumentCaptor.forClass(CartAddRequest.class);
        verify(cartService, times(1)).addToCart(captor.capture());
        assertEquals(2, captor.getValue().getQuantity(), "Must add available stock (2) instead of skipping partial-stock combo");

        // Now mark combo completely out of stock -> must throw OUT_OF_STOCK instead of silently returning 200
        partialCombo.setSoldQuantity(5);
        AppException ex = assertThrows(AppException.class, () -> service.addPlanToCart(200));
        assertEquals(ErrorCode.OUT_OF_STOCK, ex.getErrorCode());
    }

    @Test
    void addPlanToCart_whenExistingCartPlusPlanExceedsStock_throwsClearComboMessage() {
        BuildCombo limitedCombo = BuildCombo.builder()
                .comboId(88)
                .comboName("Combo Gần Hết")
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(5)
                .soldQuantity(1) // stockAvailable = 4
                .price(new BigDecimal("60000"))
                .mealType(MealType.LUNCH)
                .build();

        BuildPlan plan = BuildPlan.builder().planId(200).buyer(buyer).planName("Check Cart").status(PlanStatus.CONFIRMED).build();
        PlanDay day = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal lunch = PlanMeal.builder().id(10).mealType(MealType.LUNCH).planDay(day).build();
        PlanMealItem item = PlanMealItem.builder().id(1).planMeal(lunch).buildCombo(limitedCombo).quantity(2).unitPriceSnapshot(new BigDecimal("60000")).build();
        lunch.setPlanMealItems(List.of(item));
        day.setPlanMeals(List.of(lunch));
        plan.setPlanDays(List.of(day));

        com.sang.be_capnong.dto.response.CartResponse existingCart = com.sang.be_capnong.dto.response.CartResponse.builder()
                .cartId(1)
                .shopCarts(List.of(com.sang.be_capnong.dto.response.ShopCartResponse.builder()
                        .shopId(10)
                        .items(List.of(com.sang.be_capnong.dto.response.CartItemResponse.builder()
                                .cartItemId(9)
                                .itemType("BUILD_COMBO")
                                .itemId(88)
                                .quantity(3) // 3 in cart + 2 in plan = 5 > 4 available
                                .build()))
                        .build()))
                .build();

        when(buildPlanRepository.findById(200)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(88)).thenReturn(Optional.of(limitedCombo));
        when(cartService.getMyCart()).thenReturn(existingCart);

        AppException ex = assertThrows(AppException.class, () -> service.addPlanToCart(200));
        assertEquals(ErrorCode.OUT_OF_STOCK, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("Combo Gần Hết"));
        assertTrue(ex.getMessage().contains("3"));
        verify(cartService, never()).addToCart(any());
    }

    @Test
    void preCheckPlan_sevenDaysLowBudget_includesHybridOptionAlongsideReduceDays() {
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());

        BuildCombo breakfast = BuildCombo.builder()
                .comboId(1).comboName("Sáng").status("ACTIVE").shop(activeShop)
                .totalQuantity(20).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.BREAKFAST).build();
        BuildCombo lunch = BuildCombo.builder()
                .comboId(2).comboName("Trưa").status("ACTIVE").shop(activeShop)
                .totalQuantity(20).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.LUNCH).build();
        BuildCombo dinner = BuildCombo.builder()
                .comboId(3).comboName("Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(20).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER).build();
        when(buildComboRepository.findAll()).thenReturn(List.of(breakfast, lunch, dinner));

        PlanPreCheckRequest req = new PlanPreCheckRequest();
        req.setNumberOfDays(7);
        req.setNumberOfPeople(2);
        req.setTargetBudget(new BigDecimal("250000")); // Fits 1 day x 3 meals (170k) AND 2 days x 2 meals (240k)!
        req.setMealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER));

        PlanPreCheckResponse res = service.preCheckPlan(req);

        assertTrue(res.getHasBudgetWarning());
        assertTrue(res.getScenarios().stream().anyMatch(s -> "REDUCE_DAYS".equals(s.getScenarioKey())),
                "Should include REDUCE_DAYS (1 day x 3 meals)");
        assertTrue(res.getScenarios().stream().anyMatch(s -> "HYBRID_EXTEND_DAYS".equals(s.getScenarioKey()) && s.getSuggestedDays() == 2),
                "Should ALSO surface 2 days x 2 meals hybrid option alongside 1 day x 3 meals");
    }

    @Test
    void dietPolicy_blocksMixedProduceAndSeafoodAndComboNameMeat_whileAllowingTrueVegan() {
        ConfigurableDietPolicyImpl policy = new ConfigurableDietPolicyImpl();

        BuildCombo vegWithShrimp = BuildCombo.builder()
                .comboId(1)
                .comboName("Combo Canh Rau Cải")
                .productCombos(List.of(
                        ProductCombo.builder().product(Product.builder().productId(1).productName("Canh rau cải nấu tôm khô").build()).build()
                ))
                .build();
        BuildCombo tomatoWithSalmon = BuildCombo.builder()
                .comboId(2)
                .comboName("Combo Cà Chua")
                .productCombos(List.of(
                        ProductCombo.builder().product(Product.builder().productId(2).productName("Cà chua nhồi cá hồi").build()).build()
                ))
                .build();
        BuildCombo comboNameSeafood = BuildCombo.builder()
                .comboId(3)
                .comboName("Combo Lẩu Cá Hồi Tôm Tươi")
                .productCombos(Collections.emptyList())
                .build();
        BuildCombo pureVegan = BuildCombo.builder()
                .comboId(4)
                .comboName("Combo Canh Cà Chua Đậu Hũ Bông Cải")
                .productCombos(List.of(
                        ProductCombo.builder().product(Product.builder().productId(4).productName("Cà chua bi & bông cải xanh").build()).build(),
                        ProductCombo.builder().product(Product.builder().productId(5).productName("Chả lụa chay").build()).build()
                ))
                .build();

        assertFalse(policy.isCompatible(vegWithShrimp, DietPreference.VEGETARIAN), "Rau cải nấu tôm khô must be blocked for vegetarian");
        assertFalse(policy.isCompatible(tomatoWithSalmon, DietPreference.VEGAN), "Cà chua nhồi cá hồi must be blocked for vegan");
        assertFalse(policy.isCompatible(comboNameSeafood, DietPreference.VEGETARIAN), "Combo name containing cá hồi / tôm tươi must be blocked");
        assertTrue(policy.isCompatible(pureVegan, DietPreference.VEGAN), "Pure plant produce + chả lụa chay must be allowed for vegan");
    }

    @Test
    void updatePlanHeader_onArchivedPlan_throwsPlanAlreadyArchived() {
        BuildPlan archived = BuildPlan.builder()
                .planId(300)
                .buyer(buyer)
                .planName("Old Archived")
                .status(PlanStatus.ARCHIVED)
                .build();
        when(buildPlanRepository.findById(300)).thenReturn(Optional.of(archived));

        PlanHeaderUpdateRequest req = new PlanHeaderUpdateRequest();
        req.setPlanName("New Name");

        AppException ex = assertThrows(AppException.class, () -> service.updatePlanHeader(300, req));
        assertEquals(ErrorCode.PLAN_ALREADY_ARCHIVED, ex.getErrorCode());
    }

    @Test
    void buildPlanMapper_sortsDaysAndMealsDeterministically() {
        BuildPlan plan = BuildPlan.builder().planId(600).buyer(buyer).status(PlanStatus.AI_DRAFT).build();
        PlanDay day3 = PlanDay.builder().id(3).dayIndex(3).buildPlan(plan).planMeals(Collections.emptyList()).build();
        PlanDay day1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal dinner = PlanMeal.builder().id(20).mealType(MealType.DINNER).sortOrder(3).planDay(day1).planMealItems(Collections.emptyList()).build();
        PlanMeal breakfast = PlanMeal.builder().id(10).mealType(MealType.BREAKFAST).sortOrder(1).planDay(day1).planMealItems(Collections.emptyList()).build();
        PlanMeal lunch = PlanMeal.builder().id(15).mealType(MealType.LUNCH).sortOrder(2).planDay(day1).planMealItems(Collections.emptyList()).build();
        day1.setPlanMeals(List.of(dinner, lunch, breakfast));
        plan.setPlanDays(List.of(day3, day1));

        BuildPlanResponse res = buildPlanMapper.toBuildPlanResponse(plan);
        assertEquals(1, res.getPlanDays().get(0).getDayIndex());
        assertEquals(3, res.getPlanDays().get(1).getDayIndex());
        assertEquals(MealType.BREAKFAST, res.getPlanDays().get(0).getPlanMeals().get(0).getMealType());
        assertEquals(MealType.LUNCH, res.getPlanDays().get(0).getPlanMeals().get(1).getMealType());
        assertEquals(MealType.DINNER, res.getPlanDays().get(0).getPlanMeals().get(2).getMealType());
    }

    @Test
    void buildPlanMapper_localizesLegacyEnglishPlanNameAndComboTypes() {
        assertEquals("Thực Đơn Ăn Chay 3 Ngày (Bản nháp AI)",
                buildPlanMapper.formatPlanNameDisplay("Thực Đơn Ăn Chay 3 Ngày (AI Draft)"));
        assertEquals("Kế Hoạch Ăn Sạch 7 Ngày",
                buildPlanMapper.formatPlanNameDisplay("Kế Hoạch Eat Clean 7 Ngày"));
        assertEquals("Gói Gia Đình", buildPlanMapper.formatComboTypeDisplay("BULK"));
        assertEquals("Rau Trộn Ăn Sạch", buildPlanMapper.formatComboTypeDisplay("Salad Eat Clean"));
    }
}
