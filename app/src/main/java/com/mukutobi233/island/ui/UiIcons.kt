package com.mukutobi233.island.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 底部导航「主页」图标。 */
internal val OverviewNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Overview",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 6.5f)
            curveTo(4f, 5.12f, 5.12f, 4f, 6.5f, 4f)
            horizontalLineTo(17.5f)
            curveTo(18.88f, 4f, 20f, 5.12f, 20f, 6.5f)
            verticalLineTo(12.5f)
            curveTo(20f, 13.88f, 18.88f, 15f, 17.5f, 15f)
            horizontalLineTo(6.5f)
            curveTo(5.12f, 15f, 4f, 13.88f, 4f, 12.5f)
            close()
            moveTo(6.5f, 19f)
            horizontalLineTo(17.5f)
            moveTo(8f, 9.5f)
            horizontalLineTo(16f)
        }
    }.build()
}

/** 底部导航「设置」图标。 */
internal val SettingsNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Settings",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 7f)
            horizontalLineTo(10f)
            moveTo(14f, 7f)
            horizontalLineTo(20f)
            moveTo(12f, 4.75f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 12f, 9.25f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 12f, 4.75f)
            moveTo(4f, 17f)
            horizontalLineTo(13f)
            moveTo(17f, 17f)
            horizontalLineTo(20f)
            moveTo(15f, 14.75f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 15f, 19.25f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 15f, 14.75f)
        }
    }.build()
}

/** 顶栏右上角极简刷新图标。 */
internal val RefreshNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Refresh",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(20f, 12f)
            arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17.66f, 6.34f)
            moveTo(20f, 4f)
            verticalLineTo(8.5f)
            horizontalLineTo(15.5f)
        }
    }.build()
}
