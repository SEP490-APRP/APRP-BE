# Hồ sơ Workflow 4 (WF-04) — Nộp Hội đồng Đồ án CapNong

> Tài liệu này tổng hợp từ **Workflow 4: Shipper picks up & delivers order** (Slide), đối chiếu với `SWP490_R2_BM01_Design_Brief_1.docx`, `SEP490_FA26SE031_R2_BM04_Review2_Commitment_1.docx`, [`shipper-dispatch-flow.md`](shipper-dispatch-flow.md) và code thực tế trên Mobile (`APRP-Mobile`), BE (`APRP-BE`), FE (`APRP-FE`) để điền trực tiếp vào form nộp giảng viên và demo trước hội đồng.

---

## Nội dung điền trực tiếp vào Form (Ảnh 2)

### 1. Tên workflow \*
```text
WF-04: Shipper Pickup & Delivery (Shipper nhận, lấy hàng và giao đơn)
```

---

### 2. Mục tiêu nghiệp vụ / kết quả đầu ra \*
```text
Điều phối đơn hàng sẵn sàng từ Farmer đến Shipper trực tuyến gần nhất, hỗ trợ Shipper nhận đơn (ký quỹ COD an toàn), đối soát mã lấy hàng, dẫn đường bản đồ GPS thời gian thực (cùng bản đồ đa chặng cho đơn Chiến dịch), xác nhận bàn giao bằng ảnh bằng chứng kèm kiểm tra bán kính Geofence 500m, và tự động giải phóng ký quỹ + cộng ngay 97% cước giao vào số dư khả dụng của Shipper (hoặc xử lý hoàn hàng/hoàn kho minh bạch khi giao thất bại).
```

---

### 3. Sự kiện bắt đầu (trigger) \*
```text
Farmer xác nhận đã đóng gói xong đơn hàng (chuyển trạng thái READY) và hệ thống quét điều phối gửi lời mời tới các Shipper đang trực tuyến quanh điểm lấy hàng (bán kính 3 / 6 / 10 km); hoặc Admin chốt chuyến/đơn Chiến dịch sẵn sàng tại Hub.
```

---

### 4. Vai trò tham gia (actors) \*
```text
Shipper (Mobile App - Tác nhân chính), Farmer, Buyer, Hệ thống (Dispatch Scheduler, WebSocket/STOMP GPS, Wallet Ledger & PayOS)
```

---

