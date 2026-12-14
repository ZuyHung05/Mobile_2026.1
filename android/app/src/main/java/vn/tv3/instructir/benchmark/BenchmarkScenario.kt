package vn.tv3.instructir.benchmark

import vn.tv1.restoration.RestorationEngine

/**
 * Ba kịch bản benchmark của đồ án và chế độ AUTO, mỗi cấu hình có kết quả độc lập.
 *
 * Engine TV1 có `Backend { CPU, GPU, AUTO }`, `Result` mang thông tin phân vùng
 * (`partitionKnown`, `fullGpu`, `gpuPercentage`, …) và probe native (JNI) đo phân vùng graph thật:
 * - [FULL_GPU]  → `Backend.GPU` (yêu cầu GPU delegate, không fallback CPU). Khi probe xác minh
 *   được phân vùng, nhãn là "Full GPU" nếu `gpuOpCount == totalOpCount` (G == T) và
 *   "Hybrid" nếu 0 < G < T. Nếu probe không đo được (emulator, thiếu native lib…) engine trả
 *   `partitionKnown = false` và nhãn là "GPU — phân vùng chưa xác định".
 * - [CPU_ONLY]  → `Backend.CPU`.
 * - [HYBRID]    → cũng chạy `Backend.GPU`: engine **không có** backend Hybrid và **không ép được**
 *   phân vùng (GPU delegate tự quyết định, max_delegated_partitions=1), nên kịch bản này chạy
 *   đúng cấu hình GPU rồi tự phân loại kết quả từ số probe thật: 0 < G < T → số Hybrid thật;
 *   G == T → không có hybrid thật (tương đương Full GPU); probe fail → chưa kết luận được.
 *   Màn hình không được bịa số cho Hybrid.
 */
enum class BenchmarkScenario(
    val label: String,
    /** Backend gửi xuống engine; mọi kịch bản đều yêu cầu một backend cụ thể. */
    val requestedBackend: RestorationEngine.Backend,
    val description: String,
    /** false nếu engine chưa có API tương ứng — không cho bấm chạy, không tạo số giả. */
    val runnable: Boolean,
) {
    FULL_GPU(
        label = "Full GPU",
        requestedBackend = RestorationEngine.Backend.GPU,
        description = "Yêu cầu engine chạy toàn bộ mô hình trên GPU (không fallback CPU). " +
            "Probe native của engine đo phân vùng graph: nhãn \"Full GPU\" khi xác minh đủ " +
            "toàn bộ op chạy GPU, \"Hybrid\" khi chỉ một phần op chạy GPU; nếu probe không " +
            "đo được (VD emulator) thì nhãn \"GPU — phân vùng chưa xác định\". Trên emulator " +
            "GPU delegate thường không khả dụng → PENDING.",
        runnable = true,
    ),
    HYBRID(
        label = "Hybrid",
        requestedBackend = RestorationEngine.Backend.GPU,
        description = "Chạy cùng cấu hình GPU như Full GPU (engine không có backend Hybrid và " +
            "không ép được phân vùng: GPU delegate tự quyết định, max_delegated_partitions=1). " +
            "Sau khi đo, kết quả được phân loại từ số probe thật: 0 < G < T → số Hybrid thật; " +
            "G == T → không có hybrid thật, tương đương Full GPU; probe không đo được → chưa " +
            "kết luận được Hybrid hay Full GPU. Trên emulator GPU delegate thường không khả " +
            "dụng → PENDING (GPU init fail).",
        runnable = true,
    ),
    CPU_ONLY(
        label = "CPU-only",
        requestedBackend = RestorationEngine.Backend.CPU,
        description = "Mô hình chạy hoàn toàn trên CPU. Trên emulator kết quả được gắn " +
            "nhãn \"Emulator CPU\" để không nhầm với số đo máy thật.",
        runnable = true,
    ),
    AUTO(
        label = "AUTO",
        requestedBackend = RestorationEngine.Backend.AUTO,
        description = "Thử GPU trước. Nếu GPU gặp lỗi, app chuyển sang CPU và hiển thị lý do.",
        runnable = true,
    );

    companion object {
        val displayOrder: List<BenchmarkScenario> = entries
    }
}

enum class ScenarioStatus {
    /** Chưa chạy lần nào trong phiên hiện tại. */
    IDLE,
    RUNNING,

    /** Đã đo thật thành công — [ScenarioUiState.result] có số liệu. */
    SUCCESS,

    /** Không thể có số liệu trung thực (GPU init fail trên emulator). */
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
) {
    /**
     * Dòng kết luận trung thực riêng của thẻ Hybrid, chỉ có khi Hybrid đã đo thành công.
     * Kịch bản khác không dùng vì kết quả của chúng đã có nhãn phân vùng tương ứng.
     */
    val hybridResultNotice: String?
        get() = if (scenario == BenchmarkScenario.HYBRID && status == ScenarioStatus.SUCCESS) {
            result?.let(::hybridResultNotice)
        } else {
            null
        }
}

/**
 * Phân loại kết quả của lần chạy GPU theo kịch bản Hybrid — chỉ dựa trên số probe thật:
 * - CPU fallback: không phải Hybrid.
 * - Probe không đo được: UNKNOWN, không kết luận Hybrid hay Full GPU.
 * - G == T: đo thật nhưng không có hybrid thật, tương đương Full GPU.
 * - 0 < G < T: đây là số Hybrid thật.
 */
internal fun hybridResultNotice(result: BenchmarkResultUi): String = when {
    result.actualBackend == RestorationEngine.Backend.CPU ->
        "Backend thực tế là CPU — kết quả này không phải Hybrid."
    !result.partitionKnown ->
        "Phân vùng chưa xác định — không kết luận được Hybrid hay Full GPU."
    result.fullGpu -> {
        val counts = if (result.totalOpCount > 0) "G=T=${result.totalOpCount}" else "G=T"
        "GPU delegate nhận toàn bộ graph ($counts) — không có hybrid thật; " +
            "kết quả này tương đương Full GPU."
    }
    result.totalOpCount > 0 ->
        "Đây là số Hybrid thật (${result.gpuOpCount}/${result.totalOpCount} op trên GPU)."
    else ->
        "Đây là số Hybrid thật (probe xác nhận 0 < G < T)."
}

/** Trạng thái khởi tạo: các kịch bản đều chưa chạy, không có số liệu giả. */
internal fun initialScenarioStates(): Map<BenchmarkScenario, ScenarioUiState> =
    BenchmarkScenario.displayOrder.associateWith { scenario ->
        ScenarioUiState(scenario = scenario)
    }

internal fun Map<BenchmarkScenario, ScenarioUiState>.withScenario(
    state: ScenarioUiState,
): Map<BenchmarkScenario, ScenarioUiState> = this + (state.scenario to state)

/**
 * Xóa kết quả/lỗi của các kịch bản chạy được khi đổi cấu hình (task/ảnh), tránh hiển thị
 * số của cấu hình cũ. Các kịch bản hiện đều chạy được (Hybrid chạy cấu hình GPU và tự
 * phân loại), nên kết quả của tất cả đều bị xóa khi cấu hình đo thay đổi.
 */
internal fun Map<BenchmarkScenario, ScenarioUiState>.resetRunnableScenarios():
    Map<BenchmarkScenario, ScenarioUiState> = mapValues { (scenario, state) ->
    if (scenario.runnable) ScenarioUiState(scenario = scenario) else state
}
