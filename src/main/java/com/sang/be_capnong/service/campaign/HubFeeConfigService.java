package com.sang.be_capnong.service.campaign;

import java.util.Map;

/** Gom thông số tính cước (xe ra hub + giao chặng cuối) để FE ước tính chi phí chuyến trước khi lưu */
public interface HubFeeConfigService {

    Map<String, Object> config();
}