### 5. Business rules / trạng thái quan trọng
```text
- Quy hoạch nền tảng: Toàn bộ tác nghiệp của Shipper (bật/tắt trực tuyến, nhận đơn, đối soát mã, theo dõi bản đồ GPS, chụp ảnh bằng chứng, ví tài xế) thực hiện trên Mobile App (APRP-Mobile).
- Trực tuyến & Heartbeat: Shipper phải bật Trực tuyến (heartbeat mỗi 60 giây, timeout 300 giây) mới được nhận lời mời và nhận đơn; hệ thống quét điều phối theo đợt 3 / 6 / 10 km (danh sách hiển thị tối đa 15 km).
- Khóa đơn & 1 nhiệm vụ tại 1 thời điểm: Khóa dòng dữ liệu khi nhận đơn để chống 2 tài xế nhận trùng; mỗi Shipper chỉ được thực thi tối đa 1 nhiệm vụ tại 1 thời điểm (kiểm tra chéo cả đơn giao xuôi và đơn hoàn trả).
- Ký quỹ COD & Ví tiền: Đơn COD yêu cầu Số dư khả dụng (Tổng số dư - Tiền đang ký quỹ COD) >= Tổng tiền đơn (nếu thiếu hệ thống hiển thị số tiền còn thiếu và nút Nạp ví PayOS); đơn PayOS/Ví chỉ cần ví không bị âm.
- Đối soát mã lấy hàng & Chụp ảnh bằng chứng: Khi nhận hàng từ Farmer, Shipper phải đứng trong bán kính <= 500m quanh Farmer, đối soát mã đơn #{orderId} trùng khớp với mã dán trên túi hàng và chụp tối thiểu 1 ảnh bằng chứng lấy hàng trước khi chuyển sang Đang giao (PICKED_UP).
- Kiểm tra Geofence & Bằng chứng (PoD) toàn trình: Mọi tác vụ đổi trạng thái giao nhận (Đã lấy hàng tại Farmer, Giao thành công tại Buyer, Báo thất bại, Trả hàng về Farmer, và luồng Đơn hoàn trả) đều bắt buộc có tối thiểu 1 ảnh bằng chứng và vị trí GPS của Shipper phải nằm trong bán kính <= 500m quanh điểm mục tiêu (ngoài bán kính hoặc tắt GPS sẽ bị chặn và cảnh báo trên màn hình).
- Quyết toán cước ngay & Hoàn hàng về Farmer: Khi giao thành công (DELIVERED), hệ thống gỡ ký quỹ COD và cộng ngay 97% phí ship (trừ 3% phí sàn) vào số dư khả dụng Shipper; nếu giao thất bại sau khi đã lấy hàng (PICKED_UP -> RETURNING_TO_SHOP), Shipper mang hàng trả về Farmer (kèm ảnh + Geofence 500m) rồi Farmer xác nhận nhận lại hàng (RETURNED_TO_SHOP -> FAILED) để hoàn tồn kho, hoàn tiền Buyer và trả cước cho Shipper.
- Trạng thái chính: READY -> SHIPPING -> PICKED_UP -> DELIVERED -> COMPLETED (nhánh lỗi: SHIPPING -> FAILED; hoặc PICKED_UP -> RETURNING_TO_SHOP -> RETURNED_TO_SHOP -> FAILED).
```

---

### 6. Luồng chính (mỗi bước một dòng) \*
```text
1. Farmer chuẩn bị xong đơn hàng và chuyển trạng thái sang Sẵn sàng giao (READY).
2. Shipper mở Mobile App, bật Trực tuyến (gửi GPS & heartbeat) để xem danh sách đơn gần nhất hoặc nhận lời mời realtime qua WebSocket/STOMP.
3. Shipper chọn đơn, kiểm tra quãng đường, khối lượng (kg), phí ship và số tiền thu hộ/ký quỹ COD, sau đó bấm Nhận đơn (đơn chuyển sang SHIPPING; nếu là COD hệ thống tạm giữ số dư khả dụng đúng bằng tổng tiền đơn).
4. Shipper mở Bản đồ dẫn đường tới Farmer (hỗ trợ GPS thật hoặc Fake GPS demo); khi vào bán kính <= 500m, đối soát mã đơn #{orderId} trên túi hàng trùng khớp với ứng dụng, chụp tối thiểu 1 ảnh bằng chứng lấy hàng và xác nhận Đã lấy hàng (đơn chuyển sang PICKED_UP).
5. Shipper di chuyển tới địa chỉ Buyer; ứng dụng phát tọa độ GPS realtime qua STOMP kèm khoảng cách còn lại, thời gian dự kiến (25 km/h) và tự động xóa đoạn đường đã đi qua trên bản đồ.
6. Khi tới điểm giao (trong bán kính <= 500m), Shipper thu tiền mặt (nếu đơn COD) hoặc bàn giao ngay (nếu đã thanh toán PayOS/Ví), chụp/tải tối thiểu 1 ảnh bằng chứng giao hàng (PoD) và bấm Giao thành công.
7. Hệ thống kiểm tra ảnh bằng chứng và bán kính Geofence <= 500m; nếu hợp lệ, đơn chuyển DELIVERED, tự động gỡ ký quỹ COD, cộng ngay 97% cước giao vào số dư khả dụng của Shipper, ghi nhận vào tab Thu nhập & Lịch sử đơn đã giao, đồng thời ngắt tracking GPS.
8. (Mở rộng luồng Chiến dịch): Với đơn Chiến dịch, Shipper có thể nhận Chuyến xe hoặc Đơn tại Hub và theo dõi lộ trình đa chặng (Xe -> Điểm tập kết -> Hub 1..N -> Khách 1..N) ngay trên Bản đồ Chiến dịch.
```

