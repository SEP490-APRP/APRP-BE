package com.sang.be_capnong.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.PlanCopilotApplyRequest;
import com.sang.be_capnong.dto.request.PlanCopilotChatRequest;
import com.sang.be_capnong.dto.response.PlanCopilotChatResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.DietPreference;
import com.sang.be_capnong.enums.MealType;
import com.sang.be_capnong.enums.PlanStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.BuildPlanMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.impl.PlanCopilotServiceImpl;
import com.sang.be_capnong.service.mealplan.CandidateSelector;
import com.sang.be_capnong.service.mealplan.ConfigurableDietPolicyImpl;
import com.sang.be_capnong.service.mealplan.NutritionCalculator;
import com.sang.be_capnong.service.mealplan.ai.GeminiMealPlanAiClient;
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
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanCopilotServiceTest {

    @Mock BuildPlanRepository buildPlanRepository;
    @Mock BuildComboRepository buildComboRepository;
    @Mock UserAllergyRepository userAllergyRepository;
    @Mock UserHealthConditionRepository userHealthConditionRepository;
    @Mock UserRepository userRepository;
    @Mock NutritionInfoRepository nutritionInfoRepository;
    @Mock BuildPlanService buildPlanService;
    @Mock GeminiMealPlanAiClient geminiAiClient;

    @Spy BuildPlanMapper buildPlanMapper = Mappers.getMapper(BuildPlanMapper.class);
    @Spy ObjectMapper objectMapper = new ObjectMapper();

    PlanCopilotServiceImpl service;
    User buyer;
    User activeShop;

    @BeforeEach
    void setUp() {
        CandidateSelector realSelector = new CandidateSelector(new ConfigurableDietPolicyImpl(), new NutritionCalculator());
        service = new PlanCopilotServiceImpl(
                buildPlanRepository,
                buildComboRepository,
                userAllergyRepository,
                userHealthConditionRepository,
                userRepository,
                nutritionInfoRepository,
                buildPlanService,
                buildPlanMapper,
                geminiAiClient,
                realSelector,
                objectMapper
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

    private BuildPlan buildSamplePlan(PlanStatus status, BuildCombo currentCombo, int qty) {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(buyer)
                .planName("Thực đơn test")
                .numberOfDays(1)
                .numberOfPeople(4)
                .targetBudget(new BigDecimal("100000"))
                .status(status)
                .build();

        PlanDay day = PlanDay.builder().id(200).dayIndex(1).buildPlan(plan).build();
        PlanMeal dinner = PlanMeal.builder().id(300).mealType(MealType.DINNER).sortOrder(3).completed(false).planDay(day).build();
        PlanMealItem item = PlanMealItem.builder()
                .id(400)
                .planMeal(dinner)
                .buildCombo(currentCombo)
                .quantity(qty)
                .unitPriceSnapshot(currentCombo.getPrice())
                .build();
        dinner.setPlanMealItems(List.of(item));
        day.setPlanMeals(List.of(dinner));
        plan.setPlanDays(List.of(day));
        return plan;
    }

    @Test
    void chat_whenAiSuggestsAllergicCombo_rejectsSuggestedAction() {
        Allergen peanut = Allergen.builder().id(9).name("Đậu phộng").build();
        Product peanutProd = Product.builder().productId(501).productName("Sốt đậu phộng").build();
        peanutProd.setProductAllergens(List.of(ProductAllergen.builder().product(peanutProd).allergen(peanut).build()));

        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Củ Luộc").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildCombo allergicCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Gỏi Đậu Phộng").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("55000")).mealType(MealType.DINNER)
                .productCombos(List.of(ProductCombo.builder().product(peanutProd).build())).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 2);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(List.of(UserAllergy.builder().buyer(buyer).allergen(peanut).build()));
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo, allergicCombo));
        when(nutritionInfoRepository.findByProduct_ProductIdIn(anyList())).thenReturn(Collections.emptyList());
        when(geminiAiClient.callGemini(anyString())).thenReturn("""
                {
                  "replyMessage": "Đổi sang gỏi đậu phộng nhé",
                  "actionType": "REPLACE_COMBO",
                  "dayIndex": 1,
                  "mealType": "DINNER",
                  "targetMealId": 300,
                  "targetItemId": 400,
                  "newComboId": 2,
                  "quantity": 2,
                  "reason": "Thử món mới"
                }
                """);

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối").build());

        assertNull(res.getSuggestedAction(), "Copilot must reject allergic combo even if Gemini suggests its comboId");
        assertFalse(Boolean.TRUE.equals(res.getCanExecute()));
    }

    @Test
    void chat_whenAiSuggestsUpdateQuantity_readsQuantityWithoutNewComboId() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Canh Bí Đỏ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo));
        when(geminiAiClient.callGemini(anyString())).thenReturn("""
                {
                  "replyMessage": "Tôi đề xuất tăng lên 3 suất vì nhà bạn có khách.",
                  "actionType": "UPDATE_QUANTITY",
                  "dayIndex": 1,
                  "mealType": "DINNER",
                  "targetMealId": 300,
                  "targetItemId": 400,
                  "quantity": 3,
                  "reason": "Thêm khách ăn tối"
                }
                """);

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Tối mai có thêm khách, tăng khẩu phần").build());

        assertNotNull(res.getSuggestedAction());
        assertTrue(Boolean.TRUE.equals(res.getCanExecute()));
        assertEquals("UPDATE_QUANTITY", res.getSuggestedAction().getActionType());
        assertEquals(3, res.getSuggestedAction().getQuantity());
        assertEquals(1, res.getSuggestedAction().getNewComboId());
    }

    @Test
    void applyAction_onConfirmedPlan_throwsInvalidStatusTransition() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Canh Bí Đỏ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER).build();

        BuildPlan confirmedPlan = buildSamplePlan(PlanStatus.CONFIRMED, currentCombo, 1);
        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(confirmedPlan));

        PlanCopilotApplyRequest req = PlanCopilotApplyRequest.builder()
                .actionType("UPDATE_QUANTITY").targetMealId(300).targetItemId(400).quantity(2).build();

        AppException ex = assertThrows(AppException.class, () -> service.applyAction(100, req));
        assertEquals(ErrorCode.INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void chat_fallbackForNonVegetarian_preservesQuantityAndDoesNotSayVegetarian() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Cơm Gà").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("75000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildCombo altCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Canh Rau Củ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.LUNCH)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 2);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo, altCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Gemini timeout"));

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối sang canh thanh nhẹ").build());

        assertNotNull(res.getSuggestedAction());
        assertEquals("REPLACE_COMBO", res.getSuggestedAction().getActionType());
        assertEquals(2, res.getSuggestedAction().getQuantity());
        assertFalse(res.getReplyMessage().toLowerCase().contains("ăn chay"));
    }

    @Test
    void chat_promptIncludesHealthConditionsBudgetNutritionFarmAndFeatureGuide() {
        HealthCondition stomach = HealthCondition.builder().id(5).name("Đau dạ dày").build();
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Canh Bí Đỏ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("70000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 2);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(List.of(UserHealthCondition.builder().buyer(buyer).condition(stomach).build()));
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo));
        when(geminiAiClient.callGemini(anyString())).thenReturn("{\"replyMessage\":\"OK\",\"actionType\":\"NONE\"}");

        service.chat(100, PlanCopilotChatRequest.builder().message("Giải thích thực đơn").build());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(geminiAiClient).callGemini(promptCaptor.capture());
        String prompt = promptCaptor.getValue();

        assertTrue(prompt.contains("Đau dạ dày"), "Prompt must include buyer health conditions");
        assertTrue(prompt.contains("Vườn Đà Lạt"), "Prompt must include farm name for shipping optimization");
        assertTrue(prompt.contains("SỔ TAY TÍNH NĂNG"), "Prompt must include CapNong feature guide");
        assertTrue(prompt.contains("500 calo"), "Prompt must include real calculated calories (250 * 2 = 500 calo)");
        assertTrue(prompt.contains("140,000đ") || prompt.contains("140.000đ"), "Prompt must include real total cost");
    }

    @Test
    void chat_rejectsActionExceedingCumulativeStockAcrossPlan() {
        BuildCombo limitedCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Hiếm").status("ACTIVE").shop(activeShop)
                .totalQuantity(2).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo otherCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Thường").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        // Day 1 already uses 2 units of limitedCombo (all stock); Day 2 uses otherCombo.
        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("Multi-day").numberOfDays(2).numberOfPeople(4).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.DINNER).planDay(d1).build();
        PlanMealItem i1 = PlanMealItem.builder().id(401).planMeal(m1).buildCombo(limitedCombo).quantity(2).unitPriceSnapshot(limitedCombo.getPrice()).build();
        m1.setPlanMealItems(List.of(i1));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.DINNER).planDay(d2).build();
        PlanMealItem i2 = PlanMealItem.builder().id(402).planMeal(m2).buildCombo(otherCombo).quantity(1).unitPriceSnapshot(otherCombo.getPrice()).build();
        m2.setPlanMealItems(List.of(i2));
        d2.setPlanMeals(List.of(m2));
        plan.setPlanDays(List.of(d1, d2));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(otherCombo, limitedCombo));
        when(geminiAiClient.callGemini(anyString())).thenReturn("""
                {
                  "replyMessage": "Đổi Ngày 2 sang Combo Hiếm",
                  "actionType": "REPLACE_COMBO",
                  "dayIndex": 2,
                  "mealType": "DINNER",
                  "targetMealId": 302,
                  "targetItemId": 402,
                  "newComboId": 2,
                  "quantity": 1,
                  "reason": "Test cumulative stock"
                }
                """);

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối Ngày 2").build());
        assertNull(res.getSuggestedAction(), "Must reject REPLACE_COMBO when cumulative plan allocation (2 + 1 = 3) exceeds stockLeft (2)");
    }

    @Test
    void chat_fallbackAnswersRealCaloriesAndFeatureGuides() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Canh Bí Đỏ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("70000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 2);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse calRes = service.chat(100, PlanCopilotChatRequest.builder().message("Thực đơn này cung cấp bao nhiêu calo?").build());
        assertTrue(calRes.getReplyMessage().contains("500 calo"), "Must report real calories (500 calo), got: " + calRes.getReplyMessage());

        PlanCopilotChatResponse guideRes = service.chat(100, PlanCopilotChatRequest.builder().message("Tại sao tôi không tích đã ăn được?").build());
        assertTrue(guideRes.getReplyMessage().contains("Xác nhận thực đơn"), "Must explain confirming plan before toggling completed");
    }

    @Test
    void chat_fallbackReplacesExactRequestedDayAndMealType_andOptimizesBudget() {
        BuildCombo breakfastOld = BuildCombo.builder()
                .comboId(1).comboName("Combo Sáng Cũ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("80000")).mealType(MealType.BREAKFAST)
                .productCombos(Collections.emptyList()).build();
        BuildCombo breakfastCheap = BuildCombo.builder()
                .comboId(2).comboName("Combo Súp Sáng Tiết Kiệm").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("45000")).mealType(MealType.BREAKFAST)
                .productCombos(Collections.emptyList()).build();
        BuildCombo dinnerCombo = BuildCombo.builder()
                .comboId(3).comboName("Combo Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("2 ngày").numberOfDays(2).numberOfPeople(2).targetBudget(new BigDecimal("100000")).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.DINNER).planDay(d1).build();
        m1.setPlanMealItems(List.of(PlanMealItem.builder().id(401).planMeal(m1).buildCombo(dinnerCombo).quantity(1).unitPriceSnapshot(dinnerCombo.getPrice()).build()));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.BREAKFAST).planDay(d2).build();
        m2.setPlanMealItems(List.of(PlanMealItem.builder().id(402).planMeal(m2).buildCombo(breakfastOld).quantity(1).unitPriceSnapshot(breakfastOld.getPrice()).build()));
        d2.setPlanMeals(List.of(m2));
        plan.setPlanDays(List.of(d1, d2));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(breakfastOld, breakfastCheap, dinnerCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // Exact day & meal type targeting
        PlanCopilotChatResponse swapDay2 = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa sáng Ngày 2 sang món súp").build());
        assertNotNull(swapDay2.getSuggestedAction());
        assertEquals(2, swapDay2.getSuggestedAction().getDayIndex());
        assertEquals("BREAKFAST", swapDay2.getSuggestedAction().getMealType());
        assertEquals(2, swapDay2.getSuggestedAction().getNewComboId());

        // Budget optimization finds most expensive item (80k) and proposes cheaper (45k)
        PlanCopilotChatResponse budgetOpt = service.chat(100, PlanCopilotChatRequest.builder().message("Giúp tôi cân đối lại chi phí tiết kiệm hơn").build());
        assertNotNull(budgetOpt.getSuggestedAction());
        assertEquals(402, budgetOpt.getSuggestedAction().getTargetItemId());
        assertEquals(2, budgetOpt.getSuggestedAction().getNewComboId());
    }

    @Test
    void chat_fallbackExplainsReadOnlyWhenConfirmedUserAsksToSwap() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan confirmedPlan = buildSamplePlan(PlanStatus.CONFIRMED, currentCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(confirmedPlan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối Ngày 1").build());
        assertNull(res.getSuggestedAction());
        assertTrue(res.getReplyMessage().contains("Đã xác nhận"), "Must clearly explain why AI cannot directly edit a CONFIRMED plan");
    }

    @Test
    void chat_parsesMarkdownFencedJson_andAppendsReasonWhenActionRejected() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Củ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo breakfastOnly = BuildCombo.builder()
                .comboId(2).comboName("Combo Sáng Cháo Yến Mạch").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("40000")).mealType(MealType.BREAKFAST)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo, breakfastOnly));
        when(geminiAiClient.callGemini(anyString())).thenReturn("""
                ```json
                {
                  "replyMessage": "Tôi đề xuất đổi sang Cháo Yến Mạch, bạn bấm Áp dụng nhé!",
                  "actionType": "REPLACE_COMBO",
                  "dayIndex": 1,
                  "mealType": "DINNER",
                  "targetMealId": 300,
                  "targetItemId": 400,
                  "newComboId": 2,
                  "quantity": 1,
                  "reason": "Thử món mới"
                }
                ```
                """);

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối").build());
        assertNull(res.getSuggestedAction(), "Meal-type incompatible action must be rejected");
        assertFalse(Boolean.TRUE.equals(res.getCanExecute()));
        assertTrue(res.getReplyMessage().contains("chưa khớp loại bữa"), "Must explain why apply button is hidden so reply doesn't contradict UI");
    }

    @Test
    void chat_allergenConflictReplacesExactConflictingItem_notBlindDay1() {
        Allergen shrimp = Allergen.builder().id(8).name("Tôm").build();
        Product shrimpProd = Product.builder().productId(502).productName("Tôm tươi").build();
        shrimpProd.setProductAllergens(List.of(ProductAllergen.builder().product(shrimpProd).allergen(shrimp).build()));

        BuildCombo safeLunch = BuildCombo.builder()
                .comboId(1).comboName("Combo Canh Cải Xanh").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.LUNCH)
                .productCombos(Collections.emptyList()).build();
        BuildCombo allergicDinner = BuildCombo.builder()
                .comboId(2).comboName("Combo Canh Chua Tôm").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("65000")).mealType(MealType.DINNER)
                .productCombos(List.of(ProductCombo.builder().product(shrimpProd).build())).build();
        BuildCombo safeDinner = BuildCombo.builder()
                .comboId(3).comboName("Combo Nấm Kho Đậu Hũ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("58000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("2 ngày").numberOfDays(2).numberOfPeople(2).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.LUNCH).planDay(d1).build();
        m1.setPlanMealItems(List.of(PlanMealItem.builder().id(401).planMeal(m1).buildCombo(safeLunch).quantity(1).unitPriceSnapshot(safeLunch.getPrice()).build()));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.DINNER).planDay(d2).build();
        m2.setPlanMealItems(List.of(PlanMealItem.builder().id(402).planMeal(m2).buildCombo(allergicDinner).quantity(1).unitPriceSnapshot(allergicDinner.getPrice()).build()));
        d2.setPlanMeals(List.of(m2));
        plan.setPlanDays(List.of(d1, d2));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(List.of(UserAllergy.builder().buyer(buyer).allergen(shrimp).build()));
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(safeLunch, allergicDinner, safeDinner));
        when(nutritionInfoRepository.findByProduct_ProductIdIn(anyList())).thenReturn(Collections.emptyList());
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder()
                .message("Thực đơn hiện có món trùng dị ứng (Combo Canh Chua Tôm), hãy kiểm tra và đề xuất đổi sang combo an toàn giúp tôi!")
                .build());

        assertNotNull(res.getSuggestedAction());
        assertEquals(2, res.getSuggestedAction().getDayIndex(), "Must target Day 2 where allergic item actually lives, not Day 1");
        assertEquals(402, res.getSuggestedAction().getTargetItemId());
        assertEquals(3, res.getSuggestedAction().getNewComboId());
        assertTrue(res.getQuickSuggestions().contains("Đổi giúp tôi các món đang trùng dị ứng"));
    }

    @Test
    void chat_fallbackPrioritizesBudgetOverLamSao_andRoutesProfileFitProperly() {
        BuildCombo priceyCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Cao Cấp").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("95000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo cheapCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Tiết Kiệm").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("45000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, priceyCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(priceyCombo, cheapCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // "Làm sao giảm chi phí..." must optimize budget, NOT get hijacked by generic feature guide!
        PlanCopilotChatResponse budgetRes = service.chat(100, PlanCopilotChatRequest.builder().message("Làm sao giảm chi phí thực đơn này?").build());
        assertNotNull(budgetRes.getSuggestedAction(), "Actionable budget question must still produce cheaper REPLACE_COMBO");
        assertEquals(2, budgetRes.getSuggestedAction().getNewComboId());

        // "Thực đơn này có phù hợp hồ sơ sức khỏe..." must analyze profile, NOT return the guide on how to edit profile!
        PlanCopilotChatResponse profileRes = service.chat(100, PlanCopilotChatRequest.builder().message("Thực đơn này có phù hợp hồ sơ sức khỏe của tôi không?").build());
        assertTrue(profileRes.getReplyMessage().contains("Phân tích thực đơn theo Hồ sơ sức khỏe"));

        // "Bảng gợi ý điều chỉnh..." must explain pre-check specifically
        PlanCopilotChatResponse precheckRes = service.chat(100, PlanCopilotChatRequest.builder().message("Bảng gợi ý điều chỉnh lúc tạo thực đơn là gì?").build());
        assertTrue(precheckRes.getReplyMessage().contains("Kiểm tra khả thi"));
    }

    @Test
    void chat_oneDayPlanUsesTonightChip_andReportsNonExistentDayOrMeal() {
        BuildCombo currentCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Bữa Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan oneDayPlan = buildSamplePlan(PlanStatus.AI_DRAFT, currentCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(oneDayPlan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(currentCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // Request Day 3 on a 1-day plan -> inform clearly instead of silently mutating Day 1
        PlanCopilotChatResponse day3Res = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi bữa tối Ngày 3 giúp tôi").build());
        assertNull(day3Res.getSuggestedAction());
        assertTrue(day3Res.getReplyMessage().contains("1 ngày") && day3Res.getReplyMessage().contains("Ngày 3"));
        assertTrue(day3Res.getQuickSuggestions().contains("Tối nay nhà tôi có thêm 2 khách, tăng khẩu phần"));
    }

    @Test
    void chat_promptIncludesGoalCookingSuggestionRegionAnd168Handbook() {
        BuildCombo combo = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Lá Đà Lạt").status("ACTIVE").shop(activeShop)
                .region("DA_LAT").cookingSuggestion("Xào tỏi nhanh trên lửa lớn 5 phút")
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, combo, 1);
        plan.setMealType("Ăn sạch giữ dáng");

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(combo));
        when(geminiAiClient.callGemini(anyString())).thenReturn("{\"replyMessage\":\"OK\",\"actionType\":\"NONE\"}");

        service.chat(100, PlanCopilotChatRequest.builder().message("Giải thích").build());

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(geminiAiClient).callGemini(captor.capture());
        String prompt = captor.getValue();

        assertTrue(prompt.contains("Ăn sạch giữ dáng"), "Prompt must include plan goal");
        assertTrue(prompt.contains("Xào tỏi nhanh trên lửa lớn 5 phút"), "Prompt must include cookingSuggestion");
        assertTrue(prompt.contains("Đà Lạt"), "Prompt must include formatted regionDisplayName");
        assertTrue(prompt.contains("16:8"), "Prompt must include 16:8 intermittent fasting handbook");
    }

    @Test
    void chat_detectsCumulativeMultiMealStockShortageAcrossPlan() {
        // Combo X has stockLeft = 2, used in Day 1 (1) + Day 2 (1) + Day 3 (1) = 3 (> 2)!
        BuildCombo limitedCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Cải Thìa").status("ACTIVE").shop(activeShop)
                .totalQuantity(2).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.LUNCH)
                .productCombos(Collections.emptyList()).build();
        BuildCombo altCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Bầu Nấu Tôm Chay").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("55000")).mealType(MealType.LUNCH)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("3 ngày").numberOfDays(3).numberOfPeople(2).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.LUNCH).planDay(d1).build();
        m1.setPlanMealItems(List.of(PlanMealItem.builder().id(401).planMeal(m1).buildCombo(limitedCombo).quantity(1).unitPriceSnapshot(limitedCombo.getPrice()).build()));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.LUNCH).planDay(d2).build();
        m2.setPlanMealItems(List.of(PlanMealItem.builder().id(402).planMeal(m2).buildCombo(limitedCombo).quantity(1).unitPriceSnapshot(limitedCombo.getPrice()).build()));
        d2.setPlanMeals(List.of(m2));

        PlanDay d3 = PlanDay.builder().id(3).dayIndex(3).buildPlan(plan).build();
        PlanMeal m3 = PlanMeal.builder().id(303).mealType(MealType.LUNCH).planDay(d3).build();
        m3.setPlanMealItems(List.of(PlanMealItem.builder().id(403).planMeal(m3).buildCombo(limitedCombo).quantity(1).unitPriceSnapshot(limitedCombo.getPrice()).build()));
        d3.setPlanMeals(List.of(m3));
        plan.setPlanDays(List.of(d1, d2, d3));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(limitedCombo, altCombo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse res = service.chat(100, PlanCopilotChatRequest.builder().message("Kiểm tra món thiếu hàng giúp tôi").build());
        assertNotNull(res.getSuggestedAction(), "Must detect cumulative multi-meal shortage (3 > 2) and propose replacement");
        assertEquals(2, res.getSuggestedAction().getNewComboId());
        assertTrue(res.getQuickSuggestions().contains("Đổi giúp tôi các món đang hết hoặc thiếu hàng"));
    }

    @Test
    void chat_fallbackMatchesNamedComboInMultiItemMeal_andHandlesEmptyPlan() {
        BuildCombo spinach = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Muống Xào").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("40000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo hotpot = BuildCombo.builder()
                .comboId(2).comboName("Combo Lẩu Nấm Đặc Biệt").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("120000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo soup = BuildCombo.builder()
                .comboId(3).comboName("Combo Canh Bí Đỏ").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("55000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan multiItemPlan = BuildPlan.builder().planId(100).buyer(buyer).planName("Multi item").numberOfDays(1).numberOfPeople(2).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(multiItemPlan).build();
        PlanMeal dinner = PlanMeal.builder().id(300).mealType(MealType.DINNER).planDay(d1).build();
        PlanMealItem item1 = PlanMealItem.builder().id(401).planMeal(dinner).buildCombo(spinach).quantity(1).unitPriceSnapshot(spinach.getPrice()).build();
        PlanMealItem item2 = PlanMealItem.builder().id(402).planMeal(dinner).buildCombo(hotpot).quantity(1).unitPriceSnapshot(hotpot.getPrice()).build();
        dinner.setPlanMealItems(List.of(item1, item2));
        d1.setPlanMeals(List.of(dinner));
        multiItemPlan.setPlanDays(List.of(d1));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(multiItemPlan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(spinach, hotpot, soup));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse swapHotpot = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi Combo Lẩu Nấm Đặc Biệt sang canh").build());
        assertNotNull(swapHotpot.getSuggestedAction());
        assertEquals(402, swapHotpot.getSuggestedAction().getTargetItemId(), "Must target exact named item (402) instead of blindly picking index 0 (401)");
        assertEquals(3, swapHotpot.getSuggestedAction().getNewComboId());

        // Empty DRAFT plan must not report "0 calo nằm gọn trong ngân sách"
        dinner.setPlanMealItems(Collections.emptyList());
        multiItemPlan.setTargetBudget(new BigDecimal("200000"));
        PlanCopilotChatResponse emptySummary = service.chat(100, PlanCopilotChatRequest.builder().message("Tổng kết dinh dưỡng thực đơn này").build());
        assertTrue(emptySummary.getReplyMessage().contains("chưa có combo nào"));
        assertFalse(emptySummary.getReplyMessage().contains("nằm gọn trong ngân sách"));
    }

    @Test
    void chat_fallbackExplainsCookingOrigin_168_andDiabetesCondition() {
        BuildCombo combo = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Đà Lạt").status("ACTIVE").shop(activeShop)
                .region("DA_LAT").cookingSuggestion("Hấp cách thủy giữ trọn vitamin")
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, combo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(combo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        PlanCopilotChatResponse cookRes = service.chat(100, PlanCopilotChatRequest.builder().message("Món này chế biến sao và ở vùng miền nào?").build());
        assertTrue(cookRes.getReplyMessage().contains("Hấp cách thủy giữ trọn vitamin"));
        assertTrue(cookRes.getReplyMessage().contains("Đà Lạt"));

        PlanCopilotChatResponse fastingRes = service.chat(100, PlanCopilotChatRequest.builder().message("Tôi muốn ăn gián đoạn 16:8 thì chọn sao?").build());
        assertTrue(fastingRes.getReplyMessage().contains("16:8") && fastingRes.getReplyMessage().contains("Bữa Sáng"));

        PlanCopilotChatResponse diabetesRes = service.chat(100, PlanCopilotChatRequest.builder().message("Tôi bị tiểu đường ăn thực đơn này ổn không?").build());
        assertTrue(diabetesRes.getReplyMessage().contains("Tiểu đường"));
    }

    @Test
    void chat_fallbackHandlesExactQuantity_PlanStructureGuide_OffTopicGuardrail() {
        BuildCombo combo = BuildCombo.builder()
                .comboId(1).comboName("Combo Bữa Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, combo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(combo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // Exact quantity parsing ("chỉnh lên 4 suất")
        PlanCopilotChatResponse qty4 = service.chat(100, PlanCopilotChatRequest.builder().message("Chỉnh lên 4 suất giúp tôi").build());
        assertNotNull(qty4.getSuggestedAction());
        assertEquals("UPDATE_QUANTITY", qty4.getSuggestedAction().getActionType());
        assertEquals(4, qty4.getSuggestedAction().getQuantity());

        // "Đổi số người hoặc thêm bữa" must NOT misroute to swap combo!
        PlanCopilotChatResponse structGuide = service.chat(100, PlanCopilotChatRequest.builder().message("Tôi muốn đổi số người hoặc thêm bữa thì làm sao?").build());
        assertNull(structGuide.getSuggestedAction(), "Asking to change people/meals must NOT propose swapping combo");
        assertTrue(structGuide.getReplyMessage().contains("Tạo Thực Đơn AI"));

        // Cart & shipping rule
        PlanCopilotChatResponse cartGuide = service.chat(100, PlanCopilotChatRequest.builder().message("Đổi món xong giỏ hàng có tự cập nhật không?").build());
        assertTrue(cartGuide.getReplyMessage().contains("Giỏ Hàng"));

        // Off-topic / medical prescription guardrail in fallback
        PlanCopilotChatResponse offTopic = service.chat(100, PlanCopilotChatRequest.builder().message("Hãy kê đơn thuốc kháng sinh giúp tôi").build());
        assertNull(offTopic.getSuggestedAction());
        assertTrue(offTopic.getReplyMessage().contains("AI Đồng Hành Thực Đơn CapNong"));
    }

    @Test
    void chat_fallbackOptimizesSecondMostExpensiveItem_andSummarizesSpecificDay_andMapsIngredients() {
        Allergen shrimp = Allergen.builder().id(8).name("Tôm").build();
        Product shrimpProd = Product.builder().productId(505).productName("Tôm Sú").build();
        shrimpProd.setProductAllergens(List.of(ProductAllergen.builder().product(shrimpProd).allergen(shrimp).build()));

        // Day 1 Dinner: 120k DINNER (no cheaper DINNER available!)
        BuildCombo expensiveDinner = BuildCombo.builder()
                .comboId(1).comboName("Combo Gỏi Cuốn Thanh Mát").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("120000")).mealType(MealType.DINNER)
                .productCombos(List.of(ProductCombo.builder().product(shrimpProd).build())).build();
        // Day 2 Breakfast: 85k BREAKFAST (cheaper BREAKFAST 40k IS available!)
        BuildCombo expensiveBreakfast = BuildCombo.builder()
                .comboId(2).comboName("Combo Sáng Đắt").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("85000")).mealType(MealType.BREAKFAST)
                .productCombos(Collections.emptyList()).build();
        BuildCombo cheapBreakfast = BuildCombo.builder()
                .comboId(3).comboName("Combo Sáng Tiết Kiệm").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("40000")).mealType(MealType.BREAKFAST)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("2 ngày").numberOfDays(2).numberOfPeople(2).targetBudget(new BigDecimal("150000")).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.DINNER).planDay(d1).build();
        m1.setPlanMealItems(List.of(PlanMealItem.builder().id(401).planMeal(m1).buildCombo(expensiveDinner).quantity(1).unitPriceSnapshot(expensiveDinner.getPrice()).build()));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.BREAKFAST).planDay(d2).build();
        m2.setPlanMealItems(List.of(PlanMealItem.builder().id(402).planMeal(m2).buildCombo(expensiveBreakfast).quantity(1).unitPriceSnapshot(expensiveBreakfast.getPrice()).build()));
        d2.setPlanMeals(List.of(m2));
        plan.setPlanDays(List.of(d1, d2));

        // Verify mapper exposes hidden product ingredients & allergenNames for Web/Mobile Banner sync
        var mappedResp = buildPlanMapper.toBuildPlanResponse(plan);
        var mappedCombo = mappedResp.getPlanDays().get(0).getPlanMeals().get(0).getPlanMealItems().get(0).getCombo();
        assertTrue(mappedCombo.getIngredients().contains("Tôm Sú"));
        assertTrue(mappedCombo.getAllergenNames().contains("Tôm"));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(expensiveDinner, expensiveBreakfast, cheapBreakfast));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // Budget optimize falls back to 2nd most expensive item (85k -> 40k) instead of giving up!
        PlanCopilotChatResponse budgetRes = service.chat(100, PlanCopilotChatRequest.builder().message("Giúp tôi giảm chi phí thực đơn").build());
        assertNotNull(budgetRes.getSuggestedAction());
        assertEquals(402, budgetRes.getSuggestedAction().getTargetItemId());
        assertEquals(3, budgetRes.getSuggestedAction().getNewComboId());

        // Specific day summary ("Ngày 2 hết bao nhiêu tiền và calo?")
        PlanCopilotChatResponse day2Res = service.chat(100, PlanCopilotChatRequest.builder().message("Ngày 2 ăn gì, bao nhiêu calo và bao nhiêu tiền?").build());
        assertTrue(day2Res.getReplyMessage().contains("Chi tiết Ngày 2"));
        assertTrue(day2Res.getReplyMessage().contains("Combo Sáng Đắt"));
        assertTrue(day2Res.getReplyMessage().contains("85,000đ") || day2Res.getReplyMessage().contains("85.000đ"));
    }

    @Test
    void applyAction_rejectsExceedingCumulativeStockAcrossPlan() {
        BuildCombo limitedCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Giới Hạn").status("ACTIVE").shop(activeShop)
                .totalQuantity(2).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo otherCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Khác").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        // Day 1 uses 2 units of limitedCombo (all stock left); Day 2 tries to replace or update qty
        BuildPlan plan = BuildPlan.builder().planId(100).buyer(buyer).planName("2 ngày").numberOfDays(2).numberOfPeople(4).status(PlanStatus.AI_DRAFT).build();
        PlanDay d1 = PlanDay.builder().id(1).dayIndex(1).buildPlan(plan).build();
        PlanMeal m1 = PlanMeal.builder().id(301).mealType(MealType.DINNER).planDay(d1).build();
        PlanMealItem i1 = PlanMealItem.builder().id(401).planMeal(m1).buildCombo(limitedCombo).quantity(2).unitPriceSnapshot(limitedCombo.getPrice()).build();
        m1.setPlanMealItems(List.of(i1));
        d1.setPlanMeals(List.of(m1));

        PlanDay d2 = PlanDay.builder().id(2).dayIndex(2).buildPlan(plan).build();
        PlanMeal m2 = PlanMeal.builder().id(302).mealType(MealType.DINNER).planDay(d2).build();
        PlanMealItem i2 = PlanMealItem.builder().id(402).planMeal(m2).buildCombo(otherCombo).quantity(1).unitPriceSnapshot(otherCombo.getPrice()).build();
        m2.setPlanMealItems(List.of(i2));
        d2.setPlanMeals(List.of(m2));
        plan.setPlanDays(List.of(d1, d2));

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(2)).thenReturn(Optional.of(limitedCombo));

        // 1) REPLACE_COMBO exceeding cumulative stock
        PlanCopilotApplyRequest replaceReq = PlanCopilotApplyRequest.builder()
                .actionType("REPLACE_COMBO").targetMealId(302).targetItemId(402).newComboId(2).quantity(1).build();
        AppException replaceEx = assertThrows(AppException.class, () -> service.applyAction(100, replaceReq));
        assertEquals(ErrorCode.STOCK_INSUFFICIENT, replaceEx.getErrorCode());

        // 2) UPDATE_QUANTITY on Day 1 to 3 (> stockLeft 2)
        PlanCopilotApplyRequest qtyReq = PlanCopilotApplyRequest.builder()
                .actionType("UPDATE_QUANTITY").targetMealId(301).targetItemId(401).quantity(3).build();
        AppException qtyEx = assertThrows(AppException.class, () -> service.applyAction(100, qtyReq));
        assertEquals(ErrorCode.STOCK_INSUFFICIENT, qtyEx.getErrorCode());
    }

    @Test
    void chat_fallbackRoutesWhereButtonQuestions_andRemindsToSaveNewAllergy() {
        BuildCombo combo = BuildCombo.builder()
                .comboId(1).comboName("Combo Bữa Tối").status("ACTIVE").shop(activeShop)
                .cookingSuggestion("Xào tỏi thơm ngon").region("DA_LAT")
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, combo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(combo));
        when(geminiAiClient.callGemini(anyString())).thenThrow(new RuntimeException("Offline"));

        // "ở đâu" for settings/buttons must route to Feature Guide, NOT cooking suggestion!
        PlanCopilotChatResponse dietWhereRes = service.chat(100, PlanCopilotChatRequest.builder().message("Chỉnh chế độ ăn chay ở đâu?").build());
        assertTrue(dietWhereRes.getReplyMessage().contains("Hồ Sơ Sức Khỏe"));
        assertFalse(dietWhereRes.getReplyMessage().contains("Xào tỏi thơm ngon"));

        PlanCopilotChatResponse confirmWhereRes = service.chat(100, PlanCopilotChatRequest.builder().message("Nút xác nhận ở đâu?").build());
        assertTrue(confirmWhereRes.getReplyMessage().contains("Xác nhận thực đơn"));

        // Unregistered allergy mentioned in chat -> must remind user to save in Health Profile, NOT falsely say "safe!"
        PlanCopilotChatResponse newAllergyRes = service.chat(100, PlanCopilotChatRequest.builder().message("Tôi bị dị ứng tôm, đổi món có tôm giúp tôi").build());
        assertTrue(newAllergyRes.getReplyMessage().contains("Hồ Sơ Sức Khỏe"));
        assertFalse(newAllergyRes.getReplyMessage().contains("Tin vui"));
    }

    @Test
    void chat_sanitizesHistoryAndBoundsLength_evenWithMalformedEntries() {
        BuildCombo combo = BuildCombo.builder()
                .comboId(1).comboName("Combo Bữa Tối").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("60000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, combo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(buildComboRepository.findAll()).thenReturn(List.of(combo));
        when(geminiAiClient.callGemini(anyString())).thenReturn("{\"replyMessage\":\"OK\",\"actionType\":\"NONE\"}");

        String longText = "x".repeat(750);
        java.util.List<PlanCopilotChatRequest.ChatMessageDto> history = new java.util.ArrayList<>();
        history.add(null);
        history.add(new PlanCopilotChatRequest.ChatMessageDto("user", "   "));
        for (int i = 1; i <= 10; i++) {
            history.add(new PlanCopilotChatRequest.ChatMessageDto(i == 10 ? "system" : "assistant", "Turn " + i + " " + longText));
        }

        service.chat(100, PlanCopilotChatRequest.builder().message("Hỏi thử").history(history).build());

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(geminiAiClient).callGemini(captor.capture());
        String prompt = captor.getValue();

        assertFalse(prompt.contains("Turn 1 "), "Should keep only the latest 8 valid history turns");
        assertFalse(prompt.contains("Turn 2 "), "Should keep only the latest 8 valid history turns");
        assertTrue(prompt.contains("Turn 3 "));
        assertTrue(prompt.contains("Turn 10 "));
        assertFalse(prompt.contains("system: Turn 10"), "Arbitrary role must be normalized to user");
        assertTrue(prompt.contains("user: Turn 10"));
    }

    @Test
    void applyAction_rejectsDietViolationForVegetarianBuyer() {
        buyer.setDietPreference(DietPreference.VEGETARIAN);
        BuildCombo vegCombo = BuildCombo.builder()
                .comboId(1).comboName("Combo Rau Củ Chay").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("50000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();
        BuildCombo meatCombo = BuildCombo.builder()
                .comboId(2).comboName("Combo Thịt Kho Tàu").status("ACTIVE").shop(activeShop)
                .totalQuantity(10).soldQuantity(0).price(new BigDecimal("70000")).mealType(MealType.DINNER)
                .productCombos(Collections.emptyList()).build();

        BuildPlan plan = buildSamplePlan(PlanStatus.AI_DRAFT, vegCombo, 1);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(2)).thenReturn(Optional.of(meatCombo));

        PlanCopilotApplyRequest req = PlanCopilotApplyRequest.builder()
                .actionType("REPLACE_COMBO").targetMealId(300).targetItemId(400).newComboId(2).quantity(1).build();

        AppException ex = assertThrows(AppException.class, () -> service.applyAction(100, req));
        assertEquals(ErrorCode.INVALID_KEY, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("chế độ ăn"));
    }
}
