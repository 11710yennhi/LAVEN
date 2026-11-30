# LAVEN – Backend REST API (Spring Boot)

Đồ án môn học **Lập trình WWW (Java)** – Hệ thống Backend cho website thương mại điện tử bán vali, túi xách, balo và phụ kiện thời trang **LAVEN**.

---

## 1. Giới thiệu chung

- **Tên đề tài:** LAVEN – Hệ thống Thương mại Điện tử Bán Vali, Túi Xách, Balo.
- **Môn học:** Lập trình WWW (Java).
- **Phạm vi Backend:** Cung cấp RESTful API phân quyền chặt chẽ (`Public`, `Customer`, `Staff`, `Admin`) cho toàn bộ nghiệp vụ: xác thực JWT, tìm kiếm sản phẩm & tìm kiếm ngữ nghĩa AI, quản lý biến thể màu sắc/kích cỡ, tồn kho `delta`, tải ảnh Cloudinary Direct Upload, giỏ hàng, khuyến mãi, đặt hàng/hủy đơn/hoàn tiền, phí ship theo tỉnh thành, thanh toán VietQR tự động đối soát qua SePay Webhook, chat Firebase Custom Token và thống kê Dashboard.

---

## 2. Công nghệ & Kiến trúc

- **Ngôn ngữ & Framework:** Java 21, Spring Boot 3.5.16.
- **Bảo mật & Dữ liệu:** Spring Security (JWT `jjwt 0.12.6`, BCrypt), Spring Data JPA (Hibernate), Bean Validation.
- **Cơ sở dữ liệu:** TiDB Cloud (MySQL JDBC + TLS) hoặc MariaDB / MySQL local.
- **Tích hợp ngoài:**
  - **Cloudinary (`2.6.0`):** Cấp chữ ký số để trình duyệt tải ảnh trực tiếp lên CDN.
  - **SePay Webhook & VietQR:** Sinh mã QR động theo đơn hàng và tự động đối soát giao dịch tiền vào phía máy chủ.
  - **Firebase Admin SDK:** Cấp Firebase Custom Token đồng bộ `uid` với `userId` cho chat trực tuyến.
  - **Spring AI (`1.1.8` – Google GenAI Gemini):** Tìm kiếm ngữ nghĩa (`gemini-embedding-001`) và chatbot tư vấn (`gemini-3.5-flash-lite`).
  - **Apache POI `6.0.0` & Commons CSV `1.14.1`:** Nhập nhanh sản phẩm từ file Excel/CSV.
  - **Spring Mail:** Gửi email xác thực tài khoản và đặt lại mật khẩu qua Gmail SMTP.
- **Kiến trúc phân tầng:** `Controller` → `Service` (`@Transactional`) → `Repository` → `Model` (Entity), sử dụng `DTO Request/Response` tách biệt hoàn toàn với Entity.

---

## 3. Cấu trúc thư mục chính

```text
LAVEN/
├── src/main/java/iuh/fit/laven/
│   ├── config/                     # Cấu hình Security, CORS, TiDB Vector Store, QR Compatibility
│   ├── controller/                 # REST Controllers (Public, Customer, Staff, Admin, Webhook, Chat)
│   ├── dto/                        # Request & Response DTOs
│   ├── exception/                  # Xử lý ngoại lệ tập trung (AppException, GlobalExceptionHandler)
│   ├── model/                      # Entities & Enums (Product, Variant, ColorStock, Order, User...)
│   ├── repository/                 # Spring Data JPA Repositories
│   ├── service/                    # Business Logic & AI Services
│   └── util/                       # Tiện ích (TokenHasher...)
├── src/main/resources/
│   ├── application.properties      # Cấu hình ứng dụng đọc từ biến môi trường / .env
│   └── sql/tidb_product_vectors.sql# Script tạo bảng vector cho tìm kiếm ngữ nghĩa AI
├── src/test/java/iuh/fit/laven/    # Bộ Unit Test & Integration Test (model, service, repository, config, util)
├── .env.example                    # File mẫu cấu hình biến môi trường
├── PAYMENT_CHAT_INTEGRATION.md     # Tài liệu chi tiết luồng SePay & Firebase Chat
└── pom.xml
```

---

