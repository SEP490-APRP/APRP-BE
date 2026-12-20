package com.sang.be_capnong.service;

import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShipperTaskGuardTest {

    @Mock OrderRepository orderRepository;
    @Mock ReturnRequestRepository returnRequestRepository;
    @Mock PreOrderRepository preOrderRepository;
    @Mock HubTripRepository hubTripRepository;
    @Mock UserRepository userRepository;

    @InjectMocks ShipperTaskGuard guard;

    @Test
    void scheduledFutureHubTrip_doesNotBlockNormalOrder() {
        HubTrip futureTrip = HubTrip.builder()
                .tripId(1)
                .status(HubTripStatus.ACCEPTED)
                .confirmed(true)
                .pickupDate(LocalDate.now().plusDays(2))
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(futureTrip));

        assertDoesNotThrow(() -> guard.ensureCanAccept(10, ShipperTaskGuard.TaskKind.ORDER));
    }

    @Test
    void unconfirmedTodayHubTrip_doesNotBlockNormalOrder() {
        HubTrip unconfirmed = HubTrip.builder()
                .tripId(2)
                .status(HubTripStatus.ACCEPTED)
                .confirmed(false)
                .pickupDate(LocalDate.now())
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(unconfirmed));

        assertDoesNotThrow(() -> guard.ensureCanAccept(10, ShipperTaskGuard.TaskKind.ORDER));
    }

    @Test
    void confirmedTodayHubTrip_blocksNormalOrder() {
        HubTrip activeToday = HubTrip.builder()
                .tripId(3)
                .status(HubTripStatus.ACCEPTED)
                .confirmed(true)
                .pickupDate(LocalDate.now())
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(activeToday));

        AppException ex = assertThrows(AppException.class,
                () -> guard.ensureCanAccept(10, ShipperTaskGuard.TaskKind.ORDER));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, ex.getErrorCode());
    }

    @Test
    void arrivedAtSiteHubTrip_blocksPreOrder() {
        HubTrip arrived = HubTrip.builder()
                .tripId(4)
                .status(HubTripStatus.ARRIVED_AT_SITE)
                .confirmed(true)
                .pickupDate(LocalDate.now())
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(arrived));

        AppException ex = assertThrows(AppException.class,
                () -> guard.ensureCanAcceptPreOrder(10, 5));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, ex.getErrorCode());
    }

    @Test
    void samePickupDateHubTrip_isBlocked_differentDateIsAllowed() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        HubTrip held = HubTrip.builder()
                .tripId(5)
                .status(HubTripStatus.ACCEPTED)
                .confirmed(false)
                .pickupDate(tomorrow)
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(held));

        AppException sameDay = assertThrows(AppException.class,
                () -> guard.ensureCanAcceptHubTrip(10, tomorrow));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, sameDay.getErrorCode());

        assertDoesNotThrow(() -> guard.ensureCanAcceptHubTrip(10, tomorrow.plusDays(1)));
    }

    @Test
    void executingAnotherHubTrip_blocksSecondTripExecution() {
        HubTrip inTransit = HubTrip.builder()
                .tripId(1)
                .status(HubTripStatus.IN_TRANSIT)
                .confirmed(true)
                .build();
        when(hubTripRepository.findByDriver_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of(inTransit));

        AppException ex = assertThrows(AppException.class, () -> guard.ensureCanExecuteHubTrip(10, 2));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, ex.getErrorCode());

        assertDoesNotThrow(() -> guard.ensureCanExecuteHubTrip(10, 1));
    }

    @Test
    void unreturnedDamagedPreOrder_blocksNewTasks() {
        when(preOrderRepository.existsByShipper_IdAndStatusAndReturnToHubRequiredTrueAndReturnedToHubAtIsNull(
                10, com.sang.be_capnong.enums.PreOrderStatus.FAILED)).thenReturn(true);

        AppException exOrder = assertThrows(AppException.class,
                () -> guard.ensureCanAccept(10, ShipperTaskGuard.TaskKind.ORDER));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, exOrder.getErrorCode());

        AppException exPre = assertThrows(AppException.class,
                () -> guard.ensureCanAcceptPreOrder(10, 5));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, exPre.getErrorCode());
    }

    @Test
    void lockedShipper_isBlockedByGuard() {
        com.sang.be_capnong.entity.User locked = com.sang.be_capnong.entity.User.builder()
                .id(10).status(com.sang.be_capnong.enums.UserStatus.LOCKED).build();
        when(userRepository.findByIdForUpdate(10)).thenReturn(java.util.Optional.of(locked));

        AppException ex = assertThrows(AppException.class,
                () -> guard.ensureCanAccept(10, ShipperTaskGuard.TaskKind.ORDER));
        assertEquals(ErrorCode.USER_LOCKED, ex.getErrorCode());
    }
}
