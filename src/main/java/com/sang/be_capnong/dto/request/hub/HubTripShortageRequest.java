package com.sang.be_capnong.dto.request.hub;

import lombok.AccessLevel;
import lombok.Data;
import lombok.experimental.FieldDefaults;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripShortageRequest {
    String note;
    String photoUrl;
    Double latitude;
    Double longitude;
}