## 4. Hướng dẫn cài đặt và chạy Backend (Clone về chạy ngay)

### Yêu cầu môi trường
- **JDK 21** (`java -version`).
- **MariaDB / MySQL** (chạy local) hoặc **TiDB Cloud**.
- Đã tích hợp sẵn Maven Wrapper (`mvnw.cmd` trên Windows / `./mvnw` trên Linux/macOS).

### Bước 1: Clone repository và tạo file `.env`
```powershell
git clone <link-repository-backend>
cd LAVEN
Copy-Item .env.example .env
```

Mở tệp `.env` và điền các biến cơ bản sau theo cấu hình trên máy của bạn *(các giá trị bên dưới chỉ là **ví dụ**, bạn thay `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`... đúng theo máy/tài khoản của mình)*:
```properties
# 1. Cơ sở dữ liệu (ví dụ chạy local; nếu dùng TiDB Cloud thì điền host/port/user/password của TiDB)
DB_HOST=localhost
DB_PORT=3306
DB_NAME=laven_db
DB_USERNAME=root
DB_PASSWORD=your_db_password   # Thay bằng mật khẩu DB trên máy của bạn

# 2. Bảo mật JWT (bắt buộc tối thiểu 32 ký tự, tự đặt chuỗi bí mật riêng)
JWT_SECRET=chuoi_bi_mat_jwt_toi_thieu_32_ky_tu_cua_ban

# 3. Tài khoản Admin tự tạo lần đầu (tự đặt email & mật khẩu admin để đăng nhập hệ thống)
ADMIN_EMAIL=admin@example.com
ADMIN_PASSWORD=your_admin_password
```

> **Lưu ý cấu hình kết nối Database:**
> - File `src/main/resources/application.properties` mặc định cấu hình kết nối **TiDB Cloud** với `?sslMode=VERIFY_IDENTITY`.
> - Nếu chạy **MariaDB hoặc MySQL local không có SSL**, hãy sửa dòng `spring.datasource.url` trong `application.properties` thành:
>   ```properties
>   spring.datasource.url=jdbc:mysql://${DB_HOST}:${DB_PORT}/${DB_NAME}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh
>   ```
> - Các biến dịch vụ ngoài (`MAIL_*`, `CLOUDINARY_*`, `BANK_*`, `SEPAY_API_KEY`, `FIREBASE_*`, `GEMINI_API_KEY`) nếu chưa dùng tới có thể để giá trị mặc định trong `.env.example`, ứng dụng vẫn khởi động bình thường.

### Bước 2: Tạo Database
```sql
CREATE DATABASE IF NOT EXISTS laven_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```
- Khi khởi chạy ứng dụng, Hibernate (`spring.jpa.hibernate.ddl-auto=update`) tự động tạo toàn bộ bảng dữ liệu.
- Nếu sử dụng tìm kiếm ngữ nghĩa AI trên TiDB, chạy thêm script: `src/main/resources/sql/tidb_product_vectors.sql`.

### Bước 3: Khởi chạy ứng dụng
- **Bằng dòng lệnh (Windows PowerShell):**
  ```powershell
  .\mvnw.cmd spring-boot:run
  ```
- **Bằng dòng lệnh (macOS / Linux):**
  ```bash
  ./mvnw spring-boot:run
  ```
- **Bằng IntelliJ IDEA:**
  Mở thư mục `LAVEN` → chờ Maven tải xong dependencies → mở `src/main/java/iuh/fit/laven/LavenApplication.java` → nhấn **Run**.

Backend chạy mặc định tại: **`http://localhost:8080`**.

---

## 5. Chạy Unit Test

### 5.1. Unit test kiểm tra ràng buộc ở Model (không cần database)
Unit test kiểm tra các ràng buộc dữ liệu, validation và logic ở Model (`User`, `Cart`, `Promotion`, `PromotionScope`, `Token`), **không cần kết nối database**:

- **IntelliJ IDEA:**
  Chuột phải vào thư mục `src/test/java/iuh/fit/laven/model` → chọn **`Run 'Tests in model'`**.
- **Hoặc lệnh:**
  ```powershell
  .\mvnw.cmd test "-Dtest=iuh.fit.laven.model.*Test"
  ```

