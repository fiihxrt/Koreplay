package com.github.tvbox.osc.mobile.ui.node

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Owns immersive system bars only while this browser window is in fullscreen.
 *
 * 网页站源（WebHome）全屏时照 MusicK 的沉浸做法藏头顶状态栏（连导航栏一起）：
 * FLAG_FULLSCREEN + 旧版 immersive sticky flags + WindowInsetsController 三层叠加，
 * 再加守卫防系统/宿主把栏弹回来；退出全屏/离开页面时全部还原。
 */
@Suppress("DEPRECATION")
@Composable
internal fun WebviewImmersiveMode(window: Window?, enabled: Boolean) {
    DisposableEffect(window, enabled) {
        if (window == null || !enabled) {
            onDispose { }
        } else {
            val decor = window.decorView
            val controller = WindowCompat.getInsetsController(window, decor)
            val initialInsets = ViewCompat.getRootWindowInsets(decor)
            // A newly created Dialog can enter composition before its first insets dispatch.
            // In that case the existing window flags describe its initial visibility.
            val initialStatusVisible = initialInsets?.isVisible(WindowInsetsCompat.Type.statusBars())
                ?: (decor.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0 &&
                    window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN == 0)
            val initialNavigationVisible = initialInsets?.isVisible(WindowInsetsCompat.Type.navigationBars())
                ?: (decor.systemUiVisibility and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0)
            val initialBehavior = controller.systemBarsBehavior
            val initialSystemUiVisibility = decor.systemUiVisibility
            val initialHadFullscreenFlag =
                window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN != 0
            var active = true
            var rehideScheduled = false

            fun hideSystemBars() {
                if (!active) return
                // 第一层：窗口全屏 flag，状态栏直接不占位
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                // 第二层：旧版 immersive sticky，老系统/厂商 ROM 也藏
                decor.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                // 第三层：新版 insets controller，边缘滑动才临时露出
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }

            // 守卫：栏又被系统/宿主显示出来时，延迟再藏。延迟是为了让边缘滑动
            // 临时露出的栏先按系统节奏自己收回去，不跟手指抢；到时还露着才强藏。
            fun scheduleRehide() {
                if (!active || rehideScheduled) return
                rehideScheduled = true
                decor.postDelayed({
                    rehideScheduled = false
                    if (!active) return@postDelayed
                    val insets = ViewCompat.getRootWindowInsets(decor)
                    val visible = insets == null ||
                        insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
                        insets.isVisible(WindowInsetsCompat.Type.navigationBars())
                    if (visible && decor.hasWindowFocus()) hideSystemBars()
                }, 2_500L)
            }

            // Reapply after a file picker or another window releases focus.
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) hideSystemBars()
            }
            var lastLayoutCheck = 0L
            val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                if (!active) return@OnGlobalLayoutListener
                val now = SystemClock.uptimeMillis()
                if (now - lastLayoutCheck < 400L) return@OnGlobalLayoutListener
                lastLayoutCheck = now
                val insets = ViewCompat.getRootWindowInsets(decor) ?: return@OnGlobalLayoutListener
                if (insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars())
                ) {
                    scheduleRehide()
                }
            }
            val observer = decor.viewTreeObserver
            observer.addOnWindowFocusChangeListener(focusListener)
            observer.addOnGlobalLayoutListener(layoutListener)
            hideSystemBars()
            // 进入瞬间主题/宿主可能再刷一次系统栏样式把栏顶回来，稍后再压一次
            decor.postDelayed({ hideSystemBars() }, 350L)
            decor.postDelayed({ hideSystemBars() }, 1_200L)

            onDispose {
                active = false
                val currentObserver = if (observer.isAlive) observer else decor.viewTreeObserver
                if (currentObserver.isAlive) {
                    currentObserver.removeOnWindowFocusChangeListener(focusListener)
                    currentObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                if (!initialHadFullscreenFlag) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                }
                decor.systemUiVisibility = initialSystemUiVisibility
                controller.systemBarsBehavior = initialBehavior
                if (initialStatusVisible) controller.show(WindowInsetsCompat.Type.statusBars())
                else controller.hide(WindowInsetsCompat.Type.statusBars())
                if (initialNavigationVisible) controller.show(WindowInsetsCompat.Type.navigationBars())
                else controller.hide(WindowInsetsCompat.Type.navigationBars())
            }
        }
    }
}
