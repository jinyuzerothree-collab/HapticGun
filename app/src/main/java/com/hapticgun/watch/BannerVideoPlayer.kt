package com.hapticgun.watch

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup

/**
 * 击杀横幅视频播放器 —— 触发一次播一次，播完（或超时/点按）自动停并回到枪械页。
 *
 * 黑底 mp4 全屏覆盖（SurfaceView 置顶），修复 surfaceCreated 异步启动与安全回收。
 */
class BannerVideoPlayer(private val activity: android.app.Activity) {

    private val container: ViewGroup
        get() = activity.window.decorView as ViewGroup

    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var surfaceView: SurfaceView? = null
    private var surfaceReady = false
    private var pendingVideo: String? = null
    private var onCompleteCallback: (() -> Unit)? = null

    private val autoStopRunnable = Runnable {
        Log.i("BannerVideo", "auto-stop timeout reached, returning to gun")
        stop()
    }

    /** 击杀触发：播一次横幅视频（黑底全屏），播完/超时/点按自动移除 */
    fun playOnce(videoPath: String, maxDurationMs: Long = 4500L, onFinished: (() -> Unit)? = null) {
        activity.runOnUiThread {
            mainHandler.removeCallbacks(autoStopRunnable)
            onCompleteCallback = onFinished
            pendingVideo = videoPath
            if (surfaceView == null) {
                attachSurface()
            } else if (surfaceReady) {
                pendingVideo = null
                startInternal(videoPath, maxDurationMs)
            }
            // 安全超时：防止合集长视频长时间霸屏
            mainHandler.postDelayed(autoStopRunnable, maxDurationMs)
        }
    }

    fun stop() {
        activity.runOnUiThread {
            mainHandler.removeCallbacks(autoStopRunnable)
            pendingVideo = null
            val p = player
            player = null
            if (p != null) {
                runCatching { if (p.isPlaying) p.stop() }
                runCatching { p.release() }
            }
            hideSurface()
            val cb = onCompleteCallback
            onCompleteCallback = null
            cb?.invoke()
        }
    }

    private fun attachSurface() {
        val sv = SurfaceView(container.context).apply {
            setZOrderOnTop(true)
            setOnClickListener { stop() } // 点按屏幕可提前结束视频回到枪页
        }
        container.addView(
            sv,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        sv.holder.setFormat(android.graphics.PixelFormat.OPAQUE)
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                val next = pendingVideo
                if (next != null) {
                    pendingVideo = null
                    startInternal(next, 4500L)
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
            }
        })
        surfaceView = sv
    }

    private fun hideSurface() {
        surfaceView?.let { sv ->
            runCatching { container.removeView(sv) }
        }
        surfaceView = null
        surfaceReady = false
    }

    private fun startInternal(path: String, maxDurationMs: Long) {
        try {
            val old = player
            player = null
            if (old != null) {
                runCatching { if (old.isPlaying) old.stop() }
                runCatching { old.release() }
            }
            val holder = surfaceView?.holder ?: return
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                setDataSource(path)
                setDisplay(holder)
                setOnCompletionListener {
                    stop()
                }
                setOnErrorListener { _, what, extra ->
                    Log.w("BannerVideo", "error what=$what extra=$extra path=$path")
                    stop()
                    true
                }
                prepare()
                start()
            }
            mainHandler.removeCallbacks(autoStopRunnable)
            mainHandler.postDelayed(autoStopRunnable, maxDurationMs)
            Log.i("BannerVideo", "playing: $path")
        } catch (e: Exception) {
            Log.w("BannerVideo", "startInternal failed: $path", e)
            stop()
        }
    }
}
