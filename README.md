# YT Mobile — Full-Featured Native Android Video & YouTube Client

Ứng dụng Android xem video & YouTube hiện đại được phát triển bằng **100% Kotlin + Jetpack Compose + Material Design 3 + Android Media3 ExoPlayer**, tuân thủ kiến trúc **MVVM + Clean Architecture** và chính sách chính thức của Google / YouTube API Services.

---

## Điểm Nổi Bật Về Kiến Trúc & Tính Năng

1. **Kiến Trúc Trình Phát Dual-Engine Hợp Pháp (100% Google ToS Compliant)**:
   - **Android Media3 ExoPlayer (`1.4.1`)**: Hỗ trợ luồng trực tiếp `DASH (.mpd)`, `HLS (.m3u8)` và `MP4` qua HTTPS với bộ chọn chất lượng tự động (ABR theo Wi-Fi / 4G-5G) và thủ công (`144p` → `2160p 4K`), tốc độ phát `0.25x` – `2.0x`, chọn đa phụ đề (`WebVTT`/`SRT`/`TTML`), chọn kênh âm thanh (multi-audio track), bộ nhớ đệm `SimpleCache` 200 MB, phát nền & điều khiển màn hình khóa qua `MediaSessionService`, cùng cơ chế tải xuống ngoại tuyến hợp pháp cho nội dung giấy phép mở (Creative Commons).
   - **Official YouTube IFrame Player Surface**: Phát hợp pháp các video từ YouTube theo đúng Điều khoản Dịch vụ của Google (không giả mạo client YouTube 1P, không scrape InnerTube trái phép), đồng bộ điều khiển với giao diện Compose nguyên bản (tốc độ `0.25x`–`2.0x`, tua `±10s`, phụ đề CC, toàn màn hình, Picture-in-Picture, Mini Player).

2. **Trải Nghiệm Xem Chuyên Nghiệp**:
   - Vuốt dọc nửa trái màn hình để chỉnh **độ sáng**, vuốt dọc nửa phải để chỉnh **âm lượng** kèm thanh HUD trực quan.
   - Chạm đúp trái/phải để **tua lùi/tiến 10 giây**, khóa màn hình chống chạm nhầm, tự động xoay ngang toàn màn hình tôn trọng vùng **tai thỏ / camera đục lỗ (`WindowInsets.displayCutout`)**.
   - **Picture-in-Picture (PiP)** tự động khi nhấn nút Home và **Docked Mini Player** mượt mà khi chuyển qua các tab khác.
   - Tự động lưu và khôi phục vị trí đang xem (`resumePositionMs`) theo từng tài khoản, kèm chế độ tự động phát video tiếp theo.

3. **Đăng Nhập Đa Tài Khoản Google & Bảo Mật Android Keystore**:
   - Xác thực không mật khẩu bằng **Android Credential Manager (`GoogleIdTokenCredential`)** kết hợp **Google Identity Services `AuthorizationClient`** cho quyền OAuth 2.0 YouTube (`youtube.readonly`, `youtube.force-ssl`) — tuyệt đối không dùng WebView thu thập mật khẩu.
   - Hỗ trợ lưu, chuyển đổi nhanh nhiều tài khoản Google và đăng xuất.
   - Toàn bộ OAuth Access Token và khóa cấu hình API Key / Client ID được mã hóa phần cứng bằng **`AndroidKeyStore` (`AES/GCM/NoPadding` 256-bit)**.

4. **Đầy Đủ Phân Hệ Ứng Dụng**:
   - **Trang chủ (`Home`)**: Đề xuất cá nhân hóa, Thịnh hành theo vùng, Luồng mở Media3 4K, kệ Shorts ngang, chip danh mục chủ đề, cuộn vô hạn (`nextPageToken`), Skeleton Shimmer, Pull-to-Refresh.
   - **YouTube Shorts (`Shorts`)**: `VerticalPager` dọc toàn màn hình 9:16, tự phát trang hiện tại, chạm tạm dừng, bật/tắt tiếng, Like/Dislike, Bình luận, Chia sẻ.
   - **Tìm kiếm (`Search`)**: Tìm Video, Shorts, Kênh, Playlist (hoặc dán trực tiếp URL HTTPS `.mpd`/`.m3u8`/`.mp4`/YouTube), gợi ý từ khóa, lịch sử tìm kiếm, tìm kiếm giọng nói và bộ lọc Thời gian / Thời lượng / Sắp xếp.
   - **Tương tác & Thư viện (`Watch Detail`, `Subscriptions`, `Library`)**: Like/Dislike, Đăng ký/Hủy đăng ký kênh, Bình luận + Phản hồi + Sắp xếp (Hàng đầu/Mới nhất), Báo cáo nội dung vi phạm (`videos.reportAbuse`), Tiếp tục xem, Lịch sử xem, Xem sau (hỗ trợ đồng bộ lên Playlist riêng tư trên YouTube), Video đã thích, Quản lý Playlist cá nhân và Tải xuống hợp pháp.

5. **Mạng Bền Bỉ & Giao Diện Material 3**:
   - Kết nối HTTPS/TLS trực tiếp, không dùng proxy/VPN hay máy chủ trung gian, không vô hiệu hóa kiểm tra chứng chỉ SSL.
   - Tự động nhận diện chuyển mạng **Wi-Fi ↔ 4G/5G**, tự động kết nối lại khi có mạng, bounded exponential backoff retry (không lặp vô hạn) và phân loại rõ lỗi DNS / SSL / Timeout / HTTP 401 / 403 Quota / 429.
   - Hỗ trợ **Dark Mode**, **Light Mode**, **Material You Dynamic Color (Android 12+)** và chuyển đổi ngôn ngữ **Tiếng Việt / Tiếng Anh** ngay trong ứng dụng.

---

## Cấu Trúc Thư Mục

- [`docs/ARCHITECTURE_AND_API_ANALYSIS.md`](docs/ARCHITECTURE_AND_API_ANALYSIS.md) — Phân tích khả năng truy cập YouTube Data API v3, giới hạn chính sách & giải pháp thay thế hợp pháp, sơ đồ Clean Architecture.
- [`docs/GOOGLE_CLOUD_OAUTH_AND_BUILD_GUIDE.md`](docs/GOOGLE_CLOUD_OAUTH_AND_BUILD_GUIDE.md) — Hướng dẫn chi tiết cấu hình Google Cloud Console, OAuth 2.0, SHA-1 và đóng gói APK Debug / Release.
- `app/src/main/java/com/youtubemobile/app/`
  - `domain/` — `model`, `repository`, `util` (Pure Kotlin)
  - `data/` — `auth` (CredentialManager + GIS OAuth), `security` (Android Keystore AES-GCM), `network` (ConnectivityObserver + SmartRetry + ErrorClassifier), `remote` (Retrofit YouTube v3), `local` (Room + DataStore + LegalOfflineDownloadManager), `catalog` (Creative Commons 4K Open Streams), `repository`
  - `player/` — `Media3PlayerManager`, `PlaybackService` (`MediaSessionService`), `YouTubeIFramePlayerBox`, `UnifiedPlayerController`, `VideoPlayerSurfaceAndControls`
  - `ui/` — `theme`, `components`, `screens/{home,shorts,search,player,subscriptions,library,settings}`
- `app/src/test/` — Bộ kiểm thử JUnit (`CoreVerificationTest.kt`).

---

## Lệnh Build Nhanh

```bash
# Chạy Unit Test
./gradlew testDebugUnitTest

# Build APK Debug
./gradlew assembleDebug

# Build APK Release (R8 minified & signed)
./gradlew assembleRelease
```
