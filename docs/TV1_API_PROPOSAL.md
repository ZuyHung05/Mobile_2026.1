# Đề xuất API cho TV1 — thông tin phân vùng GPU/CPU của restoration engine

> **ĐỀ XUẤT — TV3 gửi TV1 ngày 2026-12-07; phần engine-side đã được triển khai ngày 2026-12-08.**
>
> **Người lập:** TV3 (nhóm ứng dụng Android; bản triển khai trên branch `feature/integrate-yolo-app`)
> **Đối tượng:** TV1 (nhóm restoration engine, `android/restoration-engine/`)
> **Trạng thái:** Lúc lập, TV3 không sửa engine và để TV1 quyết định API cuối cùng. Sau đó **chủ dự án
> đã chỉ đạo TV3 thực hiện luôn phần engine-side** theo đúng Phương án B dưới đây — commit `c45aca1`
> (branch `feature/integrate-yolo-app`); app đã nối API ở commit `aebef50`. TV1 vẫn nên review/xác nhận
> API này.
> **Mục đích:** đủ thông tin để app phân biệt và dán nhãn đúng 3 kịch bản benchmark
> **Full GPU / Hybrid / CPU-only** theo yêu cầu mới của thầy.

---

## 1. Bối cảnh và vấn đề

Yêu cầu mới của thầy: benchmark **3 kịch bản độc lập** — **Full GPU**, **Hybrid** (một phần chạy GPU,
phần còn lại chạy CPU), **CPU-only** — mỗi kịch bản warm-up 5 lần + đo 50 lần, hiển thị trung bình
ngay trên app.

API hiện tại (`android/restoration-engine/src/main/java/vn/tv1/restoration/RestorationEngine.java`):

```java
public enum Backend { CPU, GPU, AUTO }

public static final class Result {
    public final Bitmap bitmap;
    /** GPU means a delegate was requested successfully. Graph partitioning needs device logs. */
    public final Backend backend;
    public final String fallbackReason;
}
```

Vấn đề:

1. `Backend.GPU` chỉ có nghĩa **"đã yêu cầu và khởi tạo được GPU delegate"**, không cho biết delegate
   có nhận **toàn bộ** graph hay không. Chính comment trong engine cũng ghi rõ: *"Graph partitioning
   needs device logs"*. Vì vậy app không thể biết lần chạy `Backend.GPU` là **Full GPU** hay **Hybrid**
   (một phần op rơi về CPU).
2. `Backend.AUTO` chỉ báo fallback khi **init/inference lỗi hoàn toàn**. Trường hợp delegate init được
   nhưng chỉ nhận một phần graph (chạy lai) vẫn trả `backend = GPU`, nên không dùng được để dán nhãn Hybrid.
3. `fallbackReason` chỉ có khi fallback, không mô tả tỉ lệ phân vùng.

Hệ quả phía app (hành vi trước khi có API phân vùng):

- **CPU-only**: đo thật, số thật.
- **Full GPU**: nếu `Backend.GPU` khởi tạo thành công (máy thật) → app vẫn chạy thật 5 warm-up + 50 đo và
  hiển thị số đo, kèm cảnh báo rõ "chưa xác minh toàn bộ op chạy trên GPU", và **không dán nhãn khẳng định
  Full GPU** cho số đó; nếu init fail (emulator) → PENDING kèm lý do, không chạy, không số.
- **Hybrid**: luôn PENDING kèm lý do vì chưa xác minh được phân vùng.

Điều này đúng quy tắc "AUTO fallback không tính là GPU; chưa xác minh thì ghi PENDING" trong
`docs/TV3_PLAN.md` mục 5 — không điền số giả, không gán nhãn sai.

---

## 2. Đề xuất cụ thể (ưu tiên ít phá vỡ API nhất)

### 2.1. Phương án B — bổ sung thông tin phân vùng vào `Result` (khuyến nghị tối thiểu — **đã triển khai**)

Giữ nguyên `Backend {CPU, GPU, AUTO}` và constructor hiện tại, chỉ **thêm field** vào `Result`:

