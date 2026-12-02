# Workflow 4 (WF-04) — Defense Submission (English, Concise)

> Aligned with **Slide Workflow 4**, **Capstone Document (Sections 3.11, 5.1 Business Rules BR-13/14/15/19/24)**, and current **BE / Mobile (`APRP-Mobile`)** implementation.

---

### 1. Workflow Name \*
```text
WF-04: Shipper Pickup & Delivery
```

---

### 2. Business Goal / Expected Output \*
```text
Dispatch READY orders from Farmer to nearby online Shippers, enforce COD wallet escrow before assignment, guide pickup/delivery via real-time GPS map, verify every status transition with <= 500m GPS geofence and proof photos, and immediately credit 97% of the shipping fee to the Shipper's available balance upon completion (or handle return-to-farmer/restock when delivery fails).
```

---

### 3. Trigger \*
```text
Farmer marks an order READY (or Admin dispatches Campaign hub-trips/pre-orders), triggering wave-based invitations to online Shippers within 3 / 6 / 10 km.
```

---

### 4. Actors \*
```text
Shipper (Mobile App), Farmer, Buyer, System (Dispatch Scheduler, WebSocket/STOMP GPS, Wallet Ledger & PayOS)
```

---

### 5. Business Rules / Key States
```text
- BR-13 (COD Escrow): For COD orders, Shipper's available wallet balance (total_balance - cod_reserved) must be >= order totalAmount; PayOS/Wallet prepaid orders only require a non-negative balance.
- BR-14 (Order Locking & Single Active Task): Order acceptance uses row-level locking (SELECT ... FOR UPDATE) to prevent duplicate assignment; one Shipper can execute only 1 active task at a time (checked across both normal and return orders) and must be Online (60s heartbeat, 300s timeout).
- BR-15 (500m Geofence & Mandatory Photo Proof): Pickup (at Farmer), Delivery (at Buyer), Fail, and Return-to-Farmer transitions strictly require >= 1 uploaded proof photo and Shipper GPS within <= 500m of the target location; Pickup also requires matching order code #{orderId}.
- BR-19 (COD Settlement & Instant Payout): Upon DELIVERED, COD escrow is released and settled against collected cash, and 97% of the shipping fee (3% platform fee) is credited immediately to the Shipper's available balance.
- BR-24 (Campaign Logistics): Campaign hub-trips and last-mile pre-orders enforce registered vehicle capacity/license rules and support multi-stop route navigation.
- Key States: READY -> SHIPPING -> PICKED_UP -> DELIVERED -> COMPLETED (Exception: SHIPPING -> FAILED; PICKED_UP -> RETURNING_TO_SHOP -> RETURNED_TO_SHOP -> FAILED).
```

---

### 6. Main Flow (One Step per Line) \*
```text
1. Farmer packs the order and updates its status to READY.
2. Shipper goes Online on Mobile App (sending GPS & heartbeat) to view nearby orders or receive real-time STOMP dispatch offers.
3. Shipper reviews distance, weight (kg), shipping fee, and COD escrow requirement, then accepts the order (status -> SHIPPING; COD amount is reserved in wallet).
4. Shipper navigates to Farmer via the real-time Map (or Demo Fake GPS), verifies package code #{orderId}, captures >= 1 pickup proof photo within <= 500m, and confirms Pickup (status -> PICKED_UP).
5. Shipper delivers to Buyer while streaming live GPS via STOMP (/app/shipper/location -> /topic/order/{id}/location) with remaining distance, ETA (25 km/h), and dynamic route trimming.
6. Upon arriving within <= 500m of Buyer, Shipper collects cash (if COD) or hands over prepaid goods, captures >= 1 PoD photo, and confirms Delivery.
7. System validates PoD photo and <= 500m geofence, transitions order to DELIVERED, releases COD escrow, immediately credits 97% shipping fee to Shipper's wallet/earnings, and stops GPS tracking.
8. (Campaign Extension): For Campaign orders, Shipper uses the multi-stop Campaign Map (Vehicle -> Collection Site -> Hubs -> Buyers) with real-time route trimming.
```

---

### 7. Exception / Error Branches to Demo
```text
- Geofence Violation (DS-04b): Shipper attempts pickup/delivery/return outside 500m radius or with GPS off -> blocked with distance warning alert (resolved by moving within 500m or using Demo Fake GPS).
- Missing Proof Photo: Shipper submits pickup/delivery/fail without a photo -> blocked with inline red validation message.
- Insufficient COD Escrow Balance: Shipper's available balance < COD total -> blocked with exact shortfall amount and PayOS Wallet Top-up shortcut.
- Delivery Failure & Return to Farmer: Shipper logs failure (e.g., unreachable after >= 3 call attempts + proof photo) -> status moves to RETURNING_TO_SHOP (Shipper locked from new orders); Shipper returns to Farmer within 500m with handover photo (RETURNED_TO_SHOP); Farmer confirms receipt (FAILED) -> stock restored, Buyer refunded (if prepaid), and Shipper paid.
- Concurrent Acceptance (Race Condition): Two Shippers accept the same order simultaneously -> row lock grants it to the first Shipper and alerts the second.
```

---

### 8. Traceability / Evidence
```text
- Capstone Doc: Sections 3.11 (Shipping & Delivery), 5.1 (BR-13, BR-14, BR-15, BR-19, BR-24), 3.10 (GPS Tracking).
- Tech Spec: APRP-BE/doc/shipper-dispatch-flow.md.
- Backend (APRP-BE): OrderServiceImpl.java (ship, markOrderAsPickedUp, markOrderAsDelivered, markOrderAsFailed, returnOrderToShop), ShipperController.java, ShipperLocationController.java, WalletServiceImpl.java.
- Mobile (APRP-Mobile): shipper/(tabs)/index.tsx, delivering.tsx, earnings.tsx, tracking/ShipperTrackingView.tsx, DemoGpsControl.tsx, shipper/campaign-map.tsx.
- Tests: BE (WalletCodReserveTest, ShipperFlowRulesTest, mvn clean test-compile pass); Mobile (deliveryProof.test.ts, shipperEarnings.test.ts, shipperOrders.test.ts, trackingRules.test.ts, npm run typecheck pass).
```

