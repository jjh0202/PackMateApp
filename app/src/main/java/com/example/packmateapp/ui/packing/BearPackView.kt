package com.example.packmateapp.ui.packing

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.BounceInterpolator
import androidx.core.content.ContextCompat
import com.example.packmateapp.R
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 챙긴 짐이 곰돌이 옆에 하나씩 쌓이는 미니 게임 화면.
 * - 새로 체크한 짐은 위에서 떨어져 통통 튀며 쌓이고, 곰돌이가 깡총 뛴다.
 * - 말풍선으로 남은 개수를 알려 주고, 다 챙기면 만세 + 반짝이.
 */
class BearPackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class PileItem(val id: Long, val emoji: String)

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private val furPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_fur) }
    private val furDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_fur_dark) }
    private val muzzlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_muzzle) }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_face) }
    private val faceLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.bear_face)
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
    }
    private val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_blush) }
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.bear_ground) }
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.white) }
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.border_light)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        strokeJoin = Paint.Join.ROUND
    }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.text_primary)
        textSize = dp(14f)
        isFakeBoldText = true
    }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // 쌓인 순서대로 보관 (새로 챙긴 짐은 맨 위에 올라간다)
    private val pile = mutableListOf<PileItem>()
    private val dropProgress = mutableMapOf<Long, Float>() // 떨어지는 중인 짐: 0 → 1
    private val runningAnimators = mutableListOf<ValueAnimator>()
    private var initialized = false

    private var total = 0
    private var hop = 0f // 곰돌이 점프 (0~1)
    private var tempMessage: String? = null
    private val clearTempMessage = Runnable {
        tempMessage = null
        updateDescription()
        invalidate()
    }

    private val isComplete get() = total > 0 && pile.size == total

    /** 챙긴 짐 목록과 전체 개수를 넘긴다. 처음 호출은 애니메이션 없이 그대로 표시한다. */
    fun submit(packed: List<PileItem>, totalCount: Int) {
        total = totalCount
        val newIds = packed.map { it.id }.toSet()
        val removed = pile.any { it.id !in newIds }
        pile.removeAll { it.id !in newIds }
        // 짐 이름·카테고리가 바뀌었을 수 있으니 기존 항목도 최신 값으로 교체
        val latest = packed.associateBy { it.id }
        pile.replaceAll { latest.getValue(it.id) }

        val existing = pile.map { it.id }.toSet()
        val added = packed.filter { it.id !in existing }.sortedBy { it.id }
        pile.addAll(added)

        if (initialized && added.isNotEmpty()) {
            added.forEachIndexed { index, item -> startDrop(item, index * DROP_STAGGER_MS) }
            showTempMessage(context.getString(R.string.bear_got_item, added.last().emoji))
        } else if (initialized && removed) {
            showTempMessage(context.getString(R.string.bear_put_back))
        }
        initialized = true
        updateDescription()
        invalidate()
    }

    private fun startDrop(item: PileItem, delay: Long) {
        dropProgress[item.id] = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DROP_DURATION_MS
            startDelay = delay
            interpolator = BounceInterpolator()
            addUpdateListener {
                dropProgress[item.id] = it.animatedValue as Float
                invalidate()
            }
            doOnEndCompat {
                dropProgress.remove(item.id)
                runningAnimators.remove(this)
                startHop()
            }
            runningAnimators += this
            start()
        }
    }

    private fun startHop() {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = HOP_DURATION_MS
            addUpdateListener {
                hop = sin(PI * (it.animatedValue as Float)).toFloat()
                invalidate()
            }
            doOnEndCompat {
                hop = 0f
                runningAnimators.remove(this)
                invalidate()
            }
            runningAnimators += this
            start()
        }
    }

    private fun showTempMessage(message: String) {
        tempMessage = message
        removeCallbacks(clearTempMessage)
        postDelayed(clearTempMessage, TEMP_MESSAGE_MS)
    }

    private fun currentMessage(): String = tempMessage ?: when {
        total == 0 -> context.getString(R.string.bear_need_items)
        isComplete -> context.getString(R.string.bear_complete)
        pile.isEmpty() -> context.getString(R.string.bear_start)
        else -> context.getString(R.string.bear_remaining, total - pile.size)
    }

    private fun updateDescription() {
        contentDescription = context.getString(R.string.desc_bear_pack, currentMessage())
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // 화면을 떠날 때 애니메이션·예약 작업을 정리해 View가 붙잡히지 않게 한다
        removeCallbacks(clearTempMessage)
        runningAnimators.toList().forEach {
            it.removeAllListeners() // cancel 시 onEnd(점프 시작)가 불리지 않도록
            it.cancel()
        }
        runningAnimators.clear()
        dropProgress.clear()
        hop = 0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val ground = h - dp(10f)
        canvas.drawRoundRect(dp(8f), ground - dp(2f), w - dp(8f), ground + dp(4f), dp(3f), dp(3f), groundPaint)

        val bearCx = dp(52f)
        drawPile(canvas, left = dp(104f), top = dp(50f), right = w - dp(10f), ground = ground)
        drawBear(canvas, bearCx, ground - hop * dp(10f))
        drawBubble(canvas, left = dp(96f), top = dp(10f), maxRight = w - dp(10f), tailX = bearCx + dp(34f), tailY = dp(30f) - hop * dp(10f))
        if (isComplete) drawSparkles(canvas, bearCx, ground)
    }

    private fun drawBear(canvas: Canvas, cx: Float, ground: Float) {
        // 발
        canvas.drawOval(RectF(cx - dp(29f), ground - dp(13f), cx - dp(5f), ground + dp(1f)), furDarkPaint)
        canvas.drawOval(RectF(cx + dp(5f), ground - dp(13f), cx + dp(29f), ground + dp(1f)), furDarkPaint)
        // 몸통 + 배
        canvas.drawOval(RectF(cx - dp(28f), ground - dp(62f), cx + dp(28f), ground - dp(6f)), furPaint)
        canvas.drawOval(RectF(cx - dp(16f), ground - dp(46f), cx + dp(16f), ground - dp(12f)), muzzlePaint)
        // 팔: 다 챙기면 만세
        val armY = if (isComplete) ground - dp(66f) else ground - dp(40f)
        canvas.drawOval(RectF(cx - dp(38f), armY - dp(13f), cx - dp(20f), armY + dp(13f)), furDarkPaint)
        canvas.drawOval(RectF(cx + dp(20f), armY - dp(13f), cx + dp(38f), armY + dp(13f)), furDarkPaint)
        // 귀
        val headCy = ground - dp(84f)
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * dp(22f)
            canvas.drawCircle(ex, headCy - dp(22f), dp(10f), furPaint)
            canvas.drawCircle(ex, headCy - dp(22f), dp(5.5f), muzzlePaint)
        }
        // 머리
        canvas.drawCircle(cx, headCy, dp(28f), furPaint)
        // 주둥이 + 코
        canvas.drawOval(RectF(cx - dp(13f), headCy + dp(1f), cx + dp(13f), headCy + dp(20f)), muzzlePaint)
        canvas.drawOval(RectF(cx - dp(5f), headCy + dp(3f), cx + dp(5f), headCy + dp(10f)), facePaint)
        // 입
        canvas.drawArc(RectF(cx - dp(6f), headCy + dp(8f), cx + dp(6f), headCy + dp(16f)), 20f, 140f, false, faceLinePaint)
        // 눈: 평소엔 점, 다 챙기면 ^ ^
        val eyeY = headCy - dp(7f)
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * dp(11f)
            if (isComplete) {
                canvas.drawArc(RectF(ex - dp(5f), eyeY - dp(3f), ex + dp(5f), eyeY + dp(5f)), 200f, 140f, false, faceLinePaint)
            } else {
                canvas.drawCircle(ex, eyeY, dp(3.2f), facePaint)
            }
        }
        // 볼터치: 짐을 하나라도 챙기면
        if (pile.isNotEmpty()) {
            canvas.drawCircle(cx - dp(19f), headCy + dp(6f), dp(4.5f), blushPaint)
            canvas.drawCircle(cx + dp(19f), headCy + dp(6f), dp(4.5f), blushPaint)
        }
    }

    // 짐 아이콘을 벽돌 쌓듯 아래에서 위로 쌓는다. 많아지면 아이콘 크기를 줄여 영역 안에 맞춘다.
    private fun drawPile(canvas: Canvas, left: Float, top: Float, right: Float, ground: Float) {
        if (pile.isEmpty()) return
        val areaW = right - left
        val areaH = ground - top
        // 1단계: 곰돌이 옆에 좁게(최대 4칸) 높이 쌓는다
        // 2단계: 그래도 넘치면 오른쪽으로 넓히고 아이콘을 더 줄인다
        fun colsFor(size: Float, narrow: Boolean): Int {
            val byWidth = max(2, (areaW / size).toInt())
            return if (narrow) min(NARROW_COLS, byWidth) else byWidth
        }
        fun fits(size: Float, cols: Int): Boolean {
            val rows = ceil(pile.size / (cols - 0.5f)).toInt()
            return rows * size * ROW_OVERLAP <= areaH
        }
        var narrow = true
        var size = dp(30f)
        while (size > dp(20f) && !fits(size, colsFor(size, narrow))) size -= dp(1f)
        if (!fits(size, colsFor(size, narrow))) {
            narrow = false
            size = dp(30f)
            while (size > dp(10f) && !fits(size, colsFor(size, narrow))) size -= dp(1f)
        }
        val cols = colsFor(size, narrow)
        emojiPaint.textSize = size * 0.82f
        val baselineOffset = -(emojiPaint.ascent() + emojiPaint.descent()) / 2f

        var row = 0
        var col = 0
        pile.forEach { item ->
            val capacity = if (row % 2 == 0) cols else max(1, cols - 1)
            if (col >= capacity) {
                row++
                col = 0
            }
            val shift = if (row % 2 == 0) 0f else size / 2f
            val cx = left + shift + col * size + size / 2f
            val targetCy = ground - size / 2f - row * size * ROW_OVERLAP
            val progress = dropProgress[item.id]
            val cy = if (progress == null) targetCy else (-size) + (targetCy + size) * progress
            // 아이템마다 살짝 다른 기울기로 "쌓인" 느낌
            val angle = ((item.id * 37) % 21 - 10).toFloat()
            canvas.save()
            canvas.rotate(angle, cx, cy)
            canvas.drawText(item.emoji, cx, cy + baselineOffset, emojiPaint)
            canvas.restore()
            col++
        }
    }

    private fun drawBubble(canvas: Canvas, left: Float, top: Float, maxRight: Float, tailX: Float, tailY: Float) {
        val text = currentMessage()
        val padH = dp(12f)
        val height = dp(32f)
        val right = min(maxRight, left + bubbleText.measureText(text) + padH * 2)
        val rect = RectF(left, top, right, top + height)
        val tail = Path().apply {
            // 말풍선 왼쪽에서 곰돌이 머리 쪽으로 뻗는 꼬리
            moveTo(left + dp(2f), rect.top + dp(10f))
            lineTo(tailX, tailY)
            lineTo(left + dp(2f), rect.top + dp(22f))
            close()
        }
        canvas.drawPath(tail, bubbleFill)
        canvas.drawPath(tail, bubbleStroke)
        canvas.drawRoundRect(rect, dp(14f), dp(14f), bubbleFill)
        canvas.drawRoundRect(rect, dp(14f), dp(14f), bubbleStroke)
        // 꼬리와 말풍선 사이 테두리 선을 지운다
        canvas.drawRect(left - dp(1f), rect.top + dp(11f), left + dp(3f), rect.top + dp(21f), bubbleFill)

        val baseline = rect.centerY() - (bubbleText.ascent() + bubbleText.descent()) / 2f
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawText(text, left + padH, baseline, bubbleText)
        canvas.restore()
    }

    private fun drawSparkles(canvas: Canvas, cx: Float, ground: Float) {
        emojiPaint.textSize = dp(16f)
        canvas.drawText(SPARKLE, cx - dp(42f), ground - dp(96f), emojiPaint)
        canvas.drawText(SPARKLE, cx + dp(44f), ground - dp(78f), emojiPaint)
        canvas.drawText(SPARKLE, cx - dp(44f), ground - dp(30f), emojiPaint)
    }

    private inline fun ValueAnimator.doOnEndCompat(crossinline action: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = action()
        })
    }

    companion object {
        private const val DROP_DURATION_MS = 650L
        private const val DROP_STAGGER_MS = 90L
        private const val HOP_DURATION_MS = 320L
        private const val TEMP_MESSAGE_MS = 1500L
        private const val ROW_OVERLAP = 0.85f // 줄끼리 조금 겹쳐 쌓기
        private const val NARROW_COLS = 4
        private const val SPARKLE = "✨"
    }
}
