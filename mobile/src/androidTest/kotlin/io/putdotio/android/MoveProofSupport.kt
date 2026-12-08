package io.putdotio.android

import androidx.test.platform.app.InstrumentationRegistry

internal fun moveProofScreenshot(label: String) {
    val runId = InstrumentationRegistry.getArguments().getString("putio.move.runId")
    require(runId != null && runId.matches(Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")))
    require(label in setOf("cancel-picker", "collision", "folder-result", "ancestor-result", "root-result",
        "synthetic-back-files", "synthetic-back-account"))
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.waitForIdle(100, 3_000)
    saveProofScreenshot(proofDirectory("move-proof-$runId"), label)
}
