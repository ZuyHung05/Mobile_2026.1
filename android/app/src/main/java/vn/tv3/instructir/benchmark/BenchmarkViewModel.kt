package vn.tv3.instructir.benchmark

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import vn.tv1.restoration.RestorationEngine

/**
 * Trạng thái màn hình Benchmark ở bước A2. Chưa có phép đo nào được chạy; A4 sẽ triển khai
 * đúng quy trình warm-up 5 lần + đo 50 lần và chỉ hiển thị số liệu chạy thật.
 */
data class BenchmarkUiState(
    val task: RestorationEngine.Task = RestorationEngine.Task.DENOISING,
    val backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
    val statusMessage: String =
        "Chưa chạy benchmark. A4 sẽ triển khai: khởi tạo engine → warm-up 5 lần → đo 50 lần.",
    val pendingMessage: String =
        "GPU/Hybrid: PENDING trên emulator — chỉ xác minh trên điện thoại thật. " +
            "AUTO fallback không được tính là GPU.",
)

class BenchmarkViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(BenchmarkUiState())
    val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

    fun selectTask(task: RestorationEngine.Task) {
        _uiState.update { it.copy(task = task) }
    }

    fun selectBackend(backend: RestorationEngine.Backend) {
        _uiState.update { it.copy(backend = backend) }
    }
}
