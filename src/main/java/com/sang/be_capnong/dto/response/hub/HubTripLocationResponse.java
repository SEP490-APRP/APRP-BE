package com.sang.be_capnong.dto.response.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

/** Payload WebSocket phát vị trí realtime của chuyến xe tải ra hub */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripLocationResponse {
    Integer tripId;
    String tripStatus;
    Integer activeStopIndex;
    Boolean trackingActive;
    Double latitude;
    Double longitude;
    Boolean isFake;
    Boolean gpsOff;
    LocalDateTime updatedAt;
    Double distanceKm;
    Integer estimatedMinutes;
}
