# YouTube Mobile (Android) — Phân Tích API Chính Thức & Kiến Trúc Hệ Thống

> [!IMPORTANT]
> Tài liệu này thực hiện đầy đủ 5 bước bắt buộc ở **Mục 12 (Trước khi lập trình)**: phân tích khả năng truy cập dữ liệu YouTube, ánh xạ API chính thức, chỉ rõ giới hạn của API công khai kèm giải pháp thay thế hợp pháp, thiết kế Clean Architecture + Dual-Engine Player và lập kế hoạch triển khai theo từng giai đoạn có kiểm chứng.

---

## 1. Phân Tích Khả Năng Truy Cập Dữ Liệu YouTube & Phân Tách Định Danh vs. Ủy Quyền

Một sai lầm phổ biến trên Android là đánh đồng **Google Sign-In (Authentication)** với **quyền truy cập dữ liệu YouTube (Authorization)**. Hệ thống của chúng ta tách bạch hoàn toàn hai lớp này theo chuẩn Google Identity Services mới nhất:

1. **Lớp Xác Thực Danh Tính (Authentication — "Người dùng là ai?")**:
   - Sử dụng **Android Credential Manager (`androidx.credentials`)** kết hợp `GetGoogleIdOption` (`com.google.android.libraries.identity.googleid`).
   - Thu thập hồ sơ cơ bản (`email`, `displayName`, `profilePictureUri`, `idToken`) mà **không bao giờ** yêu cầu mật khẩu hay mở WebView thu thập thông tin đăng nhập.
   - Hỗ trợ **lưu và chuyển đổi nhiều tài khoản (Multi-Account Switcher)** ngay trong ứng dụng.

2. **Lớp Cấp Quyền Truy Cập Dữ Liệu (Authorization — OAuth 2.0 Scopes)**:
   - Sử dụng **Google Identity Services `AuthorizationClient`** (`com.google.android.gms:play-services-auth` — `Identity.getAuthorizationClient(context).authorize(...)`).
   - Yêu cầu đúng các OAuth 2.0 Scopes chính thức được Google cấp phép cho ứng dụng khách:
     - `https://www.googleapis.com/auth/youtube.readonly`: Đọc kênh đã đăng ký, danh sách phát cá nhân, video đã thích (`myRating=like`), thông tin kênh của người dùng (`mine=true`).
     - `https://www.googleapis.com/auth/youtube.force-ssl`: Thực hiện tương tác ghi hợp lệ gồm Like/Dislike/Bỏ đánh giá (`videos.rate`), viết/trả lời bình luận (`commentThreads.insert`, `comments.insert`), đăng ký/hủy đăng ký kênh (`subscriptions.insert/delete`), quản lý Playlist (`playlists.*`, `playlistItems.*`), và báo cáo vi phạm (`videos.reportAbuse`).
   - **Bảo mật Token bằng Android Keystore**: Access Token và khóa cấu hình API Key / Client ID được mã hóa bằng khóa phần cứng `AES/GCM/NoPadding` (256-bit) sinh trực tiếp trong `AndroidKeyStore` trước khi lưu xuống bộ nhớ cục bộ.

3. **Truy Cập Công Khai Không Cần Đăng Nhập (API Key Mode)**:
   - Khi người dùng chưa đăng nhập, ứng dụng gọi trực tiếp `https://www.googleapis.com/youtube/v3/` qua HTTPS với `key=<YOUTUBE_API_KEY>` để hiển thị Video Thịnh Hành (`mostPopular`), Danh mục chủ đề (`videoCategories`), Tìm kiếm (`search.list`), Shorts, Thông tin kênh, Bình luận công khai và các luồng video mở (Creative Commons / Open Streams).

---

## 2. Ma Trận Ánh Xạ Chức Năng Sang API Chính Thức

