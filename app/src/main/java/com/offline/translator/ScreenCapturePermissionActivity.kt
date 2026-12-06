package com.offline.translator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import com.offline.translator.service.TranslationForegroundService

class ScreenCapturePermissionActivity : Activity() {

    companion object {
        private const val REQUEST_MEDIA_PROJECTION = 9001

        fun createIntent(context: Context): Intent {
            return Intent(context, ScreenCapturePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(projectionManager.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                TranslationForegroundService.startWithProjection(this, resultCode, data)
            } else {
                TranslationForegroundService.notifyPermissionDenied(this)
            }
        }
        finish()
    }
}