```java
public static final class Result {
    public final Bitmap bitmap;
    public final Backend backend;          // giữ nguyên nghĩa hiện tại (delegate đã được yêu cầu)
    public final String fallbackReason;    // giữ nguyên

    // Thông tin phân vùng graph — đã triển khai
    public final boolean partitionKnown;   // false nếu engine không lấy được thông tin
    public final boolean fullGpu;          // true = 100% op/node chạy GPU delegate
    public final int gpuOpCount;           // số op/node do GPU delegate nhận; -1 nếu không biết
    public final int totalOpCount;         // tổng số op/node của graph; -1 nếu không biết
    public final float gpuPercentage;      // 0..100 = gpuOpCount/totalOpCount; -1 nếu không biết
}
```

> **Đã triển khai (commit `c45aca1`):** giữ nguyên tên/kiểu của cả 5 field như trên, sentinel `-1`
> (`-1f` cho `gpuPercentage`); chi tiết hành vi chốt ở mục 6.

Ghi chú:

- **Mức tối thiểu đủ dùng:** `partitionKnown` + `fullGpu`. App chỉ cần hai cờ này để tách
  Full GPU (`fullGpu = true`) và Hybrid (`partitionKnown = true, fullGpu = false`).
- **Mức tốt hơn cho báo cáo:** thêm `gpuPercentage` (hoặc cặp `gpuOpCount`/`totalOpCount`) để hiển thị
  "GPU delegate nhận X/Y op (Z%)" trong bảng benchmark. Đề nghị **chốt rõ đơn vị**: đếm **node/op của
  graph TFLite** do delegate báo lúc `Prepare`, không phải thời gian chạy hay số partition.
- `partitionKnown = false` khi không lấy được số liệu; khi đó app không gán nhãn Full GPU/Hybrid.
- Đã triển khai giữ cả `gpuOpCount`/`totalOpCount` lẫn `gpuPercentage` (xem mục 6).
- Field mới chỉ đọc; constructor `Result` hiện là package-private nên việc thêm field không phá vỡ
  caller bên ngoài.

### 2.2. Phương án A — thêm `Backend.HYBRID` (tuỳ chọn, bổ sung cho 2.1 — **không được chọn**)

> Kết quả chốt ở Q4: **không thêm** `Backend.HYBRID` vì không ép được partial delegation từ Java;
> chỉ dùng thông tin phân vùng trong `Result` (Phương án B). Phần dưới giữ lại làm bối cảnh.

```java
public enum Backend { CPU, GPU, HYBRID, AUTO }
```

Ngữ nghĩa đề xuất:

- `HYBRID`: yêu cầu **chủ động chạy lai** — dùng GPU delegate nhưng **chấp nhận** việc một phần graph
  chạy CPU; không coi việc delegate chỉ nhận một phần là lỗi.
- Nếu thêm `HYBRID`, `Result.backend` phản ánh **thực tế**: `GPU` nếu full, `HYBRID` nếu một phần,
  `CPU` nếu fallback. (Nếu chỉ làm 2.1 thì `backend` giữ nghĩa cũ; `fullGpu`/`gpuPercentage` mới là
  nguồn sự thật về phân vùng.)
- Nếu TV1 không thể **ép** chia phần (chỉ có thể dùng phân vùng tự động của delegate), `HYBRID` vẫn có
  nghĩa "yêu cầu GPU, chấp nhận partial, báo cáo thực tế"; trường hợp model/thiết bị hỗ trợ 100% thì
  lần chạy đó vẫn là Full GPU và `Result.backend = GPU`.

Lưu ý kỹ thuật (TV1 tự quyết): theo khảo sát API **LiteRT 1.4.2** đang dùng, `GpuDelegate.Options`
(Java) có `setPrecisionLossAllowed`, `setQuantizedModelsAllowed`, `setInferencePreference`,
`setSerializationParams`, `setForceBackend` nhưng **không thấy** tuỳ chọn giới hạn số partition
(`setMaxDelegatedPartitions`). Vì vậy việc ép Hybrid có thể cần cơ chế native/log của
`TfLiteGpuDelegate`, hoặc chỉ dừng ở mức "dùng GPU + báo cáo phân vùng thực tế". TV1 chọn cách phù hợp;
TV3 không yêu cầu phải ép được Hybrid nếu delegate không hỗ trợ — khi đó app dùng thông tin phân vùng
từ 2.1 để dán nhãn.

