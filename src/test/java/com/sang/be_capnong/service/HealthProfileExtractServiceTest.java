package com.sang.be_capnong.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.ConfirmHealthProfileRequest;
import com.sang.be_capnong.dto.request.HealthProfileExtractRequest;
import com.sang.be_capnong.dto.response.HealthProfileExtractResponse;
import com.sang.be_capnong.dto.response.UserHealthProfileResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.impl.HealthProfileExtractServiceImpl;
import com.sang.be_capnong.service.mealplan.ai.FakeMealPlanAiClient;
import com.sang.be_capnong.service.mealplan.ai.ProfileExtraction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HealthProfileExtractServiceTest {

    @Mock
    UserRepository userRepository;
    @Mock
    UserAllergyRepository userAllergyRepository;
    @Mock
    UserHealthConditionRepository userHealthConditionRepository;
    @Mock
    AllergenRepository allergenRepository;
    @Mock
    HealthConditionRepository healthConditionRepository;
    @Mock
    ProfileUpdateRequestRepository profileUpdateRequestRepository;
    @Mock
    HealthProfileService healthProfileService;

    @Spy
    FakeMealPlanAiClient fakeMealPlanAiClient = new FakeMealPlanAiClient();
    @Spy
    ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    HealthProfileExtractServiceImpl healthProfileExtractService;

    User mockBuyer;

    @BeforeEach
    void setUp() {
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
    void extractProfile_success_createsProfileUpdateRequest() {
        when(userRepository.findById(1)).thenReturn(Optional.of(mockBuyer));
        when(userAllergyRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(userHealthConditionRepository.findByBuyer_Id(1)).thenReturn(Collections.emptyList());
        when(allergenRepository.findAll()).thenReturn(List.of(
                Allergen.builder().id(1).name("Đậu phộng").build(),
                Allergen.builder().id(2).name("Hải sản").build()
        ));
        when(healthConditionRepository.findAll()).thenReturn(List.of(
                HealthCondition.builder().id(1).name("Tiểu đường").build()
        ));
        when(profileUpdateRequestRepository.save(any(ProfileUpdateRequest.class)))
                .thenAnswer(invocation -> {
                    ProfileUpdateRequest pur = invocation.getArgument(0);
                    pur.setId(99);
                    return pur;
                });

        HealthProfileExtractRequest request = HealthProfileExtractRequest.builder()
                .text("Tôi bị dị ứng đậu phộng và hải sản, đang ăn chay")
                .build();

        HealthProfileExtractResponse response = healthProfileExtractService.extractProfile(request);

        assertNotNull(response);
        assertEquals(99, response.getRequestId());
        assertNotNull(response.getDiff());
        verify(profileUpdateRequestRepository, atLeastOnce()).save(any(ProfileUpdateRequest.class));
    }

    @Test
    void confirmRequest_alreadyConfirmed_throwsException() {
        ProfileUpdateRequest request = ProfileUpdateRequest.builder()
                .id(10)
                .buyer(mockBuyer)
                .confirmedAt(LocalDateTime.now())
                .extractedDiff("{\"addAllergies\": [\"Đậu phộng\"]}")
                .build();

        when(userRepository.findById(1)).thenReturn(Optional.of(mockBuyer));
        when(profileUpdateRequestRepository.findByIdAndBuyer_Id(10, 1)).thenReturn(Optional.of(request));

        ConfirmHealthProfileRequest confirmRequest = ConfirmHealthProfileRequest.builder().build();

        AppException ex = assertThrows(AppException.class, () ->
                healthProfileExtractService.confirmProfileUpdate(10, confirmRequest)
        );

        assertEquals(ErrorCode.REQUEST_ALREADY_CONFIRMED, ex.getErrorCode());
    }

    @Test
    void confirmRequest_success_idempotentAndUpdatesProfile() {
        ProfileUpdateRequest request = ProfileUpdateRequest.builder()
                .id(10)
                .buyer(mockBuyer)
                .confirmedAt(null)
                .extractedDiff("{\"addAllergies\": [\"Đậu phộng\"]}")
                .build();

        Allergen peanut = Allergen.builder().id(1).name("Đậu phộng").build();

        when(userRepository.findById(1)).thenReturn(Optional.of(mockBuyer));
        when(profileUpdateRequestRepository.findByIdAndBuyer_Id(10, 1)).thenReturn(Optional.of(request));
        when(allergenRepository.findByNameIgnoreCase("Đậu phộng")).thenReturn(Optional.of(peanut));
        when(userAllergyRepository.existsByBuyer_IdAndAllergen_Id(1, 1)).thenReturn(false);
        when(healthProfileService.getMyHealthProfile()).thenReturn(UserHealthProfileResponse.builder().build());

        ConfirmHealthProfileRequest confirmRequest = ConfirmHealthProfileRequest.builder()
                .diff(ProfileExtraction.builder()
                        .addAllergies(List.of("Đậu phộng"))
                        .build())
                .build();

        healthProfileExtractService.confirmProfileUpdate(10, confirmRequest);

        assertNotNull(request.getConfirmedAt());
        verify(userAllergyRepository, times(1)).save(any(UserAllergy.class));
        verify(profileUpdateRequestRepository, times(1)).save(request);
    }
}
