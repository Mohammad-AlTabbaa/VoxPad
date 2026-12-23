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
            val svc = Intent(this, CaptionOverlayService::class.java).apply {
                action = CaptionOverlayService.ACTION_START_INTERNAL_CAPTURE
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
        val svc = Intent(this, CaptionOverlayService::class.java).apply {
            action = CaptionOverlayService.ACTION_START_MIC_FALLBACK
        }
        ContextCompat.startForegroundService(this, svc)
    }

    companion object {
        private const val REQ_MEDIA_PROJECTION = 4401

        fun createIntent(context: Context): Intent {
            return Intent(context, MediaProjectionConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        }
    }
}
