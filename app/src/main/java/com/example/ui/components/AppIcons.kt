package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight bundled Material-style 24dp vector icons replacing material-icons-extended (~18 MB savings).
 */
object AppIcons {

    private fun icon(name: String, autoMirror: Boolean = false, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = autoMirror
        ).apply {
            path(fill = SolidColor(Color.Black)) { block() }
        }.build()
    }

    val AcUnit: ImageVector by lazy {
        icon("AcUnit") {
            moveTo(22f, 11f); horizontalLineTo(17.83f); lineTo(21.07f, 7.76f); lineTo(19.66f, 6.34f)
            lineTo(15f, 11f); horizontalLineTo(13f); verticalLineTo(9f); lineTo(17.66f, 4.34f)
            lineTo(16.24f, 2.93f); lineTo(13f, 6.17f); verticalLineTo(2f); horizontalLineTo(11f)
            verticalLineTo(6.17f); lineTo(7.76f, 2.93f); lineTo(6.34f, 4.34f); lineTo(11f, 9f)
            verticalLineTo(11f); horizontalLineTo(9f); lineTo(4.34f, 6.34f); lineTo(2.93f, 7.76f)
            lineTo(6.17f, 11f); horizontalLineTo(2f); verticalLineTo(13f); horizontalLineTo(6.17f)
            lineTo(2.93f, 16.24f); lineTo(4.34f, 17.66f); lineTo(9f, 13f); horizontalLineTo(11f)
            verticalLineTo(15f); lineTo(6.34f, 19.66f); lineTo(7.76f, 21.07f); lineTo(11f, 17.83f)
            verticalLineTo(22f); horizontalLineTo(13f); verticalLineTo(17.83f); lineTo(16.24f, 21.07f)
            lineTo(17.66f, 19.66f); lineTo(13f, 15f); verticalLineTo(13f); horizontalLineTo(15f)
            lineTo(19.66f, 17.66f); lineTo(21.07f, 16.24f); lineTo(17.83f, 13f); horizontalLineTo(22f); close()
        }
    }

    val AddRoad: ImageVector by lazy {
        icon("AddRoad") {
            moveTo(20f, 18f); verticalLineTo(15f); horizontalLineTo(18f); verticalLineTo(18f)
            horizontalLineTo(15f); verticalLineTo(20f); horizontalLineTo(18f); verticalLineTo(23f)
            horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(23f); verticalLineTo(18f); close()
            moveTo(18f, 4f); horizontalLineTo(20f); verticalLineTo(13f); horizontalLineTo(18f); close()
            moveTo(4f, 4f); horizontalLineTo(6f); verticalLineTo(20f); horizontalLineTo(4f); close()
            moveTo(11f, 4f); horizontalLineTo(13f); verticalLineTo(8f); horizontalLineTo(11f); close()
            moveTo(11f, 10f); horizontalLineTo(13f); verticalLineTo(14f); horizontalLineTo(11f); close()
            moveTo(11f, 16f); horizontalLineTo(13f); verticalLineTo(20f); horizontalLineTo(11f); close()
        }
    }

    val AltRoute: ImageVector by lazy {
        icon("AltRoute", autoMirror = true) {
            moveTo(9.78f, 11.16f); lineTo(8.36f, 9.75f); lineTo(11f, 7.12f); lineTo(11f, 4f)
            horizontalLineTo(9f); lineTo(12f, 1f); lineTo(15f, 4f); horizontalLineTo(13f)
            verticalLineTo(7.12f); lineTo(18.07f, 12.19f); curveTo(18.67f, 12.79f, 19f, 13.6f, 19f, 14.44f)
            verticalLineTo(21f); horizontalLineTo(17f); verticalLineTo(14.44f)
            curveTo(17f, 14.13f, 16.88f, 13.83f, 16.66f, 13.61f); lineTo(12f, 8.95f)
            lineTo(9.78f, 11.16f); close()
            moveTo(7f, 14.44f); verticalLineTo(21f); horizontalLineTo(5f); verticalLineTo(14.44f)
            curveTo(5f, 13.6f, 5.33f, 12.79f, 5.93f, 12.19f); lineTo(6.95f, 11.17f)
            lineTo(8.36f, 12.58f); lineTo(7.34f, 13.61f)
            curveTo(7.12f, 13.83f, 7f, 14.13f, 7f, 14.44f); close()
        }
    }

    val Archive: ImageVector by lazy {
        icon("Archive") {
            moveTo(20.54f, 5.23f); lineTo(19.15f, 3.55f); curveTo(18.88f, 3.21f, 18.47f, 3f, 18f, 3f)
            horizontalLineTo(6f); curveTo(5.53f, 3f, 5.12f, 3.21f, 4.84f, 3.55f); lineTo(3.46f, 5.23f)
            curveTo(3.17f, 5.57f, 3f, 6.02f, 3f, 6.5f); verticalLineTo(19f)
            curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f); horizontalLineTo(19f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); verticalLineTo(6.5f)
            curveTo(21f, 6.02f, 20.83f, 5.57f, 20.54f, 5.23f); close()
            moveTo(12f, 17.5f); lineTo(6.5f, 12f); horizontalLineTo(10f); verticalLineTo(10f)
            horizontalLineTo(14f); verticalLineTo(12f); horizontalLineTo(17.5f); lineTo(12f, 17.5f); close()
            moveTo(5.12f, 5f); lineTo(5.93f, 4f); horizontalLineTo(18f); lineTo(18.93f, 5f); horizontalLineTo(5.12f); close()
        }
    }

    val ArrowNext: ImageVector by lazy {
        icon("ArrowNext") {
            moveTo(9.3f, 5.3f)
            lineTo(11f, 3.6f)
            lineTo(19.4f, 12f)
            lineTo(11f, 20.4f)
            lineTo(9.3f, 18.7f)
            lineTo(14.8f, 13.2f)
            horizontalLineTo(4.6f)
            verticalLineTo(10.8f)
            horizontalLineTo(14.8f)
            close()
        }
    }

    val ArrowPrev: ImageVector by lazy {
        icon("ArrowPrev") {
            moveTo(14.7f, 5.3f)
            lineTo(13f, 3.6f)
            lineTo(4.6f, 12f)
            lineTo(13f, 20.4f)
            lineTo(14.7f, 18.7f)
            lineTo(9.2f, 13.2f)
            horizontalLineTo(19.4f)
            verticalLineTo(10.8f)
            horizontalLineTo(9.2f)
            close()
        }
    }

    val AutoAwesome: ImageVector by lazy {
        icon("AutoAwesome") {
            moveTo(19f, 9f); lineTo(20.25f, 6.25f); lineTo(23f, 5f); lineTo(20.25f, 3.75f)
            lineTo(19f, 1f); lineTo(17.75f, 3.75f); lineTo(15f, 5f); lineTo(17.75f, 6.25f); close()
            moveTo(11.5f, 9.5f); lineTo(9f, 4f); lineTo(6.5f, 9.5f); lineTo(1f, 12f)
            lineTo(6.5f, 14.5f); lineTo(9f, 20f); lineTo(11.5f, 14.5f); lineTo(17f, 12f); close()
            moveTo(19f, 15f); lineTo(17.75f, 17.75f); lineTo(15f, 19f); lineTo(17.75f, 20.25f)
            lineTo(19f, 23f); lineTo(20.25f, 20.25f); lineTo(23f, 19f); lineTo(20.25f, 17.75f); close()
        }
    }

    val Brush: ImageVector by lazy {
        icon("Brush") {
            moveTo(7f, 14f)
            curveTo(5.34f, 14f, 4f, 15.34f, 4f, 17f)
            curveTo(4f, 18.31f, 2.84f, 19f, 2f, 19f)
            curveTo(2.92f, 20.22f, 4.49f, 21f, 6f, 21f)
            curveTo(8.21f, 21f, 10f, 19.21f, 10f, 17f)
            curveTo(10f, 15.34f, 8.66f, 14f, 7f, 14f)
            close()
            moveTo(20.71f, 4.63f)
            lineTo(19.37f, 3.29f)
            curveTo(18.98f, 2.9f, 18.35f, 2.9f, 17.96f, 3.29f)
            lineTo(9f, 12.25f)
            lineTo(11.75f, 15f)
            lineTo(20.71f, 6.04f)
            curveTo(21.1f, 5.65f, 21.1f, 5.02f, 20.71f, 4.63f)
            close()
        }
    }

    val MapIcon: ImageVector by lazy {
        icon("MapIcon") {
            moveTo(20.5f, 3f); lineTo(20.34f, 3.03f); lineTo(15f, 5.1f); lineTo(9f, 3f)
            lineTo(3.36f, 4.9f); curveTo(3.15f, 4.97f, 3f, 5.15f, 3f, 5.38f); verticalLineTo(20.5f)
            curveTo(3f, 20.78f, 3.22f, 21f, 3.5f, 21f); lineTo(3.66f, 20.97f); lineTo(9f, 18.9f)
            lineTo(15f, 21f); lineTo(20.64f, 19.1f); curveTo(20.85f, 19.03f, 21f, 18.85f, 21f, 18.62f)
            verticalLineTo(3.5f); curveTo(21f, 3.22f, 20.78f, 3f, 20.5f, 3f); close()
            moveTo(15f, 19f); lineTo(9f, 16.89f); verticalLineTo(5f); lineTo(15f, 7.11f); verticalLineTo(19f); close()
        }
    }

    val PanTool: ImageVector by lazy {
        icon("PanTool") {
            moveTo(23f, 5.5f); verticalLineTo(20f)
            curveTo(23f, 22.21f, 21.21f, 24f, 19f, 24f); horizontalLineTo(11.7f)
            curveTo(10.62f, 24f, 9.6f, 23.57f, 8.84f, 22.8f); lineTo(1f, 14.83f)
            curveTo(1f, 14.83f, 2.26f, 13.6f, 2.3f, 13.58f); curveTo(2.52f, 13.39f, 2.8f, 13.28f, 3.1f, 13.28f)
            curveTo(3.32f, 13.28f, 3.53f, 13.34f, 3.72f, 13.44f); curveTo(3.75f, 13.45f, 8f, 15.88f, 8f, 15.88f)
            verticalLineTo(4f); curveTo(8f, 3.17f, 8.67f, 2.5f, 9.5f, 2.5f)
            curveTo(10.33f, 2.5f, 11f, 3.17f, 11f, 4f); verticalLineTo(11f); horizontalLineTo(12f)
            verticalLineTo(1.5f); curveTo(12f, 0.67f, 12.67f, 0f, 13.5f, 0f)
            curveTo(14.33f, 0f, 15f, 0.67f, 15f, 1.5f); verticalLineTo(11f); horizontalLineTo(16f)
            verticalLineTo(2.5f); curveTo(16f, 1.67f, 16.67f, 1f, 17.5f, 1f)
            curveTo(18.33f, 1f, 19f, 1.67f, 19f, 2.5f); verticalLineTo(11f); horizontalLineTo(20f)
            verticalLineTo(5.5f); curveTo(20f, 4.67f, 20.67f, 4f, 21.5f, 4f)
            curveTo(22.33f, 4f, 23f, 4.67f, 23f, 5.5f); close()
        }
    }

    val CloudOff: ImageVector by lazy {
        icon("CloudOff") {
            moveTo(19.35f, 10.04f); curveTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
            curveTo(10.52f, 4f, 9.15f, 4.43f, 7.99f, 5.17f); lineTo(9.45f, 6.63f)
            curveTo(10.22f, 6.23f, 11.08f, 6f, 12f, 6f); curveTo(15.04f, 6f, 17.5f, 8.46f, 17.5f, 11.5f)
            verticalLineTo(12f); horizontalLineTo(19f); curveTo(20.66f, 12f, 22f, 13.34f, 22f, 15f)
            curveTo(22f, 16.13f, 21.37f, 17.11f, 20.44f, 17.62f); lineTo(21.89f, 19.07f)
            curveTo(23.16f, 18.17f, 24f, 16.68f, 24f, 15f)
            curveTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f); close()
            moveTo(3f, 5.27f); lineTo(5.75f, 8.02f); curveTo(2.56f, 8.15f, 0f, 10.77f, 0f, 14f)
            curveTo(0f, 17.31f, 2.69f, 20f, 6f, 20f); horizontalLineTo(17.73f); lineTo(19.73f, 22f)
            lineTo(21f, 20.73f); lineTo(4.27f, 4f); lineTo(3f, 5.27f); close()
        }
    }

    val Contacts: ImageVector by lazy {
        icon("Contacts") {
            moveTo(20f, 0f); horizontalLineTo(4f); verticalLineTo(2f); horizontalLineTo(20f); close()
            moveTo(4f, 24f); horizontalLineTo(20f); verticalLineTo(22f); horizontalLineTo(4f); close()
            moveTo(20f, 4f); horizontalLineTo(4f); curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(18f); curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(6f)
            curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f); close()
            moveTo(12f, 6.75f); curveTo(13.24f, 6.75f, 14.25f, 7.76f, 14.25f, 9f)
            curveTo(14.25f, 10.24f, 13.24f, 11.25f, 12f, 11.25f)
            curveTo(10.76f, 11.25f, 9.75f, 10.24f, 9.75f, 9f)
            curveTo(9.75f, 7.76f, 10.76f, 6.75f, 12f, 6.75f); close()
            moveTo(17f, 17f); horizontalLineTo(7f); verticalLineTo(15.5f)
            curveTo(7f, 13.83f, 10.33f, 13f, 12f, 13f); curveTo(13.67f, 13f, 17f, 13.83f, 17f, 15.5f)
            verticalLineTo(17f); close()
        }
    }

    val Crop: ImageVector by lazy {
        icon("Crop") {
            moveTo(17f, 15f); horizontalLineTo(19f); verticalLineTo(7f)
            curveTo(19f, 5.9f, 18.1f, 5f, 17f, 5f); horizontalLineTo(9f); verticalLineTo(7f)
            horizontalLineTo(17f); verticalLineTo(15f); close()
            moveTo(7f, 17f); verticalLineTo(1f); horizontalLineTo(5f); verticalLineTo(5f)
            horizontalLineTo(1f); verticalLineTo(7f); horizontalLineTo(5f); verticalLineTo(17f)
            curveTo(5f, 18.1f, 5.9f, 19f, 7f, 19f); horizontalLineTo(17f); verticalLineTo(23f)
            horizontalLineTo(19f); verticalLineTo(19f); horizontalLineTo(23f); verticalLineTo(17f)
            horizontalLineTo(7f); close()
        }
    }

    val DarkMode: ImageVector by lazy {
        icon("DarkMode") {
            moveTo(12f, 3f); curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
            curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f); curveTo(16.97f, 21f, 21f, 16.97f, 21f, 12f)
            curveTo(21f, 11.54f, 20.96f, 11.08f, 20.9f, 10.64f)
            curveTo(19.92f, 12.01f, 18.32f, 12.9f, 16.5f, 12.9f)
            curveTo(13.52f, 12.9f, 11.1f, 10.48f, 11.1f, 7.5f)
            curveTo(11.1f, 5.69f, 11.99f, 4.08f, 13.36f, 3.1f)
            curveTo(12.92f, 3.04f, 12.46f, 3f, 12f, 3f); close()
        }
    }

    val DeleteSweep: ImageVector by lazy {
        icon("DeleteSweep") {
            moveTo(15f, 16f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(15f); close()
            moveTo(15f, 8f); horizontalLineTo(22f); verticalLineTo(10f); horizontalLineTo(15f); close()
            moveTo(15f, 12f); horizontalLineTo(21f); verticalLineTo(14f); horizontalLineTo(15f); close()
            moveTo(3f, 18f); curveTo(3f, 19.1f, 3.9f, 20f, 5f, 20f); horizontalLineTo(11f)
            curveTo(12.1f, 20f, 13f, 19.1f, 13f, 18f); verticalLineTo(8f); horizontalLineTo(3f)
            verticalLineTo(18f); close()
            moveTo(14f, 5f); horizontalLineTo(11f); lineTo(10f, 4f); horizontalLineTo(6f)
            lineTo(5f, 5f); horizontalLineTo(2f); verticalLineTo(7f); horizontalLineTo(14f); close()
        }
    }

    val Deselect: ImageVector by lazy {
        icon("Deselect") {
            moveTo(3f, 13f); horizontalLineTo(5f); verticalLineTo(11f); horizontalLineTo(3f); close()
            moveTo(7f, 21f); horizontalLineTo(9f); verticalLineTo(19f); horizontalLineTo(7f); close()
            moveTo(13f, 3f); horizontalLineTo(11f); verticalLineTo(5f); horizontalLineTo(13f); close()
            moveTo(19f, 3f); verticalLineTo(5f); horizontalLineTo(21f)
            curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f); close()
            moveTo(19f, 9f); horizontalLineTo(21f); verticalLineTo(7f); horizontalLineTo(19f); close()
            moveTo(19f, 13f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(19f); close()
            moveTo(19f, 17f); horizontalLineTo(21f); verticalLineTo(15f); horizontalLineTo(19f); close()
            moveTo(15f, 5f); horizontalLineTo(17f); verticalLineTo(3f); horizontalLineTo(15f); close()
            moveTo(7f, 5f); horizontalLineTo(9f); verticalLineTo(3f); horizontalLineTo(7f); close()
            moveTo(3f, 17f); horizontalLineTo(5f); verticalLineTo(15f); horizontalLineTo(3f); close()
            moveTo(3f, 9f); horizontalLineTo(5f); verticalLineTo(7f); horizontalLineTo(3f); close()
            moveTo(11f, 21f); horizontalLineTo(13f); verticalLineTo(19f); horizontalLineTo(11f); close()
            moveTo(15f, 21f); horizontalLineTo(17f); verticalLineTo(19f); horizontalLineTo(15f); close()
            moveTo(3f, 21f); curveTo(3f, 21f, 4f, 21f, 5f, 21f); verticalLineTo(19f); horizontalLineTo(3f); close()
            moveTo(1.39f, 4.22f); lineTo(2.8f, 2.81f); lineTo(21.19f, 21.19f); lineTo(19.78f, 22.61f)
            lineTo(1.39f, 4.22f); close()
            moveTo(7f, 15f); horizontalLineTo(13.17f); lineTo(9f, 10.83f); verticalLineTo(15f); close()
        }
    }

    val Directions: ImageVector by lazy {
        icon("Directions") {
            moveTo(21.71f, 11.29f); lineTo(12.71f, 2.29f); curveTo(12.32f, 1.9f, 11.69f, 1.9f, 11.3f, 2.29f)
            lineTo(2.3f, 11.29f); curveTo(1.91f, 11.68f, 1.91f, 12.31f, 2.3f, 12.7f)
            lineTo(11.3f, 21.7f); curveTo(11.69f, 22.09f, 12.32f, 22.09f, 12.71f, 21.7f)
            lineTo(21.71f, 12.7f); curveTo(22.1f, 12.32f, 22.1f, 11.68f, 21.71f, 11.29f); close()
            moveTo(14f, 14.5f); verticalLineTo(12f); horizontalLineTo(10f); verticalLineTo(15f)
            horizontalLineTo(8f); verticalLineTo(11f); curveTo(8f, 10.45f, 8.45f, 10f, 9f, 10f)
            horizontalLineTo(14f); verticalLineTo(7.5f); lineTo(17.5f, 11f); lineTo(14f, 14.5f); close()
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            moveTo(5f, 20f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(5f); close()
            moveTo(19f, 9f); horizontalLineTo(15f); verticalLineTo(3f); horizontalLineTo(9f)
            verticalLineTo(9f); horizontalLineTo(5f); lineTo(12f, 16f); lineTo(19f, 9f); close()
        }
    }

    val EditLocationAlt: ImageVector by lazy {
        icon("EditLocationAlt") {
            moveTo(13.95f, 13f); horizontalLineTo(9f); verticalLineTo(8.05f); lineTo(15.63f, 1.37f)
            curveTo(14.52f, 1.13f, 13.3f, 1f, 12f, 1f); curveTo(7.8f, 1f, 4f, 4.22f, 4f, 9.2f)
            curveTo(4f, 12.52f, 6.45f, 16.45f, 11.34f, 20.99f)
            curveTo(11.72f, 21.34f, 12.29f, 21.34f, 12.67f, 20.99f)
            curveTo(17.56f, 16.45f, 20f, 12.52f, 20f, 9.2f)
            curveTo(20f, 8.54f, 19.91f, 7.91f, 19.76f, 7.31f); lineTo(13.95f, 13f); close()
            moveTo(11f, 11f); horizontalLineTo(13.12f); lineTo(19.28f, 4.84f); lineTo(17.16f, 2.72f)
            lineTo(11f, 8.88f); verticalLineTo(11f); close()
            moveTo(20.71f, 2f); lineTo(19.29f, 0.59f); lineTo(18.09f, 1.79f); lineTo(20.21f, 3.91f)
            lineTo(21.41f, 2.71f); curveTo(21.8f, 2.32f, 21.8f, 1.68f, 21.41f, 1.29f); close()
        }
    }

    val Error: ImageVector by lazy {
        icon("Error") {
            moveTo(12f, 2f); curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
            curveTo(2f, 17.52f, 6.48f, 22f, 12f, 22f); curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
            curveTo(22f, 6.48f, 17.52f, 2f, 12f, 2f); close()
            moveTo(13f, 17f); horizontalLineTo(11f); verticalLineTo(15f); horizontalLineTo(13f); close()
            moveTo(13f, 13f); horizontalLineTo(11f); verticalLineTo(7f); horizontalLineTo(13f); close()
        }
    }

    val ExpandLess: ImageVector by lazy {
        icon("ExpandLess") {
            moveTo(12f, 8f); lineTo(6f, 14f); lineTo(7.41f, 15.41f); lineTo(12f, 10.83f)
            lineTo(16.59f, 15.41f); lineTo(18f, 14f); close()
        }
    }

    val ExpandMore: ImageVector by lazy {
        icon("ExpandMore") {
            moveTo(16.59f, 8.59f); lineTo(12f, 13.17f); lineTo(7.41f, 8.59f); lineTo(6f, 10f)
            lineTo(12f, 16f); lineTo(18f, 10f); close()
        }
    }

    val Flag: ImageVector by lazy {
        icon("Flag") {
            moveTo(14.4f, 6f); lineTo(14f, 4f); horizontalLineTo(5f); verticalLineTo(21f)
            horizontalLineTo(7f); verticalLineTo(14f); horizontalLineTo(12.6f); lineTo(13f, 16f)
            horizontalLineTo(20f); verticalLineTo(6f); close()
        }
    }

    val OutlinedFlag: ImageVector by lazy {
        icon("OutlinedFlag") {
            moveTo(14f, 6f); lineTo(13f, 4f); horizontalLineTo(5f); verticalLineTo(21f)
            horizontalLineTo(7f); verticalLineTo(14f); horizontalLineTo(12f); lineTo(13f, 16f)
            horizontalLineTo(20f); verticalLineTo(6f); horizontalLineTo(14f); close()
            moveTo(18f, 14f); horizontalLineTo(14f); lineTo(13f, 12f); horizontalLineTo(7f)
            verticalLineTo(6f); horizontalLineTo(12f); lineTo(13f, 8f); horizontalLineTo(18f)
            verticalLineTo(14f); close()
        }
    }

    val FlashOff: ImageVector by lazy {
        icon("FlashOff") {
            moveTo(3.27f, 3f); lineTo(2f, 4.27f); lineTo(7f, 9.27f); verticalLineTo(13f)
            horizontalLineTo(10f); verticalLineTo(22f); lineTo(13.58f, 15.86f); lineTo(17.73f, 20f)
            lineTo(19f, 18.73f); lineTo(3.27f, 3f); close()
            moveTo(17f, 10f); horizontalLineTo(13f); lineTo(17f, 2f); horizontalLineTo(7f)
            verticalLineTo(4.18f); lineTo(15.46f, 12.64f); lineTo(17f, 10f); close()
        }
    }

    val FlashOn: ImageVector by lazy {
        icon("FlashOn") {
            moveTo(7f, 2f); verticalLineTo(13f); horizontalLineTo(10f); verticalLineTo(22f)
            lineTo(17f, 10f); horizontalLineTo(13f); lineTo(17f, 2f); close()
        }
    }

    val FolderOpen: ImageVector by lazy {
        icon("FolderOpen") {
            moveTo(20f, 6f); horizontalLineTo(12f); lineTo(10f, 4f); horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f); verticalLineTo(18f)
            curveTo(2.01f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f); close()
            moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(8f)
            horizontalLineTo(20f); verticalLineTo(18f); close()
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            moveTo(13f, 3f); curveTo(8.03f, 3f, 4f, 7.03f, 4f, 12f); horizontalLineTo(1f)
            lineTo(4.89f, 15.89f); lineTo(4.96f, 16.03f); lineTo(9f, 12f); horizontalLineTo(6f)
            curveTo(6f, 8.13f, 9.13f, 5f, 13f, 5f); curveTo(16.87f, 5f, 20f, 8.13f, 20f, 12f)
            curveTo(20f, 15.87f, 16.87f, 19f, 13f, 19f); curveTo(11.07f, 19f, 9.32f, 18.21f, 8.06f, 16.94f)
            lineTo(6.64f, 18.36f); curveTo(8.27f, 19.99f, 10.51f, 21f, 13f, 21f)
            curveTo(17.97f, 21f, 22f, 16.97f, 22f, 12f); curveTo(22f, 7.03f, 17.97f, 3f, 13f, 3f); close()
            moveTo(12f, 8f); verticalLineTo(13f); lineTo(16.28f, 15.54f); lineTo(17f, 14.33f)
            lineTo(13.5f, 12.25f); verticalLineTo(8f); horizontalLineTo(12f); close()
        }
    }

    val Key: ImageVector by lazy {
        icon("Key") {
            moveTo(21f, 10f); horizontalLineTo(12.65f)
            curveTo(11.83f, 7.67f, 9.61f, 6f, 7f, 6f); curveTo(3.69f, 6f, 1f, 8.69f, 1f, 12f)
            curveTo(1f, 15.31f, 3.69f, 18f, 7f, 18f); curveTo(9.61f, 18f, 11.83f, 16.33f, 12.65f, 14f)
            horizontalLineTo(17f); verticalLineTo(18f); horizontalLineTo(21f); verticalLineTo(14f)
            horizontalLineTo(23f); verticalLineTo(10f); horizontalLineTo(21f); close()
            moveTo(7f, 14f); curveTo(5.9f, 14f, 5f, 13.1f, 5f, 12f)
            curveTo(5f, 10.9f, 5.9f, 10f, 7f, 10f); curveTo(8.1f, 10f, 9f, 10.9f, 9f, 12f)
            curveTo(9f, 13.1f, 8.1f, 14f, 7f, 14f); close()
        }
    }

    val Layers: ImageVector by lazy {
        icon("Layers") {
            moveTo(11.99f, 18.54f); lineTo(4.62f, 12.81f); lineTo(3f, 14.07f)
            lineTo(12f, 21.07f); lineTo(21f, 14.07f); lineTo(19.37f, 12.8f)
            lineTo(11.99f, 18.54f); close()
            moveTo(12f, 16f); lineTo(19.36f, 10.27f); lineTo(21f, 9f)
            lineTo(12f, 2f); lineTo(3f, 9f); lineTo(4.63f, 10.27f)
            lineTo(12f, 16f); close()
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            moveTo(18f, 8f); horizontalLineTo(17f); verticalLineTo(6f)
            curveTo(17f, 3.24f, 14.76f, 1f, 12f, 1f); curveTo(9.24f, 1f, 7f, 3.24f, 7f, 6f)
            verticalLineTo(8f); horizontalLineTo(6f); curveTo(4.9f, 8f, 4f, 8.9f, 4f, 10f)
            verticalLineTo(20f); curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f); horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f); verticalLineTo(10f)
            curveTo(20f, 8.9f, 19.1f, 8f, 18f, 8f); close()
            moveTo(12f, 17f); curveTo(10.9f, 17f, 10f, 16.1f, 10f, 15f)
            curveTo(10f, 13.9f, 10.9f, 13f, 12f, 13f); curveTo(13.1f, 13f, 14f, 13.9f, 14f, 15f)
            curveTo(14f, 16.1f, 13.1f, 17f, 12f, 17f); close()
            moveTo(15.1f, 8f); horizontalLineTo(8.9f); verticalLineTo(6f)
            curveTo(8.9f, 4.29f, 10.29f, 2.9f, 12f, 2.9f); curveTo(13.71f, 2.9f, 15.1f, 4.29f, 15.1f, 6f)
            verticalLineTo(8f); close()
        }
    }

    val LightMode: ImageVector by lazy {
        icon("LightMode") {
            moveTo(12f, 7f); curveTo(9.24f, 7f, 7f, 9.24f, 7f, 12f)
            curveTo(7f, 14.76f, 9.24f, 17f, 12f, 17f); curveTo(14.76f, 17f, 17f, 14.76f, 17f, 12f)
            curveTo(17f, 9.24f, 14.76f, 7f, 12f, 7f); close()
            moveTo(2f, 13f); horizontalLineTo(4f); curveTo(4.55f, 13f, 5f, 12.55f, 5f, 12f)
            curveTo(5f, 11.45f, 4.55f, 11f, 4f, 11f); horizontalLineTo(2f)
            curveTo(1.45f, 11f, 1f, 11.45f, 1f, 12f); curveTo(1f, 12.55f, 1.45f, 13f, 2f, 13f); close()
            moveTo(20f, 13f); horizontalLineTo(22f); curveTo(22.55f, 13f, 23f, 12.55f, 23f, 12f)
            curveTo(23f, 11.45f, 22.55f, 11f, 22f, 11f); horizontalLineTo(20f)
            curveTo(19.45f, 11f, 19f, 11.45f, 19f, 12f); curveTo(19f, 12.55f, 19.45f, 13f, 20f, 13f); close()
            moveTo(11f, 2f); verticalLineTo(4f); curveTo(11f, 4.55f, 11.45f, 5f, 12f, 5f)
            curveTo(12.55f, 5f, 13f, 4.55f, 13f, 4f); verticalLineTo(2f)
            curveTo(13f, 1.45f, 12.55f, 1f, 12f, 1f); curveTo(11.45f, 1f, 11f, 1.45f, 11f, 2f); close()
            moveTo(11f, 20f); verticalLineTo(22f); curveTo(11f, 22.55f, 11.45f, 23f, 12f, 23f)
            curveTo(12.55f, 23f, 13f, 22.55f, 13f, 22f); verticalLineTo(20f)
            curveTo(13f, 19.45f, 12.55f, 19f, 12f, 19f); curveTo(11.45f, 19f, 11f, 19.45f, 11f, 20f); close()
            moveTo(5.99f, 4.58f); lineTo(4.58f, 5.99f); lineTo(5.64f, 7.05f); lineTo(7.05f, 5.64f); close()
            moveTo(18.36f, 16.95f); lineTo(16.95f, 18.36f); lineTo(18.01f, 19.42f); lineTo(19.42f, 18.01f); close()
            moveTo(19.42f, 5.99f); lineTo(18.01f, 4.58f); lineTo(16.95f, 5.64f); lineTo(18.36f, 7.05f); close()
            moveTo(7.05f, 18.36f); lineTo(5.64f, 16.95f); lineTo(4.58f, 18.01f); lineTo(5.99f, 19.42f); close()
        }
    }

    val Luggage: ImageVector by lazy {
        icon("Luggage") {
            moveTo(17f, 6f); horizontalLineTo(15f); verticalLineTo(3f)
            curveTo(15f, 2.45f, 14.55f, 2f, 14f, 2f); horizontalLineTo(10f)
            curveTo(9.45f, 2f, 9f, 2.45f, 9f, 3f); verticalLineTo(6f); horizontalLineTo(7f)
            curveTo(5.9f, 6f, 5f, 6.9f, 5f, 8f); verticalLineTo(19f)
            curveTo(5f, 20.1f, 5.9f, 21f, 7f, 21f); curveTo(7f, 21.55f, 7.45f, 22f, 8f, 22f)
            curveTo(8.55f, 22f, 9f, 21.55f, 9f, 21f); horizontalLineTo(15f)
            curveTo(15f, 21.55f, 15.45f, 22f, 16f, 22f); curveTo(16.55f, 22f, 17f, 21.55f, 17f, 21f)
            curveTo(18.1f, 21f, 19f, 20.1f, 19f, 19f); verticalLineTo(8f)
            curveTo(19f, 6.9f, 18.1f, 6f, 17f, 6f); close()
            moveTo(10.5f, 3.5f); horizontalLineTo(13.5f); verticalLineTo(6f); horizontalLineTo(10.5f); close()
            moveTo(9.5f, 18f); horizontalLineTo(8f); verticalLineTo(9f); horizontalLineTo(9.5f); close()
            moveTo(12.75f, 18f); horizontalLineTo(11.25f); verticalLineTo(9f); horizontalLineTo(12.75f); close()
            moveTo(16f, 18f); horizontalLineTo(14.5f); verticalLineTo(9f); horizontalLineTo(16f); close()
        }
    }

    val MergeType: ImageVector by lazy {
        icon("MergeType") {
            moveTo(17f, 20.41f); lineTo(18.41f, 19f); lineTo(15f, 15.59f); lineTo(13.59f, 17f); close()
            moveTo(7.5f, 8f); horizontalLineTo(11f); verticalLineTo(13.59f); lineTo(5.59f, 19f)
            lineTo(7f, 20.41f); lineTo(13f, 14.41f); verticalLineTo(8f); horizontalLineTo(16.5f)
            lineTo(12f, 3.5f); close()
        }
    }

    val Mic: ImageVector by lazy {
        icon("Mic") {
            moveTo(12f, 14f); curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f); verticalLineTo(5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f); curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
            verticalLineTo(11f); curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f); close()
            moveTo(17.3f, 11f); curveTo(17.3f, 14f, 14.76f, 16.1f, 12f, 16.1f)
            curveTo(9.24f, 16.1f, 6.7f, 14f, 6.7f, 11f); horizontalLineTo(5f)
            curveTo(5f, 14.41f, 7.72f, 17.23f, 11f, 17.72f); verticalLineTo(21f); horizontalLineTo(13f)
            verticalLineTo(17.72f); curveTo(16.28f, 17.23f, 19f, 14.41f, 19f, 11f); horizontalLineTo(17.3f); close()
        }
    }

    val MicOff: ImageVector by lazy {
        icon("MicOff") {
            moveTo(19f, 11f); horizontalLineTo(17.3f); curveTo(17.3f, 11.74f, 17.14f, 12.43f, 16.87f, 13.05f)
            lineTo(18.1f, 14.28f); curveTo(18.66f, 13.3f, 19f, 12.19f, 19f, 11f); close()
            moveTo(14.98f, 11.17f); curveTo(14.98f, 11.11f, 15f, 11.06f, 15f, 11f); verticalLineTo(5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f); curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
            verticalLineTo(5.18f); lineTo(14.98f, 11.17f); close()
            moveTo(4.27f, 3f); lineTo(3f, 4.27f); lineTo(9.01f, 10.28f); verticalLineTo(11f)
            curveTo(9.01f, 12.66f, 10.35f, 14f, 12f, 14f); curveTo(12.22f, 14f, 12.44f, 13.97f, 12.65f, 13.92f)
            lineTo(14.31f, 15.58f); curveTo(13.6f, 15.91f, 12.81f, 16.1f, 12f, 16.1f)
            curveTo(9.24f, 16.1f, 6.7f, 14f, 6.7f, 11f); horizontalLineTo(5f)
            curveTo(5f, 14.41f, 7.72f, 17.23f, 11f, 17.72f); verticalLineTo(21f); horizontalLineTo(13f)
            verticalLineTo(17.72f); curveTo(13.91f, 17.59f, 14.77f, 17.27f, 15.54f, 16.82f)
            lineTo(19.73f, 21f); lineTo(21f, 19.73f); lineTo(4.27f, 3f); close()
        }
    }

    val MyLocation: ImageVector by lazy {
        icon("MyLocation") {
            moveTo(12f, 8f); curveTo(9.79f, 8f, 8f, 9.79f, 8f, 12f)
            curveTo(8f, 14.21f, 9.79f, 16f, 12f, 16f); curveTo(14.21f, 16f, 16f, 14.21f, 16f, 12f)
            curveTo(16f, 9.79f, 14.21f, 8f, 12f, 8f); close()
            moveTo(20.94f, 11f); curveTo(20.48f, 6.83f, 17.17f, 3.52f, 13f, 3.06f)
            verticalLineTo(1f); horizontalLineTo(11f); verticalLineTo(3.06f)
            curveTo(6.83f, 3.52f, 3.52f, 6.83f, 3.06f, 11f); horizontalLineTo(1f); verticalLineTo(13f)
            horizontalLineTo(3.06f); curveTo(3.52f, 17.17f, 6.83f, 20.48f, 11f, 20.94f); verticalLineTo(23f)
            horizontalLineTo(13f); verticalLineTo(20.94f); curveTo(17.17f, 20.48f, 20.48f, 17.17f, 20.94f, 13f)
            horizontalLineTo(23f); verticalLineTo(11f); horizontalLineTo(20.94f); close()
            moveTo(12f, 19f); curveTo(8.13f, 19f, 5f, 15.87f, 5f, 12f)
            curveTo(5f, 8.13f, 8.13f, 5f, 12f, 5f); curveTo(15.87f, 5f, 19f, 8.13f, 19f, 12f)
            curveTo(19f, 15.87f, 15.87f, 19f, 12f, 19f); close()
        }
    }

    val Navigation: ImageVector by lazy {
        icon("Navigation") {
            moveTo(12f, 2f); lineTo(4.5f, 20.29f); lineTo(5.21f, 21f); lineTo(12f, 18f)
            lineTo(18.79f, 21f); lineTo(19.5f, 20.29f); close()
        }
    }

    val NotificationsOff: ImageVector by lazy {
        icon("NotificationsOff") {
            moveTo(20f, 18.69f); lineTo(7.84f, 6.14f); lineTo(5.27f, 3.49f); lineTo(4f, 4.76f)
            lineTo(6.8f, 7.56f); verticalLineTo(11f); curveTo(6.8f, 13.72f, 5f, 16.03f, 4f, 17f)
            horizontalLineTo(17.73f); lineTo(19.73f, 19f); lineTo(20f, 18.69f); close()
            moveTo(12f, 22f); curveTo(13.11f, 22f, 14f, 21.11f, 14f, 20f); horizontalLineTo(10f)
            curveTo(10f, 21.11f, 10.89f, 22f, 12f, 22f); close()
            moveTo(18f, 14.68f); verticalLineTo(11f); curveTo(18f, 7.93f, 16.36f, 5.36f, 13.5f, 4.68f)
            verticalLineTo(4f); curveTo(13.5f, 3.17f, 12.83f, 2.5f, 12f, 2.5f)
            curveTo(11.17f, 2.5f, 10.5f, 3.17f, 10.5f, 4f); verticalLineTo(4.68f)
            curveTo(10.16f, 4.76f, 9.83f, 4.88f, 9.52f, 5.02f); lineTo(18f, 14.68f); close()
        }
    }

    val OpenInNew: ImageVector by lazy {
        icon("OpenInNew", autoMirror = true) {
            moveTo(19f, 19f); horizontalLineTo(5f); verticalLineTo(5f); horizontalLineTo(12f); verticalLineTo(3f)
            horizontalLineTo(5f); curveTo(3.89f, 3f, 3f, 3.9f, 3f, 5f); verticalLineTo(19f)
            curveTo(3f, 20.1f, 3.89f, 21f, 5f, 21f); horizontalLineTo(19f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); verticalLineTo(12f); horizontalLineTo(19f)
            verticalLineTo(19f); close()
            moveTo(14f, 3f); verticalLineTo(5f); horizontalLineTo(17.59f); lineTo(7.76f, 14.83f)
            lineTo(9.17f, 16.24f); lineTo(19f, 6.41f); verticalLineTo(10f); horizontalLineTo(21f)
            verticalLineTo(3f); horizontalLineTo(14f); close()
        }
    }

    val QrCodeScanner: ImageVector by lazy {
        icon("QrCodeScanner") {
            moveTo(9.5f, 6.5f); verticalLineTo(9.5f); horizontalLineTo(6.5f); verticalLineTo(6.5f); horizontalLineTo(9.5f)
            moveTo(11f, 5f); horizontalLineTo(5f); verticalLineTo(11f); horizontalLineTo(11f); verticalLineTo(5f); close()
            moveTo(9.5f, 14.5f); verticalLineTo(17.5f); horizontalLineTo(6.5f); verticalLineTo(14.5f); horizontalLineTo(9.5f)
            moveTo(11f, 13f); horizontalLineTo(5f); verticalLineTo(19f); horizontalLineTo(11f); verticalLineTo(13f); close()
            moveTo(17.5f, 6.5f); verticalLineTo(9.5f); horizontalLineTo(14.5f); verticalLineTo(6.5f); horizontalLineTo(17.5f)
            moveTo(19f, 5f); horizontalLineTo(13f); verticalLineTo(11f); horizontalLineTo(19f); verticalLineTo(5f); close()
            moveTo(13f, 13f); horizontalLineTo(14.5f); verticalLineTo(14.5f); horizontalLineTo(13f); close()
            moveTo(14.5f, 14.5f); horizontalLineTo(16f); verticalLineTo(16f); horizontalLineTo(14.5f); close()
            moveTo(16f, 13f); horizontalLineTo(17.5f); verticalLineTo(14.5f); horizontalLineTo(16f); close()
            moveTo(13f, 16f); horizontalLineTo(14.5f); verticalLineTo(17.5f); horizontalLineTo(13f); close()
            moveTo(14.5f, 17.5f); horizontalLineTo(16f); verticalLineTo(19f); horizontalLineTo(14.5f); close()
            moveTo(16f, 16f); horizontalLineTo(17.5f); verticalLineTo(17.5f); horizontalLineTo(16f); close()
            moveTo(17.5f, 14.5f); horizontalLineTo(19f); verticalLineTo(16f); horizontalLineTo(17.5f); close()
            moveTo(17.5f, 17.5f); horizontalLineTo(19f); verticalLineTo(19f); horizontalLineTo(17.5f); close()
            moveTo(22f, 7f); horizontalLineTo(20f); verticalLineTo(4f); horizontalLineTo(17f); verticalLineTo(2f)
            horizontalLineTo(22f); close()
            moveTo(22f, 22f); verticalLineTo(17f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(17f)
            verticalLineTo(22f); close()
            moveTo(2f, 22f); horizontalLineTo(7f); verticalLineTo(20f); horizontalLineTo(4f); verticalLineTo(17f)
            horizontalLineTo(2f); close()
            moveTo(2f, 2f); verticalLineTo(7f); horizontalLineTo(4f); verticalLineTo(4f); horizontalLineTo(7f)
            verticalLineTo(2f); close()
        }
    }

    val Remove: ImageVector by lazy {
        icon("Remove") {
            moveTo(19f, 13f); horizontalLineTo(5f); verticalLineTo(11f); horizontalLineTo(19f); verticalLineTo(13f); close()
        }
    }

    val Schedule: ImageVector by lazy {
        icon("Schedule") {
            moveTo(11.99f, 2f); curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f)
            curveTo(2f, 17.52f, 6.47f, 22f, 11.99f, 22f); curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
            curveTo(22f, 6.48f, 17.52f, 2f, 11.99f, 2f); close()
            moveTo(12f, 20f); curveTo(7.58f, 20f, 4f, 16.42f, 4f, 12f)
            curveTo(4f, 7.58f, 7.58f, 4f, 12f, 4f); curveTo(16.42f, 4f, 20f, 7.58f, 20f, 12f)
            curveTo(20f, 16.42f, 16.42f, 20f, 12f, 20f); close()
            moveTo(12.5f, 7f); horizontalLineTo(11f); verticalLineTo(13f); lineTo(16.25f, 16.15f)
            lineTo(17f, 14.92f); lineTo(12.5f, 12.25f); verticalLineTo(7f); close()
        }
    }

    val SelectAll: ImageVector by lazy {
        icon("SelectAll") {
            moveTo(3f, 5f); horizontalLineTo(5f); verticalLineTo(3f); curveTo(3.9f, 3f, 3f, 3.9f, 3f, 5f); close()
            moveTo(3f, 13f); horizontalLineTo(5f); verticalLineTo(11f); horizontalLineTo(3f); close()
            moveTo(7f, 21f); horizontalLineTo(9f); verticalLineTo(19f); horizontalLineTo(7f); close()
            moveTo(3f, 9f); horizontalLineTo(5f); verticalLineTo(7f); horizontalLineTo(3f); close()
            moveTo(13f, 3f); horizontalLineTo(11f); verticalLineTo(5f); horizontalLineTo(13f); close()
            moveTo(19f, 3f); verticalLineTo(5f); horizontalLineTo(21f); curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f); close()
            moveTo(5f, 21f); verticalLineTo(19f); horizontalLineTo(3f); curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f); close()
            moveTo(3f, 17f); horizontalLineTo(5f); verticalLineTo(15f); horizontalLineTo(3f); close()
            moveTo(9f, 3f); horizontalLineTo(7f); verticalLineTo(5f); horizontalLineTo(9f); close()
            moveTo(11f, 21f); horizontalLineTo(13f); verticalLineTo(19f); horizontalLineTo(11f); close()
            moveTo(19f, 13f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(19f); close()
            moveTo(19f, 21f); curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); horizontalLineTo(19f); close()
            moveTo(19f, 9f); horizontalLineTo(21f); verticalLineTo(7f); horizontalLineTo(19f); close()
            moveTo(19f, 17f); horizontalLineTo(21f); verticalLineTo(15f); horizontalLineTo(19f); close()
            moveTo(15f, 21f); horizontalLineTo(17f); verticalLineTo(19f); horizontalLineTo(15f); close()
            moveTo(15f, 5f); horizontalLineTo(17f); verticalLineTo(3f); horizontalLineTo(15f); close()
            moveTo(7f, 17f); horizontalLineTo(17f); verticalLineTo(7f); horizontalLineTo(7f); verticalLineTo(17f); close()
            moveTo(9f, 9f); horizontalLineTo(15f); verticalLineTo(15f); horizontalLineTo(9f); verticalLineTo(9f); close()
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("SkipNext") {
            moveTo(6f, 18f); lineTo(14.5f, 12f); lineTo(6f, 6f); verticalLineTo(18f); close()
            moveTo(16f, 6f); verticalLineTo(18f); horizontalLineTo(18f); verticalLineTo(6f); horizontalLineTo(16f); close()
        }
    }

    val SkipPrevious: ImageVector by lazy {
        icon("SkipPrevious") {
            moveTo(6f, 6f); horizontalLineTo(8f); verticalLineTo(18f); horizontalLineTo(6f); close()
            moveTo(9.5f, 12f); lineTo(18f, 18f); verticalLineTo(6f); close()
        }
    }

    val TipsAndUpdates: ImageVector by lazy {
        icon("TipsAndUpdates") {
            moveTo(7f, 20f); horizontalLineTo(11f); verticalLineTo(21f)
            curveTo(11f, 21.55f, 10.55f, 22f, 10f, 22f); horizontalLineTo(8f)
            curveTo(7.45f, 22f, 7f, 21.55f, 7f, 21f); verticalLineTo(20f); close()
            moveTo(5f, 19f); horizontalLineTo(13f); verticalLineTo(17f); horizontalLineTo(5f); close()
            moveTo(16.5f, 9.5f); curveTo(16.5f, 13.32f, 13.84f, 15.36f, 12.73f, 16f)
            horizontalLineTo(5.27f); curveTo(4.16f, 15.36f, 1.5f, 13.32f, 1.5f, 9.5f)
            curveTo(1.5f, 5.36f, 4.86f, 2f, 9f, 2f); curveTo(13.14f, 2f, 16.5f, 5.36f, 16.5f, 9.5f); close()
            moveTo(21.37f, 7.37f); lineTo(20f, 8f); lineTo(21.37f, 8.63f); lineTo(22f, 10f)
            lineTo(22.63f, 8.63f); lineTo(24f, 8f); lineTo(22.63f, 7.37f); lineTo(22f, 6f); close()
            moveTo(19f, 6f); lineTo(19.94f, 3.94f); lineTo(22f, 3f); lineTo(19.94f, 2.06f)
            lineTo(19f, 0f); lineTo(18.06f, 2.06f); lineTo(16f, 3f); lineTo(18.06f, 3.94f); close()
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            moveTo(3f, 17f); verticalLineTo(19f); horizontalLineTo(9f); verticalLineTo(17f); horizontalLineTo(3f); close()
            moveTo(3f, 5f); verticalLineTo(7f); horizontalLineTo(13f); verticalLineTo(5f); horizontalLineTo(3f); close()
            moveTo(13f, 21f); verticalLineTo(19f); horizontalLineTo(21f); verticalLineTo(17f); horizontalLineTo(13f)
            verticalLineTo(15f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(13f); close()
            moveTo(7f, 9f); verticalLineTo(11f); horizontalLineTo(3f); verticalLineTo(13f); horizontalLineTo(7f)
            verticalLineTo(15f); horizontalLineTo(9f); verticalLineTo(9f); horizontalLineTo(7f); close()
            moveTo(21f, 13f); verticalLineTo(11f); horizontalLineTo(11f); verticalLineTo(13f); horizontalLineTo(21f); close()
            moveTo(15f, 9f); horizontalLineTo(17f); verticalLineTo(7f); horizontalLineTo(21f); verticalLineTo(5f)
            horizontalLineTo(17f); verticalLineTo(3f); horizontalLineTo(15f); verticalLineTo(9f); close()
        }
    }

    val Undo: ImageVector by lazy {
        icon("Undo", autoMirror = true) {
            moveTo(12.5f, 8f); curveTo(9.85f, 8f, 7.45f, 8.99f, 5.6f, 10.6f); lineTo(2f, 7f)
            verticalLineTo(16f); horizontalLineTo(11f); lineTo(7.38f, 12.38f)
            curveTo(8.77f, 11.22f, 10.54f, 10.5f, 12.5f, 10.5f)
            curveTo(16.04f, 10.5f, 19.05f, 12.81f, 20.1f, 16f); lineTo(22.47f, 15.22f)
            curveTo(21.08f, 11.03f, 17.15f, 8f, 12.5f, 8f); close()
        }
    }

    val Upload: ImageVector by lazy {
        icon("Upload") {
            moveTo(5f, 20f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(5f); close()
            moveTo(5f, 10f); horizontalLineTo(9f); verticalLineTo(16f); horizontalLineTo(15f)
            verticalLineTo(10f); horizontalLineTo(19f); lineTo(12f, 3f); lineTo(5f, 10f); close()
        }
    }

    val ViewWeek: ImageVector by lazy {
        icon("ViewWeek") {
            moveTo(21f, 4f); horizontalLineTo(3f); curveTo(1.9f, 4f, 1f, 4.9f, 1f, 6f)
            verticalLineTo(18f); curveTo(1f, 19.1f, 1.9f, 20f, 3f, 20f); horizontalLineTo(21f)
            curveTo(22.1f, 20f, 23f, 19.1f, 23f, 18f); verticalLineTo(6f)
            curveTo(23f, 4.9f, 22.1f, 4f, 21f, 4f); close()
            moveTo(8f, 18f); horizontalLineTo(3f); verticalLineTo(6f); horizontalLineTo(8f); close()
            moveTo(14.5f, 18f); horizontalLineTo(9.5f); verticalLineTo(6f); horizontalLineTo(14.5f); close()
            moveTo(21f, 18f); horizontalLineTo(16f); verticalLineTo(6f); horizontalLineTo(21f); close()
        }
    }

    val Visibility: ImageVector by lazy {
        icon("Visibility") {
            moveTo(12f, 4.5f); curveTo(7f, 4.5f, 2.73f, 7.61f, 1f, 12f)
            curveTo(2.73f, 16.39f, 7f, 19.5f, 12f, 19.5f); curveTo(17f, 19.5f, 21.27f, 16.39f, 23f, 12f)
            curveTo(21.27f, 7.61f, 17f, 4.5f, 12f, 4.5f); close()
            moveTo(12f, 17f); curveTo(9.24f, 17f, 7f, 14.76f, 7f, 12f)
            curveTo(7f, 9.24f, 9.24f, 7f, 12f, 7f); curveTo(14.76f, 7f, 17f, 9.24f, 17f, 12f)
            curveTo(17f, 14.76f, 14.76f, 17f, 12f, 17f); close()
            moveTo(12f, 9f); curveTo(10.34f, 9f, 9f, 10.34f, 9f, 12f)
            curveTo(9f, 13.66f, 10.34f, 15f, 12f, 15f); curveTo(13.66f, 15f, 15f, 13.66f, 15f, 12f)
            curveTo(15f, 10.34f, 13.66f, 9f, 12f, 9f); close()
        }
    }

    val VisibilityOff: ImageVector by lazy {
        icon("VisibilityOff") {
            moveTo(12f, 7f); curveTo(14.76f, 7f, 17f, 9.24f, 17f, 12f)
            curveTo(17f, 12.65f, 16.87f, 13.26f, 16.64f, 13.83f); lineTo(19.56f, 16.75f)
            curveTo(21.07f, 15.49f, 22.26f, 13.86f, 22.99f, 12f)
            curveTo(21.26f, 7.61f, 16.99f, 4.5f, 11.99f, 4.5f)
            curveTo(10.59f, 4.5f, 9.25f, 4.75f, 8.01f, 5.2f); lineTo(10.17f, 7.36f)
            curveTo(10.74f, 7.13f, 11.35f, 7f, 12f, 7f); close()
            moveTo(2f, 4.27f); lineTo(4.28f, 6.55f); lineTo(4.74f, 7.01f)
            curveTo(3.08f, 8.3f, 1.78f, 10.02f, 1f, 12f)
            curveTo(2.73f, 16.39f, 7f, 19.5f, 12f, 19.5f)
            curveTo(13.55f, 19.5f, 15.03f, 19.2f, 16.38f, 18.66f); lineTo(16.8f, 19.08f)
            lineTo(19.73f, 22f); lineTo(21f, 20.73f); lineTo(3.27f, 3f); lineTo(2f, 4.27f); close()
            moveTo(7.53f, 9.8f); lineTo(9.08f, 11.35f); curveTo(9.03f, 11.56f, 9f, 11.78f, 9f, 12f)
            curveTo(9f, 13.66f, 10.34f, 15f, 12f, 15f); curveTo(12.22f, 15f, 12.44f, 14.97f, 12.65f, 14.92f)
            lineTo(14.2f, 16.47f); curveTo(13.53f, 16.8f, 12.79f, 17f, 12f, 17f)
            curveTo(9.24f, 17f, 7f, 14.76f, 7f, 12f); curveTo(7f, 11.21f, 7.2f, 10.47f, 7.53f, 9.8f); close()
        }
    }

    val VolumeOff: ImageVector by lazy {
        icon("VolumeOff", autoMirror = true) {
            moveTo(16.5f, 12f); curveTo(16.5f, 10.23f, 15.48f, 8.71f, 14f, 7.97f); verticalLineTo(10.18f)
            lineTo(16.45f, 12.63f); curveTo(16.48f, 12.43f, 16.5f, 12.22f, 16.5f, 12f); close()
            moveTo(19f, 12f); curveTo(19f, 12.94f, 18.8f, 13.82f, 18.46f, 14.64f); lineTo(19.97f, 16.15f)
            curveTo(20.63f, 14.91f, 21f, 13.5f, 21f, 12f)
            curveTo(21f, 7.72f, 18.01f, 4.14f, 14f, 3.23f); verticalLineTo(5.29f)
            curveTo(16.89f, 6.15f, 19f, 8.83f, 19f, 12f); close()
            moveTo(4.27f, 3f); lineTo(3f, 4.27f); lineTo(7.73f, 9f); horizontalLineTo(3f)
            verticalLineTo(15f); horizontalLineTo(7f); lineTo(12f, 20f); verticalLineTo(13.27f)
            lineTo(16.25f, 17.52f); curveTo(15.58f, 18.04f, 14.83f, 18.45f, 14f, 18.7f)
            verticalLineTo(20.76f); curveTo(15.38f, 20.45f, 16.63f, 19.81f, 17.69f, 18.95f)
            lineTo(19.73f, 21f); lineTo(21f, 19.73f); lineTo(12f, 10.73f); lineTo(4.27f, 3f); close()
            moveTo(12f, 4f); lineTo(9.91f, 6.09f); lineTo(12f, 8.18f); verticalLineTo(4f); close()
        }
    }

    val VolumeUp: ImageVector by lazy {
        icon("VolumeUp", autoMirror = true) {
            moveTo(3f, 9f); verticalLineTo(15f); horizontalLineTo(7f); lineTo(12f, 20f)
            verticalLineTo(4f); lineTo(7f, 9f); horizontalLineTo(3f); close()
            moveTo(16.5f, 12f); curveTo(16.5f, 10.23f, 15.48f, 8.71f, 14f, 7.97f); verticalLineTo(16.02f)
            curveTo(15.48f, 15.29f, 16.5f, 13.77f, 16.5f, 12f); close()
            moveTo(14f, 3.23f); verticalLineTo(5.29f); curveTo(16.89f, 6.15f, 19f, 8.83f, 19f, 12f)
            curveTo(19f, 15.17f, 16.89f, 17.85f, 14f, 18.71f); verticalLineTo(20.77f)
            curveTo(18.01f, 19.86f, 21f, 16.28f, 21f, 12f); curveTo(21f, 7.72f, 18.01f, 4.14f, 14f, 3.23f); close()
        }
    }

    val Flag: ImageVector by lazy {
        icon("Flag") {
            moveTo(14.4f, 6f); lineTo(14f, 4f); horizontalLineTo(5f); verticalLineTo(21f); horizontalLineTo(7f)
            verticalLineTo(14f); horizontalLineTo(12.6f); lineTo(13f, 16f); horizontalLineTo(20f); verticalLineTo(6f)
            horizontalLineTo(14.4f); close()
        }
    }

    val OutlinedFlag: ImageVector by lazy {
        icon("OutlinedFlag") {
            moveTo(14f, 6f); lineTo(13.6f, 4f); horizontalLineTo(5f); verticalLineTo(21f); horizontalLineTo(7f)
            verticalLineTo(14f); horizontalLineTo(12.4f); lineTo(12.8f, 16f); horizontalLineTo(20f); verticalLineTo(6f)
            horizontalLineTo(14f); close()
            moveTo(18f, 14f); horizontalLineTo(14.4f); lineTo(14f, 12f); horizontalLineTo(7f); verticalLineTo(6f)
            horizontalLineTo(12.2f); lineTo(12.6f, 8f); horizontalLineTo(18f); verticalLineTo(14f); close()
        }
    }
}
