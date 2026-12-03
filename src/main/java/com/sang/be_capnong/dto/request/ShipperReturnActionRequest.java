package com.sang.be_capnong.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ShipperReturnActionRequest {

    String note;

    String proofImageUrl;

    /** Toạ độ GPS hiện tại của Shipper để đối soát bán kính Geofence <= 500m */
    Double latitude;

    Double longitude;
}
