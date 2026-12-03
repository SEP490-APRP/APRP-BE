package com.sang.be_capnong.dto.response.hub;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sang.be_capnong.enums.UserStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubManagerResponse {
    int userId;
    String email;
    String fullName;
    String phoneNumber;
    UserStatus status;
    Integer hubId;
    String hubName;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    LocalDateTime createdAt;
}
