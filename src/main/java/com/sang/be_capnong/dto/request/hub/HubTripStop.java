package com.sang.be_capnong.dto.request.hub;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** Một điểm dừng (hub) trên lộ trình xe: hub nào, bao nhiêu kg, bao nhiêu đơn */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class HubTripStop {
    Integer hubId;
    String hubName;
    String hubAddress;
    Double hubLatitude;
    Double hubLongitude;
    Double kg;
    Integer orderCount;
    /** Mã các đơn chở tới hub này trên chuyến: BE dùng để tính cước shipper giao chặng cuối */
    java.util.List<Integer> orderIds;
    /** Lúc tài xế giao xong hàng của hub này (chuỗi ISO); chưa giao thì trống */
    String arrivedAt;
    /** Ảnh tài xế chụp hàng giao tại hub này */
    String photoUrl;
    /** Phần tiền cọc (50% giá trị đơn của hub này), số đã trừ hư/thiếu tại hub và thời điểm hoàn cọc hub này */
    Double depositShare;
    Double penaltyDeducted;
    String depositReleasedAt;
    /** true = admin tại hub đã xác nhận nhận hàng xong cho các đơn của hub này */
    Boolean confirmed;

    /** Thông tin liên hệ Hub & nhân sự Admin Hub trực (làm giàu động khi trả API, không lưu cứng vào JSON) */
    String hubPhone;
    String hubManagerName;
    String hubManagerPhone;
}
