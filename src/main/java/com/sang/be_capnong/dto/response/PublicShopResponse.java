package com.sang.be_capnong.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.sang.be_capnong.enums.UserStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

/**
 * Thông tin gian hàng công khai phục vụ Guest / Buyer xem trang cửa hàng mà không lộ dữ liệu cá nhân.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PublicShopResponse {
    int id;
    String shopName;
    String fullName;
    String phoneNumber;
    String address;
    UserStatus status;
    Boolean shopActive;
    Double ratingAverage;
    String description;
    String logoUrl;
    String achievement;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    LocalDateTime createAt;
}
