# Hướng Dẫn Cấu Hình Google Cloud Console, OAuth 2.0 & Build APK

Tài liệu này hướng dẫn từng bước cấu hình **YouTube Data API v3**, **Google Identity Services (OAuth 2.0 + Credential Manager)** và quy trình đóng gói **APK Debug / Release** cho ứng dụng **YT Mobile (`com.youtubemobile.app`)**.

---

## Phần 1: Cấu Hình Google Cloud Console & OAuth 2.0

### Bước 1: Tạo Project và Bật YouTube Data API v3

1. Truy cập [Google Cloud Console](https://console.cloud.google.com/projectcreate?utm_source=antigravity) và tạo một Google Cloud Project mới (hoặc chọn Project sẵn có).
2. Mở trang [APIs & Services > Library](https://console.cloud.google.com/apis/library?utm_source=antigravity).
3. Tìm kiếm **YouTube Data API v3** ([link trực tiếp](https://console.cloud.google.com/apis/library/youtube.googleapis.com?utm_source=antigravity)) và nhấn **Enable**.

---

### Bước 2: Lấy Mã Băm Chứng Chỉ Ký Ứng Dụng (SHA-1 Fingerprint)

Google Identity Services xác thực ứng dụng Android dựa trên cặp **`applicationId` + `SHA-1`**. Hãy lấy cả SHA-1 của bản **Debug** và bản **Release**:

```bash
# 1. Lấy SHA-1 của Debug Keystore mặc định trên máy phát triển:
keytool -list -v \
  -keystore ~/.android/debug.keystore \
  -alias androiddebugkey \
  -storepass android \
  -keypass android | grep SHA1

# 2. Lấy SHA-1 của Release Keystore đi kèm dự án (hoặc keystore riêng của bạn):
keytool -list -v \
  -keystore ./keystore/release.jks \
  -alias youtube_mobile_release \
  -storepass "AndroidReleaseKeystore2026!" | grep SHA1
```

> Lưu ý: Bản Debug trong `app/build.gradle.kts` có `applicationIdSuffix = ".debug"`, do đó:
> - Package Name bản Debug: `com.youtubemobile.app.debug`
> - Package Name bản Release: `com.youtubemobile.app`

---

### Bước 3: Thiết Lập Màn Hình Cấp Quyền OAuth (OAuth Consent Screen)

1. Mở [Google Auth Platform / OAuth Consent Screen](https://console.cloud.google.com/apis/credentials/consent?utm_source=antigravity).
2. Chọn **External** (nếu dùng tài khoản Gmail cá nhân) → nhấn **Create**.
3. Điền **App name** (ví dụ: `YT Mobile Client`), **User support email**, và **Developer contact information**.
4. Ở bước **Scopes** (`Data Access`), nhấn **Add or Remove Scopes** và chọn đúng 2 quyền chính thức mà ứng dụng sử dụng:
   - `https://www.googleapis.com/auth/youtube.readonly` *(Xem kênh đăng ký, playlist cá nhân, video đã thích)*
   - `https://www.googleapis.com/auth/youtube.force-ssl` *(Like/Dislike video, đăng/trả lời bình luận, đăng ký kênh, tạo/lưu playlist, báo cáo vi phạm)*
5. Ở bước **Test users** (khi ứng dụng đang ở trạng thái *Testing* chưa gửi Google xác minh công khai): nhấn **Add Users** và thêm các địa chỉ Gmail bạn muốn dùng để đăng nhập đa tài khoản trên điện thoại.

---

### Bước 4: Tạo Bộ Đôi OAuth 2.0 Client ID (Bắt Buộc Cho Credential Manager)

Trên Android hiện đại, **Credential Manager (`GetGoogleIdOption`) + Google Identity Services (`AuthorizationClient`)** yêu cầu bạn tạo **2 loại OAuth Client ID** trong cùng một Google Cloud Project tại trang [APIs & Services > Credentials](https://console.cloud.google.com/apis/credentials?utm_source=antigravity):

1. **Client ID loại `Android` (Dùng để Google xác thực chữ ký APK — không cần copy vào code)**:
   - Nhấn **+ Create Credentials > OAuth client ID** → Application type: **Android**.
   - Tạo 1 bản cho Debug:
     - **Package name**: `com.youtubemobile.app.debug`
     - **SHA-1 certificate fingerprint**: Dán mã SHA-1 của `debug.keystore`.
   - Tạo 1 bản cho Release:
     - **Package name**: `com.youtubemobile.app`
     - **SHA-1 certificate fingerprint**: Dán mã SHA-1 của `release.jks`.

2. **Client ID loại `Web application` (Dùng làm `GOOGLE_WEB_CLIENT_ID` trong ứng dụng)**:
   - Nhấn **+ Create Credentials > OAuth client ID** → Application type: **Web application**.
   - Đặt tên: `YT Mobile Web Server Client`.
   - Nhấn **Create** và sao chép chuỗi **Client ID** có dạng:
     `123456789012-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.apps.googleusercontent.com`
   - *Giải thích kỹ thuật*: `GetGoogleIdOption.Builder().setServerClientId(...)` của Android Credential Manager bắt buộc nhận **Web Client ID** này làm đối tượng xác thực (`aud`), trong khi Google Play Services ngầm đối chiếu chữ ký APK thông qua **Android Client ID** bạn đã đăng ký ở mục (1).

---

### Bước 5: Tạo YouTube Data API v3 Key

1. Tại trang [APIs & Services > Credentials](https://console.cloud.google.com/apis/credentials?utm_source=antigravity), nhấn **+ Create Credentials > API key**.
2. Nhấn **Edit API key** để bảo mật khóa:
   - **API restrictions**: Chọn **Restrict key** → tích chọn **YouTube Data API v3**.
   - *(Tùy chọn)* **Application restrictions**: Có thể giữ `None` khi đang thử nghiệm nhanh, hoặc chọn `Android apps` và thêm cặp `com.youtubemobile.app.debug` / `com.youtubemobile.app` + SHA-1 tương ứng.

---

### Bước 6: Đưa Khóa Vào Ứng Dụng (2 Cách Linh Hoạt)

#### Cách A: Nhập trực tiếp trong ứng dụng (Khuyên dùng — Mã hóa bằng Android Keystore)
1. Mở ứng dụng **YT Mobile** trên điện thoại.
2. Chạm biểu tượng **Tài khoản / Cài đặt** ở góc trên bên phải Trang chủ (hoặc vào tab **Thư viện > Cài đặt**).
3. Dán **YouTube Data API v3 Key** và **Google OAuth 2.0 Web Client ID** vào mục *Khóa API & OAuth* → nhấn **Lưu**.
4. Ứng dụng tự động sinh khóa phần cứng **AES-256-GCM trong `AndroidKeyStore`** để mã hóa trước khi lưu xuống bộ nhớ thiết bị.

#### Cách B: Khai báo trong `local.properties` trước khi Build APK
Mở tệp `local.properties` ở thư mục gốc dự án và điền:

```properties
sdk.dir=/duong/dan/toi/Android/Sdk
YOUTUBE_API_KEY=AIzaSyYourRealYouTubeDataApiKeyHere
GOOGLE_WEB_CLIENT_ID=123456789012-yourwebclientid.apps.googleusercontent.com
```

---

## Phần 2: Hướng Dẫn Build APK Debug & Release

### Yêu Cầu Môi Trường
- **JDK**: OpenJDK 17 hoặc OpenJDK 21
- **Android SDK**: `compileSdk 35` (Android 15), `build-tools 35.0.0`, hỗ trợ thiết bị chạy **Android 10 (`minSdk 29`) trở lên**
- **Gradle**: Gradle 8.8 (`./gradlew` đã được đóng gói sẵn trong dự án)

### 1. Chạy Kiểm Thử Unit Tests

```bash
./gradlew testDebugUnitTest
```

### 2. Build APK Debug

```bash
./gradlew assembleDebug
```
- Đường dẫn tệp APK đầu ra:
  `app/build/outputs/apk/debug/app-debug.apk`

### 3. Build APK Release (Tối ưu R8, thu gọn tài nguyên & Ký số)

Để sử dụng Keystore riêng khi phát hành sản phẩm thực tế, khai báo biến môi trường hoặc thêm vào `local.properties`:

```properties
RELEASE_STORE_FILE=/duong/dan/release.jks
RELEASE_STORE_PASSWORD=MatKhauStoreCuaBan
RELEASE_KEY_ALIAS=alias_cua_ban
RELEASE_KEY_PASSWORD=MatKhauKeyCuaBan
```

Sau đó chạy lệnh:

```bash
./gradlew assembleRelease
```
- Đường dẫn tệp APK Release đã ký:
  `app/build/outputs/apk/release/app-release.apk`

### 4. Cài Đặt Trực Tiếp Lên Điện Thoại Qua ADB

```bash
# Cài bản Debug (có thể cài song song với bản Release nhờ applicationIdSuffix ".debug"):
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Cài bản Release:
adb install -r app/build/outputs/apk/release/app-release.apk
```