### 2.3. Cách lấy thông tin phân vùng

Khi triển khai (commit `c45aca1`), phần engine-side xác nhận **LiteRT 1.4.2 Java không có cơ chế lấy
thông tin phân vùng**: `GpuDelegateFactory.Options` không có tuỳ chọn giới hạn partition, Java API
không expose bộ đếm delegate/partition, và app Android không đọc được log partition của native GPU
delegate. Từ commit `f77045f`, engine bổ sung **JNI probe** (telemetry `GpuDelegate::DelegatePrepare`
+ error reporter, T = 1387 op đọc từ flatbuffer) chạy trước khi tạo delegate; vì vậy trên máy thật
GPU khởi tạo thành công, kết quả có thể trả `partitionKnown = true` kèm G/T thật đã được probe xác
minh. Trên emulator hoặc khi probe fail, engine vẫn trả `partitionKnown = false` (UNKNOWN); app hiển
thị "chưa xác định phân vùng" thay vì đoán. **Không** suy ra Full GPU chỉ từ việc `CompatibilityList`
báo thiết bị hỗ trợ — hỗ trợ delegate không đồng nghĩa delegate nhận 100% graph.

---

## 3. TV3 dùng API như thế nào

| Kịch bản | Cách app gọi / điều kiện dán nhãn | Đo trên emulator |
|---|---|---|
| **CPU-only** | `Backend.CPU`; `Result.backend = CPU` | Có — số thật, nhãn "Emulator CPU" |
| **Full GPU** | `Backend.GPU` và `partitionKnown = true, fullGpu = true` (từ `f77045f` có thể xảy ra trên máy thật nhờ JNI probe; emulator/probe fail vẫn false) | Không — PENDING trên emulator; máy thật đo thật và gán nhãn theo `G==T` |
| **Hybrid** | `Backend.GPU` với `partitionKnown = true, fullGpu = false` (không có `Backend.HYBRID` — không ép được chạy lai) | Không — PENDING (không ép được); số Hybrid thật chỉ xuất hiện nếu lần chạy GPU thực tế phân vùng một phần |
| **AUTO fallback** | `Result.backend = CPU`, `fallbackReason != null` | Không tính là GPU; app ghi rõ fallback |

- Mỗi kịch bản benchmark chạy độc lập: tạo engine một lần → warm-up 5 → đo 50 → hiển thị trung bình.
- **API đã có (mục 6)**: app chỉ gán nhãn **Full GPU** khi engine xác nhận `fullGpu = true`; chỉ gán
  nhãn **Hybrid** khi `partitionKnown = true` và `fullGpu = false`. Từ commit `f77045f`, JNI probe
  (telemetry + error reporter, T=1387) có thể trả `partitionKnown = true` kèm G/T thật trên máy thật;
  emulator hoặc probe fail vẫn `partitionKnown = false` → nhãn "phân vùng chưa xác định", không điền
  số giả.
- **Hành vi hiện tại**: Full GPU nếu `Backend.GPU` khởi tạo thành công thì app đo thật 5+50; nếu probe
  báo `fullGpu = true` thì dán nhãn khẳng định "Full GPU", ngược lại hiển thị số thật kèm cảnh báo
  "phân vùng chưa xác định"; nếu init fail → PENDING kèm lý do, không chạy, không số. Hybrid **luôn**
  PENDING ở thẻ riêng (không ép được chạy lai — engine không có `Backend.HYBRID`); số Hybrid thật chỉ
  ghi nhận từ lần chạy GPU có phân vùng một phần (hiển thị kèm chú thích trên thẻ Full GPU).
- Trên emulator, GPU delegate không khởi tạo được nên Full GPU hiển thị PENDING kèm lý do, không chạy
  50 lượt và không hiển thị số.

---

## 4. Câu hỏi cần TV1 trả lời

