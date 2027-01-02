package vn.tv3.instructir.restoration

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import vn.tv1.restoration.RestorationEngine

/** Test thuần JVM cho các hàm tính toán của tầng chọn ảnh (không cần Android runtime). */
class ImagePipelineTest {

    @Test
    fun calculateInSampleSize_keepsNormalPhotosUnchanged() {
        assertEquals(1, ImageLoading.calculateInSampleSize(1280, 720, 4096))
        assertEquals(1, ImageLoading.calculateInSampleSize(4096, 4096, 4096))
    }

    @Test
    fun calculateInSampleSize_downsamplesVeryLargePhotos() {
        assertEquals(4, ImageLoading.calculateInSampleSize(10000, 5000, 4096))
        assertEquals(16, ImageLoading.calculateInSampleSize(40000, 30000, 4096))
    }

    @Test
    fun restorationAcceptsUpTo4096PixelsOnEitherSide() {
        val limit = ImageLoading.DEFAULT_MAX_DIMENSION
        assertEquals(1, ImageLoading.calculateInSampleSize(4000, 3000, limit, rejectOversized = true))
        assertEquals(1, ImageLoading.calculateInSampleSize(4096, 4096, limit, rejectOversized = true))
        for ((width, height) in listOf(4097 to 3000, 3000 to 4097)) {
            assertThrows(IOException::class.java) {
                ImageLoading.calculateInSampleSize(width, height, limit, rejectOversized = true)
            }
        }
    }

    @Test
    fun thumbnailSampleSize_shrinksGalleryAssets() {
        assertEquals(4, TestImageRepository.sampleSizeFor(1280, 720, 160))
        assertEquals(1, TestImageRepository.sampleSizeFor(240, 240, 160))
    }

    @Test
    fun taskFromFileName_matchesBundledAssets() {
        assertEquals(
            RestorationEngine.Task.DENOISING,
            TestImageRepository.taskFromFileName("denoising.png"),
        )
        assertEquals(
            RestorationEngine.Task.DERAINING,
            TestImageRepository.taskFromFileName("deraining.png"),
        )
        assertEquals(
            RestorationEngine.Task.DEHAZING,
            TestImageRepository.taskFromFileName("dehazing.jpg"),
        )
        assertEquals(
            RestorationEngine.Task.DEBLURRING,
            TestImageRepository.taskFromFileName("deblurring.png"),
        )
        assertEquals(
            RestorationEngine.Task.LOW_LIGHT,
            TestImageRepository.taskFromFileName("low_light.png"),
        )
        assertNull(TestImageRepository.taskFromFileName("unknown.png"))
    }

    @Test
    fun userMessage_formatsImageLoadErrorsWithoutEngineMessage() {
        assertEquals(
            "Không đọc được ảnh đã chọn: Không mở được ảnh đã chọn.",
            ImageLoading.userMessage(IOException("Không mở được ảnh đã chọn.")),
        )
        assertEquals(
            "Không đọc được ảnh đã chọn: IllegalStateException",
            ImageLoading.userMessage(IllegalStateException("   ")),
        )
    }
}
