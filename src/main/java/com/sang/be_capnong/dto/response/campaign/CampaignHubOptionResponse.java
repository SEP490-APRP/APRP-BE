package com.sang.be_capnong.dto.response.campaign;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** Thông tin định vị tối giản của Hub đang hoạt động phục vụ lập kế hoạch giao hàng chiến dịch */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CampaignHubOptionResponse {
    int hubId;
    String name;
    String address;
    Double latitude;
    Double longitude;
    boolean active;
}
