package com.sang.be_capnong.dto.request.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** Payload WebSocket tài xế xe tải gửi vị trí realtime trên chuyến ra hub */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripLocationRequest {
    Integer tripId;
    Double latitude;
    Double longitude;
    Boolean isFake;
    Boolean gpsOff;
}
