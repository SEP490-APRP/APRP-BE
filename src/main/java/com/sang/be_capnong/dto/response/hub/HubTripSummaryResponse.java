package com.sang.be_capnong.dto.response.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Tóm tắt các chuyến xe sắp tới hoặc đang giao hàng vào một Hub cụ thể */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripSummaryResponse {
    int tripId;
    int campaignId;
    String campaignTitle;
    int tripNo;
    String status;
    LocalDate pickupDate;
    LocalDateTime startedAt;
    String driverName;
    String driverPhone;
    String vehicleNumber;
    double stopKg;
    int stopOrderCount;
    int stopIndex;
    int totalStops;
    boolean stopArrived;
    boolean stopConfirmed;
    boolean trackingActive;
}
