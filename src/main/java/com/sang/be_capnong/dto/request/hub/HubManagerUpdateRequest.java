package com.sang.be_capnong.dto.request.hub;

import com.sang.be_capnong.enums.UserStatus;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubManagerUpdateRequest {

    @Size(max = 150, message = "Họ tên tối đa 150 ký tự")
    String fullName;

    @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    String phoneNumber;

    Integer hubId;

    /** Chỉ cho phép ACTIVE hoặc LOCKED */
    UserStatus status;
}
