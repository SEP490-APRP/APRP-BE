package com.sang.be_capnong.service;

import com.sang.be_capnong.dto.request.ManualHealthProfileUpdateRequest;
import com.sang.be_capnong.dto.response.AllergenResponse;
import com.sang.be_capnong.dto.response.HealthConditionResponse;
import com.sang.be_capnong.dto.response.UserHealthProfileResponse;
import com.sang.be_capnong.entity.Allergen;
import com.sang.be_capnong.entity.HealthCondition;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.entity.UserAllergy;
import com.sang.be_capnong.entity.UserHealthCondition;
import com.sang.be_capnong.enums.DietPreference;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.HealthProfileMapper;
import com.sang.be_capnong.repository.AllergenRepository;
import com.sang.be_capnong.repository.HealthConditionRepository;
import com.sang.be_capnong.repository.UserAllergyRepository;
import com.sang.be_capnong.repository.UserHealthConditionRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.impl.HealthProfileServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HealthProfileServiceTest {

    @Mock UserRepository userRepository;
    @Mock AllergenRepository allergenRepository;
    @Mock HealthConditionRepository healthConditionRepository;
    @Mock UserAllergyRepository userAllergyRepository;
    @Mock UserHealthConditionRepository userHealthConditionRepository;
    @Spy HealthProfileMapper healthProfileMapper = Mappers.getMapper(HealthProfileMapper.class);

    private HealthProfileServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new HealthProfileServiceImpl(
                userRepository,
                allergenRepository,
                healthConditionRepository,
                userAllergyRepository,
                userHealthConditionRepository,
                healthProfileMapper
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of(new SimpleGrantedAuthority("ROLE_BUYER")))
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void updateManual_deduplicatesAndFiltersNonPositiveIds_andFlushesBeforeSave() {
        User buyer = User.builder().id(1).dietPreference(DietPreference.NON_VEGETARIAN).build();
        Allergen peanut = Allergen.builder().id(10).name("Đậu phộng").build();
        HealthCondition reflux = HealthCondition.builder().id(20).name("Trào ngược dạ dày").build();

        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(allergenRepository.findById(10)).thenReturn(Optional.of(peanut));
        when(healthConditionRepository.findById(20)).thenReturn(Optional.of(reflux));
        when(userAllergyRepository.findByBuyer_Id(1))
                .thenReturn(List.of(UserAllergy.builder().buyer(buyer).allergen(peanut).build()));
        when(userHealthConditionRepository.findByBuyer_Id(1))
                .thenReturn(List.of(UserHealthCondition.builder().buyer(buyer).condition(reflux).build()));

        ManualHealthProfileUpdateRequest req = ManualHealthProfileUpdateRequest.builder()
                .dietPreference(DietPreference.VEGAN)
                .allergenIds(Arrays.asList(10, 10, -5, null))
                .conditionIds(Arrays.asList(20, 0, 20, null))
                .build();

        UserHealthProfileResponse res = service.updateMyHealthProfileManual(req);

        assertEquals(DietPreference.VEGAN, res.getDietPreference());
        assertEquals(1, res.getAllergens().size());
        assertEquals(10, res.getAllergens().get(0).getId());
        assertEquals(1, res.getHealthConditions().size());
        assertEquals(20, res.getHealthConditions().get(0).getId());

        InOrder order = inOrder(userAllergyRepository, userHealthConditionRepository);
        order.verify(userAllergyRepository).deleteByBuyer_Id(1);
        order.verify(userAllergyRepository).flush();
        order.verify(userAllergyRepository).saveAll(any());
        order.verify(userHealthConditionRepository).deleteByBuyer_Id(1);
        order.verify(userHealthConditionRepository).flush();
        order.verify(userHealthConditionRepository).saveAll(any());

        ArgumentCaptor<List<UserAllergy>> allergyCaptor = ArgumentCaptor.forClass(List.class);
        verify(userAllergyRepository).saveAll(allergyCaptor.capture());
        assertEquals(1, allergyCaptor.getValue().size());
    }

    @Test
    void updateManual_unknownAllergen_throwsAllergenNotFound() {
        User buyer = User.builder().id(1).dietPreference(DietPreference.NON_VEGETARIAN).build();
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(allergenRepository.findById(999)).thenReturn(Optional.empty());

        ManualHealthProfileUpdateRequest req = ManualHealthProfileUpdateRequest.builder()
                .allergenIds(List.of(999))
                .build();

        AppException ex = assertThrows(AppException.class, () -> service.updateMyHealthProfileManual(req));
        assertEquals(ErrorCode.ALLERGEN_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void updateManual_unknownCondition_throwsConditionNotFound() {
        User buyer = User.builder().id(1).dietPreference(DietPreference.NON_VEGETARIAN).build();
        when(userRepository.findById(1)).thenReturn(Optional.of(buyer));
        when(healthConditionRepository.findById(888)).thenReturn(Optional.empty());

        ManualHealthProfileUpdateRequest req = ManualHealthProfileUpdateRequest.builder()
                .conditionIds(List.of(888))
                .build();

        AppException ex = assertThrows(AppException.class, () -> service.updateMyHealthProfileManual(req));
        assertEquals(ErrorCode.HEALTH_CONDITION_NOT_FOUND, ex.getErrorCode());
    }
}