| Phân hệ | Tính năng yêu cầu | API / Công nghệ chính thức sử dụng | Quyền yêu cầu |
| :--- | :--- | :--- | :--- |
| **Đăng nhập** | Đăng nhập, chuyển đổi nhiều tài khoản, Avatar/Tên | `CredentialManager` + `GoogleIdTokenCredential` + GIS `AuthorizationClient` | OAuth 2.0 Client ID |
| **Trang chủ** | Video thịnh hành theo quốc gia | `GET /youtube/v3/videos?part=snippet,contentDetails,statistics&chart=mostPopular` | API Key / OAuth |
| **Trang chủ** | Danh mục chủ đề (Chips) | `GET /youtube/v3/videoCategories?part=snippet&regionCode=VN` + lọc `videoCategoryId` | API Key |
| **Trang chủ** | Phân trang cuộn vô hạn (Infinite Scroll) | `nextPageToken` của YouTube Data API v3 + trạng thái phân trang trong `Flow` | API Key / OAuth |
| **Kênh đăng ký** | Danh sách kênh đã đăng ký | `GET /youtube/v3/subscriptions?part=snippet,contentDetails&mine=true` | OAuth `youtube.readonly` |
| **Kênh đăng ký** | Video mới từ kênh đã đăng ký | Lấy `relatedPlaylists.uploads` qua `channels.list` → `playlistItems.list` (tối ưu 1 quota unit/lần thay vì 100 units của `search.list`) | API Key / OAuth |
| **Tìm kiếm** | Tìm Video, Kênh, Playlist, Shorts | `GET /youtube/v3/search?part=snippet` (`type=video\|channel\|playlist`, `videoDuration=short`) | API Key |
| **Tìm kiếm** | Bộ lọc thời gian, thời lượng, mức độ liên quan | Tham số `publishedAfter`, `videoDuration` (`short\|medium\|long`), `order` (`relevance\|date\|viewCount\|rating`) | API Key |
| **Tìm kiếm** | Tìm kiếm bằng giọng nói | `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` (kiểm tra khả dụng thực tế trên thiết bị) | Native Android |
| **Tương tác** | Like / Dislike / Trạng thái đã đánh giá | `POST /youtube/v3/videos/rate` (`like\|dislike\|none`) & `GET /youtube/v3/videos/getRating` | OAuth `youtube.force-ssl` |
| **Tương tác** | Xem, sắp xếp, gửi bình luận & phản hồi | `commentThreads.list` (`order=relevance\|time`), `comments.list`, `commentThreads.insert`, `comments.insert` | API Key (đọc) / OAuth (ghi) |
| **Tương tác** | Đăng ký / Hủy đăng ký kênh | `POST /youtube/v3/subscriptions` & `DELETE /youtube/v3/subscriptions?id=...` | OAuth `youtube.force-ssl` |
| **Tương tác** | Báo cáo nội dung vi phạm | `GET /youtube/v3/videoAbuseReportReasons` + `POST /youtube/v3/videos/reportAbuse` | OAuth `youtube.force-ssl` |
| **Thư viện** | Video đã thích (Liked Videos) | `GET /youtube/v3/videos?myRating=like` | OAuth `youtube.readonly` |
| **Thư viện** | Quản lý Playlist cá nhân & Lưu vào Playlist | `playlists.list(mine=true)`, `playlists.insert/update/delete`, `playlistItems.list/insert/delete` | OAuth `youtube.force-ssl` |
| **Trình phát** | Phát video YouTube tuân thủ chính sách | **Official YouTube IFrame Player API** nhúng cô lập trong khung video surface (tốc độ 0.25x–2x, tua 10s, phụ đề, toàn màn hình, PiP foreground, Mini Player) | Chính sách YouTube ToS |
| **Trình phát** | Phát luồng trực tiếp chuẩn Media3 chuyên nghiệp | **Android Media3 ExoPlayer** (`ExoPlayer`, `DefaultTrackSelector` 144p–2160p, ABR, multi-audio, phụ đề WebVTT/SRT, `MediaSessionService` phát nền, `DownloadManager` offline) | Nguồn DASH / HLS / MP4 hợp pháp |

