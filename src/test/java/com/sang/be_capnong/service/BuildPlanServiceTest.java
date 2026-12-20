package com.sang.be_capnong.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.response.BuildPlanResponse;
import com.sang.be_capnong.dto.response.PlanMealResponse;
import com.sang.be_capnong.dto.response.ShoppingListResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.MealType;
import com.sang.be_capnong.enums.PlanSource;
import com.sang.be_capnong.enums.PlanStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.BuildPlanMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.impl.BuildPlanServiceImpl;
import com.sang.be_capnong.service.mealplan.CandidateSelector;
import com.sang.be_capnong.service.mealplan.PlanValidator;
import com.sang.be_capnong.service.mealplan.ai.FakeMealPlanAiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BuildPlanServiceTest {

    @Mock
    BuildPlanRepository buildPlanRepository;
    @Mock
    PlanDayRepository planDayRepository;
    @Mock
    PlanMealRepository planMealRepository;
    @Mock
    PlanMealItemRepository planMealItemRepository;
    @Mock
    BuildComboRepository buildComboRepository;
    @Mock
    UserRepository userRepository;
    @Mock
    CandidateSelector candidateSelector;
    @Mock
    PlanValidator planValidator;
    @Mock
    PlanGenerationRequestRepository planGenerationRequestRepository;
    @Mock
    UserAllergyRepository userAllergyRepository;
    @Mock
    UserHealthConditionRepository userHealthConditionRepository;
    @Mock
    NutritionInfoRepository nutritionInfoRepository;
    @Mock
    CartService cartService;
    @Mock
    com.sang.be_capnong.service.mealplan.DietPolicy dietPolicy;

    @Spy
    FakeMealPlanAiClient fakeMealPlanAiClient = new FakeMealPlanAiClient();
    @Spy
    ObjectMapper objectMapper = new ObjectMapper();
    @Spy
    BuildPlanMapper buildPlanMapper = Mappers.getMapper(BuildPlanMapper.class);

    BuildPlanServiceImpl buildPlanService;

    User mockBuyer;

    @BeforeEach
    void setUp() {
        buildPlanService = new BuildPlanServiceImpl(
                buildPlanRepository,
                planDayRepository,
                planMealRepository,
                planMealItemRepository,
                buildComboRepository,
                userRepository,
                buildPlanMapper,
                dietPolicy,
                candidateSelector,
                planValidator,
                fakeMealPlanAiClient,
                fakeMealPlanAiClient,
                planGenerationRequestRepository,
                userAllergyRepository,
                userHealthConditionRepository,
                nutritionInfoRepository,
                objectMapper,
                cartService
        );

        mockBuyer = User.builder()
                .id(1)
                .email("buyer@test.com")
                .dietPreference(com.sang.be_capnong.enums.DietPreference.VEGETARIAN)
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
    void confirmPlan_transitionsFromAiDraftToConfirmed() {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(mockBuyer)
                .status(PlanStatus.AI_DRAFT)
                .source(PlanSource.AI)
                .build();

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildPlanRepository.save(any(BuildPlan.class))).thenAnswer(i -> i.getArgument(0));

        BuildPlanResponse response = buildPlanService.confirmPlan(100);

        assertEquals(PlanStatus.CONFIRMED, plan.getStatus());
        assertNotNull(response);
    }

    @Test
    void confirmPlan_invalidStatus_throwsException() {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(mockBuyer)
                .status(PlanStatus.ARCHIVED)
                .build();

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));

        AppException ex = assertThrows(AppException.class, () -> buildPlanService.confirmPlan(100));
        assertEquals(ErrorCode.INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void archivePlan_transitionsFromConfirmedToArchived() {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(mockBuyer)
                .status(PlanStatus.CONFIRMED)
                .build();

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildPlanRepository.save(any(BuildPlan.class))).thenAnswer(i -> i.getArgument(0));

        BuildPlanResponse response = buildPlanService.archivePlan(100);

        assertEquals(PlanStatus.ARCHIVED, plan.getStatus());
        assertNotNull(response);
    }

    @Test
    void toggleMealCompleted_updatesCompletedFlag() {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(mockBuyer)
                .status(PlanStatus.CONFIRMED)
                .build();

        PlanDay day = PlanDay.builder().id(10).buildPlan(plan).build();

        PlanMeal meal = PlanMeal.builder()
                .id(50)
                .planDay(day)
                .mealType(MealType.BREAKFAST)
                .completed(false)
                .planMealItems(new ArrayList<>())
                .build();

        when(planMealRepository.findByIdAndPlanDay_BuildPlan_Buyer_Id(50, 1)).thenReturn(Optional.of(meal));
        when(planMealRepository.save(any(PlanMeal.class))).thenAnswer(i -> i.getArgument(0));

        PlanMealResponse response = buildPlanService.toggleMealCompleted(50, true);

        assertEquals(Boolean.TRUE, meal.getCompleted());
        assertNotNull(response);
        assertEquals(Boolean.TRUE, response.getCompleted());
    }

    @Test
    void getShoppingList_aggregatesQuantitiesAndCalculatesSubtotals() {
        BuildPlan plan = BuildPlan.builder()
                .planId(100)
                .buyer(mockBuyer)
                .planName("My Healthy Plan")
                .status(PlanStatus.CONFIRMED)
                .planDays(new ArrayList<>())
                .build();

        BuildCombo combo1 = BuildCombo.builder()
                .comboId(10)
                .comboName("Chay Thanh Đạm")
                .price(BigDecimal.valueOf(50000))
                .status("ACTIVE")
                .totalQuantity(20)
                .soldQuantity(5)
                .build();

        PlanDay day1 = PlanDay.builder().id(1).buildPlan(plan).planMeals(new ArrayList<>()).build();
        PlanMeal meal1 = PlanMeal.builder().id(1).planDay(day1).planMealItems(new ArrayList<>()).build();
        meal1.getPlanMealItems().add(PlanMealItem.builder().id(1).buildCombo(combo1).quantity(2).build());
        day1.getPlanMeals().add(meal1);

        PlanDay day2 = PlanDay.builder().id(2).buildPlan(plan).planMeals(new ArrayList<>()).build();
        PlanMeal meal2 = PlanMeal.builder().id(2).planDay(day2).planMealItems(new ArrayList<>()).build();
        meal2.getPlanMealItems().add(PlanMealItem.builder().id(2).buildCombo(combo1).quantity(1).build());
        day2.getPlanMeals().add(meal2);

        plan.getPlanDays().add(day1);
        plan.getPlanDays().add(day2);

        when(buildPlanRepository.findById(100)).thenReturn(Optional.of(plan));
        when(buildComboRepository.findById(10)).thenReturn(Optional.of(combo1));

        ShoppingListResponse shoppingList = buildPlanService.getShoppingList(100);

        assertNotNull(shoppingList);
        assertEquals(1, shoppingList.getTotalCombosCount());
        // total quantity = 2 + 1 = 3
        assertEquals(3, shoppingList.getItems().get(0).getTotalQuantity());
        // unit price = 50,000; total = 150,000
        assertEquals(0, BigDecimal.valueOf(150000).compareTo(shoppingList.getTotalEstimatedPrice()));
        assertTrue(shoppingList.isAllInStock());
    }
}