---

### 7. Nhánh lỗi / ngoại lệ sẽ demo
```text
- Ngoại lệ 1 — Vi phạm Geofence GPS (DS-04b): Shipper đứng cách điểm mục tiêu (Farmer lúc lấy/trả hàng hoặc Buyer lúc giao hàng) > 500m (ví dụ 1.5 km) hoặc tắt GPS mà bấm xác nhận -> hệ thống chặn thao tác, hiển thị cảnh báo khoảng cách thực tế và hướng dẫn di chuyển vào phạm vi cho phép (hoặc dùng Fake GPS để demo đi vào vùng <= 500m).
- Ngoại lệ 2 — Thiếu ảnh bằng chứng (PoD): Shipper bấm xác nhận giao hoặc báo thất bại khi chưa chụp ảnh -> hệ thống chặn lại và hiển thị thông báo chữ đỏ "Chụp ít nhất 1 ảnh bằng chứng" ngay tại khung ảnh.
- Ngoại lệ 3 — Thiếu số dư ký quỹ COD: Shipper có số dư khả dụng < tổng tiền đơn COD bấm nhận đơn -> hộp thoại hiển thị rõ số tiền còn thiếu và nút "Nạp ví" qua PayOS điền sẵn đúng số tiền thiếu.
- Ngoại lệ 4 — Giao thất bại & Hoàn hàng về Farmer: Shipper chọn lý do "Không liên lạc được" (bắt buộc >= 3 cuộc gọi) + ảnh -> đơn chuyển RETURNING_TO_SHOP và khóa nhận đơn mới; Shipper mang hàng về Farmer (trong bán kính <= 500m), chụp ảnh trả hàng -> RETURNED_TO_SHOP; Farmer xác nhận nhận lại hàng -> hoàn tồn kho, hoàn tiền Buyer (nếu PayOS/Ví) và trả cước cho Shipper.
- Ngoại lệ 5 — Hai Shipper bấm nhận cùng 1 đơn: Người bấm sau nhận thông báo "Đơn này đã được tài xế khác nhận" và đơn tự biến mất khỏi danh sách.
```

---

### 8. Minh chứng (link diagram, test, traceability...)
```text
- Tài liệu đặc tả luồng Shipper (BE): APRP-BE/doc/shipper-dispatch-flow.md (Mục 1–10: Điều phối, Ký quỹ COD, Geofence 500m, PoD, Hoàn hàng, Realtime GPS, UI Test Cases).
- Tài liệu đồ án: SWP490_R2_BM01_Design_Brief_1.docx (WF-04: Shipper Pick Up & GPS Delivery) & SEP490_FA26SE031_R2_BM04_Review2_Commitment_1.docx (Mục 6.4 Workflow WF-04).
- Source code triển khai thực tế:
  + Backend (APRP-BE): OrderServiceImpl.java (ship, pickup, deliver, fail, returnToShop, confirmReturnReceived), ShipperController.java, ShipperLocationController.java, WalletServiceImpl.java, ShippingFeeServiceImpl.java.
  + Mobile App (APRP-Mobile): shipper/(tabs)/index.tsx (Đơn mới & Trực tuyến), shipper/(tabs)/delivering.tsx (Đang giao & Lịch sử), shipper/(tabs)/earnings.tsx (Thu nhập & Ví), tracking/ShipperTrackingView.tsx & DemoGpsControl.tsx, shipper/campaign-map.tsx (Bản đồ đa chặng Chiến dịch).
- Unit Test & Typecheck kiểm chứng:
  + BE: WalletCodReserveTest, ShipperFlowRulesTest, mvn test-compile pass.
  + Mobile: deliveryProof.test.ts, shipperEarnings.test.ts, shipperOrders.test.ts, trackingRules.test.ts, routeResample.test.ts, npm run typecheck pass (0 errors).
```
