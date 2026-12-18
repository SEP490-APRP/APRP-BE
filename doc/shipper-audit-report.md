# Báo cáo Rà soát Toàn diện Hệ sinh thái Shipper & Kế hoạch Triển khai (`APRP-BE` + `APRP-Mobile`)

> **Phạm vi**: Toàn bộ nghiệp vụ, dòng tiền/số dư, luồng ngoại lệ, bảo mật, tích hợp API và giao diện UI/UX liên quan đến **Shipper** trên `APRP-BE` và `APRP-Mobile` (không rà soát FE cho shipper theo định hướng hệ thống).

---

## 📌 Ghi chú Tạm Hoãn — 2 Mục Chờ Hỏi Đồng Đội (CHƯA SỬA ĐỢT NÀY)

1. **`[TẠM HOÃN]` Đa chặng `HubTripServiceImpl.arriveStop()` (`O-09`)**:
   - **Hướng team đã chốt**: Tài xế phải **chờ Admin Hub trước kiểm hàng và duyệt đủ** thì mới cho xe đi tiếp sang Hub sau.
   - **Điểm cần hỏi bạn làm phần này**:
     - Khi tài xế vừa bấm `arriveStop` tại Hub 1 (`HubTripServiceImpl.java:946-957`), hiện code đang bắn thông báo sớm `NOTI_NEXT_LEG` cho Hub 2 (*"đã giao xong chặng trước và đang trên đường tới Hub 2"*) dù Admin Hub 1 chưa duyệt -> đúng ra nên chuyển thông báo này sang thời điểm **Admin Hub 1 xác nhận nhận đủ hàng** (`tryFinishTripOnHubReceived`), đúng không?
     - Unit test `HubTripServiceRulesTest.arriveStop_allowsStop2ImmediatelyAfterStop1ArrivedWithoutAdminConfirmation` (`L273-301`) hiện đang test theo chiều ngược lại (cho phép đi tiếp không cần chờ Admin Hub xác nhận) nên bị **ERROR** -> cần xác nhận để cập nhật lại unit test theo đúng rule chờ Admin Hub xác nhận.

2. **`[TẠM HOÃN]` Quyết toán sớm khi Buyer bấm "Đã nhận hàng" vs Cho hoàn hàng trong 24h (`F-12`)**:
   - **Hiện trạng dễ hiểu**:
     - Quy tắc của hệ thống là giữ tiền Shop ở `frozen_balance` **24 giờ** sau giao hàng để Buyer có thời gian khiếu nại/hoàn trả.
     - Nhưng hiện tại ở `OrderServiceImpl.completeAndSettle` (`L1672-1680`) & `WalletServiceImpl.settleOrder` (`L178-184`): ngay khi Buyer bấm nút *"Đã nhận hàng"* (kể cả mới giao được 5 phút), đơn chuyển sang `COMPLETED` và tiền được giải ngân ngay vào ví khả dụng của Shop -> Shop có thể rút sạch tiền về ngân hàng luôn.
     - Tuy nhiên `ReturnRequestServiceImpl.createReturnRequest` (`L116-125`) **vẫn cho phép đơn `COMPLETED` gửi yêu cầu hoàn trả trong vòng 24 giờ** -> nếu Buyer bấm *"Đã nhận hàng"* xong lại bấm *"Hoàn trả"*, Shop đã rút tiền rồi nên ví Shop bị trừ thành **số âm (nợ xấu)**.
   - **Điểm cần hỏi bạn làm phần này**: Chọn phương án nào?
     - **Phương án A**: Khi Buyer đã chủ động bấm *"Đã nhận hàng"* (`COMPLETED`) thì **khóa không cho tạo `ReturnRequest` nữa** (có popup cảnh báo cho Buyer trước khi bấm).
     - **Phương án B**: Vẫn cho Buyer hoàn hàng trong 24h, nhưng **giữ `frozen_balance` của Shop đủ 24h** kể từ lúc `deliveredAt` mới giải ngân (kể cả khi Buyer đã bấm *"Đã nhận hàng"*).

---

## Quy ước Phân loại (Quan trọng trước khi sửa)

Để tránh sửa nhầm các cơ chế nhóm cố ý giữ cho **demo/đồ án**, mỗi mục trong báo cáo được gắn nhãn rõ:
- **`[BUG THẬT]`**: Chắc chắn sai logic, sai số dư/kế toán, lỗ hổng bảo mật, kẹt trạng thái (Dead State), làm fail unit test hoặc hỏng giao diện thực tế → **nên kiểm chứng và sửa**.
- **`[THIẾT KẾ / DEMO]`**: Có thể là ràng buộc rút gọn hoặc công cụ hỗ trợ demo/thuyết trình → **chỉ sửa nếu team thấy bất hợp lý cho vận hành**, hoặc giữ nguyên/bọc cờ cấu hình tùy định hướng.

---

## 1. Tổng quan Hiện trạng & Bản đồ Hệ sinh thái Shipper

### 1.1. 4 luồng vận hành Shipper & liên kết Ví/Ký quỹ COD

```mermaid
flowchart LR
    S["Shipper Mobile App"] --> L1["1. Đơn lẻ nội thành (Order)"]
    S --> L2["2. Đơn hoàn trả sau giao (ReturnRequest)"]
    S --> L3["3. Chuyến xe tải ra Hub (HubTrip)"]
    S --> L4["4. Đơn chiến dịch chặng cuối (PreOrder)"]

    L1 --> W["Ví Shipper (totalBalance / codReserved / frozenBalance)"]
    L2 --> W
    L3 --> W
    L4 --> W

    W --> T["Nạp ví PayOS (TOP_UP)"]
    W --> R["Rút tiền Ngân hàng (WITHDRAW)"]
    L1 -.->|Shop / Buyer / Scheduler| E1["Hủy / Fail / Hoàn về Shop / Khiếu nại"]
    L4 -.->|Hub Admin / Campaign Admin| E2["Từ chối tại Hub / Fail / Hoàn hàng hỏng"]
```

