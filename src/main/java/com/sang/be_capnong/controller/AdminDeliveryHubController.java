package com.sang.be_capnong.controller;

import com.sang.be_capnong.dto.request.hub.DeliveryHubRequest;
import com.sang.be_capnong.dto.request.hub.HubManagerCreateRequest;
import com.sang.be_capnong.dto.request.hub.HubManagerUpdateRequest;
import com.sang.be_capnong.dto.response.ApiResponse;
import com.sang.be_capnong.dto.response.hub.DeliveryHubResponse;
import com.sang.be_capnong.dto.response.hub.HubManagerResponse;
import com.sang.be_capnong.service.campaign.DeliveryHubService;
import com.sang.be_capnong.service.campaign.HubManagerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/hubs")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Delivery Hub - Admin", description = "Điểm trung chuyển: xe CapNong chở thùng đã đóng gói tới đây, shipper lấy hàng tại hub")
public class AdminDeliveryHubController {

    DeliveryHubService hubService;
    HubManagerService hubManagerService;
    com.sang.be_capnong.service.CampaignService campaignService;
    com.sang.be_capnong.service.campaign.HubTripTrackingService hubTripTrackingService;

    @Operation(summary = "Danh sách hub (kể cả hub đã ngưng)")
    @GetMapping("")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<DeliveryHubResponse>> list(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return ApiResponse.<List<DeliveryHubResponse>>builder().result(hubService.list(activeOnly)).build();
    }

    @Operation(summary = "Hàng chiến dịch ở một hub kèm mã QR thùng")
    @GetMapping("/{id}/orders")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>> orders(@PathVariable int id) {
        return ApiResponse.<List<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>>builder().result(campaignService.getHubOrders(id)).build();
    }

    @Operation(summary = "Danh sách chuyến xe tải đang vận chuyển hoặc sắp tới Hub")
    @GetMapping("/{id}/incoming-trips")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<com.sang.be_capnong.dto.response.hub.HubTripSummaryResponse>> incomingTrips(@PathVariable int id) {
        return ApiResponse.<List<com.sang.be_capnong.dto.response.hub.HubTripSummaryResponse>>builder()
                .result(hubTripTrackingService.getHubIncomingTrips(id))
                .build();
    }

    @Operation(summary = "Hub xác nhận đã nhận hàng")
    @PutMapping("/{id}/orders/receive")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Integer> receive(@PathVariable int id, @RequestBody com.sang.be_capnong.dto.request.campaign.PreOrderBatchRequest request) {
        return ApiResponse.<Integer>builder().result(campaignService.receiveAtHub(id, request)).build();
    }

    @Operation(summary = "Hub báo đơn thiếu / hư")
    @PutMapping("/{id}/orders/{preOrderId}/issue")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<com.sang.be_capnong.dto.response.campaign.PreOrderResponse> issue(@PathVariable int id, @PathVariable int preOrderId,
            @RequestBody com.sang.be_capnong.dto.request.hub.HubIssueRequest request) {
        return ApiResponse.<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>builder()
                .result(campaignService.reportHubIssue(id, preOrderId, request)).build();
    }

    @Operation(summary = "Hub xác nhận nhận thực tế đơn có thiếu/hư (trừ thùng hư, hoàn cọc)")
    @PutMapping("/{id}/orders/{preOrderId}/confirm-issue")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<com.sang.be_capnong.dto.response.campaign.PreOrderResponse> confirmIssue(
            @PathVariable int id,
            @PathVariable int preOrderId,
            @RequestBody(required = false) com.sang.be_capnong.dto.request.hub.ConfirmHubIssueRequest request) {
        return ApiResponse.<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>builder()
                .result(campaignService.confirmHubIssue(id, preOrderId, request != null ? request.getSettlementMethod() : null))
                .build();
    }

    @Operation(summary = "Hủy báo đơn thiếu/hư")
    @PutMapping("/{id}/orders/{preOrderId}/clear-issue")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<com.sang.be_capnong.dto.response.campaign.PreOrderResponse> clearIssue(@PathVariable int id, @PathVariable int preOrderId) {
        return ApiResponse.<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>builder()
                .result(campaignService.clearHubIssue(id, preOrderId)).build();
    }

