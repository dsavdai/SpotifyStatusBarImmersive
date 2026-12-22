package io.github.dsavdai.spotifyimmersive

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap

class MainHook : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "SpotifyImmersive"
        private const val TARGET_PACKAGE = "com.spotify.music"

        private val hookedWindowClasses = Collections.synchronizedSet(HashSet<String>())
        private val nowPlayingWindows =
            Collections.synchronizedMap(WeakHashMap<Window, Boolean>())
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return

        XposedBridge.log("$TAG: Loaded in $TARGET_PACKAGE (${lpparam.processName})")
        hookActivityLifecycle()
        tryHookPhoneWindow(lpparam.classLoader)
    }

    private fun hookActivityLifecycle() {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onCreate",
            Bundle::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (isNowPlayingActivity(activity)) {
                        XposedBridge.log("$TAG: Detected NowPlaying in onCreate: ${activity.javaClass.name}")
                        registerAndApply(activity)
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (isNowPlayingActivity(activity)) {
                        registerAndApply(activity)
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onWindowFocusChanged",
            Boolean::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val hasFocus = param.args.firstOrNull() as? Boolean ?: false
                    if (!hasFocus) return
                    val activity = param.thisObject as? Activity ?: return
                    if (isNowPlayingActivity(activity)) {
                        registerAndApply(activity)
                    }
                }
            }
        )
    }

    private fun tryHookPhoneWindow(classLoader: ClassLoader) {
        val phoneWindowClass = runCatching {
            XposedHelpers.findClass("com.android.internal.policy.PhoneWindow", classLoader)
        }.getOrNull() ?: return
        hookWindowClass(phoneWindowClass)
    }

    private fun hookWindowClass(windowClass: Class<*>) {
        if (!hookedWindowClasses.add(windowClass.name)) return
        XposedBridge.log("$TAG: Hooking window class: ${windowClass.name}")

        // Intercept statusBarColor changes on Now Playing windows
        runCatching {
            XposedHelpers.findAndHookMethod(
                windowClass,
                "setStatusBarColor",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val window = param.thisObject as? Window ?: return
                        if (nowPlayingWindows[window] == true) {
                            param.args[0] = Color.TRANSPARENT
                        }
                    }
                }
            )
        }.onFailure {
            XposedBridge.log("$TAG: Failed to hook setStatusBarColor: ${it.message}")
        }

        // Disable Android 10+ forced contrast scrim behind transparent status bar
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                XposedHelpers.findAndHookMethod(
                    windowClass,
                    "setStatusBarContrastEnforced",
                    Boolean::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val window = param.thisObject as? Window ?: return
                            if (nowPlayingWindows[window] == true) {
                                param.args[0] = false
                            }
                        }
                    }
                )
            }
        }

        // Keep edge-to-edge enabled on Android 11+ Now Playing windows
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                XposedHelpers.findAndHookMethod(
                    windowClass,
                    "setDecorFitsSystemWindows",
                    Boolean::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val window = param.thisObject as? Window ?: return
                            if (nowPlayingWindows[window] == true) {
                                param.args[0] = false
                            }
                        }
                    }
                )
            }
        }
    }

    private fun isNowPlayingActivity(activity: Activity): Boolean {
        val name = activity.javaClass.name
        return name.contains("nowplaying", ignoreCase = true) ||
            name.contains("NowPlaying", ignoreCase = false)
    }

    private fun registerAndApply(activity: Activity) {
        val window = activity.window ?: return
        nowPlayingWindows[window] = true
        hookWindowClass(window.javaClass)
        applyImmersiveStatusBar(activity, window)
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveStatusBar(activity: Activity, window: Window) {
        // Draw behind system bars with a fully transparent status bar
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT

        // Extend layout into notch / punch-hole cutout area
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            if (lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = lp
            }
        }

        // Disable automatic contrast scrim behind the status bar
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
        }

        val decorView = window.decorView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            decorView.systemUiVisibility = decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }

        // Wait one layout pass so system status bar background / scrim views exist
        decorView.post {
            runCatching {
                clearStatusBarScrim(activity, decorView)
            }.onFailure {
                XposedBridge.log("$TAG: Error clearing scrim: ${it.message}")
            }
        }
    }

    private fun clearStatusBarScrim(activity: Activity, decorView: View) {
        val statusBarBgId =
            decorView.resources.getIdentifier("statusBarBackground", "id", "android")
        if (statusBarBgId != 0) {
            decorView.findViewById<View>(statusBarBgId)?.apply {
                setBackgroundColor(Color.TRANSPARENT)
                alpha = 0f
            }
        }

        val statusBarHeight = getStatusBarHeight(activity)
        if (statusBarHeight <= 0 || decorView !is ViewGroup) return

        val screenWidth = activity.resources.displayMetrics.widthPixels
        clearMatchingTopScrims(decorView, statusBarHeight, screenWidth, depth = 0)
    }

    /**
     * Clears plain solid-color overlay views positioned strictly over the status bar region
     * (without hiding any header containers or buttons).
     */
    private fun clearMatchingTopScrims(
        viewGroup: ViewGroup,
        statusBarHeight: Int,
        screenWidth: Int,
        depth: Int
    ) {
        if (depth > 4) return

        val minHeight = (statusBarHeight * 0.7f).toInt()
        val maxHeight = (statusBarHeight * 1.35f).toInt()
        val minWidth = (screenWidth * 0.9f).toInt()

        for (i in 0 until viewGroup.childCount) {
            val child = viewGroup.getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE) continue

            if (child is ViewGroup) {
                clearMatchingTopScrims(child, statusBarHeight, screenWidth, depth + 1)
                continue
            }

            if (child.javaClass != View::class.java) continue
            val bg = child.background as? ColorDrawable ?: continue
            if (Color.alpha(bg.color) == 0) continue

            val loc = IntArray(2)
            child.getLocationInWindow(loc)
            val isAtTop = loc[1] in 0..4
            val isStatusBarSized =
                child.height in minHeight..maxHeight && child.width >= minWidth

            if (isAtTop && isStatusBarSized) {
                XposedBridge.log(
                    "$TAG: Clearing top scrim view (w=${child.width}, h=${child.height}, color=#${
                        Integer.toHexString(bg.color)
                    })"
                )
                child.setBackgroundColor(Color.TRANSPARENT)
                child.alpha = 0f
            }
        }
    }

    private fun getStatusBarHeight(activity: Activity): Int {
        val resId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) activity.resources.getDimensionPixelSize(resId) else 0
    }
}
