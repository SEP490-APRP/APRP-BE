package com.sang.be_capnong.config;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

@Configuration
@ConfigurationProperties(prefix = "capnong.referral")
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReferralProperties {

    /** Base URL của link chia sẻ referral - Mặc định http://localhost:3000/ref/ cho local dev */
    String baseUrl = "http://localhost:3000/ref/";

    /** Tỷ lệ hoa hồng mặc định (%) - Mặc định 2.0% cho MVP */
    BigDecimal defaultCommissionRate = new BigDecimal("2.0");

    /** Số đơn hàng chuyển đổi tối đa cho mỗi attribution trong cửa sổ ghi nhận (0 = không giới hạn) */
    int maxConversionsPerAttribution = 0;

    /** Cửa sổ ghi nhận attribution (ngày) - Mặc định 7 ngày */
    int windowDays = 7;

    /** Giới hạn số click ghi nhận tối đa từ 1 địa chỉ IP trong 1 phút */
    int clickRateLimitPerIp = 10;

    /** Tỷ lệ phí cổng thanh toán PayOS ước tính dùng để tính Safety Cap phí sàn thực thu */
    BigDecimal payosFeeRate = new BigDecimal("0.02");

    /** Số ngày lưu log click trước khi tự động dọn dẹp */
    int clickRetentionDays = 30;
}

