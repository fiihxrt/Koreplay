package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.PathParser
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.target.ImageViewTarget
import com.fongmi.vodplus.module.ExternalResult
import com.fongmi.vodplus.module.MediaCard
import com.fongmi.vodplus.module.ModuleEnvironment
import com.fongmi.vodplus.module.PageHost
import com.fongmi.vodplus.module.PageWidgets
import com.fongmi.vodplus.module.VpnControl
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.function.Consumer
import java.util.function.IntConsumer

/** 页面宿主与 Compose 容器之间的回调。 */
interface VpmPageContainer {
    fun openPage(route: String, instanceId: String)
    fun openSheet(route: String, instanceId: String)
    fun back()
    fun showDialog(title: String, content: View?, action: String, confirm: Runnable?)
    fun showChoose(title: String, items: Array<String>, selected: IntConsumer)
    fun launch(intent: Intent, result: Consumer<ExternalResult>)
    fun permissions(names: Array<String>, result: Consumer<Map<String, Boolean>>)
    fun setToolbarActions(actions: View): Boolean
    fun safeInsets(): Rect
    fun onSafeInsetsChanged(listener: Consumer<Rect>): AutoCloseable
    fun systemBars(status: Int, navigation: Int, darkIcons: Boolean): Boolean
    fun isDestroyed(): Boolean
}

