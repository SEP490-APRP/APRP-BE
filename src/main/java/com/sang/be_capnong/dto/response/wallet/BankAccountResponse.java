package com.sang.be_capnong.dto.response.wallet;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class BankAccountResponse {
    int id;
    String bankName;
    String bankAccountNumber;
    String bankAccountHolder;
    @com.fasterxml.jackson.annotation.JsonProperty("isDefault")
    boolean isDefault;
    LocalDateTime createdAt;
}