### 1.2. Hiện trạng bộ Unit Test Shipper/Wallet trên BE (đã kiểm chứng từ surefire reports)

- `ShipperFlowRulesTest.java`: **10/12 FAIL** (lỗi `USER_NOT_ACTIVE` do fixture `User` chưa set `status = ACTIVE` và chưa mock `ShipperTaskGuard`).
- `HubTripServiceRulesTest.java`: **1/10 ERROR** (`arriveStop_allowsStop2ImmediatelyAfterStop1ArrivedWithoutAdminConfirmation` xung đột trực tiếp với logic chặn `HUB_PREVIOUS_STOP_NOT_CONFIRMED` trong `HubTripServiceImpl.java:929-934`).
- Đang **PASS**: `ShipperTaskGuardTest` (8/8), `HubTripTrackingScopeTest` (6/6), `WalletCodReserveTest` (7/7), `PreOrderGeofenceRulesTest` (14/14).

### 1.3. Phân định rõ 7 điểm nghiệp vụ (Cái nào là BUG THẬT vs Cái nào là THIẾT KẾ/DEMO)

| # | Vấn đề | Đánh giá thẳng thắn | Lý do |
|---|---|---|---|
| 1 | **Fake GPS (`DemoGpsControl`)** (`M-02`) | **`[THIẾT KẾ / DEMO]`** | Nếu nhóm cố ý để sẵn nút *"Tới ngay"* để chấm đồ án/demo tại chỗ thì **không phải bug**. Chỉ cần bọc sau biến `.env` nếu sau này build production cho tài xế thật. |
| 2 | **Đa chặng `HubTrip.arriveStop`** (`O-09`) | **`[BUG THẬT]`** | Chính code BE đang **tự mâu thuẫn**: L931 chặn tài xế giao Hub 2 nếu Admin Hub 1 chưa xác nhận, nhưng L946 lại gửi thông báo cho Hub 2 là tài xế đang chạy qua, đồng thời làm **FAIL unit test `HubTripServiceRulesTest`**. |
| 3 | **Ký quỹ `HubTrip = 0` & bồi thường hư hỏng** (`F-08`) | **Một nửa `[DEMO]`, một nửa `[BUG THẬT]`** | Tắt ký quỹ (`requiredDeposit = 0`) cho nhẹ luồng demo là **lựa chọn thiết kế OK**. Nhưng 3 chỗ sau là **lỗi thật**: (a) Chatbot `ShipperChatHandler` vẫn bảo tài xế phải ký quỹ (sai thông tin); (b) trừ âm ví tài xế lại cộng ngay tiền thật vào `platformWallet` (lệch sổ cái); (c) nhánh `QR_TRANSFER` không ghi `HubTrip.penaltyAmount`. |
| 4 | **`ReturnRequest` hoàn tiền ngay khi Shipper `deliver`** (`O-10`) | **`[THIẾT KẾ / DEMO]`** (riêng nhánh `DISPUTED` ở `O-08` là **`[BUG THẬT]`**) | Rút gọn 1 bước bỏ `RETURN_DELIVERED` có thể là chủ đích cho demo gọn (chấp nhận được nếu team muốn giữ). Nhưng các lỗi đi kèm (`F-05` trục lợi voucher, `F-10` Shop tự nhập phí ship hoàn tùy ý, `O-08` gãy vòng đời khi `DISPUTED`) là **lỗi thật**. |
| 5 | **Quyết toán sớm khi Buyer bấm "Đã nhận" vs vẫn cho Hoàn hàng 24h** (`F-12`) | **`[BUG THẬT]`** | Gây mất tiền thật của hệ thống: Buyer bấm Hoàn thành -> Shop rút sạch tiền về ngân hàng -> Buyer vẫn tạo Return trong 24h -> ví Shop bị đẩy âm không đòi lại được. |
| 6 | **`PreOrder` giao thất bại (`damagedReturn = false`)** (`F-07`) | **`[BUG THẬT]`** | **Lỗi thật nghiêm trọng**: Shipper vẫn đang cầm hàng nhưng hệ thống nhả sạch `codReserved`, trả ngay 100% cước, mở khóa nhận đơn mới và báo Buyer *"Hàng đã quay về hub"* dù chưa hề bàn giao cho Hub! (Chỉ có mức cước `50%` hay `100%` sau khi trả về Hub mới là lựa chọn chính sách). |
| 7 | **Shipper tự đổi lên `TRUCK_5T` & sửa CCCD qua `PUT /users/me`** (`O-03`) | **`[BUG THẬT]`** | Phá vỡ hoàn toàn tính năng duyệt KYC shipper đã xây sẵn: đăng ký bắt Admin duyệt bằng lái + giấy tờ xe + CCCD, nhưng duyệt xong shipper gọi `PUT /users/me` đổi sang xe tải 5 tấn không cần giấy tờ, không cần duyệt lại. |

---

## 2. Nhóm F — Kiểm toán Dòng tiền, Ví & Toàn vẹn Số dư (BE + Mobile)

Công thức số dư chuẩn trên `wallets` (`entity/Wallet.java`):
- `total_balance`: Số dư sổ cái (bao gồm cả `cod_reserved`; độc lập với `frozen_balance` đối với Shop/Shipper).
- `frozen_balance`: Tiền tạm giữ chờ hoàn tất đơn.
- `cod_reserved`: Khoản ký quỹ COD đang bị phong tỏa bên trong `total_balance`.
- **Khả dụng Shipper**: `available = total_balance - cod_reserved`.