> Câu trả lời thực tế đã triển khai (commit `c45aca1`) được tổng hợp ở mục 6; TV1 vẫn nên review.

### Q1. Hình dạng API và tên field

1. TV1 chọn phương án nào: chỉ bổ sung `Result` (2.1), chỉ thêm `Backend.HYBRID` (2.2), hay cả hai?
2. Tên/kiểu field có giữ như đề xuất (`partitionKnown`, `fullGpu`, `gpuOpCount`, `totalOpCount`,
   `gpuPercentage`) hay TV1 muốn tên khác (ví dụ `gpuNodeCount`/`nodeCount`)?
3. Dùng `-1` làm sentinel "không biết" hay TV1 muốn kiểu nullable/`Optional`? (App là Kotlin nhưng
   engine là Java; TV3 sẽ xử lý ở biên.)
4. `gpuPercentage` tính theo **số node** hay theo partition? Đề nghị chốt định nghĩa cố định để báo cáo.

### Q2. Thời điểm có thông tin phân vùng

1. Có thể expose thông tin này **ngay sau khi khởi tạo engine** (trước warm-up) không, hay chỉ có sau
   lần inference đầu tiên?
2. Nếu chỉ có sau lần chạy đầu (warm-up), thông tin có **ổn định** cho 50 lượt đo sau đó không? Có thể
   thay đổi giữa các task (embedding khác nhau) hoặc sau fallback/retry không?
3. Có thể thêm method kiểu `PartitionInfo getPartitionInfo()` / `boolean isFullGpu()` trên engine sau
   init không? Nếu có, app đọc một lần trước khi đo sẽ tiện hơn đọc từ mỗi `Result`.

### Q3. Cách báo cáo lỗi init GPU

1. TV1 muốn giữ nguyên mô hình hiện tại (`Backend.GPU` ném `IllegalStateException("GPU initialization
   failed", cause)`; `AUTO` fallback kèm `fallbackReason`) hay đổi sang kiểu lỗi khác?
2. App cần phân biệt tối thiểu hai trường hợp: **(a) thiết bị không hỗ trợ GPU delegate** (emulator) và
   **(b) delegate hỗ trợ nhưng init/lỗi khác**. TV1 có thể đảm bảo message/cause ổn định, hoặc thêm
   exception type/cờ riêng, hoặc một hàm static kiểu `isGpuDelegateSupported(Context)` không?
3. Với `AUTO` fallback CPU: trong `Result` nên để `gpuPercentage = 0`, `fullGpu = false`,
   `partitionKnown = true` hay `partitionKnown = false`? Đề nghị thống nhất để app hiển thị đúng.

### Q4. Ngữ nghĩa `HYBRID`

1. TV1 có thể **chủ động** tạo cấu hình lai không (giới hạn partition, chia graph...), hay chỉ dựa vào
   phân vùng tự động của GPU delegate?
2. Nếu không ép được, có đồng ý `HYBRID` = "yêu cầu GPU, chấp nhận partial, báo cáo thực tế" và
   `Result.backend` trả `GPU`/`HYBRID` theo phân vùng thực tế không?
3. Nếu TV1 thấy thêm `HYBRID` là không cần thiết (chỉ cần `Result` phân vùng), TV3 chấp nhận phương án
   chỉ bổ sung field.

### Q5. Phạm vi và độ chính xác

1. Thông tin phân vùng có đúng cho **mọi task** (5 degradation) và mọi kích thước ảnh (model luôn chạy
   patch 256×256) không?
2. Nếu số op GPU delegate nhận khác nhau giữa các lần chạy, TV1 đề nghị app lấy lần đầu, lấy trung bình,
   hay báo "không ổn định"?
3. Có giới hạn/caveat nào cần ghi trong báo cáo (ví dụ log chỉ là ước lượng, một số op CPU do shape động,
   delegate serialization...)?

### Q6. Tiến độ

1. TV1 có thể bổ sung **mức tối thiểu** (`partitionKnown` + `fullGpu`) trong thời gian nào? TV3 cần
   trước khi chốt số liệu benchmark máy thật (nhóm C).
