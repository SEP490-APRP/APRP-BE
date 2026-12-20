package com.sang.be_capnong.service.mealplan;

import com.sang.be_capnong.service.mealplan.ai.ExtractionInput;
import com.sang.be_capnong.service.mealplan.ai.FakeMealPlanAiClient;
import com.sang.be_capnong.service.mealplan.ai.ProfileExtraction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FakeMealPlanAiClientTest {

    private FakeMealPlanAiClient client;

    @BeforeEach
    void setUp() {
        client = new FakeMealPlanAiClient();
    }

    @Test
    void extractProfile_addsConditionAndAllergy_andExtractsPlanParams() {
        ExtractionInput input = ExtractionInput.builder()
                .text("Tôi bị táo bón và dị ứng lạc, hãy lên kế hoạch 3 ngày cho 4 người")
                .knownAllergens(List.of("Đậu phộng", "Tôm", "Cua"))
                .knownConditions(List.of("Táo bón", "Đau dạ dày"))
                .currentAllergies(List.of())
                .currentConditions(List.of())
                .build();

        ProfileExtraction result = client.extractProfile(input);

        assertNotNull(result);
        assertTrue(result.getAddConditions().contains("Táo bón"), "Must extract condition 'Táo bón'");
        assertTrue(result.getAddAllergies().contains("Đậu phộng"), "Must map synonym 'lạc' to 'Đậu phộng'");
        assertNotNull(result.getPlanRequest());
        assertEquals(3, result.getPlanRequest().getNumberOfDays());
        assertEquals(4, result.getPlanRequest().getNumberOfPeople());
    }

    @Test
    void extractProfile_removesConditionAndAllergy() {
        ExtractionInput input = ExtractionInput.builder()
                .text("Tôi đã khỏi táo bón và hết dị ứng đậu phộng rồi")
                .knownAllergens(List.of("Đậu phộng"))
                .knownConditions(List.of("Táo bón"))
                .currentAllergies(List.of("Đậu phộng"))
                .currentConditions(List.of("Táo bón"))
                .build();

        ProfileExtraction result = client.extractProfile(input);

        assertNotNull(result);
        assertTrue(result.getRemoveConditions().contains("Táo bón"), "Must put resolved condition into remove_conditions");
        assertTrue(result.getRemoveAllergies().contains("Đậu phộng"), "Must put resolved allergy into remove_allergies");
    }

    @Test
    void generatePlan_rotatesCandidatesAcrossDays() {
        CandidateComboDto b1 = CandidateComboDto.builder().comboId(1).mealType(com.sang.be_capnong.enums.MealType.BREAKFAST).build();
        CandidateComboDto l1 = CandidateComboDto.builder().comboId(2).mealType(com.sang.be_capnong.enums.MealType.LUNCH).build();
        CandidateComboDto d1 = CandidateComboDto.builder().comboId(3).mealType(com.sang.be_capnong.enums.MealType.DINNER).build();

        com.sang.be_capnong.service.mealplan.ai.GenerationInput input = com.sang.be_capnong.service.mealplan.ai.GenerationInput.builder()
                .constraints(com.sang.be_capnong.service.mealplan.ai.GenerationInput.Constraints.builder()
                        .numberOfDays(2)
                        .numberOfPeople(3)
                        .mealTypes(List.of(com.sang.be_capnong.enums.MealType.BREAKFAST, com.sang.be_capnong.enums.MealType.LUNCH, com.sang.be_capnong.enums.MealType.DINNER))
                        .build())
                .buyer(com.sang.be_capnong.service.mealplan.ai.GenerationInput.BuyerContext.builder().build())
                .candidates(List.of(b1, l1, d1))
                .build();

        GeneratedPlan plan = client.generatePlan(input);

        assertNotNull(plan);
        assertEquals(2, plan.getDays().size());
        assertEquals(3, plan.getDays().get(0).getMeals().size());
        assertEquals(3, plan.getDays().get(0).getMeals().get(0).getItems().get(0).getQuantity());
    }
}
