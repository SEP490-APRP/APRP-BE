package com.sang.be_capnong.dto.response.campaign;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class FarmRegistrationResponse {
    int registrationId;
    int campaignId;
    String campaignTitle;
    String campaignStatus;
    LocalDateTime campaignCutoffAt;
    String collectionSiteName;
    String collectionSiteAddress;
    LocalDate deliveryDate;
    int shopId;
    String shopName;
    String shopPhone;
    BigDecimal surplusVolumeKg;
    LocalDate harvestDate;
    String note;
    Integer productId;
    String productName;
    List<String> productImageUrls;
    BigDecimal proposedPricePerKg;
    BigDecimal agreedPricePerKg;
    /** Giá thu mua áp dụng khi chi trả */
    BigDecimal effectivePricePerKg;
    BigDecimal campaignPricePerKg;
    Boolean priceCommitted;
    String shelfLifeTier;
    String status;
    String reviewNote;
    LocalDateTime reviewedAt;
    String adminSignature;
    LocalDateTime adminSignedAt;
    String shopSignature;
    LocalDateTime shopSignedAt;
    BigDecimal allocatedVolumeKg;
    BigDecimal receivedWeightKg;
    BigDecimal rejectedWeightKg;
    /** Kg đạt chuẩn ghi nhận vào chiến dịch */
    BigDecimal acceptedWeightKg;
    /** Kg được tính tiền = min(đạt chuẩn, phân bổ) */
    BigDecimal countedWeightKg;
    /** Kg thiếu so với phân bổ (0 nếu đủ) */
    BigDecimal shortfallKg;
    /** Kg nhận bổ sung thêm tại điểm tập kết */
    BigDecimal supplementKg;
    Boolean qualityPassed;
    List<String> intakePhotoUrls;
    String intakeNote;
    LocalDateTime intakeAt;
    /** Tiền dự tính sau khi cân = giá thu mua x kg tính tiền x (1 - phí); tiền thật chuyển khi hoàn thành chiến dịch */
    BigDecimal estimatedPayoutAmount;
    BigDecimal payoutAmount;
    LocalDateTime paidOutAt;
    LocalDateTime createdAt;
}
