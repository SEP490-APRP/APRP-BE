package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.dto.request.ShippingFeeRequest;
import com.sang.be_capnong.dto.response.ShippingFeeResponse;
import com.sang.be_capnong.service.GoogleMapService;
import com.sang.be_capnong.service.ShippingFeeService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * ╔═══════════════════════════════════════════════════════════════════════════╗
 * ║  ShippingFeeServiceImpl — Tính phí vận chuyển dựa trên khoảng cách      ║
 * ╠═══════════════════════════════════════════════════════════════════════════╣
 * ║                                                                          ║
 * ║  Quy trình tổng quát (4 bước):                                          ║
 * ║                                                                          ║
 * ║  ① Geocode địa chỉ SHOP → [shopLat, shopLng]                            ║
 * ║     (Lấy địa chỉ của shop từ DB theo shopId)                            ║
 * ║                                                                          ║
 * ║  ② Geocode địa chỉ BUYER → [buyerLat, buyerLng]                         ║
 * ║     (Gọi Google Geocoding API cho địa chỉ người mua)                    ║
 * ║                                                                          ║
 * ║  ③ Tính khoảng cách SHOP → BUYER                                         ║
 * ║     (Gọi Google Distance Matrix API, trả về km theo đường thực tế)      ║
 * ║                                                                          ║
 * ║  ④ Áp bảng giá vận chuyển:                                               ║
 * ║     - < 5 km   : 15,000đ                                                 ║
 * ║     - 5–10 km  : 20,000đ                                                 ║
 * ║     - > 10 km  : 20,000đ + 4,000đ/km vượt quá 10km                      ║
 * ║     → Làm tròn lên 1,000đ gần nhất                                      ║
 * ║                                                                          ║
 * ║  Fallback: Nếu bất kỳ bước nào thất bại → trả phí mặc định 15,000đ     ║
 * ╚═══════════════════════════════════════════════════════════════════════════╝
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ShippingFeeServiceImpl implements ShippingFeeService {

    GoogleMapService googleMapService;
    UserRepository userRepository;

    @NonFinal
    @Value("${capnong.shipping.default-fee:18000}")
    long defaultFeeAmount = 18_000;

    @NonFinal
    @Value("${capnong.shipping.fee-under-5km:18000}")
    long feeUnder5Km = 18_000;

    @NonFinal
    @Value("${capnong.shipping.fee-5-to-10km:25000}")
    long fee5To10Km = 25_000;

    @NonFinal
    @Value("${capnong.shipping.fee-per-km-over-10:4500}")
    long feePerKmOver10 = 4_500;

    @NonFinal
    @Value("${capnong.shipping.free-weight-kg:10}")
    double freeWeightKg = 10.0;

    @NonFinal
    @Value("${capnong.shipping.surcharge-10-to-20kg:5000}")
    long surcharge10To20Kg = 5_000;

    @NonFinal
    @Value("${capnong.shipping.surcharge-20-to-35kg:10000}")
    long surcharge20To35Kg = 10_000;

    @NonFinal
    @Value("${capnong.shipping.surcharge-35-to-60kg:15000}")
    long surcharge35To60Kg = 15_000;

    @NonFinal
    @Value("${capnong.shipping.surcharge-over-60-base:20000}")
    long surchargeOver60Base = 20_000;

    @NonFinal
    @Value("${capnong.shipping.surcharge-per-10kg-over-60:3000}")
    long surchargePer10KgOver60 = 3_000;

    // ═══════════════════════════════════════════════════════════════════════
    // PUBLIC METHODS
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Tính phí ship từ địa chỉ shop đến địa chỉ buyer.
     * Tự động ưu tiên buyerPlaceId nếu có.
     *
     * @param request Chứa shopId, buyerAddress và buyerPlaceId
     */
    @Override
    public ShippingFeeResponse calculateShippingFee(ShippingFeeRequest request) {
        BigDecimal totalWeightKg = sanitizeWeight(request != null ? request.getTotalWeightKg() : null);

        // Validate request basic logic
        if (request == null || request.getShopId() == null) {
            log.warn("[ShippingFee] Thiếu shopId trong request");
            return fallbackResponse("Vui lòng cung cấp shopId để xem phí chính xác", totalWeightKg);
        }

        boolean hasAddress = request.getBuyerAddress() != null && !request.getBuyerAddress().isBlank();
        boolean hasPlaceId = request.getBuyerPlaceId() != null && !request.getBuyerPlaceId().isBlank();

        if (!hasAddress && !hasPlaceId) {
            log.warn("[ShippingFee] Cả buyerAddress và buyerPlaceId đều trống");
            return fallbackResponse("Vui lòng nhập địa chỉ giao hàng (hoặc placeId) để xem phí chính xác", totalWeightKg);
        }

        Integer shopId = request.getShopId();
        String buyerAddress = request.getBuyerAddress();
        String buyerPlaceId = request.getBuyerPlaceId();

        log.info("[ShippingFee] Bắt đầu tính phí: shopId={}, totalWeightKg={}, buyerAddress='{}', buyerPlaceId='{}'",
                shopId, totalWeightKg, buyerAddress, buyerPlaceId);

        // ── Bước 1: Lấy địa chỉ shop và Geocode ──────────────────────────
        User shopUser = userRepository.findById(shopId).orElse(null);
        if (shopUser == null || shopUser.getAddress() == null || shopUser.getAddress().isBlank()) {
            log.warn("[ShippingFee] Không tìm thấy shop hoặc shop chưa thiết lập địa chỉ (shopId={})", shopId);
            return fallbackResponse("Không xác định được địa chỉ của shop, áp dụng phí mặc định", totalWeightKg);
        }
        
        String shopAddress = shopUser.getAddress();
        double[] shopCoords = googleMapService.geocodeAddress(shopAddress);
        if (shopCoords == null) {
            log.warn("[ShippingFee] Không geocode được địa chỉ shop='{}'", shopAddress);
            return fallbackResponse("Không xác định được vị trí shop, áp dụng phí mặc định", totalWeightKg);
        }

        // ── Bước 2: Geocode địa chỉ buyer (destination) ───────────────────
        double[] buyerCoords = null;
        if (buyerPlaceId != null && !buyerPlaceId.isBlank()) {
            buyerCoords = googleMapService.geocodePlaceId(buyerPlaceId);
            if (buyerCoords == null) {
                log.warn("[ShippingFee] Không geocode được buyerPlaceId='{}', fallback sang address", buyerPlaceId);
            }
        }
        
        if (buyerCoords == null && buyerAddress != null && !buyerAddress.isBlank()) {
            buyerCoords = googleMapService.geocodeAddress(buyerAddress);
        }

        if (buyerCoords == null) {
            log.warn("[ShippingFee] Không geocode được địa chỉ buyer='{}'", buyerAddress);
            return fallbackResponse("Không xác định được địa chỉ giao hàng, áp dụng phí mặc định", totalWeightKg);
        }

        // ── Bước 3 + 4: Tính khoảng cách + cân nặng → tính phí ───────────
        return computeFee(shopCoords, buyerCoords, totalWeightKg);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // PRIVATE HELPERS
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Gọi Distance Matrix API lấy khoảng cách, rồi áp bảng phí.
     *
     * @param shop      double[]{lat, lng} của shop
     * @param buyer     double[]{lat, lng} của buyer
     */
    private ShippingFeeResponse computeFee(double[] shop, double[] buyer, BigDecimal totalWeightKg) {
        // Bước 3: Gọi Google Distance Matrix
        double distanceKm = googleMapService.getDistanceKm(
                shop[0], shop[1],   // origin: shop
                buyer[0], buyer[1]  // destination: buyer
        );

        // Kiểm tra kết quả bất thường
        if (distanceKm == Double.MAX_VALUE) {
            log.warn("[ShippingFee] Không tính được khoảng cách từ Google Maps");
            return fallbackResponse("Không tính được khoảng cách, áp dụng phí mặc định", totalWeightKg);
        }

        if (distanceKm > 150.0) {
            log.warn("[ShippingFee] Khoảng cách vượt phạm vi phục vụ ({} km > 150 km)", distanceKm);
            throw new com.sang.be_capnong.exception.AppException(com.sang.be_capnong.exception.ErrorCode.DISTANCE_OUT_OF_RANGE);
        }

        // Bước 4: Áp bảng giá khoảng cách + phụ phí cân nặng theo bậc
        BigDecimal baseDistanceFee = calcFeeByDistance(distanceKm);
        BigDecimal weightSurcharge = calcWeightSurcharge(totalWeightKg);
        BigDecimal totalFee = baseDistanceFee.add(weightSurcharge);

        log.info("[ShippingFee] Hoàn thành: distanceKm={} km, weightKg={} kg → base={} đ + weight={} đ = shippingFee={} đ",
                String.format("%.2f", distanceKm), totalWeightKg, baseDistanceFee.toPlainString(),
                weightSurcharge.toPlainString(), totalFee.toPlainString());

        return ShippingFeeResponse.builder()
                .distanceKm(Math.round(distanceKm * 100.0) / 100.0) // làm tròn 2 chữ số
                .totalWeightKg(totalWeightKg)
                .baseDistanceFee(baseDistanceFee)
                .weightSurcharge(weightSurcharge)
                .shippingFee(totalFee)
                .build();
    }

    /**
     * Bảng phí vận chuyển theo khoảng cách (đường thực tế, ship lẻ):
     * - < 5 km   : 18,000đ
     * - 5–10 km  : 25,000đ
     * - > 10 km  : 25,000đ + 4,500đ/km vượt 10km (làm tròn lên 1,000đ)
     */
    private BigDecimal calcFeeByDistance(double distanceKm) {
        double fee;

        if (distanceKm < 5.0) {
            fee = feeUnder5Km;
        } else if (distanceKm <= 10.0) {
            fee = fee5To10Km;
        } else {
            fee = fee5To10Km + (distanceKm - 10.0) * feePerKmOver10;
        }

        // Làm tròn lên 1,000đ gần nhất
        long rounded = (long) (Math.ceil(fee / 1_000.0) * 1_000);

        log.info("[ShippingFee][calcFee] distanceKm={} → fee_raw={} → fee_rounded={}",
                String.format("%.2f", distanceKm), Math.round(fee), rounded);

        return BigDecimal.valueOf(rounded);
    }

    /**
     * Phụ phí cân nặng theo bậc (sát thị trường nông sản / xe máy):
     * - <= 10 kg       : 0đ (miễn phí)
     * - > 10 – 20 kg   : +5,000đ
     * - > 20 – 35 kg   : +10,000đ
     * - > 35 – 60 kg   : +15,000đ
     * - > 60 kg        : +20,000đ + 3,000đ / mỗi 10 kg vượt 60 kg
     */
    private BigDecimal calcWeightSurcharge(BigDecimal totalWeightKg) {
        double kg = totalWeightKg != null ? totalWeightKg.doubleValue() : 0.0;
        if (kg <= freeWeightKg) {
            return BigDecimal.ZERO;
        }
        if (kg <= 20.0) {
            return BigDecimal.valueOf(surcharge10To20Kg);
        }
        if (kg <= 35.0) {
            return BigDecimal.valueOf(surcharge20To35Kg);
        }
        if (kg <= 60.0) {
            return BigDecimal.valueOf(surcharge35To60Kg);
        }
        long extraBlocks = (long) Math.ceil((kg - 60.0) / 10.0);
        return BigDecimal.valueOf(surchargeOver60Base + extraBlocks * surchargePer10KgOver60);
    }

    private BigDecimal sanitizeWeight(BigDecimal weight) {
        if (weight == null || weight.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return weight.setScale(2, RoundingMode.HALF_UP);
    }

    /** Tạo response fallback với phí mặc định + phụ phí cân nặng (nếu có) và ghi chú lý do. */
    private ShippingFeeResponse fallbackResponse(String note, BigDecimal totalWeightKg) {
        BigDecimal base = BigDecimal.valueOf(defaultFeeAmount);
        BigDecimal weightSurcharge = calcWeightSurcharge(totalWeightKg);
        return ShippingFeeResponse.builder()
                .totalWeightKg(totalWeightKg)
                .baseDistanceFee(base)
                .weightSurcharge(weightSurcharge)
                .shippingFee(base.add(weightSurcharge))
                .note(note)
                .build();
    }
}