---

## 3. Các Tính Năng Bị Giới Hạn Bởi API Công Khai & Giải Pháp Thay Thế Hợp Pháp

Tuân thủ nghiêm ngặt yêu cầu *"Không giả mạo ứng dụng YouTube chính thức, không scrape trái phép, giải thích rõ giới hạn và triển khai phương án thay thế hợp pháp"*:

| Tính năng | Giới hạn thực tế của YouTube Data API v3 & Chính sách Google | Giải pháp thay thế hợp pháp được triển khai trong dự án |
| :--- | :--- | :--- |
| **1. URL Stream Video trực tiếp (DASH/HLS) cho video YouTube** | YouTube Data API v3 **không cung cấp** URL luồng media thô. Việc giải mã chữ ký `cipher` hay giả mạo client InnerTube (`youtubei/v1/player`) vi phạm Điều khoản Dịch vụ YouTube (Mục III.E). | **Kiến trúc Dual-Engine Player**: (1) Video từ YouTube chạy qua **Official YouTube IFrame Player Engine** chính thức để đảm bảo hợp pháp 100% và không bị chặn IP/chữ ký; (2) Tích hợp đầy đủ **Media3 ExoPlayer Engine** cho các luồng video mở (Creative Commons / Open DASH & HLS 144p–2160p / URL trực tiếp của người dùng) để trải nghiệm trọn vẹn chọn track 144p–4K, multi-audio, phụ đề, phát nền và tải offline. |
| **2. Phát nền khi tắt màn hình & Tải xuống ngoại tuyến (Offline Downloads)** | Điều khoản YouTube API cấm tách âm thanh/phát nền đối với trình phát nhúng YouTube và cấm tải tệp video YouTube lưu ngoại tuyến ngoài ứng dụng YouTube chính thức. | **Phân quyền theo nguồn phát (Source-Aware Policy Guard)**: Với nguồn luồng trực tiếp hợp pháp trên **Media3 ExoPlayer**, ứng dụng kích hoạt đầy đủ `MediaSessionService` (phát nền, điều khiển trên màn hình khóa) và Media3 / OkHttp Offline Download quản lý trong mục *Đã tải xuống*. Với nguồn YouTube Embed, ứng dụng hiển thị rõ huy hiệu chính sách YouTube, hỗ trợ **Picture-in-Picture (PiP)** khi thu nhỏ và tạm dừng khi tắt màn hình đúng chuẩn ToS. |
| **3. Đếm số lượt Dislike công khai** | Từ tháng 12/2021, YouTube đã xóa trường `dislikeCount` khỏi phản hồi công khai của `videos.list` để chống tấn công bầy đàn. | Vẫn cho phép người dùng **bấm Dislike thực tế** thông qua endpoint chính thức `videos.rate(id, rating="dislike")` và đồng bộ trạng thái nút Dislike cá nhân qua `videos.getRating`, chỉ ẩn con số tổng Dislike công khai. |
| **4. Lịch sử xem (`HL`) & Xem sau hệ thống (`WL`)** | Từ năm 2016, YouTube Data API v3 ngừng cấp quyền đọc/ghi vào hai danh sách hệ thống mặc định `HL` (Watch History) và `WL` (Watch Later) đối với mọi ứng dụng OAuth bên thứ ba. | Xây dựng bảng **Room Database cục bộ gắn theo từng `accountId`**: tự động lưu tiến trình đang xem (`resumePositionMs` / *Tiếp tục xem*), *Lịch sử xem* và *Watch Later*; đồng thời hỗ trợ **đồng bộ hai chiều lên một Playlist riêng tư trên tài khoản YouTube của người dùng** (ví dụ: `"Watch Later (Mobile App)"`) qua `playlists.insert` & `playlistItems.insert` khi đã đăng nhập! |
| **5. Luồng Đề xuất Trang chủ Cá nhân hóa (`activities.list(home=true)`)** | Endpoint đề xuất trang chủ cá nhân hóa cũ của v3 đã bị Google gỡ bỏ; thuật toán ML trang chủ chỉ dành riêng cho sản phẩm 1P. | Xây dựng **`PersonalizedFeedUseCase` hợp pháp trên API v3**: kết hợp (a) video mới nhất từ các kênh người dùng đã đăng ký, (b) danh mục/chủ đề rút trích từ danh sách `myRating=like` và lịch sử xem cục bộ, cùng (c) `videos.list(chart=mostPopular)` theo vùng địa lý của thiết bị. |
| **6. Gợi ý từ khóa tìm kiếm (Search Autocomplete) & Video liên quan (`relatedToVideoId`)** | YouTube Data API v3 không có endpoint autocomplete chính thức, và tham số `relatedToVideoId` trong `search.list` đã bị ngừng hỗ trợ từ tháng 8/2023. | - **Gợi ý tìm kiếm**: Kết hợp lịch sử tìm kiếm trong Room + bộ từ khóa chủ đề/tiêu đề video đã cache cục bộ theo tiền tố thời gian thực (debounce 250ms).<br>- **Video liên quan**: Truy vấn chính thức qua `search.list` sử dụng chủ đề/từ khóa trích xuất từ `snippet.title`, `snippet.tags` và `snippet.categoryId` của video hiện tại kết hợp các video khác cùng kênh. |

