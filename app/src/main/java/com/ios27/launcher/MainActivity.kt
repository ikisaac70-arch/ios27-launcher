package com.ios27.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var webView: WebView

    @Volatile private var safeTopDp = 0
    @Volatile private var safeBotDp = 0
    @Volatile private var safeLeftDp = 0
    @Volatile private var safeRightDp = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()

        webView = WebView(this)
        webView.setBackgroundColor(Color.parseColor("#120308"))

        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        s.allowContentAccess = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.textZoom = 100

        webView.addJavascriptInterface(AndroidBridge(), "AndroidSystem")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pushSafeInsets()
            }
        }

        webView.setOnApplyWindowInsetsListener { _, insets ->
            val density = resources.displayMetrics.density.coerceAtLeast(1f)
            val topPx: Int
            val botPx: Int
            val leftPx: Int
            val rightPx: Int

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                topPx = sys.top
                botPx = sys.bottom
                leftPx = sys.left
                rightPx = sys.right
            } else {
                @Suppress("DEPRECATION")
                val t = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                val b = insets.systemWindowInsetBottom
                @Suppress("DEPRECATION")
                val l = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                val r = insets.systemWindowInsetRight
                val cut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) insets.displayCutout else null
                topPx = maxOf(t, cut?.safeInsetTop ?: 0)
                botPx = maxOf(b, cut?.safeInsetBottom ?: 0)
                leftPx = maxOf(l, cut?.safeInsetLeft ?: 0)
                rightPx = maxOf(r, cut?.safeInsetRight ?: 0)
            }

            safeTopDp = (topPx / density).roundToInt()
            safeBotDp = (botPx / density).roundToInt()
            safeLeftDp = (leftPx / density).roundToInt()
            safeRightDp = (rightPx / density).roundToInt()
            pushSafeInsets()
            insets
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    @Suppress("DEPRECATION")
    private fun setupEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            window.attributes = lp
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = lp
            }
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    private fun pushSafeInsets() {
        val js = "window.__applySafeInsets && window.__applySafeInsets($safeTopDp,$safeBotDp,$safeLeftDp,$safeRightDp);"
        webView.post { webView.evaluateJavascript(js, null) }
    }

    override fun onResume() {
        super.onResume()
        pushSafeInsets()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        webView.evaluateJavascript("window.__handleAndroidBack ? window.__handleAndroidBack() : false") { result ->
            if (result != "true" && !isDefaultLauncher()) {
                moveTaskToBack(true)
            }
        }
    }

    private fun isDefaultLauncher(): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.resolveActivity(
                homeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return res?.activityInfo?.packageName == packageName
    }

    private fun openIntent(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun getSafeInsets(): String {
            return JSONObject().apply {
                put("top", safeTopDp)
                put("bottom", safeBotDp)
                put("left", safeLeftDp)
                put("right", safeRightDp)
            }.toString()
        }

        @JavascriptInterface
        fun getBatteryLevel(): Int {
            val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (pct in 0..100) return pct
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            return if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }

        @JavascriptInterface
        fun isCharging(): Boolean {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            return status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }

        @JavascriptInterface
        fun getNetworkType(): String {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "offline"
            val net = cm.activeNetwork ?: return "offline"
            val caps = cm.getNetworkCapabilities(net) ?: return "offline"
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "offline"
            }
        }

        @JavascriptInterface
        fun getInstalledApps(): String {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }

            val items = resolved
                .filter { it.activityInfo.packageName != packageName }
                .map {
                    val label = it.loadLabel(packageManager)?.toString() ?: it.activityInfo.packageName
                    Pair(label, it.activityInfo.packageName)
                }
                .distinctBy { it.second }
                .sortedBy { it.first.lowercase() }

            val arr = JSONArray()
            for ((label, pkg) in items) {
                arr.put(JSONObject().put("label", label).put("packageName", pkg))
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun launchApp(pkg: String) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)
                ?: throw IllegalStateException("App not launchable: $pkg")
            openIntent(launch)
        }

        @JavascriptInterface
        fun setBrightness(value: Int) {
            val norm = (value.coerceIn(0, 255) / 255f).coerceIn(0.01f, 1f)
            runOnUiThread {
                val lp = window.attributes
                lp.screenBrightness = norm
                window.attributes = lp
            }
        }

        @JavascriptInterface
        fun setVolume(percent: Int) {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = ((percent.coerceIn(0, 100) / 100f) * max).roundToInt()
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }

        @JavascriptInterface
        fun setRotationLock(locked: Boolean) {
            runOnUiThread {
                requestedOrientation = if (locked) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_USER
                }
            }
        }

        @JavascriptInterface
        fun toggleTorch(on: Boolean) {
            val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            for (id in cm.cameraIdList) {
                val hasFlash = cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (hasFlash) {
                    cm.setTorchMode(id, on)
                    return
                }
            }
        }

        @JavascriptInterface
        fun openAirplaneSettings() {
            openIntent(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
        }

        @JavascriptInterface
        fun openInternetPanel() {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            openIntent(intent)
        }

        @JavascriptInterface
        fun openBluetoothSettings() {
            openIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        @JavascriptInterface
        fun openSettings() {
            openIntent(Intent(Settings.ACTION_SETTINGS))
        }

        @JavascriptInterface
        fun openCamera() {
            openIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        }

        @JavascriptInterface
        fun openCameraMode(mode: String) {
            val action = if (mode.contains("Video", ignoreCase = true)) {
                MediaStore.INTENT_ACTION_VIDEO_CAMERA
            } else {
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
            }
            openIntent(Intent(action))
        }

        @JavascriptInterface
        fun openCalculator() {
            openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
        }
    }
}
