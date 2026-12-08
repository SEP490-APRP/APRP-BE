package com.sang.be_capnong.dto.response.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Snapshot đầy đủ phục vụ màn hình bản đồ theo dõi chuyến xe ra hub (đã lọc theo quyền xem) */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripTrackingResponse {
    int tripId;
    int campaignId;
    String campaignTitle;
    int tripNo;
    String status;
    LocalDate pickupDate;
    LocalDateTime acceptedAt;
    LocalDateTime arrivedAtSiteAt;
    LocalDateTime startedAt;
    LocalDateTime deliveredAt;
    String loadPhotoUrl;
    String driverName;
    String driverPhone;
    String vehicleNumber;
    double totalKg;
    int boxTotal;
    int boxLoaded;
    String collectionSiteName;
    String collectionSiteAddress;
    Double collectionSiteLatitude;
    Double collectionSiteLongitude;
    /** CAMPAIGN_ADMIN | HUB_ADMIN | SHIPPER */
    String viewerScope;
    Integer viewerHubId;
    String wsTopic;
    boolean trackingActive;
    int activeStopIndex;
    Double latitude;
    Double longitude;
    Boolean gpsOff;
    LocalDateTime locationUpdatedAt;
    Double distanceKm;
    Integer estimatedMinutes;
    List<StopView> stops;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class StopView {
        int stopIndex;
        Integer hubId;
        String hubName;
        String hubAddress;
        Double hubLatitude;
        Double hubLongitude;
        Double kg;
        Integer orderCount;
        String arrivedAt;
        Boolean confirmed;
        String photoUrl;
        boolean ownHub;
        boolean masked;
    }
}