---

## 4. Kiến Trúc Kỹ Thuật (MVVM + Clean Architecture)

```mermaid
flowchart TD
    subgraph UI["UI Layer (Jetpack Compose + Material 3)"]
        Nav["MainScaffold (Home | Shorts | Subscriptions | Library + MiniPlayer)"]
        Screens["Feature Screens & ViewModels (StateFlow + Channel Events)"]
        PlayerUI["Unified Player Sheet (Gestures, PiP, Fullscreen, Cutout Safe Areas)"]
    end

    subgraph Domain["Domain Layer (Pure Kotlin)"]
        Models["Domain Models (VideoItem, ChannelInfo, CommentThread, Playlist, Account)"]
        UseCases["Use Cases (PersonalizedFeed, Search, RateVideo, SyncWatchLater, TrackSelection)"]
        Repos["Repository Interfaces & Stream Policy Guards"]
    end

    subgraph Data["Data & Infrastructure Layer"]
        YT["YouTube Data API v3 (Retrofit + OkHttp Direct HTTPS + Retry Interceptor)"]
        Auth["Auth Manager (CredentialManager + GIS AuthorizationClient + Android Keystore AES-GCM)"]
        DB["Room Database (WatchHistory, WatchLater, SavedVideos, SearchHistory, OfflineMedia, FeedCache)"]
        Prefs["Jetpack DataStore (Theme, Dynamic Color, Language VI/EN, Playback Prefs, Active Account)"]
        NetMon["ConnectivityObserver (ConnectivityManager NetworkCallback Wi-Fi / 4G / 5G)"]
    end

    subgraph Player["Dual-Engine Video Player Layer"]
        Exo["Media3 ExoPlayer Engine (DASH/HLS/MP4, 144p-2160p TrackSelector, Subtitles, Audio Tracks, MediaSessionService)"]
        YTIFrame["Official YouTube IFrame Engine (Compliant Embed API Bridge, 0.25x-2x Speed, CC, Seek)"]
    end

    Nav --> Screens
    Nav --> PlayerUI
    Screens --> UseCases
    PlayerUI --> Exo
    PlayerUI --> YTIFrame
    UseCases --> Repos
    Repos --> YT
    Repos --> Auth
    Repos --> DB
    Repos --> Prefs
    Repos --> NetMon
```

### Cấu trúc Package phân tách rõ ràng

