package vn.tv3.instructir.yolo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit test JVM thuần cho phép chuyển đổi tọa độ ảnh gốc → canvas hiển thị.
 * Không dùng android.graphics nên chạy được không cần Robolectric/emulator.
 */
class OverlayTransformTest {

    private val delta = 1e-4f

    @Test
    fun fit_squareImageInSquareDisplay_mapsOneToOneAtScaleTwo() {
        val transform = OverlayTransform.fit(
            imageWidth = 100,
            imageHeight = 100,
            displayWidth = 200f,
            displayHeight = 200f,
        )

        assertTrue(transform.isValid)
        assertEquals(2f, transform.scale, delta)
        assertEquals(0f, transform.offsetX, delta)
        assertEquals(0f, transform.offsetY, delta)
    }

    @Test
    fun fit_wideImage_centersVertically() {
        val transform = OverlayTransform.fit(
            imageWidth = 200,
            imageHeight = 100,
            displayWidth = 100f,
            displayHeight = 100f,
        )

        assertEquals(0.5f, transform.scale, delta)
        assertEquals(0f, transform.offsetX, delta)
        assertEquals(25f, transform.offsetY, delta)
    }

    @Test
    fun fit_tallImage_centersHorizontally() {
        val transform = OverlayTransform.fit(
            imageWidth = 100,
            imageHeight = 200,
            displayWidth = 100f,
            displayHeight = 100f,
        )

        assertEquals(0.5f, transform.scale, delta)
        assertEquals(25f, transform.offsetX, delta)
        assertEquals(0f, transform.offsetY, delta)
    }

    @Test
    fun fit_nonSquareDisplay_usesMinScaleAndPreservesAspectRatio() {
        val transform = OverlayTransform.fit(
            imageWidth = 400,
            imageHeight = 300,
            displayWidth = 200f,
            displayHeight = 300f,
        )

        assertEquals(0.5f, transform.scale, delta)
        // Ảnh 400×300 co còn 200×150 → căn giữa theo chiều cao 300.
        assertEquals(0f, transform.offsetX, delta)
        assertEquals(75f, transform.offsetY, delta)
        assertEquals(200f, transform.mapX(400f), delta)
        assertEquals(225f, transform.mapY(300f), delta)
    }

    @Test
    fun mapBox_scalesAndOffsetsEveryEdge() {
        val transform = OverlayTransform.fit(
            imageWidth = 100,
            imageHeight = 100,
            displayWidth = 200f,
            displayHeight = 200f,
        )

        val box = transform.mapBox(left = 10f, top = 20f, right = 50f, bottom = 60f)

        assertEquals(20f, box.left, delta)
        assertEquals(40f, box.top, delta)
        assertEquals(100f, box.right, delta)
        assertEquals(120f, box.bottom, delta)
        assertEquals(80f, box.width, delta)
        assertEquals(80f, box.height, delta)
    }

    @Test
    fun mapBox_withLetterboxOffsets_shiftsBoxIntoImageRect() {
        val transform = OverlayTransform.fit(
            imageWidth = 200,
            imageHeight = 100,
            displayWidth = 100f,
            displayHeight = 100f,
        )

        val box = transform.mapBox(left = 0f, top = 0f, right = 200f, bottom = 100f)

        assertEquals(0f, box.left, delta)
        assertEquals(25f, box.top, delta)
        assertEquals(100f, box.right, delta)
        assertEquals(75f, box.bottom, delta)
    }

    @Test
    fun fit_invalidDimensions_returnsInvalidTransformInsteadOfDividingByZero() {
        assertFalse(OverlayTransform.fit(0, 100, 100f, 100f).isValid)
        assertFalse(OverlayTransform.fit(100, 0, 100f, 100f).isValid)
        assertFalse(OverlayTransform.fit(100, 100, 0f, 100f).isValid)
        assertFalse(OverlayTransform.fit(100, 100, 100f, 0f).isValid)
        assertEquals(0f, OverlayTransform.fit(0, 0, 0f, 0f).scale, delta)
    }
}
