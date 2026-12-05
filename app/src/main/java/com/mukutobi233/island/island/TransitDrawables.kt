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

    /** 跟随系统默认字体族（如 MiSans）的加粗字形，避免硬编码 sans-serif 回退导致割裂感。 */
    private val SYSTEM_BOLD_TYPEFACE: Typeface by lazy { Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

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
        p.typeface = SYSTEM_BOLD_TYPEFACE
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
            typeface = SYSTEM_BOLD_TYPEFACE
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
            typeface = SYSTEM_BOLD_TYPEFACE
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
            typeface = SYSTEM_BOLD_TYPEFACE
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
     * 为自定义 HyperOS 4 卡片与预览组件绘制原生同款「线路色分段进度条」：
     * - 按线路着色的分节胶囊轨道 + 半透白未完成轨道（暗底自动提亮线路色）
     * - 节点圆点带透明分隔间隙，与 HyperOS 原生模版 20 视觉语言一致
     * - 竖直短线当前位置游标（亮白/临站琥珀高光）+ 最右端同心圆靶心终点图标
     */
    fun progressTrackGraphic(
        nodeCount: Int,
        activeNodeIdx: Int,
        betweenNodes: Boolean,
        fillRatio: Float,
        isNearHighlight: Boolean,
        darkSurface: Boolean,
        dp: Float,
        lineColor: Int = 0xFF3B82F6.toInt(),
    ): Bitmap {
        val w = (310f * dp).roundToInt().coerceAtLeast(100)
        val h = (18f * dp).roundToInt().coerceAtLeast(18)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val layer = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        val cy = h / 2f
        val padLeft = 4f * dp
        val targetOuterR = 5.2f * dp
        val endX = w - targetOuterR - 2.5f * dp
        val trackHeight = 4.2f * dp
        val trackRadius = trackHeight / 2f
        val span = (endX - padLeft).coerceAtLeast(40f * dp)

        val tone = resolveTrackTone(lineColor, darkSurface)
        val unreachedTrack = if (darkSurface) 0x45FFFFFF else 0x260F172A
        val unreachedDot = if (darkSurface) 0x85FFFFFF.toInt() else 0x4D0F172A
        val cursorColor = when {
            isNearHighlight && darkSurface -> 0xFFFBBF24.toInt()
            isNearHighlight -> 0xFFD97706.toInt()
            darkSurface -> Color.WHITE
            else -> tone
        }

        // 计算连续进度占比与游标 X 坐标
        val count = nodeCount.coerceIn(0, 4)
        val ratio = when {
            fillRatio >= 0f -> fillRatio.coerceIn(0f, 1f)
            count <= 1 -> 0.5f
            else -> {
                val base = activeNodeIdx.coerceIn(0, count - 1).toFloat() / (count - 1).toFloat()
                if (betweenNodes && activeNodeIdx > 0) {
                    val prev = (activeNodeIdx - 1).toFloat() / (count - 1).toFloat()
                    (prev + base) / 2f
                } else {
                    base
                }
            }
        }.coerceIn(0.06f, 1.0f)

        val finished = ratio >= 0.985f
        val activeX = if (finished) {
            endX - targetOuterR - 2f * dp
        } else {
            (padLeft + span * ratio).coerceIn(padLeft + 8f * dp, endX - targetOuterR - 6.5f * dp)
        }

        // 1. 底层未完成半透白/浅灰轨道（止于终点靶心外圈边界）
        val barEnd = endX - targetOuterR + 1f * dp
        p.color = unreachedTrack
        c.drawRoundRect(
            RectF(padLeft, cy - trackRadius, barEnd, cy + trackRadius),
            trackRadius,
            trackRadius,
            p,
        )

        // 2. 已完成线路色高亮分段轨道
        val fillEnd = activeX.coerceAtLeast(padLeft + trackHeight)
        p.color = tone
        c.drawRoundRect(
            RectF(padLeft, cy - trackRadius, fillEnd, cy + trackRadius),
            trackRadius,
            trackRadius,
            p,
        )

        // 3. 中继站点节点圆点（自带透明呼吸缝隙切分段落；仅 >=3 个节点或有中间节点时绘制）
        val dotRadius = 2.7f * dp
        val clearDotRadius = dotRadius + 1.7f * dp
        val midRatios = when {
            count >= 4 -> floatArrayOf(0.24f, 0.50f, 0.76f)
            count == 3 -> floatArrayOf(0.28f, 0.62f)
            else -> floatArrayOf()
        }
        for (mr in midRatios) {
            val dx = padLeft + span * mr
            if (kotlin.math.abs(dx - activeX) < 5.2f * dp) continue
            if (endX - dx < targetOuterR + 5f * dp) continue
            c.drawCircle(dx, cy, clearDotRadius, clearPaint)
            p.color = if (dx <= activeX) tone else unreachedDot
            c.drawCircle(dx, cy, dotRadius, p)
        }

        // 4. 当前进度竖直短线游标（带左右透明间隙切分轨道，末站满格时由靶心接管）
        if (!finished) {
            val clearHalfW = 2.9f * dp
            c.drawRect(activeX - clearHalfW, 0f, activeX + clearHalfW, h.toFloat(), clearPaint)
            val cursorHalfW = 1.4f * dp
            val cursorHalfH = 6.2f * dp
            p.color = cursorColor
            c.drawRoundRect(
                RectF(activeX - cursorHalfW, cy - cursorHalfH, activeX + cursorHalfW, cy + cursorHalfH),
                cursorHalfW,
                cursorHalfW,
                p,
            )
        }

        // 5. 最右端同心圆靶心终点图标（先清除底层轨道交接处防粘连）
        c.drawCircle(endX, cy, targetOuterR + 1.8f * dp, clearPaint)
        p.color = tone
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.7f * dp
        c.drawCircle(endX, cy, targetOuterR - 0.85f * dp, p)
        p.style = Paint.Style.FILL
        c.drawCircle(endX, cy, 2.35f * dp, p)

        c.restoreToCount(layer)
        return b
    }

    /** 深色毛玻璃底自动适度提亮偏暗线路色，兼顾高对比度与原本线路色相辨识度。 */
    private fun resolveTrackTone(lineColor: Int, darkSurface: Boolean): Int {
        val raw = if (lineColor == 0 || lineColor == com.mukutobi233.island.amap.TransitCodes.DEFAULT_COLOR_INT) {
            0xFF3B82F6.toInt()
        } else {
            lineColor
        }
        val hsv = FloatArray(3)
        Color.colorToHSV(raw, hsv)
        if (darkSurface) {
            if (hsv[2] < 0.86f) hsv[2] = 0.86f
            if (hsv[1] > 0.78f) hsv[1] = 0.78f
        } else if (hsv[2] > 0.76f) {
            hsv[2] = 0.76f
        }
        return Color.HSVToColor(hsv)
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