class VpmPageHost(
    private val activity: Activity,
    private val module: VpmRuntime.VpmModule,
    private val instanceIdValue: String,
    private val container: VpmPageContainer,
    private val colors: Map<String, Int>,
) : PageHost {

    // 模块页 context 包 Material3 主题：SDK ModuleUi 的 MaterialButton/TextInputLayout/
    // MaterialRadioButton 等控件构造时 ThemeEnforcement 校验主题，壳子 MobileTheme 是
    // AppCompat 主题会抛 IllegalArgumentException 整 App 闪退（Mihomo 点添加订阅实测）。
    // 只包模块页，不动壳子 UI；Activity 仍在 baseContext 链上。
    private val themedContext: Context by lazy {
        ContextThemeWrapper(activity, com.github.tvbox.osc.mobile.R.style.VpmModuleTheme)
    }
    private val themedModuleContext: Context by lazy {
        ContextThemeWrapper(
            VpmRuntime.VpmModuleContext(activity, module),
            com.github.tvbox.osc.mobile.R.style.VpmModuleTheme,
        )
    }

    override fun context(): Context = themedContext

    override fun moduleViewContext(): Context = themedModuleContext

    override fun themeColors(): Map<String, Int> = colors

    override fun environment(): ModuleEnvironment = VpmRuntime.environment(module)

    override fun instanceId(): String = instanceIdValue

    override fun safeInsets(): Rect = container.safeInsets()

    override fun onSafeInsetsChanged(listener: Consumer<Rect>): AutoCloseable =
        container.onSafeInsetsChanged(listener)

    override fun setToolbarActions(actions: View): Boolean = container.setToolbarActions(actions)

    override fun openPage(route: String, instanceId: String) =
        container.openPage(route, instanceId)

    override fun openSheet(route: String, instanceId: String) =
        container.openSheet(route, instanceId)

    override fun back() = container.back()

    override fun openDetail(sourceKey: String, mediaId: String, title: String, poster: String) {
        VpmRuntime.navigator?.openDetail(sourceKey, mediaId, title, poster)
            ?: message("宿主详情入口不可用")
    }

    override fun play(url: String, title: String) {
        VpmRuntime.navigator?.play(url, title) ?: message("宿主播放入口不可用")
    }

    override fun systemBars(status: Int, navigation: Int, darkIcons: Boolean): Boolean =
        container.systemBars(status, navigation, darkIcons)

    override fun message(message: String) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun image(url: String, target: ImageView) {
        if (url.isBlank()) return
        val request = ImageRequest.Builder(activity)
            .data(url)
            .target(ImageViewTarget(target))
            .build()
        SingletonImageLoader.get(activity).enqueue(request)
    }

    override fun style(view: View) {
        val background = colors["background"] ?: Color.WHITE
        val onBackground = colors["onBackground"] ?: Color.BLACK
        fun apply(current: View) {
            if (current.background == null) current.setBackgroundColor(background)
            if (current is TextView && current.currentTextColor == Color.BLACK) {
                current.setTextColor(onBackground)
            }
            if (current is ViewGroup) {
                for (i in 0 until current.childCount) apply(current.getChildAt(i))
            }
        }
        apply(view)
    }

    override fun widgets(): PageWidgets = VpmWidgets(themedContext, colors) { url, target -> image(url, target) }

    override fun vpn(): VpnControl = VpmRuntime.vpnControl(module)

    override fun launch(intent: Intent, result: Consumer<ExternalResult>) =
        container.launch(intent, result)

    override fun permissions(
        permissions: Array<String>,
        result: Consumer<Map<String, Boolean>>,
    ) = container.permissions(permissions, result)

    override fun showCategories(
        types: org.json.JSONArray,
        current: Int,
        selected: IntConsumer,
    ): Boolean {
        val labels = Array(types.length()) { index ->
            val item = types.optJSONObject(index)
            item?.optString("type_name")?.takeIf { it.isNotBlank() }
                ?: item?.optString("name") ?: types.optString(index)
        }
        container.showChoose("分类", labels, selected)
        return true
    }

    override fun dialog(title: String, content: View?, action: String, confirm: Runnable?) =
        container.showDialog(title, content, action, confirm)

    override fun choose(title: String, items: Array<String>, selected: IntConsumer) =
        container.showChoose(title, items, selected)

    override fun <T> request(
        action: Callable<T>,
        success: Consumer<T>,
        failure: Consumer<Throwable>,
    ) {
        executor.execute {
            try {
                val result = action.call()
                activity.runOnUiThread {
                    // 模块回调异常（缺类等）只提示不闪退整 App。
                    if (!container.isDestroyed()) runCatching { success.accept(result) }
                        .onFailure { moduleRequestFailed(it) }
                }
            } catch (error: Throwable) {
                activity.runOnUiThread {
                    if (!container.isDestroyed()) runCatching { failure.accept(error) }
                        .onFailure { moduleRequestFailed(it) }
                }
            }
        }
    }

    private fun moduleRequestFailed(error: Throwable) {
        android.util.Log.e("VpmPageHost", "module request callback failed", error)
        runCatching {
            Toast.makeText(activity, "模块操作失败：${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "vpm-page-request").apply { isDaemon = true }
        }
    }
}

/** PageWidgets：宿主主题色的原生控件，模块只组织内容。 */
class VpmWidgets(
    private val context: Context,
    private val colors: Map<String, Int>,
    private val loadImage: (String, ImageView) -> Unit,
) : PageWidgets {

    private val background: Int get() = colors["background"] ?: Color.WHITE
    private val surface: Int get() = colors["surface"] ?: Color.rgb(245, 245, 245)
    private val onBackground: Int get() = colors["onBackground"] ?: Color.BLACK
    private val onSurfaceVariant: Int get() = colors["onSurfaceVariant"] ?: Color.GRAY
    private val primary: Int get() = colors["primary"] ?: Color.rgb(14, 124, 102)
    private val onPrimary: Int get() = colors["onPrimary"] ?: Color.WHITE
    private val outline: Int get() = colors["outline"] ?: Color.LTGRAY

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics,
        ).toInt()

    override fun text(value: String, style: PageWidgets.Text): TextView =
        TextView(context).apply {
            text = value
            when (style) {
                PageWidgets.Text.TITLE -> {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onBackground)
                }
                PageWidgets.Text.HEADING -> {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onBackground)
                }
                PageWidgets.Text.BODY -> {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(onBackground)
                }
                PageWidgets.Text.SECONDARY -> {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(onSurfaceVariant)
                }
                PageWidgets.Text.CAPTION -> {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(onSurfaceVariant)
                }
            }
        }

    override fun chip(value: String, click: Runnable?): TextView =
        TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(onBackground)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(surface)
                setStroke(dp(1), outline)
            }
            isClickable = click != null
            setOnClickListener { click?.run() }
        }

    override fun icon(icon: PageWidgets.Icon, description: String, click: Runnable?): ImageView =
        ImageView(context).apply {
            contentDescription = description
            setImageResource(
                when (icon) {
                    PageWidgets.Icon.SEARCH -> android.R.drawable.ic_menu_search
                    PageWidgets.Icon.SETTINGS -> android.R.drawable.ic_menu_preferences
                    PageWidgets.Icon.REFRESH -> android.R.drawable.ic_popup_sync
                    PageWidgets.Icon.BACK -> android.R.drawable.ic_media_previous
                    PageWidgets.Icon.FORWARD -> android.R.drawable.ic_media_next
                },
            )
            setColorFilter(onBackground)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = click != null
            setOnClickListener { click?.run() }
        }

    override fun search(hint: String): EditText =
        EditText(context).apply {
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(onBackground)
            setHintTextColor(onSurfaceVariant)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(surface)
            }
            isSingleLine = true
        }

    override fun surface(view: View) {
        view.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(surface)
        }
    }

    override fun vector(path: String, sizeDp: Int): android.graphics.drawable.Drawable {
        val parsed = PathParser.createPathFromPathData(path)
        val drawable = object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = onBackground
                style = android.graphics.Paint.Style.FILL
            }

            override fun draw(canvas: android.graphics.Canvas) {
                val scale = bounds.width() / 24f
                canvas.save()
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                canvas.scale(scale, scale)
                canvas.drawPath(parsed, paint)
                canvas.restore()
            }

            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                paint.colorFilter = colorFilter
            }
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
            override fun getIntrinsicWidth(): Int = dp(sizeDp)
            override fun getIntrinsicHeight(): Int = dp(sizeDp)
        }
        drawable.setBounds(0, 0, dp(sizeDp), dp(sizeDp))
        return drawable
    }

    override fun categories(
        labels: List<String>,
        current: Int,
        selected: IntConsumer,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        labels.forEachIndexed { index, label ->
            val item = chip(label) { selected.accept(index) }
            if (index == current) {
                item.setTextColor(onPrimary)
                item.background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(primary)
                }
            }
            item.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) }
            row.addView(item)
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    override fun mediaSurface(view: View) {
        view.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.argb(140, 0, 0, 0))
        }
        if (view is TextView) view.setTextColor(Color.WHITE)
    }

    override fun floatingAction(action: TextView) {
        action.setTextColor(onPrimary)
        action.background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(primary)
        }
        action.setPadding(dp(18), dp(12), dp(18), dp(12))
        action.gravity = Gravity.CENTER
    }

    override fun mediaCard(widthDp: Int, imageHeightDp: Int): MediaCard {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(imageHeightDp))
            setBackgroundColor(surface)
        }
        val badge = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.WHITE)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            visibility = View.GONE
        }
        val frame = FrameLayout(context).apply {
            addView(image)
            addView(
                badge,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END,
                ),
            )
        }
        val title = text("", PageWidgets.Text.BODY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(6), dp(2), 0)
        }
        val progress = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(onSurfaceVariant)
            visibility = View.GONE
        }
        root.addView(frame)
        root.addView(title)
        root.addView(progress)
        return object : MediaCard {
            override fun view(): View = root
            override fun bind(
                titleValue: String, imageUrl: String, badgeValue: String,
                progressPercent: Int, click: Runnable?,
            ) {
                title.text = titleValue
                if (imageUrl.isNotBlank()) loadImage(imageUrl, image)
                badge.text = badgeValue
                badge.visibility = if (badgeValue.isBlank()) View.GONE else View.VISIBLE
                if (progressPercent in 1..99) {
                    progress.text = "$progressPercent%"
                    progress.visibility = View.VISIBLE
                } else {
                    progress.visibility = View.GONE
                }
                root.isClickable = click != null
                root.setOnClickListener { click?.run() }
            }

            override fun recycle() {
                image.setImageDrawable(null)
                title.text = ""
            }
        }
    }
}