### 5.2. Unit test tầng Service & Nghiệp vụ khác
- **Test thanh toán ngân hàng (VietQR, SePay Webhook, Đối soát thủ công):**
  ```powershell
  .\mvnw.cmd test "-Dtest=BankPaymentServiceTest,BankPaymentUseCaseTest,BankPaymentWebhookTest,ManualBankPaymentTest,PaymentQrResponseCompatibilityTest"
  ```
- **Test nghiệp vụ sản phẩm, danh mục, import Excel/CSV, bảo mật token:**
  ```powershell
  .\mvnw.cmd test "-Dtest=CategoryProductServiceTest,ProductImportTest,V2BusinessRulesTest,TokenHasherTest"
  ```
- **Chạy toàn bộ unit test:**
  ```powershell
  .\mvnw.cmd test
  ```

### 5.3. Cách phân biệt kết quả PASS và FAIL
- **Khi PASS (Đạt):**
  - **Trên dòng lệnh (Maven):** Từng lớp test đều báo `Failures: 0, Errors: 0, Skipped: 0`. Dòng tổng kết hiển thị số lượng test chạy thành công (ví dụ nhóm Model: `Tests run: 33, Failures: 0, Errors: 0, Skipped: 0`) và kết thúc bằng **`BUILD SUCCESS`**.
  - **Trên IntelliJ IDEA:** Thanh tiến trình màu xanh lá, toàn bộ test đều có **dấu tích xanh**.
- **Khi FAIL (Thất bại):**
  - **Trên dòng lệnh (Maven):** Có **`Failures > 0`** (sai ràng buộc/kết quả kỳ vọng `AssertionError`) hoặc **`Errors > 0`** (ngoại lệ runtime, thiếu cấu hình `.env`, hoặc lỗi kết nối DB với integration test), kết thúc bằng **`BUILD FAILURE`** kèm stack trace chỉ rõ file và dòng lỗi.
  - **Trên IntelliJ IDEA:** Test lỗi hiện **dấu X đỏ** (Fail) hoặc **chấm than** (Error) kèm so sánh `Expected` vs `Actual`.

---

## 6. Quy tắc nghiệp vụ & Ảnh sản phẩm Cloudinary (Direct Upload)

- `GET /api/public/products` và `GET /api/public/products/{productId}` trả DTO công khai, ẩn `originalPrice` (giá nhập) và `packagingCost`.
- `GET /api/public/categories` không trả phí đóng gói.
- Quản lý phí vận chuyển: `shipCostId` tuân theo `PROVINCE_ID` của Viettel Post; API sửa chỉ đổi `priceShip`, giữ nguyên mã và tên tỉnh.
- Quản lý tồn kho: `POST /api/staff/stocks/{variantId}/{colorId}?quantity=0` khởi tạo tồn kho một lần; nhập/xuất hàng dùng `POST /api/staff/stocks/{variantId}/{colorId}/adjustment?delta=10`.
- **Ảnh sản phẩm Cloudinary (3 bước):**
  1. `POST /api/staff/products/{productId}/images/upload-signature` → lấy `cloudName`, `apiKey`, `timestamp`, `publicId`, `signature`.
  2. Trình duyệt gửi `FormData` trực tiếp tới `https://api.cloudinary.com/v1_1/{cloudName}/image/upload` → nhận `secure_url`.
  3. `POST /api/staff/products/{productId}/images` với `{ "imageUrl": "<secure_url>" }` để lưu vào DB.

---

## 7. Hướng dẫn cấu hình & sử dụng API Thanh toán Ngân hàng (VietQR & SePay Webhook)

### 7.1. Cấu hình biến môi trường trong `.env`
```properties
# Mã ngân hàng theo chuẩn VietQR (vd: MB, VCB, TCB, ACB, 970422...)
BANK_ID=MB
BANK_NAME=MB Bank
BANK_ACCOUNT_NO=SO_TAI_KHOAN_NHAN_TIEN
# Tên chủ tài khoản viết HOA KHÔNG DẤU
BANK_ACCOUNT_NAME=TEN_CHU_TAI_KHOAN_KHONG_DAU

# API Key trùng khớp với cấu hình xác thực Webhook trên trang quản trị SePay
SEPAY_API_KEY=your_sepay_webhook_api_key
```

