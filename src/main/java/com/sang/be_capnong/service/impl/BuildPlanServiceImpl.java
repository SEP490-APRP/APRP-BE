package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.*;
import com.sang.be_capnong.dto.response.BuildPlanResponse;
import com.sang.be_capnong.dto.response.PageResponse;
import com.sang.be_capnong.dto.response.PlanMealResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.MealType;
import com.sang.be_capnong.enums.PlanSource;
import com.sang.be_capnong.enums.PlanStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.BuildPlanMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.BuildPlanService;
import com.sang.be_capnong.util.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class BuildPlanServiceImpl implements BuildPlanService {

    BuildPlanRepository buildPlanRepository;
    PlanDayRepository planDayRepository;
    PlanMealRepository planMealRepository;
    PlanMealItemRepository planMealItemRepository;
    BuildComboRepository buildComboRepository;
    UserRepository userRepository;
    BuildPlanMapper buildPlanMapper;
    com.sang.be_capnong.service.mealplan.DietPolicy dietPolicy;
    com.sang.be_capnong.service.mealplan.CandidateSelector candidateSelector;
    com.sang.be_capnong.service.mealplan.PlanValidator planValidator;
    com.sang.be_capnong.service.mealplan.ai.MealPlanAiClient mealPlanAiClient;
    @org.springframework.beans.factory.annotation.Qualifier("fakeMealPlanAiClient")
    com.sang.be_capnong.service.mealplan.ai.MealPlanAiClient fallbackAiClient;
    PlanGenerationRequestRepository planGenerationRequestRepository;
    UserAllergyRepository userAllergyRepository;
    UserHealthConditionRepository userHealthConditionRepository;
    NutritionInfoRepository nutritionInfoRepository;
    com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    com.sang.be_capnong.service.CartService cartService;

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.PlanPreCheckResponse preCheckPlan(com.sang.be_capnong.dto.request.PlanPreCheckRequest request) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        User buyer = userRepository.findById(buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        int days = request.getNumberOfDays() != null && request.getNumberOfDays() > 0
                ? Math.min(14, request.getNumberOfDays())
                : 7;
        int people = request.getNumberOfPeople() != null && request.getNumberOfPeople() > 0
                ? Math.min(20, request.getNumberOfPeople())
                : 2;
        int combosPerMeal = Math.max(1, (int) Math.ceil((double) people / 3.0));

        List<MealType> requestedMeals = normalizeRequestedMeals(request.getMealTypes());
        int mealsPerDay = requestedMeals.size();
        int totalMeals = days * mealsPerDay;
        int totalCombosNeeded = totalMeals * combosPerMeal;

        // 1. Lấy toàn bộ combo đủ điều kiện theo ĐÚNG bộ lọc của CandidateSelector (active, shop active, còn hàng, diet, dị ứng)
        List<BuildCombo> allCombos = buildComboRepository.findAll();
        List<Allergen> buyerAllergies = userAllergyRepository.findByBuyer_Id(buyerId).stream()
                .map(UserAllergy::getAllergen)
                .filter(java.util.Objects::nonNull)
                .toList();

        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> eligibleCombos = candidateSelector.selectCandidates(
                allCombos,
                buyerAllergies,
                buyer.getDietPreference(),
                null,
                java.util.Collections.emptyMap(),
                0
        );

        // Phân nhóm tồn kho & đơn giá theo từng nhóm bữa (BREAKFAST riêng; LUNCH/DINNER dùng chung mâm cơm chính; SNACK riêng)
        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool = new ArrayList<>();
        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool = new ArrayList<>();
        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool = new ArrayList<>();
        for (com.sang.be_capnong.service.mealplan.CandidateComboDto c : eligibleCombos) {
            if (c.getMealType() == MealType.BREAKFAST) {
                breakfastPool.add(c);
            } else if (c.getMealType() == MealType.LUNCH || c.getMealType() == MealType.DINNER) {
                mainPool.add(c);
            } else if (c.getMealType() == MealType.SNACK) {
                snackPool.add(c);
            }
        }

        int availableComboTypes = eligibleCombos.size();
        int availableTotalUnits = eligibleCombos.stream().mapToInt(c -> Math.max(0, c.getStockLeft())).sum();
        int breakfastUnits = breakfastPool.stream().mapToInt(c -> Math.max(0, c.getStockLeft())).sum();
        int mainUnits = mainPool.stream().mapToInt(c -> Math.max(0, c.getStockLeft())).sum();
        int snackUnits = snackPool.stream().mapToInt(c -> Math.max(0, c.getStockLeft())).sum();

        List<String> missingMealTypes = new ArrayList<>();
        for (MealType mt : requestedMeals) {
            if (poolForMeal(mt, breakfastPool, mainPool, snackPool).isEmpty()) {
                missingMealTypes.add(mt.name());
            }
        }

        double fallbackMinPrice = minPriceOf(eligibleCombos, 60000.0);
        double fallbackStdPrice = medianPriceOf(eligibleCombos, 75000.0);

        BigDecimal estimatedMinCost = estimateCost(days, requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
        BigDecimal estimatedStandardCost = estimateCost(days, requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, false, fallbackStdPrice);

        boolean hasPortionWarning = people <= 2;
        String portionAdvice = hasPortionWarning
                ? String.format("Các combo nông sản được đóng gói định lượng cho mâm cơm 3–4 người (~1kg rau củ). Với khẩu phần %d người, mỗi combo thường dôi dư khoảng 40–50%% — bạn có thể chia 1 combo nấu thành 2 bữa hoặc bảo quản mát.", people)
                : null;

        boolean hasStockShortage = false;
        String stockShortageMessage = null;
        if (eligibleCombos.isEmpty()) {
            hasStockShortage = true;
            long rawActiveInStock = allCombos.stream()
                    .filter(c -> "ACTIVE".equalsIgnoreCase(c.getStatus()))
                    .filter(c -> c.getShop() != null && Boolean.TRUE.equals(c.getShop().getShopActive()))
                    .filter(c -> (c.getTotalQuantity() != null ? c.getTotalQuantity() : 0) - (c.getSoldQuantity() != null ? c.getSoldQuantity() : 0) > 0)
                    .count();
            if (rawActiveInStock == 0) {
                stockShortageMessage = "Kho nông sản hiện tại chưa có combo rau củ nào còn hàng để lên thực đơn. Nhà vườn đang chuẩn bị đợt thu hoạch mới, bạn vui lòng quay lại sau nhé!";
            } else if (!buyerAllergies.isEmpty()) {
                stockShortageMessage = "Tất cả combo còn hàng hiện tại đều chứa thành phần nằm trong danh sách dị ứng của bạn. Hãy kiểm tra lại Hồ sơ sức khỏe hoặc quay lại khi nhà vườn bổ sung combo mới.";
            } else if (buyer.getDietPreference() != null) {
                stockShortageMessage = "Hiện kho chưa có combo còn hàng nào phù hợp với chế độ ăn " + formatDietLabel(buyer.getDietPreference()) + " trong Hồ sơ sức khỏe của bạn.";
            } else {
                stockShortageMessage = "Hiện chưa có combo nông sản nào sẵn sàng trong kho để lên thực đơn.";
            }
        } else if (!missingMealTypes.isEmpty()) {
            hasStockShortage = true;
            String missingLabels = missingMealTypes.stream().map(this::formatMealLabel).collect(java.util.stream.Collectors.joining(", "));
            stockShortageMessage = String.format("Hiện kho chưa có combo phù hợp cho %s (sau khi lọc chế độ ăn & dị ứng). Bạn có thể bỏ %s để lên thực đơn với các bữa còn hàng.", missingLabels, missingLabels);
        } else if (!hasEnoughStockUnits(days, requestedMeals, combosPerMeal, breakfastUnits, mainUnits, snackUnits)) {
            hasStockShortage = true;
            int maxPossibleDays = maxFeasibleDaysByStock(requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
            stockShortageMessage = String.format("Tổng số suất tồn kho hiện tại chỉ đáp ứng tối đa %d ngày cho cấu hình %d bữa/ngày (%d suất/bữa). Bạn có thể chọn phương án rút gọn bên dưới.",
                    maxPossibleDays, mealsPerDay, combosPerMeal);
        }

        String lowVarietyAdvice = (!hasStockShortage && availableComboTypes > 0 && availableComboTypes < totalMeals)
                ? String.format("Kho hiện có %d loại combo khác nhau phù hợp cho %d bữa ăn, nên một số combo sẽ được lặp lại hợp lý giữa các ngày.", availableComboTypes, totalMeals)
                : null;

        BigDecimal budget = request.getTargetBudget();
        boolean hasBudgetLimit = budget != null && budget.compareTo(BigDecimal.ZERO) > 0;
        boolean hasBudgetWarning = false;
        String budgetAdvice = null;
        if (hasBudgetLimit && !eligibleCombos.isEmpty() && budget.compareTo(estimatedMinCost) < 0) {
            hasBudgetWarning = true;
            budgetAdvice = String.format("Ngân sách %,dđ cho %d người ăn %d ngày (%d bữa) đang thấp hơn mức tối thiểu thực tế từ kho (từ %,dđ, mức chuẩn khoảng %,dđ).",
                    budget.longValue(), people, days, totalMeals, estimatedMinCost.longValue(), estimatedStandardCost.longValue());
        }

        boolean canProceedAsRequested = !hasStockShortage;
        boolean isFeasible = !hasStockShortage && !hasBudgetWarning;
        // Chỉ mở màn hình Tư vấn khi thực sự thiếu kho/loại bữa hoặc thiếu ngân sách.
        // Trường hợp 1-2 người nhưng ĐỦ tiền & ĐỦ kho sẽ tạo thẳng thực đơn (chỉ nhắc khẩu phần ở Form Step 1).
        boolean shouldShowAdvisory = !isFeasible;

        List<com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption> scenarios = new ArrayList<>();
        if (shouldShowAdvisory && !eligibleCombos.isEmpty()) {
            scenarios = buildContextAwareScenarios(
                    days,
                    people,
                    combosPerMeal,
                    requestedMeals,
                    missingMealTypes,
                    budget,
                    hasBudgetLimit,
                    hasBudgetWarning,
                    hasStockShortage,
                    estimatedMinCost,
                    estimatedStandardCost,
                    breakfastPool,
                    mainPool,
                    snackPool,
                    breakfastUnits,
                    mainUnits,
                    snackUnits,
                    fallbackMinPrice,
                    fallbackStdPrice
            );
        }

        return com.sang.be_capnong.dto.response.PlanPreCheckResponse.builder()
                .isFeasible(isFeasible)
                .canProceedAsRequested(canProceedAsRequested)
                .shouldShowAdvisory(shouldShowAdvisory)
                .hasPortionWarning(hasPortionWarning)
                .hasBudgetWarning(hasBudgetWarning)
                .hasStockShortage(hasStockShortage)
                .stockShortageMessage(stockShortageMessage)
                .missingMealTypes(missingMealTypes)
                .availableComboTypes(availableComboTypes)
                .availableTotalUnits(availableTotalUnits)
                .lowVarietyAdvice(lowVarietyAdvice)
                .numberOfDays(days)
                .numberOfPeople(people)
                .targetBudget(budget)
                .estimatedMinCost(estimatedMinCost)
                .estimatedStandardCost(estimatedStandardCost)
                .combosPerMeal(combosPerMeal)
                .totalMeals(totalMeals)
                .totalCombosNeeded(totalCombosNeeded)
                .portionAdvice(portionAdvice)
                .budgetAdvice(budgetAdvice)
                .suggestedScenarios(scenarios)
                .scenarios(scenarios)
                .build();
    }

    private List<MealType> normalizeRequestedMeals(List<MealType> rawMeals) {
        if (rawMeals == null || rawMeals.isEmpty()) {
            return List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER);
        }
        List<MealType> unique = new ArrayList<>();
        for (MealType mt : rawMeals) {
            if (mt != null && !unique.contains(mt)) {
                unique.add(mt);
            }
        }
        return unique.isEmpty() ? List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER) : unique;
    }

    private List<com.sang.be_capnong.service.mealplan.CandidateComboDto> poolForMeal(
            MealType mt,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool
    ) {
        if (mt == MealType.BREAKFAST) return breakfastPool;
        if (mt == MealType.LUNCH || mt == MealType.DINNER) return mainPool;
        return snackPool;
    }

    private double minPriceOf(List<com.sang.be_capnong.service.mealplan.CandidateComboDto> pool, double fallback) {
        if (pool == null || pool.isEmpty()) return fallback;
        return pool.stream()
                .filter(c -> c.getPrice() != null && c.getPrice().doubleValue() > 0)
                .mapToDouble(c -> c.getPrice().doubleValue())
                .min()
                .orElse(fallback);
    }

    private double medianPriceOf(List<com.sang.be_capnong.service.mealplan.CandidateComboDto> pool, double fallback) {
        if (pool == null || pool.isEmpty()) return fallback;
        double[] prices = pool.stream()
                .filter(c -> c.getPrice() != null && c.getPrice().doubleValue() > 0)
                .mapToDouble(c -> c.getPrice().doubleValue())
                .sorted()
                .toArray();
        if (prices.length == 0) return fallback;
        int mid = prices.length / 2;
        return prices.length % 2 == 1 ? prices[mid] : (prices[mid - 1] + prices[mid]) / 2.0;
    }

    private BigDecimal estimateCost(
            int days,
            List<MealType> meals,
            int combosPerMeal,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool,
            boolean useMin,
            double fallbackPrice
    ) {
        double perDay = 0.0;
        for (MealType mt : meals) {
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> pool = poolForMeal(mt, breakfastPool, mainPool, snackPool);
            double unitPrice = useMin ? minPriceOf(pool, fallbackPrice) : medianPriceOf(pool, fallbackPrice);
            perDay += unitPrice * combosPerMeal;
        }
        return BigDecimal.valueOf(Math.round(perDay * days));
    }

    private boolean hasEnoughStockUnits(
            int days,
            List<MealType> meals,
            int combosPerMeal,
            int breakfastUnits,
            int mainUnits,
            int snackUnits
    ) {
        int bNeed = 0;
        int mNeed = 0;
        int sNeed = 0;
        for (MealType mt : meals) {
            if (mt == MealType.BREAKFAST) bNeed += days * combosPerMeal;
            else if (mt == MealType.LUNCH || mt == MealType.DINNER) mNeed += days * combosPerMeal;
            else sNeed += days * combosPerMeal;
        }
        return bNeed <= breakfastUnits && mNeed <= mainUnits && sNeed <= snackUnits;
    }

    private int maxFeasibleDaysByStock(
            List<MealType> meals,
            int combosPerMeal,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool,
            int breakfastUnits,
            int mainUnits,
            int snackUnits
    ) {
        if (meals == null || meals.isEmpty()) return 0;
        int bCount = 0;
        int mCount = 0;
        int sCount = 0;
        for (MealType mt : meals) {
            if (poolForMeal(mt, breakfastPool, mainPool, snackPool).isEmpty()) {
                return 0;
            }
            if (mt == MealType.BREAKFAST) bCount++;
            else if (mt == MealType.LUNCH || mt == MealType.DINNER) mCount++;
            else sCount++;
        }
        int maxDays = 14;
        if (bCount > 0) maxDays = Math.min(maxDays, breakfastUnits / (bCount * combosPerMeal));
        if (mCount > 0) maxDays = Math.min(maxDays, mainUnits / (mCount * combosPerMeal));
        if (sCount > 0) maxDays = Math.min(maxDays, snackUnits / (sCount * combosPerMeal));
        return Math.max(0, maxDays);
    }

    private int maxFeasibleDaysByBudget(
            List<MealType> meals,
            int combosPerMeal,
            BigDecimal budget,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool,
            double fallbackMinPrice
    ) {
        if (budget == null || budget.compareTo(BigDecimal.ZERO) <= 0 || meals == null || meals.isEmpty()) return 14;
        BigDecimal dailyMin = estimateCost(1, meals, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
        if (dailyMin.compareTo(BigDecimal.ZERO) <= 0) return 0;
        return budget.divideToIntegralValue(dailyMin).intValue();
    }

    private List<com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption> buildContextAwareScenarios(
            int days,
            int people,
            int combosPerMeal,
            List<MealType> requestedMeals,
            List<String> missingMealTypes,
            BigDecimal budget,
            boolean hasBudgetLimit,
            boolean hasBudgetWarning,
            boolean hasStockShortage,
            BigDecimal estimatedMinCost,
            BigDecimal estimatedStandardCost,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool,
            int breakfastUnits,
            int mainUnits,
            int snackUnits,
            double fallbackMinPrice,
            double fallbackStdPrice
    ) {
        List<com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption> result = new ArrayList<>();
        java.util.Set<String> seenSignatures = new java.util.HashSet<>();

        List<MealType> availableRequestedMeals = requestedMeals.stream()
                .filter(mt -> !missingMealTypes.contains(mt.name()))
                .toList();

        // Chọn thứ tự giảm bữa hợp lý từ pool đang còn hàng (ưu tiên giữ Trưa & Tối, rồi 1 bữa chính)
        List<List<MealType>> reducedMealCandidates = buildReducedMealCandidates(availableRequestedMeals, breakfastPool, mainPool, snackPool);

        // NHÁNH 1: Thiếu hẳn 1 hoặc vài loại bữa trong kho (VD: hết combo Bữa Sáng)
        if (!missingMealTypes.isEmpty() && !availableRequestedMeals.isEmpty()) {
            int maxDaysStock = maxFeasibleDaysByStock(availableRequestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
            int targetDays = Math.min(days, maxDaysStock);
            if (targetDays >= 1) {
                BigDecimal minC = estimateCost(targetDays, availableRequestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
                BigDecimal stdC = estimateCost(targetDays, availableRequestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, false, fallbackStdPrice);
                boolean fits = !hasBudgetLimit || budget.compareTo(minC) >= 0;
                BigDecimal displayCost = resolveDisplayCost(minC, stdC, budget, hasBudgetLimit);
                String mealsDesc = availableRequestedMeals.stream().map(m -> formatMealLabel(m.name())).collect(java.util.stream.Collectors.joining(" & "));
                String title = targetDays == days
                        ? String.format("Giữ đủ %d ngày · Chọn %s", targetDays, mealsDesc)
                        : String.format("Rút còn %d ngày · Chọn %s", targetDays, mealsDesc);
                String desc = String.format("Bỏ loại bữa tạm hết hàng và lên thực đơn với %s đang còn sẵn trong kho.", mealsDesc);
                addUniqueScenario(result, seenSignatures, buildScenario(
                        "DROP_UNAVAILABLE_MEALS",
                        fits ? "Khuyên dùng" : "Đủ tồn kho",
                        title,
                        desc,
                        targetDays,
                        people,
                        availableRequestedMeals,
                        displayCost,
                        budget,
                        hasBudgetLimit,
                        fits
                ));
            }
        }

        // NHÁNH 2: Giữ nguyên số ngày, giảm số bữa/ngày (chỉ gợi ý nếu phương án đó ĐỦ KHO và VỪA NGÂN SÁCH)
        for (List<MealType> candidateMeals : reducedMealCandidates) {
            if (candidateMeals.size() >= requestedMeals.size()) continue;
            int maxStock = maxFeasibleDaysByStock(candidateMeals, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
            if (maxStock < days) continue;

            BigDecimal minC = estimateCost(days, candidateMeals, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
            BigDecimal stdC = estimateCost(days, candidateMeals, combosPerMeal, breakfastPool, mainPool, snackPool, false, fallbackStdPrice);
            if (hasBudgetLimit && budget.compareTo(minC) < 0) {
                continue; // Không bao giờ gợi ý option vẫn vượt ngân sách
            }

            BigDecimal displayCost = resolveDisplayCost(minC, stdC, budget, hasBudgetLimit);
            String mealsDesc = candidateMeals.stream().map(m -> formatMealLabel(m.name())).collect(java.util.stream.Collectors.joining(" & "));
            String title = candidateMeals.size() == 2
                    ? String.format("Giữ đủ %d ngày · Tối ưu 2 bữa chính (%s)", days, mealsDesc)
                    : String.format("Giữ đủ %d ngày · Tập trung 1 bữa chính (%s)", days, mealsDesc);
            String desc = candidateMeals.size() == 2
                    ? String.format("Giữ trọn %d ngày với %s đầy đủ dinh dưỡng, bữa còn lại gia đình tự túc nhẹ để vừa ngân sách.", days, mealsDesc)
                    : String.format("Tập trung 1 bữa chính mỗi ngày trong %d ngày để khớp ngân sách %s và tránh dư thừa.",
                        days, hasBudgetLimit ? String.format("%,dđ", budget.longValue()) : "hiện tại");

            addUniqueScenario(result, seenSignatures, buildScenario(
                    "OPTIMIZE_MEALS",
                    result.isEmpty() ? "Khuyên dùng" : "Vừa ngân sách",
                    title,
                    desc,
                    days,
                    people,
                    candidateMeals,
                    displayCost,
                    budget,
                    hasBudgetLimit,
                    true
            ));
            break; // Chọn phương án giữ nhiều bữa nhất mà vẫn khả thi
        }

        // NHÁNH 3: Giữ nguyên số bữa/ngày, rút ngắn số ngày (CHỈ khi days > 1 và các bữa gốc đều có hàng)
        if (days > 1 && missingMealTypes.isEmpty()) {
            int maxStockDays = maxFeasibleDaysByStock(requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
            int maxBudgetDays = hasBudgetLimit
                    ? maxFeasibleDaysByBudget(requestedMeals, combosPerMeal, budget, breakfastPool, mainPool, snackPool, fallbackMinPrice)
                    : days;
            int reducedDays = Math.min(days - 1, Math.min(maxStockDays, maxBudgetDays));
            if (reducedDays >= 1 && reducedDays < days) {
                BigDecimal minC = estimateCost(reducedDays, requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
                BigDecimal stdC = estimateCost(reducedDays, requestedMeals, combosPerMeal, breakfastPool, mainPool, snackPool, false, fallbackStdPrice);
                BigDecimal displayCost = resolveDisplayCost(minC, stdC, budget, hasBudgetLimit);
                String reasonText = hasBudgetWarning && hasStockShortage
                        ? "ngân sách và tồn kho hiện tại"
                        : hasBudgetWarning
                        ? String.format("ngân sách %,dđ", budget.longValue())
                        : "lượng combo còn hàng trong kho";
                addUniqueScenario(result, seenSignatures, buildScenario(
                        "REDUCE_DAYS",
                        result.isEmpty() ? "Khuyên dùng" : "Giữ đủ bữa",
                        String.format("Rút ngắn còn %d ngày · Đủ %d bữa/ngày", reducedDays, requestedMeals.size()),
                        String.format("Giữ trọn vẹn %d bữa mỗi ngày trong %d ngày để vừa khít với %s.", requestedMeals.size(), reducedDays, reasonText),
                        reducedDays,
                        people,
                        requestedMeals,
                        displayCost,
                        budget,
                        hasBudgetLimit,
                        true
                ));
            }
        }

        // NHÁNH 4: Phương án kết hợp (Hybrid: giảm cả ngày & số bữa)
        // Bổ sung khi chưa có phương án nào vừa ngân sách HOẶC mới chỉ có 1 phương án rút ngày nhưng vẫn còn lựa chọn nhiều ngày hơn với ít bữa hơn
        long fittingCount = result.stream().filter(sc -> Boolean.TRUE.equals(sc.getFitsBudget())).count();
        if (fittingCount < 2) {
            List<List<MealType>> allHybridMealSets = new ArrayList<>(reducedMealCandidates);
            if (fittingCount == 0 && !availableRequestedMeals.isEmpty() && allHybridMealSets.stream().noneMatch(l -> l.equals(availableRequestedMeals))) {
                allHybridMealSets.add(0, availableRequestedMeals);
            }
            int hybridAdded = 0;
            int maxHybridToAdd = fittingCount == 0 ? 2 : 1;
            for (List<MealType> mealSet : allHybridMealSets) {
                if (hybridAdded >= maxHybridToAdd) break;
                int maxStockDays = maxFeasibleDaysByStock(mealSet, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
                int maxBudgetDays = hasBudgetLimit
                        ? maxFeasibleDaysByBudget(mealSet, combosPerMeal, budget, breakfastPool, mainPool, snackPool, fallbackMinPrice)
                        : days;
                int hybridDays = Math.min(days, Math.min(maxStockDays, maxBudgetDays));
                if (hybridDays >= 1) {
                    BigDecimal minC = estimateCost(hybridDays, mealSet, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
                    BigDecimal stdC = estimateCost(hybridDays, mealSet, combosPerMeal, breakfastPool, mainPool, snackPool, false, fallbackStdPrice);
                    BigDecimal displayCost = resolveDisplayCost(minC, stdC, budget, hasBudgetLimit);
                    String mealsDesc = mealSet.stream().map(m -> formatMealLabel(m.name())).collect(java.util.stream.Collectors.joining(" & "));
                    String key = (fittingCount == 0 && hybridAdded == 0) ? "HYBRID_OPTIMIZE" : "HYBRID_EXTEND_DAYS";
                    String badge = (fittingCount == 0 && hybridAdded == 0) ? "Khuyên dùng" : "Vừa ngân sách";
                    int beforeSize = result.size();
                    addUniqueScenario(result, seenSignatures, buildScenario(
                            key,
                            badge,
                            String.format("Tối ưu %d ngày · %d bữa/ngày (%s)", hybridDays, mealSet.size(), mealsDesc),
                            String.format("Kết hợp rút gọn còn %d ngày với %s để vừa khít ngân sách %,dđ và đủ nguyên liệu trong kho.",
                                    hybridDays, mealsDesc, hasBudgetLimit ? budget.longValue() : displayCost.longValue()),
                            hybridDays,
                            people,
                            mealSet,
                            displayCost,
                            budget,
                            hasBudgetLimit,
                            true
                    ));
                    if (result.size() > beforeSize) {
                        hybridAdded++;
                    }
                }
            }
        }

        // NHÁNH 5: Ngân sách quá thấp (< giá 1 combo rẻ nhất) -> đề xuất gói khởi đầu tối thiểu trung thực (1 ngày · 1 bữa)
        boolean stillNoBudgetFit = result.stream().noneMatch(sc -> Boolean.TRUE.equals(sc.getFitsBudget()));
        boolean alreadyMinimalConfig = days == 1 && requestedMeals.size() == 1;
        if (hasBudgetWarning && stillNoBudgetFit && !alreadyMinimalConfig && !reducedMealCandidates.isEmpty()) {
            List<MealType> cheapestSingleMeal = reducedMealCandidates.get(reducedMealCandidates.size() - 1);
            int maxStock = maxFeasibleDaysByStock(cheapestSingleMeal, combosPerMeal, breakfastPool, mainPool, snackPool, breakfastUnits, mainUnits, snackUnits);
            if (maxStock >= 1) {
                BigDecimal minC = estimateCost(1, cheapestSingleMeal, combosPerMeal, breakfastPool, mainPool, snackPool, true, fallbackMinPrice);
                BigDecimal extra = budget != null ? minC.subtract(budget).max(BigDecimal.ZERO) : BigDecimal.ZERO;
                String mealLabel = formatMealLabel(cheapestSingleMeal.get(0).name());
                addUniqueScenario(result, seenSignatures, buildScenario(
                        "MIN_STARTER",
                        "Tiết kiệm nhất",
                        String.format("Gói tối thiểu: 1 ngày · 1 bữa (%s)", mealLabel),
                        String.format("Ngân sách hiện tại thấp hơn giá 1 combo rẻ nhất trong kho. Mức khởi đầu tối thiểu cho 1 ngày (%s) là %,dđ (cần thêm %,dđ).",
                                mealLabel, minC.longValue(), extra.longValue()),
                        1,
                        people,
                        cheapestSingleMeal,
                        minC,
                        budget,
                        true,
                        false
                ));
            }
        }

        // NHÁNH 6: Giữ nguyên cấu hình ban đầu, điều chỉnh ngân sách lên mức thực tế (chỉ khi kho ĐỦ cho cấu hình ban đầu)
        if (hasBudgetWarning && !hasStockShortage) {
            BigDecimal recommended = estimatedStandardCost.max(estimatedMinCost);
            BigDecimal extra = budget != null ? recommended.subtract(budget).max(BigDecimal.ZERO) : BigDecimal.ZERO;
            String desc = estimatedMinCost.compareTo(recommended) < 0
                    ? String.format("Điều chỉnh ngân sách lên %,dđ (tối thiểu từ %,dđ, thêm +%,dđ) để giữ đủ %d ngày × %d bữa/ngày.",
                        recommended.longValue(), estimatedMinCost.longValue(), extra.longValue(), days, requestedMeals.size())
                    : String.format("Điều chỉnh ngân sách lên %,dđ (thêm +%,dđ) để giữ đủ %d ngày × %d bữa/ngày.",
                        recommended.longValue(), extra.longValue(), days, requestedMeals.size());
            addUniqueScenario(result, seenSignatures, buildScenario(
                    "REALISTIC_BUDGET",
                    "Giữ đủ lịch",
                    String.format("Giữ đủ %d ngày × %d bữa theo chi phí thực tế", days, requestedMeals.size()),
                    desc,
                    days,
                    people,
                    requestedMeals,
                    recommended,
                    budget,
                    true,
                    false
            ));
        }

        // Giới hạn tối đa 3 phương án rõ ràng nhất để người dùng không bị ngợp
        return result.size() > 3 ? new ArrayList<>(result.subList(0, 3)) : result;
    }

    private List<List<MealType>> buildReducedMealCandidates(
            List<MealType> availableMeals,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> breakfastPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> mainPool,
            List<com.sang.be_capnong.service.mealplan.CandidateComboDto> snackPool
    ) {
        List<List<MealType>> out = new ArrayList<>();
        // 2 bữa chính (Trưa & Tối) nếu kho có mainPool và user đang chọn >= 3 bữa
        if (availableMeals.size() >= 3 && !mainPool.isEmpty()) {
            out.add(List.of(MealType.LUNCH, MealType.DINNER));
        }
        // 1 bữa duy nhất (ưu tiên bữa nằm trong lựa chọn của người dùng trước: Tối -> Trưa -> Sáng -> Phụ)
        MealType single = null;
        if (availableMeals.contains(MealType.DINNER) && !mainPool.isEmpty()) {
            single = MealType.DINNER;
        } else if (availableMeals.contains(MealType.LUNCH) && !mainPool.isEmpty()) {
            single = MealType.LUNCH;
        } else if (availableMeals.contains(MealType.BREAKFAST) && !breakfastPool.isEmpty()) {
            single = MealType.BREAKFAST;
        } else if (availableMeals.contains(MealType.SNACK) && !snackPool.isEmpty()) {
            single = MealType.SNACK;
        } else if (!mainPool.isEmpty()) {
            single = MealType.DINNER;
        } else if (!breakfastPool.isEmpty()) {
            single = MealType.BREAKFAST;
        } else if (!snackPool.isEmpty()) {
            single = MealType.SNACK;
        }
        if (single != null) {
            List<MealType> singleList = List.of(single);
            if (!singleList.equals(availableMeals) || availableMeals.size() == 1) {
                out.add(singleList);
            }
        }
        return out;
    }

    private BigDecimal resolveDisplayCost(BigDecimal minCost, BigDecimal stdCost, BigDecimal budget, boolean hasBudgetLimit) {
        if (!hasBudgetLimit) {
            return stdCost.max(minCost);
        }
        if (budget.compareTo(stdCost) >= 0) {
            return stdCost.max(minCost);
        }
        if (budget.compareTo(minCost) >= 0) {
            // Ngân sách nằm trong khoảng [minCost, stdCost] -> làm tròn xuống bội 1.000đ nhưng không nhỏ hơn minCost
            long rounded = Math.max(minCost.longValue(), (budget.longValue() / 1000L) * 1000L);
            return BigDecimal.valueOf(rounded);
        }
        return stdCost.max(minCost);
    }

    private com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption buildScenario(
            String key,
            String badge,
            String title,
            String description,
            int targetDays,
            int people,
            List<MealType> meals,
            BigDecimal estimatedCost,
            BigDecimal originalBudget,
            boolean hasBudgetLimit,
            boolean fitsBudget
    ) {
        List<String> mealNames = meals.stream().map(Enum::name).toList();
        BigDecimal delta = hasBudgetLimit && originalBudget != null
                ? estimatedCost.subtract(originalBudget)
                : BigDecimal.ZERO;
        BigDecimal suggestedBudget = (hasBudgetLimit && fitsBudget && originalBudget != null)
                ? originalBudget.max(estimatedCost)
                : estimatedCost;

        return com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption.builder()
                .scenarioId(key)
                .scenarioKey(key)
                .badge(badge)
                .title(title)
                .description(description)
                .fitsBudget(fitsBudget)
                .budgetDelta(delta)
                .estimatedCost(estimatedCost)
                .adjustedDays(targetDays)
                .suggestedDays(targetDays)
                .adjustedPeople(people)
                .adjustedMealTypes(mealNames)
                .suggestedMealTypes(mealNames)
                .adjustedBudget(suggestedBudget)
                .suggestedBudget(suggestedBudget)
                .build();
    }

    private void addUniqueScenario(
            List<com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption> list,
            java.util.Set<String> seen,
            com.sang.be_capnong.dto.response.PlanPreCheckResponse.ScenarioOption option
    ) {
        String sig = option.getAdjustedDays() + "|" + String.join(",", option.getAdjustedMealTypes());
        if (seen.add(sig)) {
            list.add(option);
        }
    }

    private String formatMealLabel(String mealType) {
        return switch (mealType) {
            case "BREAKFAST" -> "Bữa Sáng";
            case "LUNCH" -> "Bữa Trưa";
            case "DINNER" -> "Bữa Tối";
            case "SNACK" -> "Bữa Phụ";
            default -> mealType;
        };
    }

    @Override
    @Transactional
    public BuildPlanResponse generateAiPlan(PlanGenerateRequest request) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        User buyer = userRepository.findById(buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        log.info("Buyer {} generating AI meal plan: days={}, people={}, budget={}",
                buyerId, request.getNumberOfDays(), request.getNumberOfPeople(), request.getTargetBudget());

        // 1. Fetch confirmed profile data
        List<Allergen> buyerAllergies = userAllergyRepository.findByBuyer_Id(buyerId).stream()
                .map(UserAllergy::getAllergen)
                .filter(java.util.Objects::nonNull)
                .toList();

        List<String> buyerConditions = userHealthConditionRepository.findByBuyer_Id(buyerId).stream()
                .map(uc -> uc.getCondition().getName())
                .filter(java.util.Objects::nonNull)
                .toList();

        List<Integer> recentComboIds = buildPlanRepository.findTop5ByBuyer_IdOrderByPlanIdDesc(buyerId).stream()
                .flatMap(p -> p.getPlanDays() != null ? p.getPlanDays().stream() : java.util.stream.Stream.empty())
                .flatMap(d -> d.getPlanMeals() != null ? d.getPlanMeals().stream() : java.util.stream.Stream.empty())
                .flatMap(m -> m.getPlanMealItems() != null ? m.getPlanMealItems().stream() : java.util.stream.Stream.empty())
                .filter(item -> item.getBuildCombo() != null)
                .map(item -> item.getBuildCombo().getComboId())
                .distinct()
                .toList();

        // 2. Audit log entry (plan_id = null initially)
        java.util.Map<String, Object> inputParamsMap = java.util.Map.of(
                "request", request,
                "buyerAllergies", buyerAllergies.stream().map(Allergen::getName).toList(),
                "buyerConditions", buyerConditions,
                "dietPreference", buyer.getDietPreference() != null ? buyer.getDietPreference().name() : "NON_VEGETARIAN",
                "recentComboIds", recentComboIds
        );

        String inputJson = "";
        try {
            inputJson = objectMapper.writeValueAsString(inputParamsMap);
        } catch (Exception e) {
            log.warn("Failed to serialize input params for audit: {}", e.getMessage());
        }

        PlanGenerationRequest audit = PlanGenerationRequest.builder()
                .buyer(buyer)
                .requestedAt(LocalDateTime.now())
                .inputParams(inputJson)
                .build();
        audit = planGenerationRequestRepository.save(audit);

        // 3. Candidate selection
        List<BuildCombo> allCombos = buildComboRepository.findAll();
        List<Integer> allProductIds = allCombos.stream()
                .filter(c -> c.getProductCombos() != null)
                .flatMap(c -> c.getProductCombos().stream())
                .filter(pc -> pc.getProduct() != null)
                .map(pc -> pc.getProduct().getProductId())
                .distinct()
                .toList();

        java.util.Map<Integer, NutritionInfo> nutritionMap = nutritionInfoRepository.findByProduct_ProductIdIn(allProductIds).stream()
                .filter(n -> n.getProduct() != null)
                .collect(java.util.stream.Collectors.toMap(n -> n.getProduct().getProductId(), n -> n, (a, b) -> a));

        java.util.Set<MealType> targetMealTypes = request.getMealTypes() != null
                ? new java.util.HashSet<>(request.getMealTypes())
                : java.util.Set.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER);

        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> candidates = candidateSelector.selectCandidates(
                allCombos,
                buyerAllergies,
                buyer.getDietPreference(),
                targetMealTypes,
                nutritionMap,
                60
        );

        if (candidates.isEmpty()) {
            log.warn("No suitable combos found for buyer {} constraints", buyerId);
            String specificReason = "Kho nông sản hiện không có đủ combo rau củ còn hàng phù hợp với các tiêu chí (ngân sách, khẩu phần hoặc loại bữa) bạn đã chọn.";
            if (allCombos.isEmpty()) {
                specificReason = "Hiện tại kho nông sản chưa có combo rau củ nào trên hệ thống. Vui lòng quay lại sau ít phút!";
            } else {
                long activeInStock = allCombos.stream()
                        .filter(c -> "ACTIVE".equalsIgnoreCase(c.getStatus()))
                        .filter(c -> c.getShop() != null && Boolean.TRUE.equals(c.getShop().getShopActive()))
                        .filter(c -> (c.getTotalQuantity() != null ? c.getTotalQuantity() : 0) - (c.getSoldQuantity() != null ? c.getSoldQuantity() : 0) > 0)
                        .count();
                if (activeInStock == 0) {
                    specificReason = "Tất cả combo rau củ trên sàn hiện đang tạm hết hàng. Nhà vườn đang thu hoạch vụ mùa mới, bạn vui lòng quay lại sau nhé!";
                } else if (buyerAllergies != null && !buyerAllergies.isEmpty()) {
                    specificReason = "Các combo rau củ còn hàng trong kho đều chứa thành phần nằm trong danh mục dị ứng trong hồ sơ sức khỏe của bạn. Bạn hãy thử kiểm tra lại hồ sơ dị ứng hoặc chọn các bữa ăn khác!";
                } else if (buyer.getDietPreference() != null) {
                    specificReason = "Không tìm thấy combo rau củ còn hàng nào phù hợp với chế độ ăn " + formatDietLabel(buyer.getDietPreference()) + " và các bữa ăn bạn chọn.";
                }
            }
            throw new AppException(ErrorCode.NO_SUITABLE_COMBOS, specificReason);
        }

        java.util.Map<Integer, com.sang.be_capnong.service.mealplan.CandidateComboDto> candidateMap = candidates.stream()
                .collect(java.util.stream.Collectors.toMap(com.sang.be_capnong.service.mealplan.CandidateComboDto::getComboId, c -> c));

        java.util.Map<Integer, BuildCombo> comboEntityMap = allCombos.stream()
                .collect(java.util.stream.Collectors.toMap(BuildCombo::getComboId, c -> c));

        // 4. Call AI (Contract B)
        com.sang.be_capnong.service.mealplan.ai.GenerationInput aiInput = com.sang.be_capnong.service.mealplan.ai.GenerationInput.builder()
                .constraints(com.sang.be_capnong.service.mealplan.ai.GenerationInput.Constraints.builder()
                        .numberOfDays(request.getNumberOfDays())
                        .numberOfPeople(request.getNumberOfPeople())
                        .targetBudget(request.getTargetBudget())
                        .mealTypes(request.getMealTypes())
                        .goal(request.getGoal())
                        .extraNotes(request.getExtraNotes())
                        .startDate(request.getStartDate())
                        .build())
                .buyer(com.sang.be_capnong.service.mealplan.ai.GenerationInput.BuyerContext.builder()
                        .dietPreference(buyer.getDietPreference())
                        .conditions(buyerConditions)
                        .allergies(buyerAllergies.stream().map(Allergen::getName).toList())
                        .recentComboIds(recentComboIds)
                        .build())
                .candidates(candidates)
                .build();

        com.sang.be_capnong.service.mealplan.GeneratedPlan planOutput = mealPlanAiClient.generatePlan(aiInput);

        // Record raw AI response in audit log
        try {
            audit.setRawAiResponse(objectMapper.writeValueAsString(planOutput));
            planGenerationRequestRepository.save(audit);
        } catch (Exception e) {
            log.warn("Failed to serialize raw AI response: {}", e.getMessage());
        }

        // 5. Validate AI output
        com.sang.be_capnong.service.mealplan.ValidationResult validationResult = planValidator.validate(
                planOutput,
                candidateMap,
                request.getNumberOfDays(),
                request.getTargetBudget(),
                buyerAllergies
        );

        // Fail-soft: If AI output fails validation OR yields zero requested meals/items, fallback to deterministic heuristic generator
        if (!validationResult.isValid() || !hasAtLeastOnePersistableMeal(planOutput, targetMealTypes, comboEntityMap)) {
            log.warn("AI generated plan failed validation or yielded no persistable meals (errors={}), falling back to deterministic heuristic", validationResult.getErrors());
            planOutput = fallbackAiClient.generatePlan(aiInput);
            validationResult = planValidator.validate(
                    planOutput,
                    candidateMap,
                    request.getNumberOfDays(),
                    request.getTargetBudget(),
                    buyerAllergies
            );
        }

        // 6. Persist plan tree in one transaction
        String planTitle = request.getPlanName() != null && !request.getPlanName().isBlank()
                ? request.getPlanName().trim()
                : "Thực đơn AI (" + (request.getGoal() != null ? request.getGoal() : request.getNumberOfDays() + " ngày") + ")";

        BuildPlan plan = BuildPlan.builder()
                .buyer(buyer)
                .planName(planTitle)
                .numberOfDays(request.getNumberOfDays())
                .numberOfPeople(request.getNumberOfPeople())
                .mealType(request.getGoal())
                .targetBudget(request.getTargetBudget())
                .status(PlanStatus.AI_DRAFT)
                .source(PlanSource.AI)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .planDays(new ArrayList<>())
                .build();

        if (planOutput.getDays() != null) {
            for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedDay gDay : planOutput.getDays()) {
                int dayIndex = gDay.getDayIndex() != null ? gDay.getDayIndex() : 1;
                PlanDay day = PlanDay.builder()
                        .dayIndex(dayIndex)
                        .date(request.getStartDate() != null ? request.getStartDate().plusDays(dayIndex - 1) : null)
                        .buildPlan(plan)
                        .planMeals(new ArrayList<>())
                        .build();

                int sortOrder = 1;
                if (gDay.getMeals() != null) {
                    for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedMeal gMeal : gDay.getMeals()) {
                        MealType mt = parseMealTypeSafely(gMeal.getMealType());
                        if (mt == null) {
                            continue;
                        }
                        if (targetMealTypes != null && !targetMealTypes.isEmpty() && !targetMealTypes.contains(mt)) {
                            continue; // Skip any meal type not requested by buyer
                        }
                        PlanMeal meal = PlanMeal.builder()
                                .mealType(mt)
                                .sortOrder(sortOrder++)
                                .completed(false)
                                .planDay(day)
                                .planMealItems(new ArrayList<>())
                                .build();

                        int pos = 1;
                        if (gMeal.getItems() != null) {
                            for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedItem gItem : gMeal.getItems()) {
                                BuildCombo combo = comboEntityMap.get(gItem.getComboId());
                                if (combo != null) {
                                    int people = request.getNumberOfPeople() != null && request.getNumberOfPeople() > 0 ? request.getNumberOfPeople() : 1;
                                    int combosNeeded = Math.max(1, (int) Math.ceil((double) people / 3.0));
                                    int finalQty = (gItem.getQuantity() != null && gItem.getQuantity() > 0 && gItem.getQuantity() <= combosNeeded + 1)
                                            ? gItem.getQuantity()
                                            : combosNeeded;

                                    PlanMealItem item = PlanMealItem.builder()
                                            .planMeal(meal)
                                            .buildCombo(combo)
                                            .quantity(finalQty)
                                            .unitPriceSnapshot(combo.getPrice())
                                            .isAiSuggested(true)
                                            .userOverride(false)
                                            .position(pos++)
                                            .build();
                                    meal.getPlanMealItems().add(item);
                                }
                            }
                        }
                        day.getPlanMeals().add(meal);
                    }
                }
                plan.getPlanDays().add(day);
            }
        }

        BuildPlan savedPlan = buildPlanRepository.save(plan);

        // Link audit record with saved plan
        audit.setBuildPlan(savedPlan);
        planGenerationRequestRepository.save(audit);

        BuildPlanResponse response = buildPlanMapper.toBuildPlanResponse(savedPlan);
        if (validationResult.getWarnings() != null && !validationResult.getWarnings().isEmpty()) {
            response.setWarnings(validationResult.getWarnings());
        }

        return response;
    }

    @Override
    @Transactional
    public BuildPlanResponse createManualPlan(ManualPlanCreateRequest request) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        User buyer = userRepository.findById(buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        BuildPlan plan = BuildPlan.builder()
                .buyer(buyer)
                .planName(request.getPlanName() != null && !request.getPlanName().isBlank()
                        ? request.getPlanName().trim()
                        : (request.getStartDate() != null ? "Thực đơn tuần " + request.getStartDate() : "Thực đơn tuần"))
                .numberOfDays(request.getNumberOfDays())
                .numberOfPeople(request.getNumberOfPeople())
                .mealType(request.getMealType())
                .targetBudget(request.getTargetBudget())
                .status(PlanStatus.DRAFT)
                .source(PlanSource.MANUAL)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .planDays(new ArrayList<>())
                .build();

        for (int dayIndex = 1; dayIndex <= request.getNumberOfDays(); dayIndex++) {
            PlanDay day = PlanDay.builder()
                    .dayIndex(dayIndex)
                    .date(request.getStartDate() != null ? request.getStartDate().plusDays(dayIndex - 1) : null)
                    .buildPlan(plan)
                    .planMeals(new ArrayList<>())
                    .build();

            int sortOrder = 1;
            for (MealType mt : request.getMealTypes()) {
                PlanMeal meal = PlanMeal.builder()
                        .mealType(mt)
                        .sortOrder(sortOrder++)
                        .completed(false)
                        .planDay(day)
                        .planMealItems(new ArrayList<>())
                        .build();
                day.getPlanMeals().add(meal);
            }

            plan.getPlanDays().add(day);
        }

        BuildPlan savedPlan = buildPlanRepository.save(plan);
        return buildPlanMapper.toBuildPlanResponse(savedPlan);
    }

    @Override
    @Transactional(readOnly = true)
    public BuildPlanResponse getPlanById(int planId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        return buildPlanMapper.toBuildPlanResponse(plan);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<BuildPlanResponse> getMyPlans(PlanStatus status, int page, int size) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        int pageIndex = Math.max(0, page - 1);
        Pageable pageable = PageRequest.of(pageIndex, size, Sort.by(Sort.Direction.DESC, "planId"));

        Page<BuildPlan> pageData = (status != null)
                ? buildPlanRepository.findByBuyer_IdAndStatus(buyerId, status, pageable)
                : buildPlanRepository.findByBuyer_Id(buyerId, pageable);

        List<BuildPlanResponse> content = pageData.getContent().stream()
                .map(buildPlanMapper::toBuildPlanResponse)
                .toList();

        return PageResponse.from(pageData, content);
    }

    @Override
    @Transactional
    public BuildPlanResponse updatePlanHeader(int planId, PlanHeaderUpdateRequest request) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        if (plan.getStatus() == PlanStatus.ARCHIVED) {
            throw new AppException(ErrorCode.PLAN_ALREADY_ARCHIVED);
        }

        if (request.getPlanName() != null) {
            plan.setPlanName(request.getPlanName().trim());
        }
        if (request.getTargetBudget() != null) {
            plan.setTargetBudget(request.getTargetBudget());
        }
        if (request.getMealType() != null) {
            plan.setMealType(request.getMealType().trim());
        }
        plan.setUpdatedAt(LocalDateTime.now());

        BuildPlan saved = buildPlanRepository.save(plan);
        return buildPlanMapper.toBuildPlanResponse(saved);
    }

    @Override
    @Transactional
    public void deletePlan(int planId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        if (plan.getStatus() != PlanStatus.DRAFT && plan.getStatus() != PlanStatus.AI_DRAFT) {
            throw new AppException(ErrorCode.PLAN_CANNOT_DELETE_CONFIRMED);
        }
        buildPlanRepository.delete(plan);
    }

    @Override
    @Transactional
    public BuildPlanResponse confirmPlan(int planId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        if (plan.getStatus() == PlanStatus.CONFIRMED) {
            return buildPlanMapper.toBuildPlanResponse(plan); // Idempotent
        }
        if (plan.getStatus() == PlanStatus.ARCHIVED) {
            throw new AppException(ErrorCode.PLAN_ALREADY_ARCHIVED);
        }
        plan.setStatus(PlanStatus.CONFIRMED);
        plan.setUpdatedAt(LocalDateTime.now());
        BuildPlan saved = buildPlanRepository.save(plan);
        return buildPlanMapper.toBuildPlanResponse(saved);
    }

    @Override
    @Transactional
    public BuildPlanResponse archivePlan(int planId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        if (plan.getStatus() == PlanStatus.ARCHIVED) {
            return buildPlanMapper.toBuildPlanResponse(plan); // Idempotent
        }
        plan.setStatus(PlanStatus.ARCHIVED);
        plan.setUpdatedAt(LocalDateTime.now());
        BuildPlan saved = buildPlanRepository.save(plan);
        return buildPlanMapper.toBuildPlanResponse(saved);
    }

    @Override
    @Transactional
    public PlanMealResponse toggleMealCompleted(int mealId, boolean completed) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        PlanMeal meal = planMealRepository.findByIdAndPlanDay_BuildPlan_Buyer_Id(mealId, buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.SLOT_NOT_FOUND));

        BuildPlan plan = meal.getPlanDay().getBuildPlan();
        if (plan.getStatus() != PlanStatus.CONFIRMED) {
            throw new AppException(ErrorCode.PLAN_NOT_CONFIRMED);
        }

        meal.setCompleted(completed);
        PlanMeal saved = planMealRepository.save(meal);
        return buildPlanMapper.toPlanMealResponse(saved);
    }

    @Override
    @Transactional
    public PlanMealResponse addMealItem(int planId, int mealId, AddMealItemRequest request) {
        PlanMeal meal = findMealInPlanAndCheckOwnership(planId, mealId);
        BuildCombo combo = validatePurchasableCombo(request.getComboId(), meal.getMealType(), request.getQuantity());
        validateNoAllergenConflictForBuyer(meal.getPlanDay().getBuildPlan().getBuyer(), combo);

        int nextPosition = (meal.getPlanMealItems() != null ? meal.getPlanMealItems().size() : 0) + 1;

        PlanMealItem item = PlanMealItem.builder()
                .planMeal(meal)
                .buildCombo(combo)
                .quantity(request.getQuantity())
                .unitPriceSnapshot(combo.getPrice())
                .isAiSuggested(false)
                .userOverride(false)
                .position(nextPosition)
                .build();

        if (meal.getPlanMealItems() == null) {
            meal.setPlanMealItems(new ArrayList<>());
        }
        meal.getPlanMealItems().add(item);
        planMealItemRepository.save(item);

        meal.getPlanDay().getBuildPlan().setUpdatedAt(LocalDateTime.now());
        return buildPlanMapper.toPlanMealResponse(meal);
    }

    @Override
    @Transactional
    public PlanMealResponse replaceMealItem(int planId, int mealId, int itemId, ReplaceMealItemRequest request) {
        PlanMeal meal = findMealInPlanAndCheckOwnership(planId, mealId);
        PlanMealItem existingItem = meal.getPlanMealItems().stream()
                .filter(i -> i.getId() == itemId)
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));

        int quantity = request.getQuantity() != null ? request.getQuantity() : existingItem.getQuantity();
        BuildCombo newCombo = validatePurchasableCombo(request.getNewComboId(), meal.getMealType(), quantity);
        validateNoAllergenConflictForBuyer(meal.getPlanDay().getBuildPlan().getBuyer(), newCombo);

        existingItem.setBuildCombo(newCombo);
        existingItem.setQuantity(quantity);
        existingItem.setUnitPriceSnapshot(newCombo.getPrice());

        if (Boolean.TRUE.equals(existingItem.getIsAiSuggested())) {
            existingItem.setUserOverride(true);
        }

        planMealItemRepository.save(existingItem);
        meal.getPlanDay().getBuildPlan().setUpdatedAt(LocalDateTime.now());
        return buildPlanMapper.toPlanMealResponse(meal);
    }

    @Override
    @Transactional
    public PlanMealResponse removeMealItem(int planId, int mealId, int itemId) {
        PlanMeal meal = findMealInPlanAndCheckOwnership(planId, mealId);
        PlanMealItem itemToRemove = meal.getPlanMealItems().stream()
                .filter(i -> i.getId() == itemId)
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));

        meal.getPlanMealItems().remove(itemToRemove);
        planMealItemRepository.delete(itemToRemove);

        // Re-index remaining positions
        for (int i = 0; i < meal.getPlanMealItems().size(); i++) {
            meal.getPlanMealItems().get(i).setPosition(i + 1);
        }
        planMealItemRepository.saveAll(meal.getPlanMealItems());

        meal.getPlanDay().getBuildPlan().setUpdatedAt(LocalDateTime.now());
        return buildPlanMapper.toPlanMealResponse(meal);
    }

    @Override
    @Transactional
    public PlanMealResponse updateMealItemQuantity(int planId, int mealId, int itemId, int quantity) {
        PlanMeal meal = findMealInPlanAndCheckOwnership(planId, mealId);
        PlanMealItem item = meal.getPlanMealItems().stream()
                .filter(i -> i.getId() == itemId)
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));

        validatePurchasableCombo(item.getBuildCombo().getComboId(), meal.getMealType(), quantity);

        item.setQuantity(quantity);
        if (Boolean.TRUE.equals(item.getIsAiSuggested())) {
            item.setUserOverride(true);
        }

        planMealItemRepository.save(item);
        meal.getPlanDay().getBuildPlan().setUpdatedAt(LocalDateTime.now());
        return buildPlanMapper.toPlanMealResponse(meal);
    }

    private BuildPlan findPlanAndCheckOwnership(int planId) {
        BuildPlan plan = buildPlanRepository.findById(planId)
                .orElseThrow(() -> new AppException(ErrorCode.PLAN_NOT_FOUND));

        if (!SecurityUtils.isAdmin()) {
            Integer currentUserId = SecurityUtils.getCurrentUserId();
            if (plan.getBuyer() == null || plan.getBuyer().getId() != currentUserId) {
                throw new AppException(ErrorCode.PLAN_FORBIDDEN);
            }
        }
        return plan;
    }

    private PlanMeal findMealInPlanAndCheckOwnership(int planId, int mealId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);
        if (plan.getStatus() == PlanStatus.ARCHIVED) {
            throw new AppException(ErrorCode.PLAN_ALREADY_ARCHIVED);
        }
        return plan.getPlanDays().stream()
                .flatMap(d -> d.getPlanMeals().stream())
                .filter(m -> m.getId() == mealId)
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.SLOT_NOT_FOUND));
    }

    private BuildCombo validatePurchasableCombo(int comboId, MealType expectedMealType, int requiredQuantity) {
        BuildCombo combo = buildComboRepository.findById(comboId)
                .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));

        if (!"ACTIVE".equalsIgnoreCase(combo.getStatus())) {
            throw new AppException(ErrorCode.COMBO_UNAVAILABLE);
        }

        if (combo.getShop() == null || !Boolean.TRUE.equals(combo.getShop().getShopActive())) {
            throw new AppException(ErrorCode.SHOP_NOT_ACTIVE);
        }

        int total = combo.getTotalQuantity() != null ? combo.getTotalQuantity() : 0;
        int sold = combo.getSoldQuantity() != null ? combo.getSoldQuantity() : 0;
        if ((total - sold) < requiredQuantity) {
            throw new AppException(ErrorCode.STOCK_INSUFFICIENT);
        }

        if (expectedMealType != null && combo.getMealType() != null) {
            boolean isCompatible = (combo.getMealType() == expectedMealType)
                    || (expectedMealType == MealType.LUNCH && combo.getMealType() == MealType.DINNER)
                    || (expectedMealType == MealType.DINNER && combo.getMealType() == MealType.LUNCH);
            if (!isCompatible) {
                throw new AppException(ErrorCode.MEAL_TYPE_MISMATCH);
            }
        }

        return combo;
    }

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.ShoppingListResponse getShoppingList(int planId) {
        BuildPlan plan = findPlanAndCheckOwnership(planId);

        java.util.Map<Integer, Integer> quantityByComboId = new java.util.LinkedHashMap<>();
        if (plan.getPlanDays() != null) {
            for (PlanDay day : plan.getPlanDays()) {
                if (day.getPlanMeals() != null) {
                    for (PlanMeal meal : day.getPlanMeals()) {
                        if (meal.getPlanMealItems() != null) {
                            for (PlanMealItem item : meal.getPlanMealItems()) {
                                if (item.getBuildCombo() != null) {
                                    int cId = item.getBuildCombo().getComboId();
                                    int qty = item.getQuantity() != null ? item.getQuantity() : 1;
                                    quantityByComboId.put(cId, quantityByComboId.getOrDefault(cId, 0) + qty);
                                }
                            }
                        }
                    }
                }
            }
        }

        java.math.BigDecimal totalEstimatedPrice = java.math.BigDecimal.ZERO;
        boolean allInStock = true;
        java.util.List<com.sang.be_capnong.dto.response.ShoppingListItemResponse> items = new java.util.ArrayList<>();

        for (java.util.Map.Entry<Integer, Integer> entry : quantityByComboId.entrySet()) {
            int comboId = entry.getKey();
            int totalQty = entry.getValue();

            BuildCombo combo = buildComboRepository.findById(comboId).orElse(null);
            if (combo == null) continue;

            int total = combo.getTotalQuantity() != null ? combo.getTotalQuantity() : 0;
            int sold = combo.getSoldQuantity() != null ? combo.getSoldQuantity() : 0;
            boolean comboActive = "ACTIVE".equalsIgnoreCase(combo.getStatus());
            boolean shopActive = combo.getShop() == null || Boolean.TRUE.equals(combo.getShop().getShopActive());
            int rawStock = Math.max(0, total - sold);
            int stockAvailable = (comboActive && shopActive) ? rawStock : 0;
            boolean inStock = comboActive && shopActive && stockAvailable >= totalQty;

            if (!inStock) {
                allInStock = false;
            }

            java.math.BigDecimal unitPrice = combo.getPrice() != null ? combo.getPrice() : java.math.BigDecimal.ZERO;
            java.math.BigDecimal subtotal = unitPrice.multiply(java.math.BigDecimal.valueOf(totalQty));
            totalEstimatedPrice = totalEstimatedPrice.add(subtotal);

            String region = combo.getRegion();
            String regionDisplay = buildPlanMapper.formatRegionDisplayName(region);
            String cookingSuggestion = buildPlanMapper.resolveCookingSuggestion(combo);

            items.add(com.sang.be_capnong.dto.response.ShoppingListItemResponse.builder()
                    .comboId(combo.getComboId())
                    .comboName(combo.getComboName())
                    .imageUrl(combo.getImageUrl())
                    .shopId(combo.getShop() != null ? combo.getShop().getId() : null)
                    .shopName(combo.getShop() != null ? combo.getShop().getShopName() : null)
                    .region(region)
                    .regionDisplayName(regionDisplay)
                    .comboType(buildPlanMapper.formatComboTypeDisplay(combo.getType()))
                    .cookingSuggestion(cookingSuggestion)
                    .totalQuantity(totalQty)
                    .unitPrice(unitPrice)
                    .subtotal(subtotal)
                    .stockAvailable(stockAvailable)
                    .inStock(inStock)
                    .build());
        }

        return com.sang.be_capnong.dto.response.ShoppingListResponse.builder()
                .planId(plan.getPlanId())
                .planName(plan.getPlanName())
                .totalEstimatedPrice(totalEstimatedPrice)
                .totalCombosCount(items.size())
                .allInStock(allInStock)
                .items(items)
                .build();
    }

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.ShoppingListResponse addPlanToCart(int planId) {
        com.sang.be_capnong.dto.response.ShoppingListResponse shoppingList = getShoppingList(planId);

        java.util.Map<Integer, Integer> inCartByComboId = new java.util.HashMap<>();
        try {
            com.sang.be_capnong.dto.response.CartResponse currentCart = cartService.getMyCart();
            if (currentCart != null && currentCart.getShopCarts() != null) {
                for (com.sang.be_capnong.dto.response.ShopCartResponse sc : currentCart.getShopCarts()) {
                    if (sc.getItems() == null) continue;
                    for (com.sang.be_capnong.dto.response.CartItemResponse ci : sc.getItems()) {
                        if ("BUILD_COMBO".equalsIgnoreCase(ci.getItemType())
                                || "COMBO".equalsIgnoreCase(ci.getItemType())) {
                            inCartByComboId.merge(ci.getItemId(), ci.getQuantity(), Integer::sum);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Fallback: cartService.addToCart vẫn kiểm tra tồn kho trực tiếp
        }

        // Kiểm tra trước toàn bộ combo để báo lỗi rõ ràng theo tên combo nếu cộng với giỏ hàng hiện tại vượt tồn kho
        for (com.sang.be_capnong.dto.response.ShoppingListItemResponse item : shoppingList.getItems()) {
            int purchasableQty = item.getStockAvailable() > 0
                    ? Math.min(item.getTotalQuantity(), item.getStockAvailable())
                    : 0;
            if (purchasableQty > 0) {
                int alreadyInCart = inCartByComboId.getOrDefault(item.getComboId(), 0);
                if (alreadyInCart + purchasableQty > item.getStockAvailable()) {
                    throw new AppException(
                            ErrorCode.OUT_OF_STOCK,
                            "Combo '" + item.getComboName() + "' hiện chỉ còn " + item.getStockAvailable()
                                    + " suất (trong giỏ hàng của bạn đã có sẵn " + alreadyInCart
                                    + " suất), chưa đủ để thêm thêm " + purchasableQty + " suất từ thực đơn này."
                    );
                }
            }
        }

        int addedCount = 0;
        for (com.sang.be_capnong.dto.response.ShoppingListItemResponse item : shoppingList.getItems()) {
            int purchasableQty = item.getStockAvailable() > 0
                    ? Math.min(item.getTotalQuantity(), item.getStockAvailable())
                    : 0;
            if (purchasableQty > 0) {
                cartService.addToCart(com.sang.be_capnong.dto.request.CartAddRequest.builder()
                        .itemType("BUILD_COMBO")
                        .itemId(item.getComboId())
                        .quantity(purchasableQty)
                        .build());
                addedCount++;
            }
        }

        if (addedCount == 0) {
            throw new AppException(
                    ErrorCode.OUT_OF_STOCK,
                    "Tất cả combo trong thực đơn này hiện đã hết hàng hoặc tạm ngưng bán."
            );
        }

        return shoppingList;
    }

    @Override
    @Transactional
    public PlanMealResponse regenerateMeal(int planId, int mealId) {
        PlanMeal meal = findMealInPlanAndCheckOwnership(planId, mealId);
        BuildPlan plan = meal.getPlanDay().getBuildPlan();

        Integer buyerId = SecurityUtils.getCurrentUserId();
        User buyer = userRepository.findById(buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        List<Allergen> buyerAllergies = userAllergyRepository.findByBuyer_Id(buyerId).stream()
                .map(UserAllergy::getAllergen)
                .filter(java.util.Objects::nonNull)
                .toList();

        List<BuildCombo> allCombos = buildComboRepository.findAll();
        List<Integer> allProductIds = allCombos.stream()
                .filter(c -> c.getProductCombos() != null)
                .flatMap(c -> c.getProductCombos().stream())
                .filter(pc -> pc.getProduct() != null)
                .map(pc -> pc.getProduct().getProductId())
                .distinct()
                .toList();

        java.util.Map<Integer, NutritionInfo> nutritionMap = nutritionInfoRepository.findByProduct_ProductIdIn(allProductIds).stream()
                .filter(n -> n.getProduct() != null)
                .collect(java.util.stream.Collectors.toMap(n -> n.getProduct().getProductId(), n -> n, (a, b) -> a));

        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> candidates = candidateSelector.selectCandidates(
                allCombos,
                buyerAllergies,
                buyer.getDietPreference(),
                java.util.Set.of(meal.getMealType()),
                nutritionMap,
                30
        );

        // Exclude combo currently in this meal, prefer combos unused in the same day / whole plan, and randomize to avoid A<->B loops
        java.util.Set<Integer> currentComboIds = meal.getPlanMealItems().stream()
                .filter(i -> i.getBuildCombo() != null)
                .map(i -> i.getBuildCombo().getComboId())
                .collect(java.util.stream.Collectors.toSet());

        java.util.Set<Integer> sameDayComboIds = new java.util.HashSet<>(currentComboIds);
        if (meal.getPlanDay() != null && meal.getPlanDay().getPlanMeals() != null) {
            meal.getPlanDay().getPlanMeals().stream()
                    .filter(m -> m.getPlanMealItems() != null)
                    .flatMap(m -> m.getPlanMealItems().stream())
                    .filter(i -> i.getBuildCombo() != null)
                    .map(i -> i.getBuildCombo().getComboId())
                    .forEach(sameDayComboIds::add);
        }

        java.util.Set<Integer> planComboIds = new java.util.HashSet<>(sameDayComboIds);
        if (plan.getPlanDays() != null) {
            plan.getPlanDays().stream()
                    .filter(d -> d.getPlanMeals() != null)
                    .flatMap(d -> d.getPlanMeals().stream())
                    .filter(m -> m.getPlanMealItems() != null)
                    .flatMap(m -> m.getPlanMealItems().stream())
                    .filter(i -> i.getBuildCombo() != null)
                    .map(i -> i.getBuildCombo().getComboId())
                    .forEach(planComboIds::add);
        }

        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> unusedInPlan = candidates.stream()
                .filter(c -> !planComboIds.contains(c.getComboId()))
                .toList();
        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> unusedInDay = candidates.stream()
                .filter(c -> !sameDayComboIds.contains(c.getComboId()))
                .toList();
        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> notCurrent = candidates.stream()
                .filter(c -> !currentComboIds.contains(c.getComboId()))
                .toList();

        List<com.sang.be_capnong.service.mealplan.CandidateComboDto> eligible;
        if (!unusedInPlan.isEmpty()) {
            eligible = unusedInPlan;
        } else if (!unusedInDay.isEmpty()) {
            eligible = unusedInDay;
        } else if (!notCurrent.isEmpty()) {
            eligible = notCurrent;
        } else {
            eligible = candidates;
        }

        if (eligible.isEmpty()) {
            throw new AppException(ErrorCode.NO_SUITABLE_COMBOS);
        }

        int pickIdx = eligible.size() == 1 ? 0 : java.util.concurrent.ThreadLocalRandom.current().nextInt(eligible.size());
        com.sang.be_capnong.service.mealplan.CandidateComboDto chosen = eligible.get(pickIdx);
        BuildCombo chosenEntity = buildComboRepository.findById(chosen.getComboId())
                .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));

        int people = plan.getNumberOfPeople() != null && plan.getNumberOfPeople() > 0 ? plan.getNumberOfPeople() : 2;
        int qty = Math.max(1, (int) Math.ceil((double) people / 3.0));

        List<PlanMealItem> oldItems = new java.util.ArrayList<>(meal.getPlanMealItems());
        meal.getPlanMealItems().clear();
        planMealItemRepository.deleteAll(oldItems);

        PlanMealItem newItem = PlanMealItem.builder()
                .planMeal(meal)
                .buildCombo(chosenEntity)
                .quantity(qty)
                .unitPriceSnapshot(chosenEntity.getPrice())
                .isAiSuggested(true)
                .userOverride(false)
                .position(1)
                .build();
        meal.getPlanMealItems().add(newItem);
        planMealItemRepository.save(newItem);

        plan.setUpdatedAt(LocalDateTime.now());
        return buildPlanMapper.toPlanMealResponse(meal);
    }

    private MealType parseMealTypeSafely(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MealType.valueOf(raw.toUpperCase().trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private boolean hasAtLeastOnePersistableMeal(
            com.sang.be_capnong.service.mealplan.GeneratedPlan planOutput,
            java.util.Set<MealType> targetMealTypes,
            java.util.Map<Integer, BuildCombo> comboEntityMap
    ) {
        if (planOutput == null || planOutput.getDays() == null || planOutput.getDays().isEmpty()) {
            return false;
        }
        for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedDay gDay : planOutput.getDays()) {
            if (gDay.getMeals() == null) continue;
            for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedMeal gMeal : gDay.getMeals()) {
                MealType mt = parseMealTypeSafely(gMeal.getMealType());
                if (mt == null) continue;
                if (targetMealTypes != null && !targetMealTypes.isEmpty() && !targetMealTypes.contains(mt)) {
                    continue;
                }
                if (gMeal.getItems() != null) {
                    for (com.sang.be_capnong.service.mealplan.GeneratedPlan.GeneratedItem gItem : gMeal.getItems()) {
                        if (gItem.getComboId() != null && comboEntityMap.containsKey(gItem.getComboId())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void validateNoAllergenConflictForBuyer(User buyer, BuildCombo combo) {
        if (buyer == null || combo == null) return;
        List<UserAllergy> userAllergies = userAllergyRepository.findByBuyer_Id(buyer.getId());
        if (userAllergies == null || userAllergies.isEmpty()) return;

        java.util.Set<Integer> buyerAllergenIds = new java.util.HashSet<>();
        java.util.Map<String, String> normalizedToOriginal = new java.util.LinkedHashMap<>();
        for (UserAllergy ua : userAllergies) {
            Allergen a = ua.getAllergen();
            if (a == null) continue;
            buyerAllergenIds.add(a.getId());
            if (a.getName() != null) {
                String fullNorm = normalizeForAllergenMatch(a.getName());
                if (!fullNorm.isBlank()) normalizedToOriginal.putIfAbsent(fullNorm, a.getName());
                for (String part : a.getName().split("[,;/\\n]+")) {
                    String sub = normalizeForAllergenMatch(part);
                    if (sub.length() >= 2) normalizedToOriginal.putIfAbsent(sub, a.getName());
                }
            }
        }

        java.util.Set<String> matchedAllergens = new java.util.LinkedHashSet<>();
        if (combo.getProductCombos() != null) {
            for (ProductCombo pc : combo.getProductCombos()) {
                Product p = pc.getProduct();
                if (p == null) continue;
                if (p.getProductAllergens() != null) {
                    for (ProductAllergen pa : p.getProductAllergens()) {
                        Allergen a = pa.getAllergen();
                        if (a != null && (buyerAllergenIds.contains(a.getId())
                                || normalizedToOriginal.containsKey(normalizeForAllergenMatch(a.getName())))) {
                            matchedAllergens.add(a.getName());
                        }
                    }
                }
                String normProd = normalizeForAllergenMatch(p.getProductName());
                for (java.util.Map.Entry<String, String> entry : normalizedToOriginal.entrySet()) {
                    if (normProd.contains(entry.getKey())) {
                        matchedAllergens.add(entry.getValue());
                    }
                }
            }
        }
        String normComboName = normalizeForAllergenMatch(combo.getComboName());
        for (java.util.Map.Entry<String, String> entry : normalizedToOriginal.entrySet()) {
            if (normComboName.contains(entry.getKey())) {
                matchedAllergens.add(entry.getValue());
            }
        }

        if (!matchedAllergens.isEmpty()) {
            throw new AppException(
                    ErrorCode.ALLERGEN_CONFLICT,
                    "Combo '" + combo.getComboName() + "' chứa thành phần nằm trong danh sách dị ứng của bạn ("
                            + String.join(", ", matchedAllergens) + ")."
            );
        }
    }

    private String normalizeForAllergenMatch(String s) {
        if (s == null) return "";
        String normalized = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return normalized.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace("đ", "d").replace("Đ", "D")
                .toLowerCase().trim();
    }

    private String formatDietLabel(com.sang.be_capnong.enums.DietPreference diet) {
        if (diet == null) return "Bình thường";
        return switch (diet) {
            case VEGAN -> "Thuần chay";
            case VEGETARIAN -> "Ăn chay";
            case NON_VEGETARIAN -> "Bình thường";
        };
    }
}
