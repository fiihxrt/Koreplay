package com.github.tvbox.osc.mobile.vpm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference

/**
 * VPM 模块页 WebView 的 HTML5 全屏宿主接线。
 *
 * 模块（如蘑菇视频）自带 WebView + `<video>`，点全屏时 WebView 通过
 * WebChromeClient.onShowCustomView 把全屏视图交给宿主；模块自己的
 * WebChromeClient 没接这一步、宿主也没接，custom view 无处安放，
 * 表现就是点全屏黑屏。宿主侧遍历模块页视图树找到 WebView，
 * 用委托型 WebChromeClient 包住模块原 client：全屏由宿主接
 * （挂 decor、横屏、藏系统栏、退出恢复），其余回调原样转发模块。
 * 不改模块包本身。
 */
object VpmWebFullscreen {

    private var customView: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null
    private var activityRef: WeakReference<Activity>? = null
    private var previousOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    val isActive: Boolean get() = customView != null

    /** 扫描模块页视图树，给其中每个 WebView 包上全屏委托 client；后加的子视图也会补扫。 */
    fun install(root: View, activity: Activity) {
        scan(root, activity)
        if (root.getTag(TAG_LISTENER) != null) return
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { scan(root, activity) }
        root.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        root.setTag(TAG_LISTENER, layoutListener)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (view.viewTreeObserver.isAlive) {
                    view.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                view.setTag(TAG_LISTENER, null)
                view.removeOnAttachStateChangeListener(this)
            }
        })
    }

    private fun scan(view: View, activity: Activity) {
        if (view is WebView) {
            val current = view.webChromeClient
            if (current !is FullscreenChromeClient) {
                view.webChromeClient = FullscreenChromeClient(current, activity)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) scan(view.getChildAt(i), activity)
        }
    }

    private fun show(activity: Activity, view: View, cb: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            cb.onCustomViewHidden()
            return
        }
        customView = view
        callback = cb
        activityRef = WeakReference(activity)
        previousOrientation = activity.requestedOrientation
        (view.parent as? ViewGroup)?.removeView(view)
        val decor = activity.window.decorView as ViewGroup
        decor.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        view.setBackgroundColor(Color.BLACK)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowCompat.getInsetsController(activity.window, decor)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun hide() {
        val view = customView ?: return
        val activity = activityRef?.get()
        customView = null
        val cb = callback
        callback = null
        activityRef = null
        (view.parent as? ViewGroup)?.removeView(view)
        if (activity != null) {
            activity.requestedOrientation = previousOrientation
            val decor = activity.window.decorView
            WindowCompat.getInsetsController(activity.window, decor)
                .show(WindowInsetsCompat.Type.systemBars())
        }
        cb?.onCustomViewHidden()
    }

    /** 返回键/页面销毁时先退出全屏；返回 true 表示已消费。 */
    fun exit(): Boolean {
        if (customView == null) return false
        hide()
        return true
    }

    private const val TAG_LISTENER = 0x56504653 // "VPFS"

    private class FullscreenChromeClient(
        private val delegate: WebChromeClient?,
        private val activity: Activity,
    ) : WebChromeClient() {

        override fun onShowCustomView(view: View, cb: CustomViewCallback) {
            show(activity, view, cb)
        }

        override fun onHideCustomView() {
            hide()
        }

        // 以下全部原样转发模块原 client，不改变模块既有行为。
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            delegate?.onProgressChanged(view, newProgress) ?: super.onProgressChanged(view, newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            delegate?.onReceivedTitle(view, title) ?: super.onReceivedTitle(view, title)
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            delegate?.onReceivedIcon(view, icon) ?: super.onReceivedIcon(view, icon)
        }

        override fun onReceivedTouchIconUrl(view: WebView, url: String?, precomposed: Boolean) {
            delegate?.onReceivedTouchIconUrl(view, url, precomposed)
                ?: super.onReceivedTouchIconUrl(view, url, precomposed)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = delegate?.onShowFileChooser(webView, filePathCallback, fileChooserParams)
            ?: super.onShowFileChooser(webView, filePathCallback, fileChooserParams)

        override fun onJsAlert(
            view: WebView, url: String, message: String, result: JsResult,
        ): Boolean = delegate?.onJsAlert(view, url, message, result)
            ?: super.onJsAlert(view, url, message, result)

        override fun onJsConfirm(
            view: WebView, url: String, message: String, result: JsResult,
        ): Boolean = delegate?.onJsConfirm(view, url, message, result)
            ?: super.onJsConfirm(view, url, message, result)

        override fun onJsPrompt(
            view: WebView, url: String, message: String,
            defaultValue: String?, result: JsPromptResult,
        ): Boolean = delegate?.onJsPrompt(view, url, message, defaultValue, result)
            ?: super.onJsPrompt(view, url, message, defaultValue, result)

        override fun onJsBeforeUnload(
            view: WebView, url: String, message: String, result: JsResult,
        ): Boolean = delegate?.onJsBeforeUnload(view, url, message, result)
            ?: super.onJsBeforeUnload(view, url, message, result)

        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean =
            delegate?.onConsoleMessage(consoleMessage) ?: super.onConsoleMessage(consoleMessage)

        override fun onPermissionRequest(request: PermissionRequest) {
            if (delegate != null) delegate.onPermissionRequest(request)
            else super.onPermissionRequest(request)
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (delegate != null) delegate.onPermissionRequestCanceled(request)
            else super.onPermissionRequestCanceled(request)
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String, cb: GeolocationPermissions.Callback,
        ) {
            if (delegate != null) delegate.onGeolocationPermissionsShowPrompt(origin, cb)
            else super.onGeolocationPermissionsShowPrompt(origin, cb)
        }

        override fun onGeolocationPermissionsHidePrompt() {
            if (delegate != null) delegate.onGeolocationPermissionsHidePrompt()
            else super.onGeolocationPermissionsHidePrompt()
        }

        override fun onCreateWindow(
            view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message,
        ): Boolean = delegate?.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
            ?: super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)

        override fun onCloseWindow(window: WebView) {
            if (delegate != null) delegate.onCloseWindow(window) else super.onCloseWindow(window)
        }

        override fun onRequestFocus(view: WebView) {
            if (delegate != null) delegate.onRequestFocus(view) else super.onRequestFocus(view)
        }

        override fun getDefaultVideoPoster(): Bitmap? =
            delegate?.defaultVideoPoster ?: super.getDefaultVideoPoster()

        override fun getVideoLoadingProgressView(): View? =
            delegate?.videoLoadingProgressView ?: super.getVideoLoadingProgressView()

        override fun getVisitedHistory(callback: ValueCallback<Array<String>>) {
            if (delegate != null) delegate.getVisitedHistory(callback)
            else super.getVisitedHistory(callback)
        }
    }
}
