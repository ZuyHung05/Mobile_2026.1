package vn.tv3.instructir.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Unified corner radius tokens for the Premium Minimal AI Photo Editor look. */
object AppShapes {
    val workspace = RoundedCornerShape(22.dp)
    val card = RoundedCornerShape(20.dp)
    val button = RoundedCornerShape(16.dp)
    val secondaryButton = RoundedCornerShape(14.dp)
    val control = RoundedCornerShape(12.dp)
    val thumbnail = RoundedCornerShape(12.dp)
    val badge = RoundedCornerShape(999.dp)
    val circle = CircleShape

    val materialShapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )
}