| Mã | Phân loại | Mức | Tên lỗi & Vị trí code | Tóm tắt tác động số dư |
|---|---|---|---|---|
| **F-01** | `[BUG THẬT]` | 🔴 Critical | **Cộng đúp tiền nạp ví (`2x TOP_UP`) & giữ chỗ đúp PayOS**<br>`WalletServiceImpl.java:839-882`, `PaymentServiceImpl.java:416-564`, `CampaignServiceImpl.java:1225-1244`, `WalletSchemaFixer.java:74-79` | Gọi HTTP PayOS bên trong `@Transactional` sau khi đã load entity `PENDING` vào Hibernate L1 Cache -> khi Webhook commit `PAID` song song, `findBy...ForUpdate` vẫn trả instance `PENDING` cũ -> cộng `TOP_UP` 2 lần (do unique index đã bị drop). |
| **F-02** | `[BUG THẬT]` | 🔴 Critical | **Kẹt vĩnh viễn `codReserved` & tạo tiền ảo khi đơn `COD + Ví` giao thất bại hoàn về Shop**<br>`WalletServiceImpl.java:330-364` | Đơn COD có trả 1 phần bằng Ví Buyer (`walletPaid > 0`, `amountDue > 0`): `isPrepaid` đánh giá `true` nên bỏ qua hoàn toàn nhánh `releaseCodReserveInternal` -> Shipper bị khóa `codReserved` vĩnh viễn; nếu `walletPaid < shippingFee` còn sinh tiền ảo. |
| **F-03** | `[BUG THẬT]` | 🔴 Critical | **Lost Update xóa biến động số dư khi Admin duyệt rút tiền (`approveWithdraw`)**<br>`WalletServiceImpl.java:1051-1069` | `approveWithdraw` không khóa `Wallet` (`findByIdForUpdate`) trước khi `save(w)` -> ghi đè toàn bộ cột từ snapshot cũ, xóa sạch các giao dịch nạp ví/nhận cước/ký quỹ COD phát sinh đồng thời. |
| **F-04** | `[BUG THẬT]` | 🔴 Critical | **Nguy cơ hoàn tiền 2 lần (Double Refund) trên `GET /wallets/refunds`**<br>`WalletServiceImpl.java:349-356, 941-956`, `ReturnRequestServiceImpl.java:910-945` | Đơn PayOS fail hoàn về Shop & `ReturnRequest` vừa tự cộng `BUYER_REFUND` vào ví Buyer, vừa gán `order.refundAmount > 0` -> vẫn hiện trong danh sách Admin hoàn thủ công `/wallets/refunds`. |
| **F-05** | `[BUG THẬT]` | 🔴 Critical | **Trục lợi Voucher tạo tiền mặt & hỏng vĩnh viễn `frozenBalance` khi hoàn hàng (`ReturnRequest`)**<br>`ReturnRequestServiceImpl.java:141-143`, `WalletServiceImpl.java:412-426, 549-610` | Hoàn tiền theo `unitPrice * qty` chưa trừ voucher -> Buyer rút lời tiền mặt. Với Shop Voucher, `releaseHolds` tính `net < 0` rồi cộng ngược tiền ảo vào `frozenBalance` của Shop vĩnh viễn. |
| **F-06** | `[BUG THẬT]` | 🔴 Critical | **Race Condition giữa `processReturnRefund` và `settleOrder`**<br>`ReturnRequestServiceImpl.java:214, 552`, `WalletServiceImpl.java:376-439` | Hoàn tiền không khóa `Order` (`findByIdForUpdate`). Nếu `settleOrder` xả tiền cho Shop đồng thời, `processReturnRefund` đọc `settledAt == null` cũ và trừ vào `frozenBalance = 0` -> Shop giữ 100% tiền, Buyer nhận 100% hoàn. |
| **F-07** | `[BUG THẬT]` | 🔴 Critical | **`PreOrder` giao thất bại (`damagedReturn = false`): Nhả ký quỹ + trả 100% cước ngay dù Shipper KHÔNG hoàn hàng về Hub**<br>`CampaignServiceImpl.java:2781-2854` | Bấm fail lỗi khách: nhả `codReserved`, trả 100% cước (quên `failedTripRate = 0.5`), set `returnToHubRequired = false`, báo Buyer *"Hàng đã quay về hub"* trong khi Shipper vẫn cầm nguyên hàng! Khi `damagedReturn = true` trả 200% cước (100% đi + 100% về) và thiếu phạt khi Hub từ chối nhận hàng hoàn bị mất/tráo. |
| **F-08** | `[BUG THẬT]` / `[DEMO]` | 🔴 Critical | **Hạch toán sai bồi thường hư hỏng `HubTrip` & Chatbot lệch thông tin ký quỹ**<br>`HubTripServiceImpl.java:837-909`, `CampaignServiceImpl.java:2402-2415`, `CampaignEscrowServiceImpl.java:248-305`, `ShipperChatHandler.java:170` | Tắt ký quỹ xe tải cho nhẹ demo là OK, nhưng khi Hub báo hư hỏng chọn `WALLET`, code đẩy ví tài xế âm vô hạn nhưng cộng tiền thật ngay vào `platformWallet`; chọn `QR_TRANSFER` không check chứng từ & không ghi `HubTrip.penaltyAmount`; Chatbot vẫn nói có ký quỹ. |
| **F-09** | `[BUG THẬT]` | 🟠 High | **Bảng `wallets` thiếu `UNIQUE (user_id, type)` -> có thể tạo 2 ví trùng cho 1 user**<br>`db/01_create_schema.sql:1428-1443`, `WalletServiceImpl.java:1700-1729` | 2 request đồng thời có thể insert 2 dòng `wallets` cùng `(user_id, type)` làm tách tiền thành 2 ví. |
| **F-10** | `[BUG THẬT]` | 🟠 High | **Shop tự điền `returnShippingFee` tùy ý khi duyệt `ReturnRequest`**<br>`ReturnRequestServiceImpl.java:259-263` | Shop gửi `1đ` (shipper chạy không công) hoặc `100.000.000đ` (ví shipper bị trừ oan 3% = 3 triệu nếu cước COD). |
| **F-11** | `[BUG THẬT]` | 🟠 High | **`ReturnRequest` cước COD: Shipper rút sạch tiền trước khi giao làm âm ví & sai `commissionWallet`/`totalRevenueAllTime`**<br>`ReturnRequestServiceImpl.java:458-480`, `WalletServiceImpl.java:460-463, 1744-1748` | Nhận đơn hoàn COD chỉ check `>= 3%` không giữ chỗ -> rút hết tiền rồi giao hoàn đẩy ví âm; dùng type `PLATFORM_SHIPPER_FEE` âm trên ví Shipper làm trừ nhầm `commissionWallet` & `totalRevenueAllTime`. |
| **F-12** | `[BUG THẬT]` | 🟠 High | **Quyết toán ngay khi Buyer bấm "Đã nhận" nhưng vẫn cho tạo `ReturnRequest` trong 24h**<br>`OrderServiceImpl.java:1672-1680`, `ReturnRequestServiceImpl.java:116-125` | Buyer bấm Hoàn thành -> Shop nhận tiền & rút sạch về bank -> Buyer vẫn tạo Return trong 24h -> ví Shop âm nợ xấu. |
| **F-13** | `[BUG THẬT]` | 🟠 High | **`requestWithdraw` bỏ qua `Wallet.status` / `User.status`, làm tròn `49999.6 -> 50000`, không chặn spam lệnh `PENDING`**<br>`WalletServiceImpl.java:962-1013` | Tài khoản/ví bị khóa vẫn rút được nếu JWT còn hạn; nhập `49999.6` vẫn qua mốc tối thiểu `50.000đ`. |
| **F-14** | `[BUG THẬT]` | 🟠 High | **Tính sai tiền hoàn Buyer ở `settleFailedReturnOrder` khi có Freeship/Platform Voucher**<br>`WalletServiceImpl.java:341` | `totalAmount - shippingFee` trừ thẳng `shippingFee` kể cả khi đơn có `FREESHIP15K` -> Buyer mất oan 15k tiền hàng. |
| **F-15** | `[BUG THẬT]` | 🟡 Medium | **5 lỗi sổ cái & thống kê**: (a) COD 0đ (voucher 100%) treo mãi ở `/wallets/cod/pending`; (b) `releaseShipperFeeOnDelivered` tính lại `computeSplit` thay vì xả đúng số đã hold; (c) `markOrderAsFailed` xóa `VoucherUsage` quá sớm lúc `RETURNING_TO_SHOP`; (d) `PlatformOverview` chưa trừ `codReserved` & sót phí sàn Chiến dịch; (e) `wallet_transactions` thiếu `balance_before`/`cod_reserved_after`/`reference_id` và `CampaignEscrowServiceImpl.adjust` ghi lệch dấu. | Ảnh hưởng đối soát kế toán, báo cáo Admin và bảng chia tiền `getOrderSettlement`. |
| **F-16** | `[BUG THẬT]` | 🔴 Critical (Mobile) | **Mobile tính sai tiền thu hộ `codToCollect` khi đơn COD đã trả 100% bằng ví Buyer**<br>`APRP-Mobile/src/features/shipper/utils/shipperOrders.ts:66` | Dùng `o.codAmount \|\| o.totalAmount` thay vì `??` -> khi `codAmount === 0` bị rơi sang `totalAmount`, đòi Shipper ký quỹ sai và **báo Shipper thu tiền mặt từ khách đã trả đủ bằng ví**! |

