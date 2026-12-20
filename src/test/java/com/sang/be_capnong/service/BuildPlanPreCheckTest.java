package com.sang.be_capnong.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.PlanPreCheckRequest;
import com.sang.be_capnong.dto.response.PlanPreCheckResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.DietPreference;
import com.sang.be_capnong.enums.MealType;
import com.sang.be_capnong.mapper.BuildPlanMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.impl.BuildPlanServiceImpl;
import com.sang.be_capnong.service.mealplan.CandidateSelector;
import com.sang.be_capnong.service.mealplan.ConfigurableDietPolicyImpl;
import com.sang.be_capnong.service.mealplan.NutritionCalculator;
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
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BuildPlanPreCheckTest {

    @Mock BuildPlanRepository buildPlanRepository;
    @Mock PlanDayRepository planDayRepository;
    @Mock PlanMealRepository planMealRepository;
    @Mock PlanMealItemRepository planMealItemRepository;
    @Mock BuildComboRepository buildComboRepository;
    @Mock UserRepository userRepository;
    @Mock PlanValidator planValidator;
    @Mock PlanGenerationRequestRepository planGenerationRequestRepository;
    @Mock UserAllergyRepository userAllergyRepository;
    @Mock UserHealthConditionRepository userHealthConditionRepository;
    @Mock NutritionInfoRepository nutritionInfoRepository;
    @Mock CartService cartService;

    @Spy FakeMealPlanAiClient fakeMealPlanAiClient = new FakeMealPlanAiClient();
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
                fakeMealPlanAiClient,
                fakeMealPlanAiClient,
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

        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private BuildCombo combo(int id, String name, MealType type, int price, int stock) {
        Product p = Product.builder()
                .productId(id * 10)
                .productName(name)
                .productAllergens(Collections.emptyList())
                .build();
        return BuildCombo.builder()
                .comboId(id)
                .comboName(name)
                .mealType(type)
                .price(BigDecimal.valueOf(price))
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(stock)
                .soldQuantity(0)
                .productCombos(List.of(ProductCombo.builder().product(p).build()))
                .build();
    }

    private List<BuildCombo> standardWarehouse() {
        return List.of(
                combo(1, "Combo Sáng Khoai Lang", MealType.BREAKFAST, 45000, 30),
                combo(2, "Combo Sáng Súp Bí Đỏ", MealType.BREAKFAST, 55000, 30),
                combo(3, "Combo Trưa Canh Cải", MealType.LUNCH, 65000, 40),
                combo(4, "Combo Trưa Rau Xào", MealType.LUNCH, 75000, 40),
                combo(5, "Combo Tối Lẩu Nấm", MealType.DINNER, 85000, 40)
        );
    }

    @Test
    void oneDayTwoPeopleSufficientBudget_generatesDirectlyWithoutAdvisory() {
        when(buildComboRepository.findAll()).thenReturn(standardWarehouse());

        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(1)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(300000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertTrue(res.getIsFeasible());
        assertTrue(res.getCanProceedAsRequested());
        assertFalse(res.getShouldShowAdvisory(), "1-2 người đủ tiền & đủ kho phải tạo thẳng, không chặn Advisory");
        assertTrue(res.getHasPortionWarning(), "Vẫn giữ thông tin lưu ý khẩu phần để UI hiển thị nhẹ");
        assertFalse(res.getHasStockShortage());
        assertFalse(res.getHasBudgetWarning());
        assertTrue(res.getScenarios().isEmpty());
    }

    @Test
    void fiveDaysHighStockUnitsFewComboTypes_notFalseStockShortage() {
        // Chỉ có 5 loại combo nhưng tổng tồn kho = 180 suất -> thừa sức phục vụ 5 ngày x 3 bữa = 15 suất
        when(buildComboRepository.findAll()).thenReturn(standardWarehouse());

        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(5)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(1500000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertFalse(res.getHasStockShortage(), "Không được báo thiếu kho giả khi tổng suất tồn kho dư");
        assertTrue(res.getIsFeasible());
        assertNotNull(res.getLowVarietyAdvice(), "Chỉ nhắc nhẹ rằng sẽ có combo lặp lại");
    }

    @Test
    void oneDayLowBudget_neverSuggestsReducingDays_andSuggestsFittingOneMeal() {
        when(buildComboRepository.findAll()).thenReturn(standardWarehouse());
        // Min 1 ngày 3 bữa = 45k + 65k + 65k = 175k; 2 bữa chính = 130k; 1 bữa chính = 65k
        // Với ngân sách 100k -> chỉ có 1 bữa chính (65k <= 100k) mới thực sự vừa ngân sách!
        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(1)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(100000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertTrue(res.getShouldShowAdvisory());
        assertTrue(res.getHasBudgetWarning());
        assertTrue(res.getScenarios().stream().noneMatch(s -> "REDUCE_DAYS".equals(s.getScenarioKey())),
                "Chọn 1 ngày tuyệt đối không được đề xuất giảm ngày");

        PlanPreCheckResponse.ScenarioOption first = res.getScenarios().get(0);
        assertEquals("OPTIMIZE_MEALS", first.getScenarioKey());
        assertEquals(1, first.getSuggestedDays());
        assertEquals(1, first.getSuggestedMealTypes().size(), "Phải giảm xuống 1 bữa vì 2 bữa (130k) vẫn vượt 100k");
        assertTrue(Boolean.TRUE.equals(first.getFitsBudget()));
        assertTrue(first.getEstimatedCost().compareTo(BigDecimal.valueOf(100000)) <= 0);
    }

    @Test
    void sevenDaysVeryLowBudget_suggestsHybridOptionsThatActuallyFitBudget() {
        when(buildComboRepository.findAll()).thenReturn(standardWarehouse());
        // 7 ngày, 3 bữa, 150k:
        // - 7 ngày x 1 bữa min = 455k (> 150k -> KHÔNG gợi ý)
        // - 1 ngày x 3 bữa min = 175k (> 150k -> KHÔNG gợi ý)
        // - Hybrid 1: 1 ngày x 2 bữa chính (Trưa & Tối) = 130k (<= 150k)
        // - Hybrid 2: 2 ngày x 1 bữa chính (Tối) = 130k (<= 150k)
        // - Option 3: Giữ đủ 7 ngày theo chi phí thực tế
        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(7)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(150000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertTrue(res.getShouldShowAdvisory());
        assertEquals(3, res.getScenarios().size());

        PlanPreCheckResponse.ScenarioOption opt1 = res.getScenarios().get(0);
        assertEquals("HYBRID_OPTIMIZE", opt1.getScenarioKey());
        assertEquals(1, opt1.getSuggestedDays());
        assertEquals(2, opt1.getSuggestedMealTypes().size());
        assertTrue(Boolean.TRUE.equals(opt1.getFitsBudget()));
        assertTrue(opt1.getEstimatedCost().compareTo(BigDecimal.valueOf(150000)) <= 0);

        PlanPreCheckResponse.ScenarioOption opt2 = res.getScenarios().get(1);
        assertEquals("HYBRID_EXTEND_DAYS", opt2.getScenarioKey());
        assertEquals(2, opt2.getSuggestedDays());
        assertEquals(1, opt2.getSuggestedMealTypes().size());
        assertTrue(Boolean.TRUE.equals(opt2.getFitsBudget()));
        assertTrue(opt2.getEstimatedCost().compareTo(BigDecimal.valueOf(150000)) <= 0);

        PlanPreCheckResponse.ScenarioOption opt3 = res.getScenarios().get(2);
        assertEquals("REALISTIC_BUDGET", opt3.getScenarioKey());
        assertEquals(7, opt3.getSuggestedDays());
        assertFalse(Boolean.TRUE.equals(opt3.getFitsBudget()));
    }

    @Test
    void budgetBelowCheapestSingleCombo_neverClaimsFitsBudget_showsHonestMinStarter() {
        when(buildComboRepository.findAll()).thenReturn(standardWarehouse());

        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(3)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(30000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertTrue(res.getShouldShowAdvisory());
        assertTrue(res.getScenarios().stream().noneMatch(s -> Boolean.TRUE.equals(s.getFitsBudget())),
                "Không được đánh dấu fitsBudget=true khi ngân sách thấp hơn cả 1 combo rẻ nhất");
        assertTrue(res.getScenarios().stream().anyMatch(s -> "MIN_STARTER".equals(s.getScenarioKey())));
    }

    @Test
    void missingBreakfastStock_hardBlocksAndSuggestsDroppingBreakfast() {
        // Kho chỉ có combo Trưa & Tối, không có combo Bữa Sáng
        when(buildComboRepository.findAll()).thenReturn(List.of(
                combo(3, "Combo Trưa Canh Cải", MealType.LUNCH, 65000, 30),
                combo(5, "Combo Tối Lẩu Nấm", MealType.DINNER, 75000, 30)
        ));

        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(3)
                .numberOfPeople(2)
                .targetBudget(BigDecimal.valueOf(600000))
                .mealTypes(List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER))
                .build());

        assertTrue(res.getHasStockShortage());
        assertFalse(res.getCanProceedAsRequested(), "Thiếu hẳn combo bữa Sáng phải Hard Block nút tiếp tục cấu hình gốc");
        assertEquals(List.of("BREAKFAST"), res.getMissingMealTypes());
        assertTrue(res.getScenarios().stream().anyMatch(s -> "DROP_UNAVAILABLE_MEALS".equals(s.getScenarioKey())));
        PlanPreCheckResponse.ScenarioOption drop = res.getScenarios().get(0);
        assertEquals(List.of("LUNCH", "DINNER"), drop.getSuggestedMealTypes());
        assertEquals(3, drop.getSuggestedDays());
    }

    @Test
    void allCombosFilteredByAllergy_hardBlocksWithAllergyReason() {
        Allergen peanut = Allergen.builder().id(99).name("Đậu phộng").build();
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(List.of(
                UserAllergy.builder().buyer(buyer).allergen(peanut).build()
        ));

        Product peanutProd = Product.builder()
                .productId(901)
                .productName("Đậu phộng rang")
                .build();
        peanutProd.setProductAllergens(List.of(
                ProductAllergen.builder().product(peanutProd).allergen(peanut).build()
        ));
        BuildCombo allergicCombo = BuildCombo.builder()
                .comboId(90)
                .comboName("Combo Bơ Đậu Phộng")
                .mealType(MealType.LUNCH)
                .price(BigDecimal.valueOf(60000))
                .status("ACTIVE")
                .shop(activeShop)
                .totalQuantity(20)
                .soldQuantity(0)
                .productCombos(List.of(ProductCombo.builder().product(peanutProd).build()))
                .build();

        when(buildComboRepository.findAll()).thenReturn(List.of(allergicCombo));

        PlanPreCheckResponse res = service.preCheckPlan(PlanPreCheckRequest.builder()
                .numberOfDays(2)
                .numberOfPeople(2)
                .mealTypes(List.of(MealType.LUNCH))
                .build());

        assertTrue(res.getHasStockShortage());
        assertFalse(res.getCanProceedAsRequested());
        assertTrue(res.getScenarios().isEmpty());
        assertTrue(res.getStockShortageMessage().toLowerCase().contains("dị ứng"));
    }
}