    @Operation(summary = "Hub xác nhận đã nhận lại hàng hoàn từ shipper giao thất bại do hàng hỏng/có vấn đề (nhả COD, hoàn 100% cọc Buyer)")
    @PutMapping("/{id}/orders/{preOrderId}/confirm-return")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<com.sang.be_capnong.dto.response.campaign.PreOrderResponse> confirmFailedReturn(@PathVariable int id, @PathVariable int preOrderId) {
        return ApiResponse.<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>builder()
                .result(campaignService.confirmFailedReturnAtHub(id, preOrderId)).build();
    }

    @Operation(summary = "Hub từ chối xác nhận nhận lại hàng hoàn (yêu cầu shipper kiểm tra/bàn giao lại)")
    @PutMapping("/{id}/orders/{preOrderId}/reject-return")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<com.sang.be_capnong.dto.response.campaign.PreOrderResponse> rejectFailedReturn(
            @PathVariable int id,
            @PathVariable int preOrderId,
            @RequestBody(required = false) java.util.Map<String, String> body) {
        String note = body != null ? body.getOrDefault("note", body.get("reason")) : null;
        return ApiResponse.<com.sang.be_capnong.dto.response.campaign.PreOrderResponse>builder()
                .result(campaignService.rejectFailedReturnAtHub(id, preOrderId, note)).build();
    }

    @Operation(summary = "Thêm hub")
    @PostMapping("")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DeliveryHubResponse> create(@RequestBody DeliveryHubRequest request) {
        return ApiResponse.<DeliveryHubResponse>builder().result(hubService.create(request)).build();
    }

    @Operation(summary = "Sửa hub")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DeliveryHubResponse> update(@PathVariable int id, @RequestBody DeliveryHubRequest request) {
        return ApiResponse.<DeliveryHubResponse>builder().result(hubService.update(id, request)).build();
    }

    @Operation(summary = "Ngưng dùng hub")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DeliveryHubResponse> deactivate(@PathVariable int id) {
        return ApiResponse.<DeliveryHubResponse>builder().result(hubService.deactivate(id)).build();
    }

    @Operation(summary = "Danh sách tài khoản Admin con (Admin Hub & Admin Chiến dịch) (Admin tổng)")
    @GetMapping("/managers")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<HubManagerResponse>> listManagers(
            @RequestParam(required = false) Integer hubId,
            @RequestParam(required = false) Integer campaignId,
            @RequestParam(required = false) String scopeType
    ) {
        return ApiResponse.<List<HubManagerResponse>>builder()
                .result(hubManagerService.list(hubId, campaignId, scopeType))
                .build();
    }

    @Operation(summary = "Tạo tài khoản Admin con (Hub hoặc Chiến dịch) (Admin tổng)")
    @PostMapping("/managers")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<HubManagerResponse> createManager(@RequestBody @Valid HubManagerCreateRequest request) {
        return ApiResponse.<HubManagerResponse>builder().result(hubManagerService.create(request)).build();
    }

    @Operation(summary = "Cập nhật phạm vi phụ trách hoặc khoá/mở tài khoản Admin con (Admin tổng)")
    @PutMapping("/managers/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<HubManagerResponse> updateManager(@PathVariable int userId, @RequestBody @Valid HubManagerUpdateRequest request) {
        return ApiResponse.<HubManagerResponse>builder().result(hubManagerService.update(userId, request)).build();
    }

    @Operation(summary = "Xoá tài khoản nhân sự vận hành khi đã khoá hoặc chiến dịch/hub đã đóng (Admin tổng)")
    @DeleteMapping("/managers/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> deleteManager(@PathVariable int userId) {
        hubManagerService.delete(userId);
        return ApiResponse.<Void>builder().message("Đã xoá tài khoản nhân sự vận hành").build();
    }
}