2. Phần `gpuPercentage`/op count có thể làm sau, miễn không phá API mức tối thiểu không?

---

## 5. Ghi chú thêm cho TV1

- Theo chỉ đạo của chủ dự án, TV3 đã thực hiện phần engine-side trong `android/restoration-engine/`
  (commit `c45aca1`), đồng thời cập nhật wrapper `RestorationRunner` và màn hình Benchmark/Restoration
  trong `android/app/` (commit `aebef50`). TV1 vẫn nên review/xác nhận.
- API hiện tại đã đủ cho CPU-only và cho việc báo lỗi GPU trên emulator; thay đổi chỉ **thêm** thông
  tin vào `Result`, không đổi hành vi cũ. Full GPU/Hybrid vẫn để "chưa xác định"/PENDING khi engine
  không xác nhận được phân vùng.
- Tham chiếu quy tắc: `docs/TV3_PLAN.md` mục 4 (chỉ gọi API engine — lần này có ngoại lệ theo chỉ đạo
  trực tiếp của chủ dự án) và mục 5 (không hardcode số, AUTO fallback không tính GPU, chưa xác minh
  thì PENDING).

---

## 6. Trạng thái chốt

Các câu trả lời dưới đây là hành vi **đã triển khai** trong commit `c45aca1` (engine-side do TV3 thực
hiện theo chỉ đạo chủ dự án); TV1 vẫn nên review/xác nhận.

| Hạng mục | Đề xuất của TV3 | Kết quả đã triển khai | Trạng thái |
|---|---|---|---|
| Q1 — Hình dạng API / tên field | `Result` thêm `partitionKnown`, `fullGpu`, (`gpuPercentage`) | Chỉ Phương án B (thêm field vào `Result`); giữ nguyên tên field đề xuất `partitionKnown`, `fullGpu`, `gpuOpCount`, `totalOpCount`, `gpuPercentage`; sentinel `-1` (`-1f` cho `gpuPercentage`) | CHỐT |
| Q2 — Thời điểm có thông tin | sau init hoặc từ lần warm-up đầu, ổn định cho 50 lượt | Có, ngay sau init engine: từ commit `f77045f`, probe JNI (telemetry + error reporter + T = 1387 từ flatbuffer) chạy trước delegate và được cache theo cặp model/options. Trên máy thật GPU thành công có thể trả `partitionKnown = true` kèm G/T thật (ổn định cho 50 lượt nhờ cache); emulator/probe fail trả `partitionKnown = false` (UNKNOWN) | CHỐT (cập nhật `f77045f`) |
| Q3 — Báo lỗi init GPU | giữ exception + phân biệt unsupported/khác | Giữ mô hình lỗi hiện tại: `Backend.GPU` ném `IllegalStateException("GPU initialization failed", cause)`; `AUTO` fallback kèm `fallbackReason` (không thêm exception type/hàm static; app dùng message/cause). Q3.3: AUTO fallback về CPU (và CPU thường) trả `partitionKnown = true, fullGpu = false, gpuOpCount = 0, gpuPercentage = 0` (`totalOpCount = -1`) | CHỐT |
| Q4 — Ngữ nghĩa `HYBRID` | tuỳ khả năng delegate; có thể bỏ nếu chỉ cần `Result` | Không thêm `Backend.HYBRID`: không ép được partial delegation từ Java (`GpuDelegateFactory.Options` không có tuỳ chọn max-partitions); chấp nhận theo proposal, chỉ dùng thông tin phân vùng trong `Result` | CHỐT |
| Q5 — Phạm vi/độ chính xác | đúng cho 5 task, định nghĩa theo node | GPU: không có số liệu op (xem Q2) nên luôn "chưa xác định" cho mọi task/ảnh; CPU: toàn bộ graph chạy CPU nên `gpuOpCount = 0` cho mọi task | ĐÓNG (giới hạn bởi Q2) |
| Q6 — Tiến độ | tối thiểu `partitionKnown` + `fullGpu` trước nhóm C | Đã làm đủ cả 5 field trong `c45aca1`; app đã nối API ở `aebef50` | HOÀN TẤT |
