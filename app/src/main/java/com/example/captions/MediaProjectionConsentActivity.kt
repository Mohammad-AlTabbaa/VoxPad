package com.example.captions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat

/**
 * Lightweight translucent trampoline Activity required by Android to present
 * MediaProjectionManager.createScreenCaptureIntent() when starting internal audio
 * capture from the floating prompt pill or notification.
 * Falls back cleanly to microphone capture if declined or unavailable.
 */
class MediaProjectionConsentActivity : Activity() {

    private val target: String
        get() = intent?.getStringExtra(EXTRA_TARGET) ?: TARGET_CAPTIONS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            forwardMicFallback()
            finish()
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm == null) {
            forwardMicFallback()
            finish()
            return
        }

        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION)
        }.onFailure {
            forwardMicFallback()
            finish()
        }
    }

    @Deprecated("Using lightweight Activity without Fragment/AppCompat overhead")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_MEDIA_PROJECTION) {
            finish()
            return
        }
        if (resultCode == RESULT_OK && data != null) {
            val svcAction = if (target == TARGET_RECORDER) {
                CaptionOverlayService.ACTION_START_RECORDER_INTERNAL
            } else {
                CaptionOverlayService.ACTION_START_INTERNAL_CAPTURE
            }
            val svc = Intent(this, CaptionOverlayService::class.java).apply {
                action = svcAction
                putExtra(CaptionOverlayService.EXTRA_PROJECTION_RESULT_CODE, resultCode)
                putExtra(CaptionOverlayService.EXTRA_PROJECTION_DATA, data)
            }
            ContextCompat.startForegroundService(this, svc)
        } else {
            forwardMicFallback()
        }
        finish()
    }

    private fun forwardMicFallback() {
        val svcAction = if (target == TARGET_RECORDER) {
            CaptionOverlayService.ACTION_START_RECORDER_MIC_FALLBACK
        } else {
            CaptionOverlayService.ACTION_START_MIC_FALLBACK
        }
        val svc = Intent(this, CaptionOverlayService::class.java).apply {
            action = svcAction
        }
        ContextCompat.startForegroundService(this, svc)
    }

    companion object {
        private const val REQ_MEDIA_PROJECTION = 4401
        const val EXTRA_TARGET = "extra_target"
        const val TARGET_CAPTIONS = "captions"
        const val TARGET_RECORDER = "recorder"

        fun createIntent(context: Context, target: String = TARGET_CAPTIONS): Intent {
            return Intent(context, MediaProjectionConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_TARGET, target)
            }
        }
    }
}
