package com.sang.be_capnong.dto.request.wallet;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class BankAccountCreateRequest {
    String bankName;
    String bankAccountNumber;
    String bankAccountHolder;
    Boolean setAsDefault;
}
