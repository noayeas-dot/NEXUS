package com.example.clawd

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** Рисует жучка блоками (пиксель-арт) без картинок. Сетка 13 x 10 блоков. */
class BugView(ctx: Context) : View(ctx) {

    enum class Pose { STAND, WALK, SLEEP, ANGRY, DRAG }

    var pose = Pose.STAND
    var frame = 0          // 0/1 — кадр ходьбы
    var phase = 0f         // 0..1 — анимация "zzz"
    var shakeX = 0f        // дрожь при злости
    var dragAmount = 0f    // 0..1 — сила реакции на перетаскивание
    var dragAngle = 0f     // наклон корпуса от инерции
    var dragPhase = 0f     // непрерывная фаза движения конечностей
    var unit = 20f         // размер блока в px
    var bodyColor = 0xFFD97757.toInt()

    private val fill = Paint()
    private val line = Paint().apply { strokeCap = Paint.Cap.SQUARE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val dark = 0xFF2B1B14.toInt()
    private val red = 0xFFE03A2F.toInt()

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = Color.red(a) + ((Color.red(b) - Color.red(a)) * t).toInt()
        val g = Color.green(a) + ((Color.green(b) - Color.green(a)) * t).toInt()
        val bl = Color.blue(a) + ((Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    override fun onDraw(c: Canvas) {
        val u = unit
        val oy = 2 * u // запас сверху под "zzz" и "!"
        val sleeping = pose == Pose.SLEEP
        val angry = pose == Pose.ANGRY
        val walking = pose == Pose.WALK
        val dragging = pose == Pose.DRAG

        val body = if (angry) mix(bodyColor, red, 0.5f) else bodyColor
        val limb = mix(body, Color.BLACK, 0.12f)

        val bob = when {
            dragging -> kotlin.math.sin(dragPhase * 2f) * 0.22f * u
            walking && frame == 1 -> -0.4f * u
            else -> 0f
        }
        val top = oy + (if (sleeping) 3 * u else 0f) + bob
        val bodyH = if (sleeping) 5f else 6f

        fun rect(l: Float, t: Float, r: Float, b: Float, color: Int) {
            fill.color = color
            c.drawRect(l * u, top + t * u, r * u, top + b * u, fill)
        }

        c.save()
        c.translate(shakeX, 0f)
        if (dragging || dragAmount > 0.01f) {
            c.rotate(dragAngle * dragAmount, 6.5f * u, top + 3f * u)
        }

        // Ножки: при переноске двигаются непрерывно, а не переключаются
        // между двумя кадрами. Это убирает ощущение механического дёрганья.
        if (!sleeping) {
            val starts = floatArrayOf(3f, 5f, 7f, 9f)
            for (i in starts.indices) {
                val swing = if (dragging || dragAmount > 0.01f) {
                    kotlin.math.sin(dragPhase * 2.4f + i * 1.7f) * 1.15f * dragAmount
                } else if (walking) {
                    if ((i + frame) % 2 == 0) 1f else -1f
                } else 0f
                c.save()
                c.rotate(swing * 13f, starts[i] * u, top + 5f * u)
                rect(starts[i], 5f, starts[i] + 0.85f, 7.8f + kotlin.math.abs(swing) * 0.7f, limb)
                c.restore()
            }
        }

        // Ручки размахивают в противофазе с ножками.
        val armY = when {
            sleeping -> 1.5f
            dragging || dragAmount > 0.01f -> 0.65f
            angry -> 0.8f
            else -> 2f
        }
        if (dragging || dragAmount > 0.01f) {
            val armSwing = kotlin.math.sin(dragPhase * 2.4f) * 30f * dragAmount
            c.save()
            c.rotate(-38f + armSwing, 1f * u, top + (armY + 1f) * u)
            rect(0f, armY, 2f, armY + 2f, limb)
            c.restore()
            c.save()
            c.rotate(38f - armSwing, 12f * u, top + (armY + 1f) * u)
            rect(11f, armY, 13f, armY + 2f, limb)
            c.restore()
        } else {
            rect(0f, armY, 2f, armY + 2f, limb)
            rect(11f, armY, 13f, armY + 2f, limb)
        }

        // тело
        rect(2f, 0f, 11f, bodyH, body)

        // глаза
        if (sleeping) {
            rect(3.5f, 2.6f, 5.5f, 3.1f, dark)
            rect(7.5f, 2.6f, 9.5f, 3.1f, dark)
        } else {
            val eyeTop = if (angry) 2.6f else 2f
            rect(4f, eyeTop, 5f, eyeTop + 2f, dark)
            rect(8f, eyeTop, 9f, eyeTop + 2f, dark)
        }

        // злые брови и "!"
        if (angry) {
            line.color = dark
            line.strokeWidth = 0.7f * u
            c.drawLine(3.4f * u, top + 1.3f * u, 5.6f * u, top + 2.2f * u, line)
            c.drawLine(9.6f * u, top + 1.3f * u, 7.4f * u, top + 2.2f * u, line)

            txt.clearShadowLayer()
            txt.color = red
            txt.alpha = 255
            txt.textSize = 2.2f * u
            txt.textAlign = Paint.Align.CENTER
            c.drawText("!", 6.5f * u, 1.9f * u, txt)
        }

        // zzz
        if (sleeping) {
            txt.textAlign = Paint.Align.LEFT
            txt.setShadowLayer(u * 0.2f, 0f, 0f, Color.BLACK)
            for (k in 0..1) {
                val p = (phase + k * 0.5f) % 1f
                txt.color = Color.WHITE
                txt.alpha = ((1f - p) * 255).toInt()
                txt.textSize = (1.2f + p * 1.2f) * u
                c.drawText("z", (9f + p * 2f) * u, (5.5f - p * 4.5f) * u, txt)
            }
        }

        c.restore()
    }
}