- `com.youtubemobile.app.ui`: Theme Material 3 (Light/Dark + Dynamic Color), Navigation kiểu dữ liệu an toàn, Components dùng chung (Skeleton Shimmer, VideoCard, MiniPlayerBar, NetworkBanner), và các màn hình `home`, `shorts`, `subscriptions`, `library`, `search`, `player`, `channel`, `auth`, `settings`.
- `com.youtubemobile.app.domain`: `model`, `repository`, `usecase` độc lập với framework giao diện.
- `com.youtubemobile.app.data`:
  - `remote`: `YouTubeApiService` (Retrofit), DTOs, `AuthHeaderInterceptor`, `SmartRetryInterceptor` (bounded exponential backoff với jitter — tuyệt đối không lặp vô hạn, phân loại rõ lỗi DNS / SSL / HTTP 401 / 403 Quota / 429 / 5xx), `NetworkConnectivityObserver`.
  - `local`: `AppDatabase` (Room), DAOs cho lịch sử xem, vị trí phát dở, lịch sử tìm kiếm, Watch Later, cache phản hồi ngoại tuyến, tài khoản đã đăng nhập; `AppPreferencesDataStore`.
  - `security`: `KeystoreCryptoManager` (`AndroidKeyStore` AES-256-GCM) mã hóa OAuth Access Token và API Key / Client ID do người dùng cấu hình.
  - `auth`: `GoogleAuthManager` tích hợp `CredentialManager` + GIS `AuthorizationClient` đa tài khoản.
- `com.youtubemobile.app.player`:
  - `Media3PlayerController` + `PlaybackService` (`MediaSessionService`) quản lý `ExoPlayer`, `DefaultTrackSelector` (144p → 2160p, Audio Track, Subtitle Track), bộ nhớ đệm media `SimpleCache`, và tải xuống hợp pháp.
  - `YouTubeIFramePlayerView` tích hợp trình phát YouTube IFrame API chính thức qua HTTPS trực tiếp `https://www.youtube.com` mà không dùng proxy hay máy chủ trung gian.
  - `PlayerGestureController` xử lý chạm đúp tua ±10 giây, vuốt dọc nửa trái chỉnh độ sáng màn hình, vuốt dọc nửa phải chỉnh âm lượng hệ thống, khóa màn hình chống chạm nhầm, xoay ngang tự động và Picture-in-Picture (`PictureInPictureParams`).

---

## 5. Kế Hoạch Triển Khai & Kiểm Chứng Từng Giai Đoạn

1. **Giai đoạn 1 — Khởi tạo Dự án, Hệ thống Build & Cấu hình Bảo mật/Mạng**:
   - Thiết lập Gradle Kotlin DSL (`minSdk = 29` Android 10, `targetSdk = 35`, Kotlin 2.0 + Compose Compiler, Hilt, Room, DataStore, Retrofit/OkHttp, Coil, Media3 ExoPlayer, Credential Manager & Play Services Auth).
   - Triển khai `KeystoreCryptoManager`, `NetworkConnectivityObserver`, `NetworkErrorClassifier` (DNS/SSL/HTTP/Quota), `SmartRetryInterceptor` (tối đa 3 lần retry với exponential backoff cho lỗi mạng tạm thời).
   - *Kiểm chứng*: Biên dịch thành công core infrastructure + chạy Unit Test cho phân loại lỗi mạng & logic retry không lặp vô hạn.

2. **Giai đoạn 2 — Cơ sở dữ liệu Room, DataStore, Google OAuth 2.0 & YouTube Data API v3**:
   - Xây dựng Room entities/DAOs (đa tài khoản, Watch History + vị trí đang xem, Watch Later, Search History, Offline Media, Feed Cache) và `YouTubeApiService` đầy đủ endpoints.
   - Triển khai `GoogleAuthManager` (Credential Manager + GIS `AuthorizationClient`, chuyển đổi nhiều tài khoản, đăng xuất) và `YouTubeRepositoryImpl` (kèm thư mục Open Streams DASH/HLS 4K Creative Commons hợp pháp để kiểm thử trực tiếp Media3 ngay cả khi người dùng chưa nhập YouTube API Key).
   - *Kiểm chứng*: Unit Test cho parser ISO-8601 duration, định dạng lượt xem/thời gian, mapping DTO → Domain và luồng Repository cache/fallback khi mất mạng.

