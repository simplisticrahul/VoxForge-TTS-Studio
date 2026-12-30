package com.voxforge.studio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object VoxIcons {
    private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    val Play: ImageVector by lazy {
        strokeIcon("Play") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7f, 4.5f)
                lineTo(19f, 12f)
                lineTo(7f, 19.5f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        strokeIcon("Pause") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 5f); horizontalLineTo(10f); verticalLineTo(19f); horizontalLineTo(6f); close()
                moveTo(14f, 5f); horizontalLineTo(18f); verticalLineTo(19f); horizontalLineTo(14f); close()
            }
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 5f); verticalLineTo(19f)
                moveTo(5f, 12f); horizontalLineTo(19f)
            }
        }
    }

    val Create: ImageVector by lazy {
        strokeIcon("Create") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(4f, 12f); horizontalLineTo(16f)
                moveTo(4f, 17f); horizontalLineTo(12f)
            }
        }
    }

    val Spark: ImageVector by lazy {
        strokeIcon("Spark") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f); lineTo(14.6f, 9.4f); lineTo(21f, 12f); lineTo(14.6f, 14.6f)
                lineTo(12f, 21f); lineTo(9.4f, 14.6f); lineTo(3f, 12f); lineTo(9.4f, 9.4f); close()
            }
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 7f); lineTo(9f, 7f); lineTo(11f, 9f); lineTo(21f, 9f)
                lineTo(21f, 19f); lineTo(3f, 19f); close()
            }
        }
    }

    val Mic: ImageVector by lazy {
        strokeIcon("Mic") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9f, 5f); curveTo(9f, 3.3f, 10.3f, 2f, 12f, 2f); curveTo(13.7f, 2f, 15f, 3.3f, 15f, 5f)
                verticalLineTo(11f); curveTo(15f, 12.7f, 13.7f, 14f, 12f, 14f); curveTo(10.3f, 14f, 9f, 12.7f, 9f, 11f); close()
                moveTo(5f, 11f); curveTo(5f, 14.9f, 8.1f, 18f, 12f, 18f); curveTo(15.9f, 18f, 19f, 14.9f, 19f, 11f)
                moveTo(12f, 18f); verticalLineTo(22f)
                moveTo(9f, 22f); horizontalLineTo(15f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(9f, 7f); verticalLineTo(4f); horizontalLineTo(15f); verticalLineTo(7f)
                moveTo(6f, 7f); lineTo(7f, 20f); horizontalLineTo(17f); lineTo(18f, 7f)
            }
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f); verticalLineTo(14f)
                moveTo(8f, 7f); lineTo(12f, 3f); lineTo(16f, 7f)
                moveTo(5f, 13f); verticalLineTo(20f); horizontalLineTo(19f); verticalLineTo(13f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9f, 9f); horizontalLineTo(19f); verticalLineTo(20f); horizontalLineTo(9f); close()
                moveTo(5f, 15f); verticalLineTo(4f); horizontalLineTo(15f)
            }
        }
    }
}
