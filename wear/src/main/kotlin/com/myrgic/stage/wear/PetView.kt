package com.myrgic.stage.wear

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.myrgic.stage.core.pet.Pet
import com.myrgic.stage.core.pet.PetKeeper
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The pet on its bit of ground, with its joy as a ring round the edge and how close
 * you are as five hearts. The pictures are the game's own Nibbet, one row of frames.
 */
class PetView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private enum class Doing(val lasts: Long) { RESTING(0), HOPPING(700), LEAVING(1600), COMING(1600) }

    private val frames: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.nibbet)
    private val accent = context.getColor(R.color.accent)
    private val dim = context.getColor(R.color.border)
    private val land = context.getColor(R.color.border_light)
    private val dp = resources.displayMetrics.density

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5 * dp
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    // No smoothing: these are pixels, drawn at whole sizes.
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val from = Rect()
    private val to = RectF()
    private val heart = Path().apply {
        moveTo(0f, 0.9f)
        cubicTo(-1.5f, -0.2f, -0.9f, -1.1f, 0f, -0.45f)
        cubicTo(0.9f, -1.1f, 1.5f, -0.2f, 0f, 0.9f)
        close()
    }

    private var look: PetKeeper.Look? = null
    private var doing = Doing.RESTING
    private var since = 0L

    private val again = Runnable { invalidate() }

    /** Whether anyone can see it. It holds still otherwise. */
    var awake = false
        set(value) {
            field = value
            invalidate()
        }

    fun show(look: PetKeeper.Look) {
        this.look = look
        contentDescription =
            if (look.trip == null) context.getString(R.string.pet_home, look.pet.joy, look.pet.hearts)
            else context.getString(R.string.pet_out)
        invalidate()
    }

    fun hop() = start(Doing.HOPPING)
    fun walkOff() = start(Doing.LEAVING)
    fun walkIn() = start(Doing.COMING)

    private fun start(what: Doing) {
        doing = if (ValueAnimator.areAnimatorsEnabled()) what else Doing.RESTING
        since = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (look?.trip == null) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.pat)))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val look = look ?: return
        val now = SystemClock.uptimeMillis()
        var part = 0f
        if (doing != Doing.RESTING) {
            part = (now - since) / doing.lasts.toFloat()
            if (part >= 1f) doing = Doing.RESTING
        }

        ring(canvas, look.pet.joy)
        hearts(canvas, look.pet.hearts)

        val ground = height * GROUND
        val size = max(1, min(width * 0.56f / FRAME_W, height * 0.32f / FRAME_H).toInt()).toFloat()
        val away = look.trip != null && doing != Doing.LEAVING
        if (away) isle(canvas, ground) else {
            fill.color = dim
            canvas.drawOval(width * 0.2f, ground - 5 * dp, width * 0.8f, ground + 5 * dp, fill)
            val moving = ValueAnimator.areAnimatorsEnabled() && awake
            val far = width * 0.8f
            when (doing) {
                Doing.RESTING -> pet(canvas, if (moving) resting(now) else 0, 0f, ground, size)
                Doing.HOPPING -> {
                    val up = (sin(part * 2 * PI) * sin(part * 2 * PI)).toFloat()
                    pet(canvas, SHUT, 0f, ground - up * 12 * dp, size)
                    fill.color = accent
                    fill.alpha = (255 * (1 - part)).toInt()
                    heart(canvas, width * 0.72f, ground - size * FRAME_H * 0.6f - part * 14 * dp, 6 * dp)
                }
                Doing.LEAVING -> pet(canvas, walking(now), far * part, ground, size)
                Doing.COMING -> pet(canvas, walking(now), far * (part - 1), ground, size)
            }
        }

        removeCallbacks(again)
        if (awake && ValueAnimator.areAnimatorsEnabled()) {
            if (doing != Doing.RESTING) postInvalidateOnAnimation()
            else if (!away) postDelayed(again, STEP)
        }
    }

    private fun resting(now: Long): Int {
        val step = now / STEP
        return if (step % 17 == 1L) SHUT else (step % BREATHS).toInt()
    }

    private fun walking(now: Long) = WALK + ((now / 90) % WALKS).toInt()

    /** [x]: how far from the middle its feet are. */
    private fun pet(canvas: Canvas, frame: Int, x: Float, ground: Float, size: Float) {
        from.set(frame * FRAME_W, 0, (frame + 1) * FRAME_W, FRAME_H)
        val left = (width - FRAME_W * size) / 2 + x
        val top = ground - (FRAME_H - UNDER_FEET) * size
        to.set(left, top, left + FRAME_W * size, top + FRAME_H * size)
        canvas.drawBitmap(frames, from, to, pixels)
    }

    /** Where it went, seen from here. */
    private fun isle(canvas: Canvas, ground: Float) {
        fill.color = land
        canvas.drawArc(width * 0.36f, ground - 26 * dp, width * 0.64f, ground + 26 * dp, 180f, 180f, true, fill)
        line.color = dim
        val thick = line.strokeWidth
        line.strokeWidth = 2 * dp
        canvas.drawLine(width * 0.2f, ground, width * 0.8f, ground, line)
        line.strokeWidth = thick
    }

    private fun ring(canvas: Canvas, joy: Int) {
        val inset = 5 * dp
        val across = min(width, height) - 2 * inset
        val left = (width - across) / 2
        val top = (height - across) / 2
        line.color = dim
        canvas.drawArc(left, top, left + across, top + across, 0f, 360f, false, line)
        line.color = accent
        canvas.drawArc(left, top, left + across, top + across, -90f, 360f * joy / Pet.FULL, false, line)
    }

    private fun hearts(canvas: Canvas, full: Int) {
        val all = Pet.HEARTS.size
        for (i in 0 until all) {
            fill.color = if (i < full) accent else dim
            heart(canvas, width / 2f + (i - (all - 1) / 2f) * 15 * dp, height * 0.13f, 5 * dp)
        }
    }

    private fun heart(canvas: Canvas, x: Float, y: Float, size: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(size, size)
        canvas.drawPath(heart, fill)
        canvas.restore()
    }

    private companion object {
        const val GROUND = 0.43f
        const val STEP = 280L

        // nibbet.png: four breaths, eyes shut, then six steps to the right.
        const val FRAME_W = 72
        const val FRAME_H = 38
        const val UNDER_FEET = 8
        const val BREATHS = 4
        const val SHUT = 4
        const val WALK = 5
        const val WALKS = 6
    }
}
