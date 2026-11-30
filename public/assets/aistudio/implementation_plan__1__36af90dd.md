# Kế Hoạch Tối Giản Cấu Trúc Gradle, ViewModel & Engine

Dọn sạch cấu hình Gradle/Version Catalog không dùng cho game offline, đồng thời chia nhỏ các tệp ViewModel và Engine quá dài bằng Kotlin extension và hàm top-level để dễ đọc, giảm recompose mà không thay đổi kiến trúc tổng thể hay chữ ký gọi công khai.

## User Review & Critical Decisions

> [!IMPORTANT] Người dùng đã bỏ qua câu hỏi làm rõ ở bước trước, nên kế hoạch dưới đây áp dụng toàn bộ phương án đề xuất mặc định (**Recommended**) phù hợp nhất với hiện trạng mã nguồn.

- **Tách tiếp lớp Engine lớn thay vì tệp mặt tiền đã gọn**: Lớp điều phối chính đã gọn ở mức ~500 dòng và đang ủy quyền sang bộ xử lý phép (~2.277 dòng) và bộ phân giải giao tranh (~2.133 dòng); do đó phần tách hàm top-level sẽ nhắm thẳng vào hai khối phình to nhất này.
- **Thu hẹp đầu vào cho 6 màn hình còn lại**: Màn hình trận đấu và bản đồ phiêu lưu đã nhận đúng nhánh dữ liệu con; kế hoạch sẽ cập nhật nốt 6 màn hình còn lại (Sảnh chính, Chi tiết tướng, Chọn hành trình, Cửa hàng, Rương trang bị, Sự kiện) để không phụ thuộc toàn bộ trạng thái tổng.
- **Dọn triệt để Version Catalog**: Gỡ bỏ plugin không dùng trong tệp cấu hình Gradle đồng thời xóa các khai báo thư viện/phiên bản/plugin dư thừa khỏi danh mục phiên bản dùng chung.

## 1. Overview & Core Concept

- **Mục tiêu**: Giảm mạnh độ dài các tệp Kotlin lõi (vốn vượt 1.500–2.200 dòng), giữ cấu hình build gọn sạch đúng bản chất game offline, và ngăn các màn hình ngoài trận đấu đọc nhầm toàn bộ trạng thái tổng.
- **Đối tượng hưởng lợi**: Việc bảo trì lá bài mới, chỉnh sửa logic tướng/phép hoặc cập nhật giao diện trở nên nhanh chóng, ít lỗi đụng chạm chéo và không phát sinh code đồng bộ giữa nhiều ViewModel.
- **Giá trị cốt lõi**: Giữ nguyên 100% hành vi gameplay, API công khai cho bộ kiểm thử hiện có và độ ổn định bản dựng.

## 2. User Experience & Visual Design

- **Trải nghiệm người dùng không đổi**: Giao diện tối kim loại Runeterra, bố cục bàn đấu, luồng kéo thả bài, chọn mục tiêu và chuyển màn hình giữ nguyên hoàn toàn về mặt thị giác và tương tác.
- **Tối ưu phản hồi & recompose**: Khi thu hẹp đầu vào của 6 màn hình phụ từ trạng thái tổng sang đúng phần dữ liệu cần thiết (ví dụ hồ sơ người chơi, bộ trang bị tướng, hoặc dữ liệu cửa hàng/rương/sự kiện), các cập nhật trong trận đấu hay thông báo banner sẽ không còn kích hoạt so sánh thừa ở các màn hình khác.
- **Bảo toàn hệ thống theme & nhận diện**: Không sửa bảng màu, typography, kích thước chạm tối thiểu hay `testTag` hiện hữu trên màn hình.

## 3. Key Product Decisions & Trade-Offs

- **Dọn cấu hình Build & Version Catalog cho game offline**
  - *Giải pháp chọn*: Gỡ bỏ plugin dịch vụ Google và plugin quản lý secrets ở cả cấu hình gốc lẫn module ứng dụng, xóa toàn bộ dòng dependency đang bị chú thích (comment-out), và xóa các mục thư viện/phiên bản/plugin không dùng trong Version Catalog (giữ nguyên cấu hình ký APK `signingConfigs`, `BuildConfig` cho `APPLICATION_ID`, Room, Compose BOM, Moshi, Coroutines và các thư viện test).
  - *Lý do*: Game chạy hoàn toàn offline, không gọi API mạng hay Firebase; giữ plugin và danh mục thừa làm rối cấu hình và kéo dài thời gian phân giải Gradle.
  - *Phương án bỏ qua*: Chỉ xóa comment mà giữ lại plugin hoặc giữ danh mục cũ sẽ vẫn để lại rác cấu hình.

- **Giữ 1 ViewModel duy nhất, tách bằng Kotlin Extension**
  - *Giải pháp chọn*: Giữ một `GameViewModel` làm nguồn chân lý duy nhất cho `StateFlow`, tách nhóm hàm Meta/Tướng/Di vật sang phần mở rộng Meta và nhóm hàm Trận đấu/Lập lịch AI sang phần mở rộng Combat trong cùng package. Mở quyền `internal` có kiểm soát cho các thuộc tính điều phối dùng chung bên trong package.
  - *Lý do*: Thắng trận cộng vàng/máu vào hành trình và kết thúc hành trình cộng mảnh vào meta diễn ra trực tiếp trên một trạng thái nhất quán mà không cần hàng trăm dòng đồng bộ giữa nhiều ViewModel.
  - *Phương án bỏ qua*: Tách thành 4 ViewModel độc lập gây phình code đồng bộ chéo và buộc sửa toàn bộ cách khởi tạo màn hình.

