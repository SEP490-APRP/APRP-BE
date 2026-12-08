package com.sang.be_capnong.dto.request.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** Tọa độ GPS shipper gửi lên khi xác nhận tới điểm tập kết (hoặc các điểm dừng) */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripLocationActionRequest {
    Double latitude;
    Double longitude;
}
