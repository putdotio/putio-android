package io.putdotio.android.playback

import android.content.Intent
import androidx.core.net.toUri

public const val VLC_PACKAGE: String = "org.videolan.vlc"

public fun vlcIntent(streamUrl: String, name: String, audio: Boolean): Intent =
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(streamUrl.toUri(), if (audio) "audio/*" else "video/*")
        .setPackage(VLC_PACKAGE)
        .putExtra("title", name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
