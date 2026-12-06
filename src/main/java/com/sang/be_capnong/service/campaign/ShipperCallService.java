package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.campaign.ShipperCallRequest;
import com.sang.be_capnong.dto.response.campaign.ShipperCallResult;

/** Admin kêu gọi xe (shipper) chở hàng chiến dịch từ điểm tập kết ra hub, và báo phân công cho từng tài xế */
public interface ShipperCallService {

    ShipperCallResult callShippers(int campaignId, ShipperCallRequest request);
}