---

## 3. Nhóm O — Kiểm toán Vận hành, Bảo mật & Luồng Ngoại lệ (BE)

| Mã | Phân loại | Mức | Tên lỗi & Vị trí code | Tóm tắt tác động |
|---|---|---|---|---|
| **O-01** | `[BUG THẬT]` | 🔴 Critical | **Auth Bypass tại `POST /auth/refresh` (không verify chữ ký JWT)**<br>`AuthenticationServiceImpl.java:193-241` | Chỉ `SignedJWT.parse()` đọc claim `email` rồi cấp JWT thật mới -> tạo chuỗi JWT giả với `email: "admin@gmail.com"` là chiếm quyền toàn hệ thống! |
| **O-02** | `[BUG THẬT]` | 🔴 Critical | **Bypass OTP đăng ký bằng `emailVerified: true` từ Client**<br>`UserServiceImpl.java:145, 181, 224`, `ShipperCreationRequest.java:57` | Client gửi `"emailVerified": true` lên `POST /users/shippers` (hoặc `/buyers`, `/shops`) để bỏ qua hoàn toàn xác thực OTP email. |
| **O-03** | `[BUG THẬT]` | 🔴 Critical | **Shipper tự nâng cấp `MOTORBIKE -> TRUCK_5T` & sửa `cccd` qua `PUT /users/me` không cần duyệt lại KYC**<br>`UserServiceImpl.java:282-305, 396-459` | Tài xế xe máy (`giaohang4`) tự gọi `PUT /users/me` đổi thành `TRUCK_5T` không cần ảnh giấy tờ, không mất `ACTIVE` -> nhận chuyến xe 5 tấn. |
| **O-04** | `[BUG THẬT]` | 🟠 High | **IDOR lộ số CCCD 12 số/SĐT/email qua `GET /users/{id}` & lộ mọi đơn hoàn qua `GET /returns/check-payout-status/{id}`**<br>`UserServiceImpl.java:466-485`, `ReturnRequestController.java:266-283` | User thường gọi `GET /users/{id}` đọc được CCCD/SĐT/email của mọi người khác; gọi `check-payout-status/{id}` đọc được đơn hoàn người khác. |
| **O-05** | `[BUG THẬT]` | 🟠 High | **Khóa tài khoản (`deactivateUser`) tự mở được & JWT cũ vẫn dùng được; `approveShipper` thiếu check role/status**<br>`UserServiceImpl.java:533-567`, `AuthenticationServiceImpl.java:277, 374`, `CustomJwtDecoder.java:30-61` | `deactivateUser` set `INACTIVE` (không tắt online); user `INACTIVE` dùng `reset-password` tự đổi lại thành `PENDING`/`ACTIVE`; JWT cũ vẫn gọi được `/wallets/withdrawals`, `/orders/shipper/my`; `approveShipper` duyệt nhầm được cả Buyer/Shop. |
| **O-06** | `[BUG THẬT]` | 🔴 Critical | **Dead State đơn thường `RETURNED_TO_SHOP` & PreOrder `returnHandedOverAt`**<br>`OrderServiceImpl.java:1574-1649`, `OrderLifecycleScheduler.java` | Nếu Shop/Hub Admin không bấm xác nhận nhận lại hàng hoàn: không có cron auto-confirm và không có Admin override -> Shipper kẹt `codReserved` vĩnh viễn (PreOrder còn khóa nhận mọi đơn mới!). |
| **O-07** | `[BUG THẬT]` | 🔴 Critical | **Dead Zone tải trọng HubTrip (`2.001 – 2.500 kg`) không xe nào nhận được**<br>`VehicleType.java:10-16`, `HubTripFeeCalculator.java:31-34`, `HubTripServiceImpl.java:1259-1264` | `TRUCK_2T` (2000kg) bị chặn thiếu tải, `TRUCK_5T` (5000kg) bị chặn lệch tier `2500 != 5000` -> chuyến `2.001–2.500 kg` chết cứng. |
| **O-08** | `[BUG THẬT]` | 🔴 Critical | **Hỏng vòng đời `ReturnRequest` khi Shipper fail ở `RETURN_PICKED_UP -> DISPUTED`**<br>`ReturnRequestServiceImpl.java:352-429, 682-712`, `ShipperTaskGuard.java:42` | Shipper đang cầm hàng báo fail -> `DISPUTED` nhưng `ShipperTaskGuard` mở khóa nhận đơn mới ngay; Admin duyệt lại phạt oan Risk Flag Shop; Shop chọn lấy lại hàng thì dính `shipper` cũ không ai nhận được; Shop chọn không lấy lại thì mất luôn tiền cước `WALLET` đã trừ. |
| **O-09** | `[BUG THẬT]` | 🟠 High | **Xung đột logic `HubTrip.arriveStop()` giữa Hub 1 & Hub 2 (FAIL Unit Test)**<br>`HubTripServiceImpl.java:929-959`, `HubTripServiceRulesTest.java:273-301` | L931 chặn bấm đến Hub 2 nếu Admin Hub 1 chưa xác nhận, nhưng L946 đã báo Hub 2 *"đang trên đường tới Hub 2"* ngay lúc tài xế vừa tới Hub 1 -> vừa mâu thuẫn UX vừa làm fail test. |
| **O-10** | `[THIẾT KẾ / DEMO]` | 🟠 High | **`ReturnRequest` giải ngân ngay khi Shipper `deliver` (bỏ `RETURN_DELIVERED`) + `shopRespond` spam noti mọi shipper (kể cả offline/INACTIVE)**<br>`ReturnRequestServiceImpl.java:299-308, 433-606` | Phần bỏ `RETURN_DELIVERED` là tùy chọn thiết kế (giữ hoặc tách 2 bước). Riêng việc không check online & spam noti cho shipper `INACTIVE`/`PENDING`/offline là **bug thật**. |
| **O-11** | `[BUG THẬT]` | 🟠 High | **`AdminHubScopeInterceptor` chặn nhầm `CAMPAIGN_ADMIN` gọi `confirm-return`**<br>`AdminHubScopeInterceptor.java:39-41` | Regex `CAMP_PUT` quên `/\d+/pre-orders/\d+/confirm-return` -> Campaign Admin bị `403` khi xác nhận hàng hỏng hoàn về điểm tập kết. |
| **O-12** | `[BUG THẬT]` | 🟠 High | **Race condition hủy đơn `READY` & không thu hồi offer WS khi Buyer/Shop hủy**<br>`OrderServiceImpl.java:1109, 1143, 1380-1457` | `markOrderAsConfirmed`/`Ready` thiếu `FOR UPDATE`; hủy đơn `READY` không gửi `ORDER_TAKEN` để gỡ đơn trên app Shipper. |
| **O-13** | `[THIẾT KẾ / DEMO]` / `[BUG THẬT]` | 🟠 High | **Geofence 500m fail-open khi geocode lỗi & tin tuyệt đối tọa độ body gửi lên**<br>`OrderServiceImpl.java:2104-2123`, `HubTripServiceImpl.java:1338-1358`, `CampaignServiceImpl.java:2878-2897` | Nếu geocode lỗi thì cho pass im lặng (bug thật); việc nhận tọa độ client gửi lên hỗ trợ Fake GPS khi demo, nhưng cần kiểm soát theo profile khi lên production. |
| **O-14** | `[BUG THẬT]` | 🟠 High | **Rò rỉ GPS realtime của Shipper khi đơn ở `RETURNED_TO_SHOP`**<br>`ShipperServiceImpl.java:325-357` | Thiếu `RETURNED_TO_SHOP` trong `isFinished` -> trả hàng xong shipper đi nơi khác vẫn bị Buyer/Shop xem vị trí thật. |
| **O-15** | `[BUG THẬT]` | 🟠 High | **`GET /shippers/location/order/{id}` trả `null` cho `paymentMethod`, `codAmount`, `totalAmount` trên đơn thường**<br>`ShipperServiceImpl.java:627-653, 767-793` | Sai khác trực tiếp với `doc/shipper-dispatch-flow.md` L123 (PreOrder có trả nhưng đơn thường quên set). |
| **O-16** | `[BUG THẬT]` | 🟡 Medium | **Nhóm lỗi vận hành/tracking/push trung bình**: (a) `DispatchServiceImpl` bỏ qua `RETURNING_TO_SHOP`/`RETURNED_TO_SHOP`; (b) Shipper mở `GET /orders/{id}` đơn `READY` chưa nhận bị `403`; (c) `ShippingFeeServiceImpl` gán 18k cho đơn > 150km thay vì chặn; (d) `HubTrip.sync()` sửa/hủy được chuyến khi tài xế đang bốc hàng (`ARRIVED_AT_SITE`); (e) `gpsOff=true` qua WS không lưu DB; (f) `ExpoPushServiceImpl` self-invocation làm `@Transactional` vô hiệu; (g) `NotificationServiceImpl` gán sai `orderId` cho đơn hoàn/rút tiền; (h) `resetCustomerPenalties` không mở khóa được COD; (i) `WalletServiceImpl.getOrderSettlement` chặn Buyer (trái doc); (j) `markOrderAsFailed` không kiểm tra chéo lý do theo chặng. | Từng lỗi cụ thể nằm trong `DispatchServiceImpl`, `ShipperServiceImpl`, `OrderServiceImpl`, `ShippingFeeServiceImpl`, `HubTripServiceImpl`, `ShipperWebSocketController`, `ExpoPushServiceImpl`, `NotificationServiceImpl`, `UserServiceImpl`, `WalletServiceImpl`. |

