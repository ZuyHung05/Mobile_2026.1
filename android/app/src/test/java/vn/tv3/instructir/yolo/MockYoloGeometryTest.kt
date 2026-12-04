package vn.tv3.instructir.yolo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test thuần JVM: box giả tất định, đúng biên và đúng class label của mock. */
class MockYoloGeometryTest {

    @Test
    fun detectionBoxes_areDeterministicForSameSize() {
        val first = MockYoloGeometry.detectionBoxes(640, 480)
        val second = MockYoloGeometry.detectionBoxes(640, 480)

        assertEquals(3, first.size)
        assertEquals(first, second)
        assertNotEquals(first, MockYoloGeometry.detectionBoxes(1280, 720))
    }

    @Test
    fun detectionBoxes_stayInsideImageAndAreWellFormed() {
        val sizes = listOf(1 to 1, 240 to 240, 1280 to 720, 600 to 400)
        sizes.forEach { (width, height) ->
            MockYoloGeometry.detectionBoxes(width, height).forEach { box ->
                assertTrue("left < right", box.left < box.right)
                assertTrue("top < bottom", box.top < box.bottom)
                assertTrue("left >= 0", box.left >= 0f)
                assertTrue("top >= 0", box.top >= 0f)
                assertTrue("right <= width", box.right <= width)
                assertTrue("bottom <= height", box.bottom <= height)
                assertTrue("confidence in 0..1", box.confidence in 0f..1f)
            }
        }
    }

    @Test
    fun classLabels_matchClassId() {
        MockYoloGeometry.detectionBoxes(100, 100).forEach { box ->
            assertEquals(MockYoloGeometry.CLASS_LABELS[box.classId], box.label)
        }
    }

    @Test
    fun segmentationBoxes_hasTwoDeterministicMasksInsideImage() {
        val first = MockYoloGeometry.segmentationBoxes(1280, 720)
        val second = MockYoloGeometry.segmentationBoxes(1280, 720)

        assertEquals(2, first.size)
        assertEquals(first, second)
        first.forEach { box ->
            assertTrue(box.right <= 1280)
            assertTrue(box.bottom <= 720)
            assertTrue(box.left < box.right)
            assertTrue(box.top < box.bottom)
        }
    }

    @Test
    fun segmentationBoxes_largeImage_limitsMaskCountForMemory() {
        assertEquals(1, MockYoloGeometry.segmentationBoxes(4096, 4096).size)
        assertEquals(2, MockYoloGeometry.segmentationBoxes(1920, 1080).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidWidth_throws() {
        MockYoloGeometry.detectionBoxes(0, 100)
    }
}
