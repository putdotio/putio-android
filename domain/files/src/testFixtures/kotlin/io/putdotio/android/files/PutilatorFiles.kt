package io.putdotio.android.files

import io.putdotio.sdk.PutioClient
import java.net.HttpURLConnection.HTTP_PARTIAL
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request

public object PutilatorFiles {
    public const val NAME: String = "Quiet Hours.mp4"
    public const val FOLDER: String = "Films"
    public val destination: FilesItemId = FilesItemId(12)

    public fun checkStream(client: PutioClient, http: OkHttpClient, address: String) {
        check(client.config.baseUrl == "$address/v2/" && client.config.uploadBaseUrl == "$address/v2/")
        val stream = runBlocking { SdkFilesStreamUrls(client).originalStreamUrl(FilesItemId(11)) }
        check(stream is FilesStreamUrlResult.Ready && stream.url.startsWith("$address/"))
        val request = Request.Builder().url(stream.url).header("Range", "bytes=4-7").build()
        http.newCall(request).execute().use {
            check(it.code == HTTP_PARTIAL && it.body.string() == "ftyp") { "Expected the MP4 file type box" }
        }
    }
}
