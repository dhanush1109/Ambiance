package com.ambiance.hycross.afterglow

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.car.app.SurfaceContainer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ambiance.hycross.R

/**
 * Afterglow on the phone: the painter of the car screen, full screen, with the screen kept on.
 *
 * It opens to be watched, with nothing but the lyrics and the light. A tap brings up the song, the
 * designs ([AfterglowDesigns]), the player's buttons and one to close it; left alone they go again. Closed, or with the phone locked, the cabin goes on
 * following the music ([AfterglowConductor]).
 */
class AfterglowActivity : AppCompatActivity(), SurfaceHolder.Callback {
    private lateinit var painter: AfterglowPainter
    private lateinit var close: ImageButton
    private lateinit var controls: LinearLayout
    private lateinit var pills: HorizontalScrollView
    private lateinit var play: ImageButton
    private val designs = LinkedHashMap<String, TextView>()
    private var container: SurfaceContainer? = null
    private var insets = Rect()

    @SuppressLint("ClickableViewAccessibility") // performClick is called; the whole screen is one button
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideBars()

        painter = AfterglowPainter(this, AfterglowLights.Source.PHONE)
        val view = SurfaceView(this)
        view.holder.setFormat(PixelFormat.RGBA_8888)
        view.holder.addCallback(this)
        view.contentDescription = "Afterglow. Shows the song, the designs and the buttons."
        view.setOnClickListener { painter.onClick(0f, 0f) }
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent) = view.performClick()
        })
        view.setOnTouchListener { _, e -> taps.onTouchEvent(e) }

        val side = dp(48f)
        close = ImageButton(this).apply {
            setImageResource(R.drawable.ic_afterglow_close)
            background = null
            setPadding(0, 0, 0, 0)
            contentDescription = "Close Afterglow"
            setOnClickListener { finish() }
        }
        val root = FrameLayout(this)
        root.addView(view)
        root.addView(close, FrameLayout.LayoutParams(side, side, Gravity.TOP or Gravity.RIGHT))
        root.addView(makeControls(), FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, w ->
            // clear of the camera; the bars are hidden, and only pass over when swiped in
            val c = w.getInsets(WindowInsetsCompat.Type.displayCutout())
            insets = Rect(c.left, c.top, c.right, c.bottom)
            val gap = dp(16f)
            (close.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = c.top + gap
                rightMargin = c.right + gap
            }
            close.requestLayout()
            (controls.layoutParams as FrameLayout.LayoutParams).apply {
                bottomMargin = c.bottom + dp(TRANSPORT_DP)
                leftMargin = c.left
                rightMargin = c.right
            }
            controls.requestLayout()
            tellArea()
            w
        }

        painter.onAwakeChanged = Runnable { showControls() }
        painter.start()
        painter.settle()
        arrange()
        showControls()
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    // ---- the buttons ------------------------------------------------------------

    private fun makeControls(): View {
        val row = LinearLayout(this).apply { setPadding(dp(16f), 0, dp(16f), 0) }
        for ((i, id) in AfterglowDesigns.IDS.withIndex()) {
            val pill = TextView(this).apply {
                text = AfterglowDesigns.NAMES[i]
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = dp(44f)
                setPadding(dp(16f), 0, dp(16f), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    AfterglowDesigns.choose(this@AfterglowActivity, id)
                    painter.touch()
                    markDesign()
                }
            }
            designs[id] = pill
            row.addView(pill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) leftMargin = dp(8f) })
        }
        pills = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            contentDescription = "Afterglow design"
            addView(row)
            setOnScrollChangeListener { _, _, _, _, _ -> if (painter.panels) painter.touch() }
        }

        fun key(icon: Int, says: String, size: Float, act: () -> Unit) = ImageButton(this).apply {
            setImageResource(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(size * 0.27f)
            setPadding(pad, pad, pad, pad)
            background = glass(size / 2f, on = false)
            contentDescription = says
            setOnClickListener {
                act()
                painter.touch()
            }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { leftMargin = dp(10f); rightMargin = dp(10f) }
        }
        play = key(R.drawable.ic_afterglow_pause, "Pause", 60f) { NowPlaying.playPause() }
        val keys = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(key(R.drawable.ic_afterglow_prev, "Previous song", 48f) { NowPlaying.previous() })
            addView(play)
            addView(key(R.drawable.ic_afterglow_next, "Next song", 48f) { NowPlaying.next() })
        }
        controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(pills)
            addView(keys)
            alpha = 0f
            visibility = View.INVISIBLE
        }
        return controls
    }

    /** The designs over the player's buttons; side by side on a phone held sideways, which has little height. */
    private fun arrange() {
        val sideways = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        controls.orientation = if (sideways) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val keys = controls.getChildAt(1)
        pills.layoutParams = if (sideways) LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        keys.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = if (sideways) 0 else dp(12f) }
        painter.controlsDp = if (sideways) 68f else 124f
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange()
    }

    private fun glass(radius: Float, on: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(if (on) 0xF2FFFFFF.toInt() else 0x8C14101A.toInt())
        if (!on) setStroke(dp(1f), 0x40FFFFFF)
    }

    private fun markDesign() {
        val now = AfterglowDesigns.chosen(this)
        for ((id, pill) in designs) {
            val on = id == now
            pill.background = glass(22f, on)
            pill.setTextColor(if (on) 0xFF14101A.toInt() else 0xFFFFFFFF.toInt())
            pill.isSelected = on
            if (on) pills.post { pills.smoothScrollTo(pill.left - (pills.width - pill.width) / 2, 0) }
        }
    }

    /** What the play button does now: the song may be paused or resumed anywhere. */
    private val watchPlay = object : Runnable {
        override fun run() {
            val playing = NowPlaying.current()?.playing == true
            if (play.tag != playing) {
                play.tag = playing
                play.setImageResource(if (playing) R.drawable.ic_afterglow_pause else R.drawable.ic_afterglow_play)
                play.contentDescription = if (playing) "Pause" else "Play"
            }
            controls.postDelayed(this, 300)
        }
    }

    private fun showControls() {
        val on = painter.awake && painter.panels
        if (on != (controls.tag == true)) {
            controls.tag = on
            controls.removeCallbacks(watchPlay)
            if (on) {
                markDesign()
                watchPlay.run()
            }
        }
        fade(controls, on)
        fade(close, painter.awake)
    }

    private fun hideBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars() // a dialog or the shade brought them back
    }

    private fun fade(v: View, on: Boolean) {
        v.animate().cancel()
        if (on) v.visibility = View.VISIBLE
        v.animate().alpha(if (on) 1f else 0f).setDuration(220)
            .withEndAction { if (!on) v.visibility = View.INVISIBLE }
    }

    override fun onStart() {
        super.onStart()
        painter.resume()
        painter.settle()
    }

    override fun onStop() {
        painter.pause()
        super.onStop()
    }

    override fun onDestroy() {
        controls.removeCallbacks(watchPlay)
        painter.stop()
        super.onDestroy()
    }

    // ---- the surface ----------------------------------------------------------

    override fun surfaceCreated(holder: SurfaceHolder) = Unit // surfaceChanged always follows, with the size

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        container = SurfaceContainer(holder.surface, width, height, resources.displayMetrics.densityDpi)
            .also { painter.onSurfaceAvailable(it) }
        tellArea()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        container?.let { painter.onSurfaceDestroyed(it) }
        container = null
    }

    private fun tellArea() {
        val c = container ?: return
        painter.onVisibleAreaChanged(Rect(insets.left, insets.top, c.width - insets.right, c.height - insets.bottom))
    }

    private companion object {
        const val TRANSPORT_DP = 66f // the painter's transport bar, along the bottom
    }
}