---

## 4. Nhóm M — Kiểm toán Logic, API Contract & Edge Cases trên Mobile (`APRP-Mobile`)

| Mã | Phân loại | Mức | Tên lỗi & Vị trí file | Tóm tắt tác động |
|---|---|---|---|---|
| **M-01** | `[BUG THẬT]` | 🔴 Critical | **Logout sai thứ tự: không `goOffline`, 401 khi hủy Push Token, không ngắt Chat WS**<br>`useAuthMutations.ts:134-141`, `useAuthStore.ts:103-109`, `pushNotification.ts:172-183` | Thu hồi JWT trước rồi mới gọi `DELETE /devices/token` -> 401 -> đổi tài khoản trên cùng máy vẫn nhận push của Shipper cũ; BE vẫn bắn đơn tối đa 5 phút vì không gọi `goOffline`. |
| **M-02** | `[THIẾT KẾ / DEMO]` | 🔴 Critical (nếu Prod) | **Demo Fake GPS mở công khai trên bản build release**<br>`ShipperTrackingView.tsx:328-340`, `DemoGpsControl.tsx`, `CampaignDemoGpsControl.tsx` | Không có cờ `__DEV__`/ENV -> ai cũng bấm *"Tới ngay"* vượt Geofence 500m (OK nếu chỉ dùng bản demo, cần ẩn bằng `.env` cho bản thật). |
| **M-03** | `[BUG THẬT]` | 🔴 Critical | **Lỗi so sánh lệch kiểu `number === string` trong `NotificationDetailBottomSheet`**<br>`NotificationDetailBottomSheet.tsx:372` | `liveReturn.shipperId === user?.id` luôn `false` -> shipper đang giữ đơn hoàn mở chi tiết thông báo không thấy nút *"Mở bản đồ"*. |
| **M-04** | `[BUG THẬT]` | 🟠 High | **Race condition `useShipperHeartbeat`: Tắt nhận đơn xong tự bật lại Online trên BE**<br>`useShipperHeartbeat.ts:43-56` | Không check `cancelled` sau `await readDevicePosition()` -> `goOnline` chạy trễ ghi đè `goOffline`. |
| **M-05** | `[BUG THẬT]` | 🟠 High | **Double-submit trong lúc đợi GPS (4s) & đóng Sheet làm mất sạch ảnh khi API lỗi**<br>`delivering.tsx:102-146`, `ShipperDeliveryActions.tsx:71-118`, `ReturnActionSheet.tsx:118-147` | Chưa khóa nút submit lúc `await gps.refresh()`; `onSettled: () => setAsk(null)` đóng sheet kể cả khi lỗi mạng/7011 geofence -> mất sạch ảnh vừa chụp. |
| **M-06** | `[BUG THẬT]` | 🟠 High | **PayOS Top-up không polling/kiểm tra lại lệnh `PENDING` khi kéo refresh Ví**<br>`useTopupFlow.ts:20-40`, `wallet.tsx:24-56` | Chỉ gọi `confirmTopup` đúng 1 lần; ngân hàng chậm vài giây là tiền không vào ví dù đã chuyển khoản, kéo refresh ví cũng không kiểm tra lại `getMyTopups()`. |
| **M-07** | `[BUG THẬT]` | 🟠 High | **Nhân đôi Notification Foreground (2 banner + 2 chuông) & sai Deep-link Chat/Campaign**<br>`useNotificationListener.ts:79-87`, `pushNotification.ts:15-24, 288-290` | Cả STOMP và Expo Push cùng hiện banner foreground; bấm push `CHAT_MESSAGE` chỉ mở `/shipper/messages` (bỏ qua `conversationId`). |
| **M-08** | `[BUG THẬT]` | 🟠 High | **Shipper bị khóa tài khoản (`1026`/`1034`) giữa phiên không bị đá ra ngoài**<br>`axiosInstance.ts:51-59`, `authErrors.ts` | Chỉ bắt HTTP `401`, bỏ qua `403` mã `1026`/`1034`; shipper bị khóa vẫn kẹt trong app. |
| **M-09** | `[BUG THẬT]` | 🟠 High | **Màn Cài đặt (`settings.tsx`) hoàn toàn không có tác dụng thật**<br>`settings.tsx:21-46, 205-216`, `useShipperOffers.ts:49` | 3 công tắc Rung/Âm thanh/Thông báo không được file nào đọc (`useShipperOffers` luôn rung, không phát chuông); nút *"Yêu cầu đóng/khóa tài khoản"* chỉ hiện toast giả không gọi API. |
| **M-10** | `[BUG THẬT]` / `[CẢI TIẾN]` | 🟡 Medium | **Nhóm lệch Contract & Edge cases Mobile**: (a) BE có Saved Bank Accounts `/wallets/bank-accounts`, `proofImageUrls` bill rút tiền, `pickupProofUrls` ảnh lấy hàng nhưng Mobile chưa hiển thị/tích hợp; (b) `BackHandler` trên `index.tsx` dùng `useEffect` chặn back ở mọi tab; (c) Verify OTP mặc định `role='shop'` khi thiếu param; (d) `useBroadcastLocation` không seed GPS ban đầu & không phát GPS khi hoàn hàng hỏng PreOrder; (e) Thiếu cache invalidation sau nhận/bỏ chuyến xe, đơn hoàn, đổi loại xe; (f) `updateAvatar` timeout 8s; (g) Mở 5–6 kết nối STOMP song song; (h) Thiếu màn Quên mật khẩu & upload KYC lúc đăng ký. | Chi tiết xem tại `useShipperQueries`, `useCampaignQueries`, `useBroadcastLocation`, `useProfileQueries`, `verify-otp.tsx`, `register/shipper.tsx`, `wallet.tsx`. |

