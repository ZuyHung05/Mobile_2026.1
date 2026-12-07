package vn.tv3.instructir.benchmark

import vn.tv1.restoration.RestorationEngine

/**
 * Ba kịch bản benchmark bắt buộc của đồ án, mỗi kịch bản chạy và hiển thị kết quả độc lập.
 *
 * Engine TV1 hiện có `Backend { CPU, GPU, AUTO }` và `Result` có thêm thông tin phân vùng
 * (`partitionKnown`, `fullGpu`, `gpuPercentage`, …):
 * - [FULL_GPU]  → `Backend.GPU` (yêu cầu GPU delegate, không fallback CPU). Nhãn kết quả chỉ là
 *   "Full GPU" khi engine trả `partitionKnown = true && fullGpu = true`; với LiteRT 1.4.2 hiện
 *   tại engine trả `partitionKnown = false` nên nhãn là "GPU — phân vùng chưa xác định".
 * - [CPU_ONLY]  → `Backend.CPU`.
 * - [HYBRID]    → engine **chưa có** backend hybrid và **chưa có** API phân vùng op GPU/CPU
 *   (`partitionKnown` luôn false cho GPU), nên không thể chạy thật. Kịch bản này luôn ở trạng
 *   thái PENDING kèm ghi chú gửi TV1; màn hình không được bịa số cho Hybrid.
 */
enum class BenchmarkScenario(
    val label: String,
    /** Backend gửi xuống engine; null khi engine chưa hỗ trợ kịch bản này. */
    val requestedBackend: RestorationEngine.Backend?,
    val description: String,
    /** false nếu engine chưa có API tương ứng — không cho bấm chạy, không tạo số giả. */
    val runnable: Boolean,
) {
    FULL_GPU(
        label = "Full GPU",
        requestedBackend = RestorationEngine.Backend.GPU,
        description = "Yêu cầu engine chạy toàn bộ mô hình trên GPU (không fallback CPU). " +
            "Chỉ gắn nhãn khẳng định \"Full GPU\" khi engine xác nhận partitionKnown=true và " +
            "fullGpu=true; với LiteRT 1.4.2 hiện tại, kết quả đo được gắn nhãn \"GPU — phân " +
            "vùng chưa xác định\". Trên emulator GPU delegate thường không khả dụng → PENDING.",
        runnable = true,
    ),
    HYBRID(
        label = "Hybrid",
        requestedBackend = null,
        description = "Một phần mô hình chạy GPU, phần còn lại chạy CPU. Chưa chạy được vì " +
            "LiteRT không cung cấp phân vùng op GPU/CPU nên không thể ép hay xác minh cấu hình lai.",
        runnable = false,
    ),
    CPU_ONLY(
        label = "CPU-only",
        requestedBackend = RestorationEngine.Backend.CPU,
        description = "Mô hình chạy hoàn toàn trên CPU. Trên emulator kết quả được gắn " +
            "nhãn \"Emulator CPU\" để không nhầm với số đo máy thật.",
        runnable = true,
    );

    companion object {
        /** Thứ tự hiển thị cố định: Full GPU → Hybrid → CPU-only. */
        val displayOrder: List<BenchmarkScenario> = listOf(FULL_GPU, HYBRID, CPU_ONLY)
    }
}

/**
 * Ghi chú bắt buộc trên thẻ Hybrid: LiteRT 1.4.2 không cung cấp phân vùng op GPU/CPU,
 * cần TV1 tìm cơ chế native/log để xác định.
 */
const val HYBRID_PENDING_REASON =
    "LiteRT 1.4.2 không cung cấp phân vùng op GPU/CPU; cần TV1 tìm cơ chế native " +
        "để xác định phân vùng (xem docs/TV1_API_PROPOSAL.md)"

enum class ScenarioStatus {
    /** Chưa chạy lần nào trong phiên hiện tại. */
    IDLE,
    RUNNING,

    /** Đã đo thật thành công — [ScenarioUiState.result] có số liệu. */
    SUCCESS,

    /** Không thể có số liệu trung thực (Hybrid thiếu API, GPU fail trên emulator). */
    PENDING,

    /** Kịch bản có thể chạy nhưng lần chạy lỗi — không có số liệu. */
    ERROR,
}

/** Trạng thái độc lập của một kịch bản; mỗi kịch bản có thẻ kết quả riêng. */
data class ScenarioUiState(
    val scenario: BenchmarkScenario,
    val status: ScenarioStatus = ScenarioStatus.IDLE,
    /** Chỉ khác null khi [status] == SUCCESS; mọi số đều từ lần chạy thật. */
    val result: BenchmarkResultUi? = null,
    /** Lý do PENDING (chưa xác minh/thiếu API) — không thay bằng số liệu. */
    val pendingReason: String? = null,
    /** Lỗi hiển thị rõ ràng cho người dùng (nếu có). */
    val errorMessage: String? = null,
)

/** Trạng thái khởi tạo: Full GPU/CPU-only chưa chạy, Hybrid luôn PENDING kèm ghi chú TV1. */
internal fun initialScenarioStates(): Map<BenchmarkScenario, ScenarioUiState> =
    BenchmarkScenario.displayOrder.associateWith { scenario ->
        if (scenario == BenchmarkScenario.HYBRID) {
            ScenarioUiState(
                scenario = scenario,
                status = ScenarioStatus.PENDING,
                pendingReason = HYBRID_PENDING_REASON,
            )
        } else {
            ScenarioUiState(scenario = scenario)
        }
    }

internal fun Map<BenchmarkScenario, ScenarioUiState>.withScenario(
    state: ScenarioUiState,
): Map<BenchmarkScenario, ScenarioUiState> = this + (state.scenario to state)

/**
 * Xóa kết quả/lỗi của các kịch bản chạy được khi đổi cấu hình (task/ảnh), tránh hiển thị
 * số của cấu hình cũ. Hybrid giữ nguyên PENDING + ghi chú vì trạng thái đó không phụ thuộc
 * cấu hình đo.
 */
internal fun Map<BenchmarkScenario, ScenarioUiState>.resetRunnableScenarios():
    Map<BenchmarkScenario, ScenarioUiState> = mapValues { (scenario, state) ->
    if (scenario.runnable) ScenarioUiState(scenario = scenario) else state
}
