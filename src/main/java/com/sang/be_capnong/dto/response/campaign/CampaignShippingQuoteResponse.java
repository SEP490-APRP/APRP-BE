package com.sang.be_capnong.dto.response.campaign;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/** Báo giá phí giao hàng cho đơn đặt trước (hiển thị trước khi đặt) */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CampaignShippingQuoteResponse {
    /** DELIVERY | PICKUP */
    String fulfillmentMethod;
    BigDecimal totalKg;
    Double distanceKm;
    /** Phí gốc theo khoảng cách, chưa giảm */
    BigDecimal baseFee;
    /** Phí giao theo khối lượng (0đ / 25.000đ / 35.000đ) */
    BigDecimal weightFee;
    /** Phụ phí tuyến xa (> 300 km, sàn hỗ trợ 50%) */
    BigDecimal longHaulFee;
    /** Ngưỡng km miễn phí tuyến xa (300 km) */
    Double freeDistanceKm;
    /** Phí phải trả sau khi giảm theo kg (đã gồm phụ phí tuyến xa nếu có) */
    BigDecimal shippingFee;
    int discountPercent;
    /** Mua thêm bấy nhiêu kg để lên mốc giảm kế tiếp */
    BigDecimal nextTierKg;
    String nextTierLabel;
    String note;

    // ── Quy tắc của chiến dịch (để FE hiển thị bảng cách tính) ──
    BigDecimal halfShipKg;
    BigDecimal freeShipKg;
    /** Phí cho đơn từ halfShipKg tới dưới freeShipKg, và cho đơn nhẹ hơn */
    BigDecimal midShipFee;
    BigDecimal smallShipFee;
    Boolean pickupEnabled;
    String collectionSiteName;
    String collectionSiteAddress;
}
