package com.sang.be_capnong.controller;

import com.sang.be_capnong.dto.response.ApiResponse;
import com.sang.be_capnong.dto.response.hub.HubTripTrackingResponse;
import com.sang.be_capnong.service.campaign.HubTripTrackingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/hub-trips")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Hub Trip Tracking - Admin", description = "Theo dõi vị trí xe tải chở hàng ra Hub dành cho Admin Chiến dịch và Admin Hub")
public class AdminHubTripTrackingController {

    HubTripTrackingService hubTripTrackingService;

    @Operation(summary = "Xem lộ trình & vị trí realtime của chuyến xe tải (chỉ Admin Chiến dịch / Admin Hub phụ trách)")
    @GetMapping("/{tripId}/tracking")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<HubTripTrackingResponse> tracking(@PathVariable int tripId) {
        return ApiResponse.<HubTripTrackingResponse>builder()
                .result(hubTripTrackingService.getAdminTracking(tripId))
                .build();
    }
}
