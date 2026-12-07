package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.response.campaign.CampaignShippingQuoteResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.enums.VehicleType;
import com.sang.be_capnong.service.GoogleMapService;
import com.sang.be_capnong.util.GeoUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Phí giao hàng chiến dịch giải cứu: cố định theo tổng kg của đơn + phụ phí tuyến xa (> 300 km), biết trước khi đặt.
 * <pre>
 * Phí theo khối lượng: Từ 50 kg: 0đ · từ 30 kg tới dưới 50 kg: 25.000đ · dưới 30 kg: 35.000đ · tự đến điểm tập kết lấy: 0đ
 * Phụ phí tuyến xa: <= 300 km: 0đ (sàn chịu) · > 300 km: (km - 300) × totalKg × 2đ (làm tròn 1.000đ, chia 50/50)
 * </pre>
 * Riêng phí gốc theo khoảng cách ({@link #baseFee}) chỉ dùng để tính cước trả shipper giao chặng cuối;
 * xe tải (từ 1 tấn trở lên) được cộng thêm 5.000đ {@link #vehicleSurcharge} mỗi đơn so với xe máy.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CampaignShippingCalculator {

    public static final String DELIVERY = "DELIVERY";
    public static final String PICKUP = "PICKUP";

    /** Từ mốc này miễn phí giao theo khối lượng */
    public static final BigDecimal FREE_KG = BigDecimal.valueOf(50);
    /** Từ mốc này (tới dưới FREE_KG) thu MID_FEE, nhẹ hơn thu SMALL_FEE */
    public static final BigDecimal MID_KG = BigDecimal.valueOf(30);
    public static final BigDecimal MID_FEE = BigDecimal.valueOf(25_000);
    public static final BigDecimal SMALL_FEE = BigDecimal.valueOf(35_000);
    /** Ngưỡng km sàn chịu 100% cước xe tải; vượt mốc này chia sẻ 50/50 (2đ/kg/km = 200đ/kg/100km) */
    public static final double FREE_DISTANCE_KM = 300.0;
    public static final double LONG_HAUL_PER_KG_KM = 2.0;

    private final GoogleMapService googleMapService;

    @Value("${capnong.campaign.ship.fee-under-5km:15000}")
    private long feeUnder5 = 15000;
    @Value("${capnong.campaign.ship.fee-5-10km:20000}")
    private long fee5to10 = 20000;
    @Value("${capnong.campaign.ship.fee-10-20km:30000}")
    private long fee10to20 = 30000;
    @Value("${capnong.campaign.ship.fee-per-km-over-20:3000}")
    private long feePerKmOver20 = 3000;
    @Value("${capnong.campaign.ship.heavy-vehicle-over-kg:1000}")
    private int heavyVehicleOverKg = 1000;
    @Value("${capnong.campaign.ship.heavy-vehicle-surcharge:5000}")
    private long heavyVehicleSurcharge = 5000;

    public static boolean pickupEnabled(Campaign c) {
        return c.getPickupEnabled() == null || c.getPickupEnabled();
    }

    /** Phí theo khoảng cách: cước trả shipper giao chặng cuối */
    public BigDecimal baseFee(double km) {
        long fee;
        if (km < 5) fee = feeUnder5;
        else if (km <= 10) fee = fee5to10;
        else if (km <= 20) fee = fee10to20;
        else fee = fee10to20 + (long) Math.ceil(km - 20) * feePerKmOver20;
        return BigDecimal.valueOf(fee);
    }

    /** Phụ thu cước chặng cuối theo xe của shipper: xe tải (từ 1 tấn trở lên) được cộng thêm 5.000đ mỗi đơn so với xe máy, người mua không phải trả */
    public BigDecimal vehicleSurcharge(String vehicleType) {
        return BigDecimal.valueOf(
                VehicleType.isTruck(vehicleType) || VehicleType.capacityKgOf(vehicleType) >= heavyVehicleOverKg
                        ? heavyVehicleSurcharge
                        : 0
        );
    }

    /** Phí giao người mua trả theo tổng kg (chưa gồm phụ phí tuyến xa) */
    public BigDecimal fee(BigDecimal totalKg) {
        BigDecimal kg = totalKg == null ? BigDecimal.ZERO : totalKg;
        if (kg.compareTo(FREE_KG) >= 0) return BigDecimal.ZERO;
        return kg.compareTo(MID_KG) >= 0 ? MID_FEE : SMALL_FEE;
    }

    /** Phụ phí tuyến xa khi khoảng cách > 300 km (2đ/kg/km vượt mốc 300 km, làm tròn 1.000đ) */
    public BigDecimal longHaulFee(Double km, BigDecimal totalKg) {
        if (km == null || km <= FREE_DISTANCE_KM || totalKg == null || totalKg.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        double excessKm = km - FREE_DISTANCE_KM;
        double raw = excessKm * totalKg.doubleValue() * LONG_HAUL_PER_KG_KM;
        return BigDecimal.valueOf(Math.round(raw / 1000.0) * 1000L);
    }

    /** Tổng phí giao người mua trả = phí theo kg + phụ phí tuyến xa (> 300 km) */
    public BigDecimal fee(BigDecimal totalKg, Double km) {
        return fee(totalKg).add(longHaulFee(km, totalKg));
    }

    /** Khoảng cách đường đi từ điểm tập kết tới người mua; null nếu thiếu toạ độ */
    public Double distanceKm(Campaign c, Double lat, Double lng, String address) {
        double[] site = siteCoords(c);
        double[] dest = lat != null && lng != null ? new double[]{lat, lng} : geocode(address);
        if (site == null || dest == null) return null;
        double km = Double.MAX_VALUE;
        try {
            km = googleMapService.getDistanceKm(site[0], site[1], dest[0], dest[1]);
        } catch (Exception e) {
            log.warn("[CampaignShip] Distance Matrix failed: {}", e.getMessage());
        }
        if (km == Double.MAX_VALUE || Double.isNaN(km)) {
            km = GeoUtils.roadKm(site[0], site[1], dest[0], dest[1]);
        }
        return Math.round(km * 10.0) / 10.0;
    }

    public CampaignShippingQuoteResponse quote(Campaign c, BigDecimal totalKg, String method, Double lat, Double lng, String address) {
        CampaignShippingQuoteResponse.CampaignShippingQuoteResponseBuilder b = CampaignShippingQuoteResponse.builder()
                .fulfillmentMethod(PICKUP.equalsIgnoreCase(method) ? PICKUP : DELIVERY)
                .totalKg(totalKg)
                .halfShipKg(MID_KG)
                .freeShipKg(FREE_KG)
                .midShipFee(MID_FEE)
                .smallShipFee(SMALL_FEE)
                .pickupEnabled(pickupEnabled(c))
                .collectionSiteName(c.getCollectionSiteName())
                .collectionSiteAddress(c.getCollectionSiteAddress());
        if (PICKUP.equalsIgnoreCase(method)) {
            return b.shippingFee(BigDecimal.ZERO).baseFee(BigDecimal.ZERO)
                    .weightFee(BigDecimal.ZERO).longHaulFee(BigDecimal.ZERO).freeDistanceKm(FREE_DISTANCE_KM)
                    .discountPercent(100)
                    .note("Tự đến điểm tập kết lấy hàng: miễn phí").build();
        }
        BigDecimal kg = totalKg == null ? BigDecimal.ZERO : totalKg;
        boolean hasAddress = (lat != null && lng != null) || (address != null && !address.isBlank());
        Double km = hasAddress ? distanceKm(c, lat, lng, address) : null;
        BigDecimal weightFee = fee(kg);
        BigDecimal longHaulFee = longHaulFee(km, kg);
        BigDecimal totalFee = weightFee.add(longHaulFee);
        // Gợi ý mua thêm để được mức phí thấp hơn
        BigDecimal nextKg = null;
        String nextLabel = null;
        if (kg.compareTo(MID_KG) < 0) {
            nextKg = MID_KG.subtract(kg);
            nextLabel = longHaulFee.signum() > 0 ? "phí giao theo kg còn 25.000đ" : "phí giao còn 25.000đ";
        } else if (kg.compareTo(FREE_KG) < 0) {
            nextKg = FREE_KG.subtract(kg);
            nextLabel = longHaulFee.signum() > 0 ? "miễn phí giao theo kg (chỉ còn phụ phí tuyến xa)" : "miễn phí giao hàng";
        }
        String note = totalFee.signum() == 0
                ? "Miễn phí giao hàng"
                : longHaulFee.signum() > 0
                        ? "Đã gồm phụ phí tuyến xa (> 300 km, sàn hỗ trợ 50%)"
                        : null;
        return b.distanceKm(km)
                .baseFee(totalFee).weightFee(weightFee).longHaulFee(longHaulFee).freeDistanceKm(FREE_DISTANCE_KM)
                .shippingFee(totalFee).discountPercent(totalFee.signum() == 0 ? 100 : 0)
                .nextTierKg(nextKg).nextTierLabel(nextLabel)
                .note(note)
                .build();
    }

    private double[] siteCoords(Campaign c) {
        if (c.getCollectionSiteLatitude() != null && c.getCollectionSiteLongitude() != null) {
            return new double[]{c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude()};
        }
        return geocode(c.getCollectionSiteAddress());
    }

    private double[] geocode(String address) {
        if (address == null || address.isBlank()) return null;
        try {
            double[] r = googleMapService.geocodeAddress(address);
            return r != null && r.length == 2 ? r : null;
        } catch (Exception e) {
            log.warn("[CampaignShip] Geocode failed for '{}': {}", address, e.getMessage());
            return null;
        }
    }
}
