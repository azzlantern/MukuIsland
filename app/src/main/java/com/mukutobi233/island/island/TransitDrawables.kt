package com.mukutobi233.island.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 矢量徽章、胶囊色标、站点进度条、圆角按钮底图与静态地标羽化绘制工具。
 */
internal object TransitDrawables {
    private const val MAX_CHIP_RATIO = 4.2f
    private const val THUMB_W = 60f
    private const val SLOT_W = 30f
    private const val SLOT_H = 47f
    private const val BAR_FOOT = 43f

    private val PAREN_STRIP = Regex("[(（][^)）]*[)）]")
    private val DIGITS = Regex("\\d+")

    fun lineCircleBadge(line: String, bg: Int, fg: Int): Bitmap {
        val size = 96
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = bg
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)

        val digits = DIGITS.find(line)?.value
        val label = digits ?: line.removePrefix("地铁").removeSuffix("线").take(2).ifEmpty { "M" }
        p.color = if (Color.alpha(fg) == 0) Color.WHITE else fg
        p.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        p.textSize = when {
            label.length <= 1 -> 54f
            label.length == 2 -> 42f
            else -> 30f
        }
        val fm = p.fontMetrics
        c.drawText(label, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p)
        return b
    }

    fun capsuleChip(raw: String, bg: Int, dp: Float): Bitmap {
        val text = raw.replace(PAREN_STRIP, "").trim().ifEmpty { raw.trim() }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 13f * dp
        }
        val h = (p.fontMetrics.bottom - p.fontMetrics.top) + 6f * dp
        val room = h * MAX_CHIP_RATIO - 12f * dp
        val tw = p.measureText(text)
        if (tw > room && tw > 0f) p.textSize *= room / tw
        val fm = p.fontMetrics
        val w = maxOf(p.measureText(text) + 12f * dp, h)
        val b = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        p.color = bg
        c.drawRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), 6f * dp, 6f * dp, p)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        c.drawText(text, b.width / 2f, b.height / 2f - (fm.ascent + fm.descent) / 2f, p)
        return b
    }

    /** 进度条下方换乘站紧随的小号彩色线号胶囊（如 `[1]` / `[46]`）。 */
    fun miniTransferBadge(code: String, bg: Int, dp: Float): Bitmap {
        val clean = code.replace(PAREN_STRIP, "").trim().ifEmpty { code.trim() }
        val h = (14f * dp).roundToInt().coerceAtLeast(14)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 9.5f * dp
        }
        val w = maxOf((p.measureText(clean) + 7f * dp).roundToInt(), h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        p.color = bg
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 4f * dp, 4f * dp, p)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        val fm = p.fontMetrics
        c.drawText(clean, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p)
        return b
    }

    /** 进站前与临近出站口露出的半透明圆形「一键乘车码」快捷按钮。 */
    fun qrShortcutButton(darkSurface: Boolean, dp: Float): Bitmap {
        val size = (34f * dp).roundToInt().coerceAtLeast(32)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = if (darkSurface) 0x38FFFFFF else 0x180F172A
        c.drawCircle(r, r, r - 0.5f * dp, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * dp
        p.color = if (darkSurface) 0x55FFFFFF else 0x2A0F172A
        c.drawCircle(r, r, r - 1f * dp, p)

        val fg = if (darkSurface) Color.WHITE else 0xFF0F172A.toInt()
        val u = size * 0.48f
        val ox = (size - u) / 2f
        val oy = (size - u) / 2f
        drawQrGlyph(c, ox, oy, u, fg)
        return b
    }

    /** 标准焦点通知按钮（miui.focus.actions）使用的透明底纯白乘车码图标。 */
    fun qrActionIcon(dp: Float): Bitmap {
        val size = (24f * dp).roundToInt().coerceAtLeast(24)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val u = size * 0.72f
        val ox = (size - u) / 2f
        val oy = (size - u) / 2f
        drawQrGlyph(c, ox, oy, u, Color.WHITE)
        return b
    }

    private fun drawQrGlyph(c: Canvas, ox: Float, oy: Float, u: Float, fg: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = u * 0.40f
        val stroke = (u * 0.13f).coerceAtLeast(1.6f)

        p.style = Paint.Style.STROKE
        p.strokeWidth = stroke
        p.strokeJoin = Paint.Join.ROUND
        p.color = fg
        val corner = stroke * 0.6f
        c.drawRoundRect(RectF(ox, oy, ox + box, oy + box), corner, corner, p)
        c.drawRoundRect(RectF(ox + u - box, oy, ox + u, oy + box), corner, corner, p)
        c.drawRoundRect(RectF(ox, oy + u - box, ox + box, oy + u), corner, corner, p)

        // 右下扫码点阵
        p.style = Paint.Style.FILL
        val d = stroke * 1.15f
        val rx = ox + u - box
        val ry = oy + u - box
        c.drawRect(rx, ry, rx + d, ry + d, p)
        c.drawRect(ox + u - d, oy + u - d, ox + u, oy + u, p)
        c.drawRect(rx + box * 0.52f, ry, ox + u, ry + d, p)
        c.drawRect(rx, ry + box * 0.52f, rx + d, ox + u, p)
    }

    /**
     * 通透玻璃右半区护眼托底（深色底柔和暗角 / 日间浅底柔和雾白柔光）：
     * 采用「先画纯圆角掩码 -> SRC_IN 合成内容」并严格四边全归零渐隐，从数学上杜绝右上角圆角外任何 1px 溢出。
     */
    fun rightEdgeScrim(dp: Float, darkSurface: Boolean = true): Bitmap {
        val w = (220f * dp).roundToInt().coerceAtLeast(120)
        val h = (98f * dp).roundToInt().coerceAtLeast(60)
        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rc = Canvas(raw)
        val dst = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val layer = rc.saveLayer(dst, null)

        val colors = if (darkSurface) {
            intArrayOf(0x00090B10, 0x42090B10, 0x4A090B10, 0x00090B10)
        } else {
            intArrayOf(0x00F8FAFC, 0x38F8FAFC, 0x44F8FAFC, 0x00F8FAFC)
        }
        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                colors,
                floatArrayOf(0f, 0.45f, 0.82f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        rc.drawRect(dst, scrim)

        val topFade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(0f, 0f, 0f, h * 0.16f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
        }
        rc.drawRect(dst, topFade)

        val bottomFade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(0f, h * 0.58f, 0f, h.toFloat(), 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        }
        rc.drawRect(dst, bottomFade)
        rc.restoreToCount(layer)

        return clipTopRightCornerSrcIn(raw, 28f * dp)
    }

    fun focalBadge(text: String, bg: Int, dp: Float): Bitmap {
        val clean = text.trim()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 15f * dp
        }
        val h = (34f * dp).toInt().coerceAtLeast(1)
        val w = (p.measureText(clean) + 24f * dp).coerceAtLeast(52f * dp).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        p.color = bg
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, p)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        val fm = p.fontMetrics
        c.drawText(clean, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p)
        return b
    }

    fun pillBackground(bgColor: Int, widthDp: Float, heightDp: Float, dp: Float): Bitmap {
        val w = (widthDp * dp).roundToInt().coerceAtLeast(2)
        val h = (heightDp * dp).roundToInt().coerceAtLeast(2)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, p)
        return b
    }

    fun walkerBadge(): Bitmap {
        val size = 96
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF4A86FF.toInt()
        c.drawCircle(48f, 48f, 48f, p)
        p.color = Color.WHITE
        c.drawCircle(52f, 21f, 7.5f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 8f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.drawLine(49f, 34f, 44f, 56f, p)
        c.drawPath(Path().apply { moveTo(31f, 50f); lineTo(39f, 39f); lineTo(49f, 35f); lineTo(58f, 46f); lineTo(66f, 48f) }, p)
        c.drawPath(Path().apply { moveTo(44f, 56f); lineTo(53f, 66f); lineTo(55f, 80f) }, p)
        c.drawPath(Path().apply { moveTo(44f, 56f); lineTo(38f, 69f); lineTo(29f, 78f) }, p)
        return b
    }

    fun weakSignalBadge(): Bitmap {
        val size = 96
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFE5484D.toInt()
        c.drawCircle(48f, 48f, 48f, p)
        val w = 12f
        val gap = 7f
        val left = 48f - (3 * w + 2 * gap) / 2f
        for (i in 0 until 3) {
            p.color = if (i == 0) Color.WHITE else 0x59FFFFFF
            val x = left + i * (w + gap)
            val top = 66f - (i + 1) * 12f
            c.drawRoundRect(RectF(x, top, x + w, 68f), 3f, 3f, p)
        }
        return b
    }

    fun appIconBitmap(ctx: Context): Bitmap {
        val size = 96
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        runCatching {
            val d = ctx.packageManager.getApplicationIcon(ctx.packageName)
            d.setBounds(0, 0, size, size)
            d.draw(Canvas(b))
        }.onFailure {
            Canvas(b).drawCircle(48f, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4A86FF.toInt() })
        }
        return b
    }

    /**
     * 为自定义 HyperOS 4 卡片绘制极简几何站点进度条（方案 1）：
     * - `3.5dp` 细胶囊轨道（25% 半透白底轨 + 纯白高亮进度轨）
     * - `5.5dp` 站点小圆点（严格与下方站名 1 对 1 对齐，去掉纯黑圆心）
     * - `9.5dp` 纯白发光当前位置圆点（外围柔和径向光晕，深浅底双适配）
     */
    fun progressTrackGraphic(
        nodeCount: Int,
        activeNodeIdx: Int,
        betweenNodes: Boolean,
        fillRatio: Float,
        isNearHighlight: Boolean,
        darkSurface: Boolean,
        dp: Float,
    ): Bitmap {
        val w = (310f * dp).roundToInt().coerceAtLeast(100)
        val h = (16f * dp).roundToInt().coerceAtLeast(16)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cy = h / 2f
        val padLeft = 11f * dp
        val padRight = 11f * dp
        val trackHeight = 3.5f * dp
        val trackRadius = trackHeight / 2f

        val trackColor = if (darkSurface) 0x40FFFFFF else 0x260F172A
        val fillColor = if (darkSurface) 0xF5FFFFFF.toInt() else 0xD90F172A.toInt()
        val reachedDotColor = if (darkSurface) Color.WHITE else 0xFF0F172A.toInt()
        val pendingDotColor = if (darkSurface) 0x7AFFFFFF else 0x4D0F172A

        // 1. 统一细胶囊底轨（3.5dp）
        p.color = trackColor
        c.drawRoundRect(
            RectF(padLeft, cy - trackRadius, w - padRight, cy + trackRadius),
            trackRadius,
            trackRadius,
            p,
        )

        // 2. 计算 1 对 1 站点圆点横坐标与当前位置游标
        val count = nodeCount.coerceIn(0, 3)
        val positions = when (count) {
            0 -> floatArrayOf()
            1 -> floatArrayOf(padLeft)
            2 -> floatArrayOf(padLeft, w - padRight)
            else -> floatArrayOf(padLeft, w / 2f, w - padRight)
        }
        val activeX = when {
            fillRatio >= 0f -> padLeft + (w - padLeft - padRight) * fillRatio.coerceIn(0.04f, 0.96f)
            positions.isEmpty() -> padLeft
            else -> {
                val idx = activeNodeIdx.coerceIn(0, positions.lastIndex)
                if (betweenNodes && idx > 0) {
                    (positions[idx - 1] + positions[idx]) / 2f
                } else {
                    positions[idx]
                }
            }
        }

        // 3. 高亮已完成进度轨
        val fillEnd = activeX.coerceAtLeast(padLeft + trackHeight)
        p.color = fillColor
        c.drawRoundRect(
            RectF(padLeft, cy - trackRadius, fillEnd, cy + trackRadius),
            trackRadius,
            trackRadius,
            p,
        )

        // 4. 极简站点小圆点（5.5dp，严格 1 对 1 对齐下方站名）
        val dotRadius = 2.75f * dp
        for (x in positions) {
            if (kotlin.math.abs(x - activeX) < 3.5f * dp) continue
            val reached = x <= activeX + 1f
            p.color = if (reached) reachedDotColor else pendingDotColor
            c.drawCircle(x, cy, dotRadius, p)
        }

        // 5. 纯白发光当前指示圆点（9.5dp 核心 + 柔和外光晕）
        val activeDotRadius = 4.75f * dp
        val haloRadius = 7.75f * dp
        if (darkSurface) {
            val haloInner = if (isNearHighlight) 0x80FDE68A.toInt() else 0x73FFFFFF
            val haloMid = if (isNearHighlight) 0x2DFDE68A else 0x26FFFFFF
            p.shader = RadialGradient(
                activeX,
                cy,
                haloRadius,
                intArrayOf(haloInner, haloMid, 0x00FFFFFF),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            c.drawCircle(activeX, cy, haloRadius, p)
            p.shader = null
            p.color = Color.WHITE
            c.drawCircle(activeX, cy, activeDotRadius, p)
        } else {
            p.shader = RadialGradient(
                activeX,
                cy,
                haloRadius,
                intArrayOf(0x380F172A, 0x000F172A),
                null,
                Shader.TileMode.CLAMP,
            )
            c.drawCircle(activeX, cy, haloRadius, p)
            p.shader = null
            p.color = 0xFF0F172A.toInt()
            c.drawCircle(activeX, cy, activeDotRadius, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.25f * dp
            p.color = Color.WHITE
            c.drawCircle(activeX, cy, activeDotRadius - 0.4f * dp, p)
            p.style = Paint.Style.FILL
        }

        return b
    }

    /**
     * 将 OPPO `807x378` 静态 `.png` 地标做四向柔和透明渐隐羽化，并用 SRC_IN 严格裁切右上圆角。
     */
    fun featherLandmark(raw: Bitmap, lineColor: Int): Bitmap {
        val targetW = 420
        val targetH = (targetW * (raw.height.toFloat() / raw.width.coerceAtLeast(1))).roundToInt().coerceAtLeast(120)
        val faded = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val c = Canvas(faded)

        val dst = RectF(0f, 0f, targetW.toFloat(), targetH.toFloat())
        val layer = c.saveLayer(dst, null)

        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 195 }
        c.drawBitmap(raw, null, dst, bmpPaint)

        // 左侧羽化（保护主标题区文字对比度）
        val leftMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, targetW * 0.44f, 0f,
                intArrayOf(0x00000000, 0xCC000000.toInt(), 0xFF000000.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(dst, leftMask)

        // 底部羽化
        val bottomMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, targetH * 0.62f, 0f, targetH.toFloat(),
                0xFF000000.toInt(),
                0x00000000,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(dst, bottomMask)

        // 顶部柔和羽化（确保顶部边缘在圆角外归零）
        val topMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, 0f, targetH * 0.20f,
                0x00000000,
                0xFF000000.toInt(),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(dst, topMask)

        // 右侧柔和羽化（提前至 82% 起始渐隐并在右边界彻底归 0）
        val rightMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                targetW * 0.82f, 0f, targetW.toFloat(), 0f,
                0xFF000000.toInt(),
                0x00000000,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(dst, rightMask)
        c.restoreToCount(layer)

        val r = 28f * (targetW / 210f)
        return clipTopRightCornerSrcIn(faded, r)
    }

    /**
     * 先绘制实心抗锯齿右上圆角轮廓作为蒙版，再用 SRC_IN 叠入源图：
     * 保证圆角弧线外侧全部像素 `alpha` 数学严格为 0（修复 `drawPath(DST_IN)` 不清零路径外像素的问题）。
     */
    private fun clipTopRightCornerSrcIn(src: Bitmap, radiusPx: Float): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val dst = RectF(0f, 0f, src.width.toFloat(), src.height.toFloat())
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val maskPath = Path().apply {
            addRoundRect(
                dst,
                floatArrayOf(0f, 0f, radiusPx, radiusPx, 0f, 0f, 0f, 0f),
                Path.Direction.CW,
            )
        }
        c.drawPath(maskPath, maskPaint)
        val srcPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        c.drawBitmap(src, 0f, 0f, srcPaint)
        src.recycle()
        return out
    }

    // ------------------------------------------------------------------ 系统 template_v2 兜底素材

    fun templateVehicle(subway: Boolean, lineBg: Int, dp: Float): Bitmap {
        val w = (THUMB_W * dp).roundToInt().coerceAtLeast(1)
        val h = (SLOT_H * dp).roundToInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val scale = h / 40f
        c.scale(dp, dp)
        c.translate(6f, BAR_FOOT - 18f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        val bodyH = if (subway) 14f else 15f
        c.drawRoundRect(RectF(0f, 0f, 44f, bodyH), 5f, 5f, p)
        p.color = lineBg
        c.drawRect(2f, bodyH - 4f, 42f, bodyH - 2f, p)
        p.color = 0xFF22262D.toInt()
        for (x in floatArrayOf(6f, 17f, 28f)) {
            c.drawRoundRect(RectF(x, 3f, x + 8f, 7.5f), 1.5f, 1.5f, p)
        }
        p.color = 0xFF1F2937.toInt()
        if (!subway) {
            c.drawCircle(11f, bodyH + 1f, 2.5f, p)
            c.drawCircle(33f, bodyH + 1f, 2.5f, p)
        }
        val _unused = scale
        return b
    }

    fun templatePin(lineBg: Int, dp: Float): Bitmap {
        val w = (SLOT_W * dp).roundToInt().coerceAtLeast(1)
        val h = (SLOT_H * dp).roundToInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = w / 2f
        val r = 9f * dp
        p.color = lineBg
        c.drawCircle(cx, h - r - 6f * dp, r, p)
        p.color = Color.WHITE
        c.drawCircle(cx, h - r - 6f * dp, r * 0.45f, p)
        return b
    }

    fun templateFlag(dp: Float): Bitmap {
        val w = (SLOT_W * dp).roundToInt().coerceAtLeast(1)
        val h = (SLOT_H * dp).roundToInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = w / 2f
        p.color = Color.WHITE
        p.strokeWidth = 2.2f * dp
        val bottom = h - 5f * dp
        val top = bottom - 18f * dp
        c.drawLine(cx - 4f * dp, bottom, cx - 4f * dp, top, p)
        p.color = 0xFF10B981.toInt()
        c.drawRoundRect(RectF(cx - 3f * dp, top, cx + 8f * dp, top + 9f * dp), 2f * dp, 2f * dp, p)
        return b
    }

    private fun _unusedCosSin(): Pair<Double, Double> = cos(0.0) to sin(0.0)
}
