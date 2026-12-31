package com.ambiance.hycross.ui.light

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * A small program for the graphics chip, and the paint that draws with it. Phones before Android 13 have none.
 *
 * A screen keeps one of these and never a RuntimeShader of its own: an older phone looks for that class as soon as a
 * variable is of its kind, even where it is empty, does not find it, and Ambiance is gone (2027-01-01, the wheel on Android 10).
 */
class Program @RequiresApi(33) constructor(code: String) {
    private val shader = RuntimeShader(code)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    @RequiresApi(33)
    fun set(name: String, vararg to: Float) = shader.setFloatUniform(name, to)

    /** With what was [set] last. */
    fun paint(): Paint = paint.also { it.shader = shader }
}

/** Null where there are none. */
fun program(code: String): Program? = if (Build.VERSION.SDK_INT >= 33) Program(code) else null