---

## 5. Nhóm UI — Kiểm toán Giao diện & Trải nghiệm Thực chiến Shipper (`APRP-Mobile`)

| Mã | Phân loại | Mức | Màn hình / Vị trí | Vấn đề cụ thể |
|---|---|---|---|---|
| **UI-01** | `[BUG THẬT]` | 🟠 High | **Toàn cục — `StatusBar` đen trên nền xanh đậm**<br>`app/_layout.tsx:108`, `shipper/(tabs)/index.tsx:336`, `CrateSheet.tsx:70` | Giờ/pin/sóng màu đen chìm trên header xanh đậm `bg-leaf-800`/`bg-leaf-700`, rất khó nhìn ngoài trời. |
| **UI-02** | `[BUG THẬT]` | 🟠 High | **Toàn cục — `ChatbotFab` che nút CTA chính**<br>`shipper/_layout.tsx:51`, `ChatbotFab.tsx:19` | Nút AI tròn 56×56px đè thẳng lên thanh Sticky Footer (nút *"Nhận đơn"*, *"Giao thành công"*) ở `order/[id]`, `return/[id]` và che đáy danh sách ở `wallet`, `settings`, `support`. |
| **UI-03** | `[BUG THẬT]` | 🟠 High | **Toàn cục — `<Toast>` bị `<Modal>`/`BottomSheet` che hoàn toàn**<br>`shipper/_layout.tsx:53`, `DeliveryResultSheet.tsx`, `ReturnActionSheet.tsx`, `WithdrawSheet.tsx`, `IssuePhotoSheet.tsx` | Mọi thông báo lỗi validate/upload gọi `showToast()` khi đang mở BottomSheet đều bị Modal che mất -> bấm gửi không thấy phản hồi gì. |
| **UI-04** | `[BUG THẬT]` | 🟠 High | **Toàn cục — Modal lồng Modal (gãy trên iOS)**<br>`WithdrawSheet.tsx:98,214`, `index.tsx:492,526`, `order/[id].tsx:760`, `DeliveryResultSheet.tsx:314`, `ReturnActionSheet.tsx:272` | Mở `<Modal>` chọn ngân hàng / `TopupSheet` / phóng to ảnh / `ConfirmDialog` khi `BottomSheet` (`<Modal>`) đang mở -> trên iOS bị kẹt/không hiện. |
| **UI-05** | `[BUG THẬT]` | 🟠 High | **Toàn cục — `KeyboardAvoidingView` tắt trên Android (`behavior={undefined}`)**<br>`BottomSheet.tsx:35`, `IssuePhotoSheet.tsx:79`, `CrateSheet.tsx:69`, `profile-edit.tsx:152` | Bàn phím ảo Android che khuất ô nhập liệu & nút xác nhận trong `WithdrawSheet`, `TopupSheet`, `DeliveryResultSheet`, `IssuePhotoSheet`. |
| **UI-06** | `[BUG THẬT]` | 🟠 High | **Chi tiết đơn (`order/[id].tsx:553-570`) — Nguy cơ thu nhầm tiền mặt trên đơn ĐÃ TRẢ TRƯỚC** | Khi `cod === 0`, app vẫn in **Tổng giá trị đơn hàng to đùng `text-2xl`** (vd `100.000đ`), còn *"Cần thu tiền mặt: 0đ"* nhỏ xíu -> shipper đứng trước nhà khách liếc nhanh rất dễ thu nhầm! |
| **UI-07** | `[BUG THẬT]` | 🟠 High | **Bản đồ (`ShipperTrackingView.tsx`, `trackingRules.ts:176-191`) — Sai copy `"quán"` & sai chiều Đơn hoàn trả + Mất nút Gọi/Chỉ đường** | Chế độ Đơn hoàn trả (`mode="RETURN"`) khi đến nhà khách lấy hàng hoàn vẫn hiện *"đến quán lấy hàng"*, khi trả về vườn lại hiện *"đang giao đến khách"*. Nút Gọi điện & Google Maps bị ẩn trên bản đồ shipper! |
| **UI-08** | `[BUG THẬT]` | 🟠 High | **Hỗ trợ (`support.tsx:29-33, 90`) — FAQ giải thích SAI hoàn toàn bản chất COD & đếm cuộc gọi** | FAQ 3 ghi *"giao thành công sẽ cộng lại tiền ký quỹ vào số dư khả dụng"* (SAI sự thật -> dễ gây hiểu nhầm tiền nong); FAQ 2 ghi *"hệ thống tự đếm cuộc gọi"* (thực tế bấm tay `+/-`); nút *"Chat với Quản trị viên"* nhảy vào inbox chung. |
| **UI-09** | `[BUG THẬT]` | 🟠 High | **Thẻ Đang giao (`delivering.tsx:508-580`, `DeliveryResultSheet.tsx:144`) — 6 nút quá tải, nhãn `"Mã trùng"`, nút Thất bại màu xanh** | 6 nút/3 hàng đẩy CTA chính xuống sâu; nút lấy hàng ghi *"Mã trùng"* khó hiểu; nút *"Thất bại"* viền/chữ màu xanh lá giống nút chính; Lịch sử không sort chung theo thời gian. |
| **UI-10** | `[BUG THẬT]` | 🟠 High | **Thiếu bước xác nhận trước khi nhận Đơn hoàn, Chuyến xe Hub, Đợt đơn Hub, Rút tiền**<br>`index.tsx:449`, `return/[id].tsx:383`, `HubTripCard.tsx:142`, `HubRunPicker.tsx:96`, `NotificationDetailBottomSheet.tsx:443`, `WithdrawSheet.tsx:72` | Chạm 1 phát gọi API luôn không hiện tổng ký quỹ COD bị giữ hoặc kiểm tra lại STK/Chủ TK rút tiền; tên chủ TK `toUpperCase()` chưa bỏ dấu tiếng Việt. |
| **UI-11** | `[BUG THẬT]` | 🟠 High | **Màu tiền COD trên `ShipperPreOrderCard.tsx:70` trùng màu xanh lá của tiền cước** | *"Thu khi giao"* (COD) tô xanh lá `text-leaf-700` dễ nhầm với tiền cước thu nhập; trên `ShipperOrderCard.tsx:143` số tiền COD lại quá nhỏ. |
| **UI-12** | `[BUG THẬT]` | 🟠 High | **Ví & Thu nhập (`wallet.tsx`, `wallet-tx/[id].tsx`, `earnings.tsx`, `TopupSheet.tsx`)** | Route `wallet-tx/[id].tsx` bị bỏ rơi không có nút nào bấm vào được; `earnings.tsx` thiếu `Đang ký quỹ COD`; `wallet.tsx` ẩn số dư khi âm & thiếu công thức `Tổng - Ký quỹ = Khả dụng`; `TopupSheet` ép 4 nút nạp nhanh trên 1 dòng làm `"1.000.000đ"` bị bẻ dòng & không hiện banner thiếu tiền. |
| **UI-13** | `[BUG THẬT]` | 🟠 High | **Đăng ký & Sửa hồ sơ (`register/shipper.tsx:49`, `profile-edit.tsx:215`) — Đổi loại xe không reset `licenseClass`** | Chọn `TRUCK_2T -> C` rồi đổi về `MOTORBIKE`, state vẫn giữ `'C'` dù UI chỉ hiện A1/A2 -> gửi form bị lỗi validate khó hiểu. |
| **UI-14** | `[CẢI TIẾN]` | 🟠 High | **Thiếu tiện ích thực chiến 1 chạm trên `order/[id].tsx` & toàn app** | `order/[id]` thiếu nút **Chỉ đường Google Maps**, nút Gọi/Nhắn chỉ cao 32px (`h-8`); toàn app chưa có nút **Copy nhanh** mã đơn/SĐT/địa chỉ dù đã cài `expo-clipboard`; `index.tsx:346` đặt `RefreshControl` màu trắng chìm trên nền sáng. |
| **UI-15** | `[BUG THẬT]` | 🟡 Medium | **Lỗi layout ở Chiến dịch & Thông báo**: `IssuePhotoSheet` thiếu `ScrollView`, form fail `DeliveringActions` bung inline vỡ panel bản đồ, thanh tổng kết `HubRunPicker` không sticky; `NotificationsView` dùng `text-leaf-950` (không tồn tại), `whitespace-nowrap`, ghi `"Cáp Nông"`, trạng thái rỗng không kéo refresh được; 4 màn cài đặt/hồ sơ thiếu `SafeAreaView` cạnh dưới. | Xem chi tiết bước mở kiểm tra ở `UI-15`. |
| **UI-16** | `[CẢI TIẾN]` | 🟡 Medium | **Polish & Đồng bộ**: Thay class Tailwind v4 không tồn tại (`shadow-xs`/`shadow-2xs`), nâng chữ `9px–10px` lên `>= 12px`, gộp menu trùng lặp trên `account.tsx` (`Thu nhập và lịch sử` trùng Tab 3), đồng bộ thuật ngữ *"Nhà vườn"* / *"Tài xế"*, thống nhất thời gian duyệt (`24h` vs `24h–48h`), bỏ dòng kỹ thuật `"React Native / Expo"` ở `settings.tsx`. | Cải thiện độ chuyên nghiệp & dễ đọc ngoài trời. |