- **Truyền đúng Sub-state từ bộ định tuyến màn hình**
  - *Giải pháp chọn*: Cập nhật chữ ký của 6 màn hình còn lại (Sảnh chính, Chi tiết tướng, Chọn hành trình, Cửa hàng, Rương trang bị, Sự kiện) để nhận đúng lát cắt dữ liệu bất biến cần thiết thay vì toàn bộ `GameUiState`.
  - *Lý do*: Màn hình trận đấu và bản đồ đã áp dụng mẫu này; đồng bộ nốt 6 màn hình còn lại giúp Compose bỏ qua recompose tốt hơn với `@Immutable` và giảm phụ thuộc chéo.
  - *Phương án bỏ qua*: Xé `GameUiState` thành nhiều `StateFlow` rời rạc sẽ làm mất tính nguyên tử (atomic) khi chuyển màn hình kèm cập nhật dữ liệu hành trình.

- **Tách Engine lớn bằng hàm Top-Level cùng Package**
  - *Giải pháp chọn*: Chia các cụm hàm thuần túy khỏi bộ xử lý phép và bộ phân giải giao tranh thành các tệp hàm top-level chuyên biệt trong cùng package engine (nhóm điều kiện chơi bài & chọn mục tiêu, nhóm triệu hồi & trang bị/địa danh, nhóm sát thương & hiệu ứng trạng thái/vòng đời đơn vị), giữ các điểm gọi ủy quyền tương thích ngược để không ảnh hưởng bộ kiểm thử.
  - *Lý do*: Tránh tạo thêm các lớp bao bọc trung gian hoặc Dependency Injection phức tạp chỉ để chuyền `CombatState` qua lại.
  - *Phương án bỏ qua*: Dựng 4 class Resolver tách biệt tạo thêm boilerplate truyền phụ thuộc và phá vỡ cách gọi hiện tại.

## 4. Technical Architecture & Data Strategy

```
┌───────────────────────────────────────────────────────────────────────┐
│                      Bộ Định Tuyến Màn Hình Chính                     │
│  Thu thập duy nhất GameUiState -> Cắt đúng nhánh con truyền xuống     │
└──────┬──────────────────────────┬───────────────────────────┬─────────┘
       │ (Loadout + Profile)      │ (ActiveRun + Offer)       │ (CombatState)
       ▼                          ▼                           ▼
┌──────────────┐          ┌───────────────┐           ┌───────────────┐
│ Sảnh / Tướng │          │ Bản đồ / Shop │           │  Màn Trận Đấu │
└──────────────┘          │ Rương / Sự kiện│           └───────┬───────┘
                          └───────────────┘                   │
       ┌──────────────────────────────────────────────────────┘
       ▼
┌───────────────────────────────────────────────────────────────────────┐
│                         GameViewModel (Đơn nhất)                      │
│  ┌─────────────────────┐  ┌───────────────────┐  ┌─────────────────┐  │
│  │ Lõi Run & Lưu trữ   │  │ Extension Meta    │  │ Extension Combat│  │
│  │ (Map/Draft/Rewards) │  │ (Tướng/Sao/Di vật)│  │ (Đánh/Chặn/AI)  │  │
│  └─────────────────────┘  └───────────────────┘  └────────┬────────┘  │
└───────────────────────────────────────────────────────────┼───────────┘
                                                            ▼
┌───────────────────────────────────────────────────────────────────────┐
│                      Lớp Engine (com.example.engine)                  │
│  ┌───────────────────────────────┐  ┌──────────────────────────────┐  │
│  │ Mặt tiền điều phối trận đấu   │  │ Các tệp hàm Top-Level        │  │
│  │ (Ủy quyền giữ nguyên chữ ký)  │◄─┼─► Chọn mục tiêu & Điều kiện  │  │
│  └───────────────────────────────┘  │ • Triệu hồi & Trang bị       │  │
│                                     │ • Sát thương & Trạng thái    │  │
│                                     └──────────────────────────────┘  │
└───────────────────────────────────────────────────────────────────────┘
```

- **Chiến lược dữ liệu & Trạng thái**: Toàn bộ mô hình dữ liệu giữ nguyên `@Immutable` và lưu trữ cục bộ bằng Room + Moshi như hiện tại. Việc tách hàm sang extension và top-level chỉ tái tổ chức mã nguồn theo chiều ngang trong cùng package, không thay đổi lược đồ cơ sở dữ liệu hay định dạng JSON lưu hành trình.
- **Ánh xạ tương tác người dùng**: Mọi thao tác từ nút bấm nâng sao tướng, trang bị di vật, chọn nhánh bản đồ, mua bài trong cửa hàng đến kéo thả bài trong trận vẫn đi qua tham chiếu hàm của `GameViewModel` duy nhất và cập nhật trạng thái nguyên tử qua `_uiState.update`, sau đó kích hoạt AI đối thủ theo lịch coroutine hiện có.
- **Kiểm chứng an toàn**: Sau khi thực thi đầy đủ các phần trên, toàn bộ dự án sẽ được biên dịch kiểm tra với `compile_applet` và chạy toàn bộ các bộ kiểm thử JVM bằng `gradle` để bảo đảm không có hồi quy.
