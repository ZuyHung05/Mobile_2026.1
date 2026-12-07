package vn.tv3.instructir.benchmark

import vn.tv1.restoration.RestorationEngine

/**
 * Ba kịch bản benchmark bắt buộc của đồ án, mỗi kịch bản chạy và hiển thị kết quả độc lập.
 *
 * Engine TV1 có `Backend { CPU, GPU, AUTO }`, `Result` mang thông tin phân vùng
 * (`partitionKnown`, `fullGpu`, `gpuPercentage`, …) và probe native (JNI) đo phân vùng graph thật:
 * - [FULL_GPU]  → `Backend.GPU` (yêu cầu GPU delegate, không fallback CPU). Khi probe xác minh
 *   được phân vùng, nhãn là "Full GPU" nếu `gpuOpCount == totalOpCount` (G == T = 1387) và
 *   "Hybrid" nếu 0 < G < T. Nếu probe không đo được (emulator, thiếu native lib…) engine trả
 *   `partitionKnown = false` và nhãn là "GPU — phân vùng chưa xác định".
 * - [CPU_ONLY]  → `Backend.CPU`.
 * - [HYBRID]    → engine **không có** backend Hybrid và **không ép được** phân vùng: GPU delegate
 *   tự quyết định (max_delegated_partitions=1). Kịch bản này luôn ở trạng thái PENDING và không
 *   gọi executor; số Hybrid thật chỉ được ghi nhận ở thẻ Full GPU nếu lần chạy GPU thực tế có
 *   0 < G < T. Màn hình không được bịa số cho Hybrid.
 */
enum class BenchmarkScenario(
    val label: String,
    /** Backend gửi xuống engine; null khi engine không có backend tương ứng (Hybrid). */
    val requestedBackend: RestorationEngine.Backend?,
    val description: String,
    /** false nếu engine chưa có API tương ứng — không cho bấm chạy, không tạo số giả. */
    val runnable: Boolean,
) {
    FULL_GPU(
        label = "Full GPU",
        requestedBackend = RestorationEngine.Backend.GPU,
        description = "Yêu cầu engine chạy toàn bộ mô hình trên GPU (không fallback CPU). " +
            "Probe native của engine đo phân vùng graph: nhãn \"Full GPU\" khi xác minh đủ " +
            "1387/1387 op chạy GPU, \"Hybrid\" khi chỉ một phần op chạy GPU; nếu probe không " +
            "đo được (VD emulator) thì nhãn \"GPU — phân vùng chưa xác định\". Trên emulator " +
            "GPU delegate thường không khả dụng → PENDING.",
        runnable = true,
    ),
    HYBRID(
        label = "Hybrid",
        requestedBackend = null,
        description = "Một phần mô hình chạy GPU, phần còn lại chạy CPU. Không thể yêu cầu " +
            "engine chạy lai: không có backend Hybrid và GPU delegate tự quyết phân vùng " +
            "(max_delegated_partitions=1). Số Hybrid thật chỉ xuất hiện khi lần chạy GPU " +
            "thực tế phân vùng một phần — xem thẻ Full GPU.",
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
 * Ghi chú bắt buộc trên thẻ Hybrid: không ép được chạy lai (engine không có backend Hybrid,
 * delegate tự quyết phân vùng); số Hybrid thật chỉ có khi lần chạy GPU thực tế phân vùng một
 * phần và được ghi nhận ở thẻ Full GPU.
 */
const val HYBRID_PENDING_REASON =
    "Không ép được chạy lai: engine không có backend Hybrid và GPU delegate tự quyết phân " +
        "vùng (max_delegated_partitions=1). Hybrid chỉ ghi nhận nếu lần chạy GPU thực tế phân " +
        "vùng một phần — xem kết quả thẻ Full GPU."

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

/** Trạng thái khởi tạo: Full GPU/CPU-only chưa chạy, Hybrid luôn PENDING kèm lý do không ép được chạy lai. */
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
