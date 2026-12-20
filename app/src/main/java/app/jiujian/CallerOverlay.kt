package app.jiujian

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference
import kotlin.math.abs

// All mutations (including add/remove) happen synchronously on the main looper.
internal object CallerOverlay {
    private val handler = Handler(Looper.getMainLooper())
    // WindowManager owns the attached tree. Don't keep an extra strong
    // reference to a detached window or its callbacks after teardown.
    private var root: WeakReference<View>? = null
    private var status: WeakReference<TextView>? = null

    fun connected() { status?.get()?.text = "久见  ·  通话中" }

    fun dismiss(context: Context) {
        handler.removeCallbacksAndMessages(null)
        val view = root?.get()
        root = null
        status = null
        if (view == null) return
        runCatching { context.getSystemService(WindowManager::class.java)?.removeViewImmediate(view) }
    }

    fun preview(context: Context) {
        val app = context.applicationContext
        if (root?.get() != null) return
        val card = CallerCard(emptyList(),"顾言",listOf("大学同学 · 上海","上次见面  聊了摄影展"))
        val sample = CallerPrefs.visibility(app).display(card,app.screenLocked())
        if (show(app,emptyList(),sample,false) { dismiss(app) }) {
            handler.postDelayed({ dismiss(app) },8_000)
        } else Toast.makeText(app,"无法显示浮窗，请检查系统权限",Toast.LENGTH_SHORT).show()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(app: Context,ids: List<String>,display: CallerDisplay,answered: Boolean,close: () -> Unit): Boolean {
        dismiss(app)
        val wm = app.getSystemService(WindowManager::class.java) ?: return false
        val metrics = app.resources.displayMetrics
        fun dp(n: Int) = (n * metrics.density).toInt()
        fun text(value: String,size: Int,hex: String) = TextView(app).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(Color.parseColor(hex))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        return runCatching {
            val row = LinearLayout(app).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18),dp(10),dp(4),dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#103F37"))
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1),Color.parseColor("#458675"))
                }
                elevation = dp(7).toFloat()
            }
            val content = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
            val badge = text(when {
                ids.isEmpty() -> "久见  ·  来电预览"
                answered -> "久见  ·  通话中"
                else -> "久见  ·  来电识别"
            },12,"#ABDFCD")
            content.addView(badge)
            content.addView(text(display.title,20,"#FFFCF1").apply {
                setTypeface(typeface,Typeface.BOLD)
                setPadding(0,dp(2),0,dp(2))
            })
            if (metrics.heightPixels >= dp(520)) {
                display.details.forEach { content.addView(text(it,13,"#DEEEE7")) }
            }
            row.addView(content,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            row.addView(text("×",26,"#FFFCF1").apply {
                gravity = Gravity.CENTER
                contentDescription = "关闭来电卡片"
                setOnClickListener { close() }
            },dp(48),dp(48))
            val params = WindowManager.LayoutParams(
                minOf(metrics.widthPixels - dp(36),dp(360)),WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (metrics.heightPixels * 0.32f).toInt()
            }
            if (ids.isNotEmpty()) content.setOnClickListener {
                close()
                runCatching { app.startActivity(callIntent(app,ids,false)) }.onFailure {
                    Toast.makeText(app,"请打开久见查看联系人",Toast.LENGTH_SHORT).show()
                }
            }
            var downY = 0f
            var start = 0
            var moved = false
            val slop = ViewConfiguration.get(app).scaledTouchSlop
            content.setOnTouchListener { view,event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downY = event.rawY; start = params.y; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        val delta = (event.rawY - downY).toInt()
                        if (abs(delta) > slop) moved = true
                        if (moved) {
                            params.y = (start + delta).coerceIn(dp(16),maxOf(dp(16),metrics.heightPixels - row.height - dp(48)))
                            runCatching { wm.updateViewLayout(row,params) }
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!moved) view.performClick()
                }
                true
            }
            wm.addView(row,params)
            root = WeakReference<View>(row)
            status = WeakReference(badge)
        }.isSuccess
    }
}
