package com.example.clawd

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("clawd", Context.MODE_PRIVATE)

    /** размер одного "пикселя" спрайта в dp: 4..14 */
    fun sizeDp(c: Context) = 4f + sp(c).getInt("size", 30) * 0.1f

    /** скорость ходьбы в dp/сек: 40..400 */
    fun speedDp(c: Context) = 40f + sp(c).getInt("speed", 25) * 3.6f

    /** сколько он сердится перед побегом, мс: 400..4000 */
    fun angerMs(c: Context) = (400 + sp(c).getInt("anger", 30) * 36).toLong()

    fun sleepFrom(c: Context) = sp(c).getInt("sleepFrom", 22)
    fun sleepTo(c: Context) = sp(c).getInt("sleepTo", 8)
    fun color(c: Context) = sp(c).getInt("color", 0xFFD97757.toInt())
    fun floorOnly(c: Context) = sp(c).getBoolean("floorOnly", false)
}
