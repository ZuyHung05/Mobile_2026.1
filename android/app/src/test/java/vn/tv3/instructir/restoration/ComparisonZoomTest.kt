package vn.tv3.instructir.restoration

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ComparisonZoomTest {
    private val viewport = IntSize(300, 600)
    private val image = IntSize(4000, 3000)

    @Test
    fun wideImageCannotPanIntoEmptySpace() {
        val zoom = ComparisonZoom().transform(viewport, image, 2f, Offset(900f, -900f))
        assertEquals(Offset(150f, 0f), zoom.offset)
        assertEquals(ComparisonZoom(), zoom.transform(viewport, image, 0.1f))
    }

    @Test
    fun narrowImageStaysCenteredHorizontallyWhenDraggedLeft() {
        val zoom = ComparisonZoom().transform(IntSize(600, 300), IntSize(3000, 4000), 2f, Offset(-900f, 900f))
        assertEquals(Offset(0f, 150f), zoom.offset)
    }

    @Test
    fun pinchAnchorsTheSameImagePointAndLimitsScale() {
        val zoom = ComparisonZoom().transform(viewport, image, 2f, centroid = Offset(100f, 300f))
        assertEquals(Offset(50f, 0f), zoom.offset)
        assertEquals(8f, zoom.transform(viewport, image, 10f).scale)
    }
}
