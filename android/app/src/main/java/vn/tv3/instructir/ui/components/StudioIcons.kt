package vn.tv3.instructir.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Unified 24dp rounded-stroke vector icon set (1.85dp stroke, round cap & join)
 * inspired by Lucide and Material Symbols Rounded.
 */
object StudioIcons {

    private fun icon(
        name: String,
        strokeWidth: Float = 1.85f,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = "App.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }.build()

    /** Navigation & primary CTA: AI sparkles / enhance. */
    val AutoFix: ImageVector by lazy {
        icon("AutoFix") {
            moveTo(12f, 3.2f)
            lineTo(13.8f, 8.7f)
            lineTo(19.3f, 10.5f)
            lineTo(13.8f, 12.3f)
            lineTo(12f, 17.8f)
            lineTo(10.2f, 12.3f)
            lineTo(4.7f, 10.5f)
            lineTo(10.2f, 8.7f)
            close()
            moveTo(19f, 3.5f); lineTo(19f, 6.5f)
            moveTo(17.5f, 5f); lineTo(20.5f, 5f)
            moveTo(5.5f, 16.5f); lineTo(5.5f, 19.5f)
            moveTo(4f, 18f); lineTo(7f, 18f)
        }
    }

    /** Navigation & YOLO action: rounded object detection frame. */
    val ScanObject: ImageVector by lazy {
        icon("ScanObject") {
            moveTo(4f, 8.5f); lineTo(4f, 6.2f); quadTo(4f, 4f, 6.2f, 4f); lineTo(8.5f, 4f)
            moveTo(15.5f, 4f); lineTo(17.8f, 4f); quadTo(20f, 4f, 20f, 6.2f); lineTo(20f, 8.5f)
            moveTo(20f, 15.5f); lineTo(20f, 17.8f); quadTo(20f, 20f, 17.8f, 20f); lineTo(15.5f, 20f)
            moveTo(8.5f, 20f); lineTo(6.2f, 20f); quadTo(4f, 20f, 4f, 17.8f); lineTo(4f, 15.5f)
            moveTo(9.5f, 9f); lineTo(14.5f, 9f); quadTo(15f, 9f, 15f, 9.5f)
            lineTo(15f, 14.5f); quadTo(15f, 15f, 14.5f, 15f)
            lineTo(9.5f, 15f); quadTo(9f, 15f, 9f, 14.5f)
            lineTo(9f, 9.5f); quadTo(9f, 9f, 9.5f, 9f); close()
        }
    }

    /** Navigation & Benchmark: clean performance gauge. */
    val Speedometer: ImageVector by lazy {
        icon("Speedometer") {
            moveTo(4.2f, 17.2f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 19.8f, 17.2f)
            moveTo(12f, 14.5f); lineTo(16.2f, 9.8f)
            moveTo(11.1f, 14.5f)
            arcTo(0.9f, 0.9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12.9f, 14.5f)
            arcTo(0.9f, 0.9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11.1f, 14.5f)
            moveTo(6.5f, 18.8f); lineTo(17.5f, 18.8f)
        }
    }

    /** Tool 1 — Denoising (Khử nhiễu): grain dots clearing into clean diamond. */
    val TaskDenoise: ImageVector by lazy {
        icon("TaskDenoise") {
            // Left grain dots
            moveTo(5.5f, 6.5f); lineTo(5.51f, 6.5f)
            moveTo(9.5f, 5.5f); lineTo(9.51f, 5.5f)
            moveTo(5f, 11.5f); lineTo(5.01f, 11.5f)
            moveTo(9f, 10.5f); lineTo(9.01f, 10.5f)
            moveTo(6f, 16.5f); lineTo(6.01f, 16.5f)
            moveTo(10f, 15.5f); lineTo(10.01f, 15.5f)
            // Right clean sparkle star
            moveTo(16f, 6.5f)
            lineTo(17.2f, 10.8f)
            lineTo(21f, 12f)
            lineTo(17.2f, 13.2f)
            lineTo(16f, 17.5f)
            lineTo(14.8f, 13.2f)
            lineTo(11f, 12f)
            lineTo(14.8f, 10.8f)
            close()
        }
    }

    /** Tool 2 — Deraining (Xóa mưa): cloud with slanted raindrops. */
    val TaskDerain: ImageVector by lazy {
        icon("TaskDerain") {
            moveTo(7f, 13.5f)
            horizontalLineTo(17.2f)
            arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.6f, 7f)
            arcTo(4.8f, 4.8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 8.3f, 6.4f)
            arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 7f, 13.5f)
            close()
            moveTo(8.5f, 16.5f); lineTo(7.2f, 19.8f)
            moveTo(12.7f, 16.5f); lineTo(11.4f, 19.8f)
            moveTo(16.9f, 16.5f); lineTo(15.6f, 19.8f)
        }
    }

    /** Tool 3 — Dehazing (Khử sương): sun rising over mist waves. */
    val TaskDehaze: ImageVector by lazy {
        icon("TaskDehaze") {
            moveTo(7.5f, 11.5f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 16.5f, 11.5f)
            moveTo(12f, 4f); lineTo(12f, 5.5f)
            moveTo(6.3f, 6.3f); lineTo(7.4f, 7.4f)
            moveTo(17.7f, 6.3f); lineTo(16.6f, 7.4f)
            moveTo(4f, 14f); lineTo(20f, 14f)
            moveTo(6f, 17.2f); lineTo(18f, 17.2f)
            moveTo(8.5f, 20.2f); lineTo(15.5f, 20.2f)
        }
    }

    /** Tool 4 — Deblurring (Khử mờ): sharp focus reticle / clarity lens. */
    val TaskDeblur: ImageVector by lazy {
        icon("TaskDeblur") {
            moveTo(12f, 4f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11.99f, 4f)
            close()
            moveTo(12f, 8.5f)
            lineTo(15.5f, 12f)
            lineTo(12f, 15.5f)
            lineTo(8.5f, 12f)
            close()
            moveTo(12f, 2f); lineTo(12f, 4.2f)
            moveTo(12f, 19.8f); lineTo(12f, 22f)
            moveTo(2f, 12f); lineTo(4.2f, 12f)
            moveTo(19.8f, 12f); lineTo(22f, 12f)
        }
    }

    /** Tool 5 — Low-light Enhancement (Tăng sáng): brightness sun / exposure. */
    val TaskLowLight: ImageVector by lazy {
        icon("TaskLowLight") {
            moveTo(8f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
            moveTo(12f, 2.8f); lineTo(12f, 5.2f)
            moveTo(12f, 18.8f); lineTo(12f, 21.2f)
            moveTo(2.8f, 12f); lineTo(5.2f, 12f)
            moveTo(18.8f, 12f); lineTo(21.2f, 12f)
            moveTo(5.5f, 5.5f); lineTo(7.2f, 7.2f)
            moveTo(16.8f, 16.8f); lineTo(18.5f, 18.5f)
            moveTo(18.5f, 5.5f); lineTo(16.8f, 7.2f)
            moveTo(7.2f, 16.8f); lineTo(5.5f, 18.5f)
        }
    }

    /** Empty upload workspace: photo frame with plus sign. */
    val ImagePlus: ImageVector by lazy {
        icon("ImagePlus") {
            // Rounded photo frame (open top-right for plus)
            moveTo(13f, 5f); lineTo(6.5f, 5f); quadTo(4f, 5f, 4f, 7.5f)
            lineTo(4f, 17.5f); quadTo(4f, 20f, 6.5f, 20f)
            lineTo(16.5f, 20f); quadTo(19f, 20f, 19f, 17.5f)
            lineTo(19f, 11.5f)
            // Mountain landscape
            moveTo(4.6f, 17f)
            lineTo(9.2f, 12.6f)
            lineTo(12.6f, 15.8f)
            lineTo(15.2f, 13.4f)
            lineTo(18.6f, 17f)
            // Sun dot
            moveTo(8.5f, 9.5f)
            arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 10.7f, 9.5f)
            arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.5f, 9.5f)
            // Plus sign at top-right
            moveTo(18f, 3.5f); lineTo(18f, 8.5f)
            moveTo(15.5f, 6f); lineTo(20.5f, 6f)
        }
    }

    /** Gallery photo icon. */
    val PhotoLibrary: ImageVector by lazy {
        icon("PhotoLibrary") {
            moveTo(4f, 7f)
            quadTo(4f, 5f, 6f, 5f)
            lineTo(18f, 5f)
            quadTo(20f, 5f, 20f, 7f)
            lineTo(20f, 17f)
            quadTo(20f, 19f, 18f, 19f)
            lineTo(6f, 19f)
            quadTo(4f, 19f, 4f, 17f)
            close()
            moveTo(8.2f, 9.7f)
            arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 10.6f, 9.7f)
            arcTo(1.2f, 1.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.2f, 9.7f)
            moveTo(4.5f, 16.5f)
            lineTo(9.5f, 12f)
            lineTo(13f, 15.2f)
            lineTo(15.8f, 12.8f)
            lineTo(19.5f, 16.5f)
        }
    }

    /** Save / download image. */
    val SaveDownload: ImageVector by lazy {
        icon("SaveDownload") {
            moveTo(12f, 4f); lineTo(12f, 14.5f)
            moveTo(7.8f, 10.6f); lineTo(12f, 14.8f); lineTo(16.2f, 10.6f)
            moveTo(5f, 17f); lineTo(5f, 18.2f); quadTo(5f, 20f, 6.8f, 20f)
            lineTo(17.2f, 20f); quadTo(19f, 20f, 19f, 18.2f); lineTo(19f, 17f)
        }
    }

    /** Fullscreen expand. */
    val ExpandFullscreen: ImageVector by lazy {
        icon("ExpandFullscreen") {
            moveTo(9f, 4.5f); lineTo(5.8f, 4.5f); quadTo(4.5f, 4.5f, 4.5f, 5.8f); lineTo(4.5f, 9f)
            moveTo(15f, 4.5f); lineTo(18.2f, 4.5f); quadTo(19.5f, 4.5f, 19.5f, 5.8f); lineTo(19.5f, 9f)
            moveTo(19.5f, 15f); lineTo(19.5f, 18.2f); quadTo(19.5f, 19.5f, 18.2f, 19.5f); lineTo(15f, 19.5f)
            moveTo(9f, 19.5f); lineTo(5.8f, 19.5f); quadTo(4.5f, 19.5f, 4.5f, 18.2f); lineTo(4.5f, 15f)
        }
    }

    /** Interactive split comparison handle. */
    val CompareSlider: ImageVector by lazy {
        icon("CompareSlider", strokeWidth = 2.0f) {
            moveTo(9.5f, 8.2f); lineTo(5.8f, 12f); lineTo(9.5f, 15.8f)
            moveTo(14.5f, 8.2f); lineTo(18.2f, 12f); lineTo(14.5f, 15.8f)
        }
    }

    /** Chevron down for expandable sections. */
    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown", strokeWidth = 1.9f) {
            moveTo(6.5f, 9.5f); lineTo(12f, 15f); lineTo(17.5f, 9.5f)
        }
    }

    /** Sliders / advanced settings. */
    val TuneSettings: ImageVector by lazy {
        icon("TuneSettings") {
            moveTo(4f, 7f); lineTo(8f, 7f)
            moveTo(12f, 7f); lineTo(20f, 7f)
            moveTo(8f, 7f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 7f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 7f)
            moveTo(4f, 12f); lineTo(13f, 12f)
            moveTo(17f, 12f); lineTo(20f, 12f)
            moveTo(13f, 12f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17f, 12f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13f, 12f)
            moveTo(4f, 17f); lineTo(6.5f, 17f)
            moveTo(10.5f, 17f); lineTo(20f, 17f)
            moveTo(6.5f, 17f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 10.5f, 17f)
            arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 6.5f, 17f)
        }
    }

    /** Info circle. */
    val InfoCircle: ImageVector by lazy {
        icon("InfoCircle") {
            moveTo(3.5f, 12f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.5f, 12f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.5f, 12f)
            moveTo(12f, 11.2f); lineTo(12f, 16f)
            moveTo(12f, 8f); lineTo(12.01f, 8f)
        }
    }

    /** Alert / error circle. */
    val AlertCircle: ImageVector by lazy {
        icon("AlertCircle") {
            moveTo(3.5f, 12f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.5f, 12f)
            arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.5f, 12f)
            moveTo(12f, 8f); lineTo(12f, 12.6f)
            moveTo(12f, 15.8f); lineTo(12.01f, 15.8f)
        }
    }

    /** Close (X). */
    val CloseIcon: ImageVector by lazy {
        icon("CloseIcon", strokeWidth = 1.95f) {
            moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
            moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
        }
    }

    /** Trash / delete selected image. */
    val Trash: ImageVector by lazy {
        icon("Trash") {
            moveTo(4.5f, 7f); lineTo(19.5f, 7f)
            moveTo(9.5f, 4.2f); lineTo(14.5f, 4.2f)
            moveTo(6.5f, 7f); lineTo(7.4f, 18.2f); quadTo(7.5f, 19.8f, 9.1f, 19.8f)
            lineTo(14.9f, 19.8f); quadTo(16.5f, 19.8f, 16.6f, 18.2f); lineTo(17.5f, 7f)
            moveTo(10.2f, 11f); lineTo(10.2f, 16f)
            moveTo(13.8f, 11f); lineTo(13.8f, 16f)
        }
    }

    /** Checkmark. */
    val Check: ImageVector by lazy {
        icon("Check", strokeWidth = 2.1f) {
            moveTo(5.5f, 12.5f); lineTo(10f, 17f); lineTo(18.5f, 7.5f)
        }
    }

    /** Play icon for benchmark runs. */
    val Play: ImageVector by lazy {
        icon("Play") {
            moveTo(7.5f, 5.5f)
            lineTo(18.5f, 12f)
            lineTo(7.5f, 18.5f)
            close()
        }
    }

    /** Zoom in (+). */
    val ZoomIn: ImageVector by lazy {
        icon("ZoomIn") {
            moveTo(4.5f, 10.5f)
            arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16.5f, 10.5f)
            arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.5f, 10.5f)
            moveTo(15f, 15f); lineTo(19.5f, 19.5f)
            moveTo(10.5f, 8f); lineTo(10.5f, 13f)
            moveTo(8f, 10.5f); lineTo(13f, 10.5f)
        }
    }

    /** Zoom out (-). */
    val ZoomOut: ImageVector by lazy {
        icon("ZoomOut") {
            moveTo(4.5f, 10.5f)
            arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16.5f, 10.5f)
            arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.5f, 10.5f)
            moveTo(15f, 15f); lineTo(19.5f, 19.5f)
            moveTo(8f, 10.5f); lineTo(13f, 10.5f)
        }
    }

    /** Reset zoom to fit viewport. */
    val ResetFit: ImageVector by lazy {
        icon("ResetFit") {
            moveTo(4.5f, 9f); lineTo(4.5f, 6f); quadTo(4.5f, 4.5f, 6f, 4.5f); lineTo(9f, 4.5f)
            moveTo(15f, 4.5f); lineTo(18f, 4.5f); quadTo(19.5f, 4.5f, 19.5f, 6f); lineTo(19.5f, 9f)
            moveTo(19.5f, 15f); lineTo(19.5f, 18f); quadTo(19.5f, 19.5f, 18f, 19.5f); lineTo(15f, 19.5f)
            moveTo(9f, 19.5f); lineTo(6f, 19.5f); quadTo(4.5f, 19.5f, 4.5f, 18f); lineTo(4.5f, 15f)
            moveTo(10.2f, 12f)
            arcTo(1.8f, 1.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13.8f, 12f)
            arcTo(1.8f, 1.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 10.2f, 12f)
        }
    }

    /** Show overlay. */
    val Visibility: ImageVector by lazy {
        icon("Visibility") {
            moveTo(2.8f, 12f)
            curveTo(5.3f, 7.2f, 8.4f, 5.5f, 12f, 5.5f)
            curveTo(15.6f, 5.5f, 18.7f, 7.2f, 21.2f, 12f)
            curveTo(18.7f, 16.8f, 15.6f, 18.5f, 12f, 18.5f)
            curveTo(8.4f, 18.5f, 5.3f, 16.8f, 2.8f, 12f)
            close()
            moveTo(9.2f, 12f)
            arcTo(2.8f, 2.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 14.8f, 12f)
            arcTo(2.8f, 2.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.2f, 12f)
        }
    }

    /** Hide overlay. */
    val VisibilityOff: ImageVector by lazy {
        icon("VisibilityOff") {
            moveTo(3.5f, 3.5f); lineTo(20.5f, 20.5f)
            moveTo(9.6f, 9.9f)
            arcTo(2.8f, 2.8f, 0f, isMoreThanHalf = false, isPositiveArc = false, 14.1f, 14.4f)
            moveTo(6.3f, 7.2f)
            curveTo(4.9f, 8.4f, 3.8f, 9.9f, 2.8f, 12f)
            curveTo(5.3f, 16.8f, 8.4f, 18.5f, 12f, 18.5f)
            curveTo(13.7f, 18.5f, 15.3f, 18.1f, 16.7f, 17.3f)
            moveTo(10.6f, 5.6f)
            curveTo(11.1f, 5.5f, 11.5f, 5.5f, 12f, 5.5f)
            curveTo(15.6f, 5.5f, 18.7f, 7.2f, 21.2f, 12f)
            curveTo(20.4f, 13.5f, 19.6f, 14.7f, 18.6f, 15.7f)
        }
    }

    /** Light mode icon. */
    val Sun: ImageVector by lazy {
        icon("Sun") {
            moveTo(8f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
            moveTo(12f, 2.8f); lineTo(12f, 5f)
            moveTo(12f, 19f); lineTo(12f, 21.2f)
            moveTo(2.8f, 12f); lineTo(5f, 12f)
            moveTo(19f, 12f); lineTo(21.2f, 12f)
            moveTo(5.5f, 5.5f); lineTo(7.1f, 7.1f)
            moveTo(16.9f, 16.9f); lineTo(18.5f, 18.5f)
            moveTo(18.5f, 5.5f); lineTo(16.9f, 7.1f)
            moveTo(7.1f, 16.9f); lineTo(5.5f, 18.5f)
        }
    }

    /** Dark mode icon. */
    val Moon: ImageVector by lazy {
        icon("Moon") {
            moveTo(19.5f, 14.2f)
            arcTo(7.8f, 7.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.8f, 4.5f)
            arcTo(6.2f, 6.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 19.5f, 14.2f)
            close()
        }
    }

    /** Quick restore bolt. */
    val SparkleBolt: ImageVector by lazy {
        icon("SparkleBolt") {
            moveTo(13.2f, 3.2f)
            lineTo(5.8f, 13f)
            lineTo(11.4f, 13f)
            lineTo(10.6f, 20.8f)
            lineTo(18.2f, 11f)
            lineTo(12.6f, 11f)
            close()
        }
    }
}
