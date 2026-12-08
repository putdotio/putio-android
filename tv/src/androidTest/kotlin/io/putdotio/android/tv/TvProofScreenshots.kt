package io.putdotio.android.tv

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun proofDirectory(name: String): File {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    return File(requireNotNull(context.getExternalFilesDir(null)), name).also {
        check(it.mkdirs() || it.isDirectory)
    }
}

internal fun saveProofScreenshot(directory: File, label: String) {
    val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    try {
        File(directory, "$label.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }
}

internal fun ComposeTestRule.captureProof(directory: File, label: String, settleMillis: Long = 0L) {
    waitForIdle()
    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    Thread.sleep(settleMillis)
    saveProofScreenshot(directory, label)
}
