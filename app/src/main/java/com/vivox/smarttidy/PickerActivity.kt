package com.vivox.smarttidy

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.vivox.smarttidy.ui.FormatUtils
import com.vivox.smarttidy.ui.PickerScreen
import com.vivox.smarttidy.ui.theme.SmartTidyTheme
import java.io.File

class PickerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val requestedType = intent?.type?.lowercase().orEmpty()
        val imagesOnly = requestedType.startsWith("image/")

        setContent {
            SmartTidyTheme {
                PickerScreen(
                    imagesOnly = imagesOnly,
                    onFilePicked = { file -> returnPickedFile(file) },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    private fun returnPickedFile(file: File) {
        if (!file.exists()) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        val uri = FormatUtils.buildFileProviderUri(this, file)
        val mime = FormatUtils.resolveMimeType(file)
        val resultIntent = Intent().apply {
            data = uri
            type = mime
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }
}