---

## 6. Kế hoạch Triển khai 6 Giai đoạn (Chỉ bắt đầu sau khi bạn kiểm chứng xong)

1. **Giai đoạn 1 (P0 — Bảo mật & Chặn sai lệch số dư BE)**: `O-01`, `O-02`, `O-03`, `O-04`, `O-05`, `F-01`, `F-02`, `F-03`, `F-04`, `F-05`, `F-06`, `F-09`, `F-10`, `F-11`, `F-12`, `F-13`, `F-14`.
2. **Giai đoạn 2 (P0/P1 — Vận hành, Ngoại lệ & Dead States BE)**: `F-07`, `F-08`, `O-06`, `O-07`, `O-08`, `O-09`, `O-10`, `O-11`, `O-12`, `O-13`, `O-14`, `O-15`, `O-16`.
3. **Giai đoạn 3 (P0/P1 — Logic, Dòng tiền & API Contract Mobile)**: `F-16`, `M-01`, `M-02` (theo quyết định demo/prod), `M-03`, `M-04`, `M-05`, `M-06`, `M-07`, `M-08`, `M-09`, `M-10`.
4. **Giai đoạn 4 (P1/P2 — Sửa lỗi & Nâng cấp UI/UX Mobile)**: `UI-01` → `UI-16`.
5. **Giai đoạn 5 (P2 — Đối soát kế toán nâng cao & Tối ưu kiến trúc)**: `F-15`, hợp nhất 1 STOMP client Mobile, cập nhật đồng bộ `doc/*.md`.
6. **Giai đoạn 6 (QA & Automated Test)**: Sửa pass 100% `ShipperFlowRulesTest` & `HubTripServiceRulesTest`, bổ sung test số dư + concurrency BE & test Mobile, chạy đối soát số dư đầu-cuối toàn bộ luồng.