### 7.2. Cấu hình Webhook SePay khi chạy Localhost
1. Chạy Backend tại `http://localhost:8080`.
2. Mở **ngrok** để public cổng `8080`:
   ```powershell
   ngrok http 8080
   ```
3. Trên trang quản trị **SePay** → cấu hình **Webhook**:
   - **URL Webhook:** `https://<domain-ngrok-cua-ban>/api/payments/webhook`
   - **Phương thức:** `POST` (JSON), sự kiện **Tiền vào (`in`)**.
   - **Kiểu xác thực:** `API Key` trùng với `SEPAY_API_KEY` trong `.env`.

### 7.3. Luồng API & JSON mẫu kiểm thử (Postman / cURL)

| Bước | Endpoint | Mô tả |
| :---: | :--- | :--- |
| **1** | `POST /api/customer/orders` | Tạo đơn `BANK_TRANSFER` (`orderStatus = PENDING`, `paymentStatus = PENDING/WAITING`, mã đơn `ORD` + 16 số). |
| **2** | `GET /api/customer/orders/{id}/payment-qr` | Lấy `qrCodeUrl`/`qrUrl`, `amount`, `transferContent` (`orderId`) cho khách quét. |
| **3** | `POST /api/payments/webhook` | SePay gọi về: kiểm tra `Apikey`, `transferType=in`, `accountNumber`, `orderId`, `transferAmount == totalAmount`, chống trùng `transactionId` → lưu `bank_transactions`, đổi `paymentStatus = PAID`, giữ `orderStatus = PENDING`. |
| **4** | `POST /api/staff/orders/{id}/payment/manual` | Đối soát thủ công (`STAFF`/`ADMIN`) khi webhook lỗi: lưu `MANUAL:<bankReference>`, `gateway = MANUAL_VERIFIED`, chuyển `paymentStatus = PAID`. |

- **JSON mẫu Webhook SePay (`POST /api/payments/webhook`, Header `Authorization: Apikey <SEPAY_API_KEY>`):**
  ```json
  {
    "id": "SEPAY_TX_2026113001",
    "gateway": "MBBank",
    "transactionDate": "2026-11-30 15:10:00",
    "accountNumber": "0123456789",
    "transferType": "in",
    "transferAmount": 500000,
    "content": "ORD2026113000000001"
  }
  ```
- **JSON mẫu Đối soát thủ công (`POST /api/staff/orders/{id}/payment/manual`, Header `Authorization: Bearer <JWT_STAFF>`):**
  ```json
  {
    "bankReference": "FT123",
    "accountNumber": "0123456789",
    "amountIn": 500000,
    "transferContent": "ORD2026113000000001",
    "transactionDate": "2026-11-30T15:10:00"
  }
  ```

*(Xem thêm chi tiết tích hợp SePay và Firebase Chat tại [PAYMENT_CHAT_INTEGRATION.md](./PAYMENT_CHAT_INTEGRATION.md)).*

---

## 8. Tài liệu API (Swagger)

Backend dùng **springdoc-openapi** để tự sinh tài liệu API từ các controller. Tài liệu **công khai**, không cần đăng nhập.

- Giao diện: `http://localhost:8080/swagger-ui.html`
- Tài liệu JSON (OpenAPI): `http://localhost:8080/api-docs`. **Lưu ý:** đường dẫn đã đổi từ mặc định `/v3/api-docs` thành `/api-docs` (cấu hình `springdoc.api-docs.path` trong `application.properties`).

**Lưu ý khi dùng:**
- Xem tài liệu không cần quyền, nhưng gọi thử ("Try it out") các API cần đăng nhập vẫn bị 401. Hiện chưa có nút Authorize để nhập JWT, nên "Try it out" chỉ dùng được với API công khai (`/api/public/**`, `/api/auth/**`). API cần đăng nhập gọi bằng Postman.
- Bộ lọc dạng object (ví dụ `GET /api/staff/orders`, `GET /api/staff/returns`) đang hiện thành một ô `filter`. Khi gọi thật thì truyền từng query param như bình thường.
- Khi deploy thật, cân nhắc tắt Swagger bằng `springdoc.api-docs.enabled=false` và `springdoc.swagger-ui.enabled=false` để không lộ danh sách API.