3. **Giai đoạn 3 — Dual-Engine Video Player (Media3 ExoPlayer + Official YouTube IFrame)**:
   - Triển khai `Media3PlayerController` + `PlaybackService` (`MediaSessionService`), bộ chọn độ phân giải `144p..2160p` + `Auto`, tốc độ `0.25x..2.0x`, phụ đề & audio track, ghi nhớ vị trí xem, tự động phát video tiếp theo.
   - Triển khai giao diện trình phát hoàn chỉnh: cử chỉ vuốt độ sáng/âm lượng, tua ±10s, khóa màn hình, xoay ngang toàn màn hình hỗ trợ tai thỏ/đục lỗ (`WindowInsets`), Picture-in-Picture (`onUserLeaveHint` + `PictureInPictureParams`), và Mini Player trượt mượt khi duyệt các tab khác.

4. **Giai đoạn 4 — Các Phân Hệ Giao Diện Chính (Home, Shorts, Search, Subscriptions, Library, Interactions)**:
   - **Home**: Danh mục chủ đề, đề xuất cá nhân hóa / thịnh hành / luồng mở Media3 4K, cuộn vô hạn, Skeleton Shimmer, Pull-to-Refresh, banner trạng thái mạng tự động tải lại khi có mạng lại.
   - **Shorts**: `VerticalPager` toàn màn hình 9:16, tự động phát trang đang hiển thị, chạm tạm dừng, nút Like/Bình luận/Chia sẻ/Âm lượng, thông tin kênh.
   - **Search**: Tìm Video / Kênh / Shorts / Playlist, gợi ý từ khóa + lịch sử tìm kiếm (xóa từng mục/tất cả), bộ lọc Thời gian / Thời lượng / Sắp xếp, tìm kiếm giọng nói.
   - **Video Detail & Interactions**: Like/Dislike, Đăng ký kênh, Bình luận + Trả lời + Sắp xếp (Hàng đầu / Mới nhất), Chia sẻ, Lưu vào Playlist, Báo cáo nội dung, Chi tiết kênh & Video liên quan.
   - **Subscriptions & Library**: Kênh đã đăng ký + video mới, Tiếp tục xem, Lịch sử xem, Video đã thích, Watch Later (kèm đồng bộ Playlist riêng tư), Quản lý Playlist cá nhân, Tải xuống hợp pháp cho luồng mở, Chuyển đổi tài khoản & Cài đặt API/Giao diện/Ngôn ngữ (Tiếng Việt & Tiếng Anh).

5. **Giai đoạn 5 — Kiểm Thử Toàn Diện, Tối Ưu R8/Bộ Nhớ & Đóng Gói APK Debug + Release**:
   - Rà soát Pre-Delivery Checklist của `ui-ux-pro-max` (tương phản màu ≥ 4.5:1 cả Light/Dark, touch target ≥ 48dp, vector icons 100% không dùng emoji làm icon, `contentDescription`, hỗ trợ màn hình tai thỏ).
   - Chạy bộ Unit Tests (`./gradlew testDebugUnitTest`), kiểm tra Lint/Compile, build **APK Debug** (`assembleDebug`) và **APK Release đã ký** (`assembleRelease` với R8/ProGuard rules chuẩn cho Retrofit, Hilt, Media3, YouTube API).
   - Bàn giao mã nguồn đầy đủ kèm tài liệu hướng dẫn Build APK và cấu hình Google Cloud Console + OAuth 2.0 từng bước.
