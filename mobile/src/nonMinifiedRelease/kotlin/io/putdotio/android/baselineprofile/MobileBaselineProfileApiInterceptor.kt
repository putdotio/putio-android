package io.putdotio.android.baselineprofile

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal class MobileBaselineProfileApiInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (code, body) = route(request.method, request.url)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == HTTP_OK) "OK" else "Not Found")
            .body(body.toResponseBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun route(method: String, url: HttpUrl): Pair<Int, String> {
        val path = url.encodedPath.removePrefix("/v2")
        return when (method) {
            "GET" -> routeGet(path, url)
            "POST" -> routePost(path)
            "PUT", "DELETE" -> routeConfigMutation(path)
            else -> unhandled(method, url.encodedPath)
        }
    }

    private fun routeGet(path: String, url: HttpUrl): Pair<Int, String> {
        val staticBody = STATIC_GET_ROUTES[path]
        return when {
            staticBody != null -> HTTP_OK to staticBody
            path.startsWith("/oauth2/oob/code/") && path.length > OOB_CODE_PREFIX_LENGTH ->
                HTTP_OK to OOB_MATCH_JSON
            path == "/files/list" -> {
                val parentId = url.queryParameter("parent_id")?.toLongOrNull() ?: ROOT_ID
                HTTP_OK to filesListJson(parentId)
            }
            else -> routeFileGet(path, url.encodedPath)
        }
    }

    private fun routeFileGet(path: String, fullPath: String): Pair<Int, String> {
        val segments = path.takeIf { it.startsWith("/files/") }?.removePrefix("/files/")?.split('/')
        val fileId = segments?.firstOrNull()?.toLongOrNull()
        val body = when {
            segments == null || fileId == null -> null
            segments.size == 1 -> fileEnvelopeJson(fileId)
            segments.size == TWO_SEGMENTS && segments[1] == "subtitles" -> EMPTY_SUBTITLES_JSON
            segments.size == TWO_SEGMENTS && segments[1] == "start-from" -> START_FROM_JSON
            else -> null
        }
        return if (body != null) HTTP_OK to body else unhandled("GET", fullPath)
    }

    private fun routePost(path: String): Pair<Int, String> =
        when (path) {
            "/oauth/grants/logout",
            "/account/settings",
            -> HTTP_OK to OK_JSON
            "/files/list/continue" -> HTTP_OK to EMPTY_FILES_JSON
            "/transfers/list/continue" -> HTTP_OK to EMPTY_TRANSFERS_JSON
            else -> unhandled("POST", "/v2$path")
        }

    private fun routeConfigMutation(path: String): Pair<Int, String> =
        if (path.startsWith("/config/") && path.length > CONFIG_PREFIX_LENGTH) {
            HTTP_OK to OK_JSON
        } else {
            unhandled("WRITE", "/v2$path")
        }

    private fun unhandled(method: String, path: String): Pair<Int, String> =
        HTTP_NOT_FOUND to
            """{"error_type":"BASELINE_PROFILE_UNHANDLED_ROUTE","status":"ERROR",""" +
            """"status_code":404,"error_message":"Unhandled offline baseline profile request: $method $path"}"""

    private data class FixtureFile(
        val id: Long,
        val parentId: Long,
        val name: String,
        val size: Long,
        val createdAt: String,
        val fileType: String,
        val contentType: String,
        val isMp4Available: Boolean = false,
        val startFrom: Double? = null,
        val durationSeconds: Double? = null,
    )

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_NOT_FOUND = 404
        const val ROOT_ID = 0L
        const val TWO_SEGMENTS = 2
        const val OOB_CODE_PREFIX_LENGTH = "/oauth2/oob/code/".length
        const val CONFIG_PREFIX_LENGTH = "/config/".length
        const val USER_ID = 1001L
        const val FOLDER_COUNT = 4
        const val VIDEO_COUNT = 10
        const val AUDIO_COUNT = 4
        const val EXTRA_FILE_COUNT = 6
        const val TRANSFER_COUNT = 16
        const val EVENT_COUNT = 20
        const val CHILD_COUNT = 3
        const val FIRST_FILE_ID = 101L
        const val FIRST_CHILD_ID_MULTIPLIER = 1000L
        const val BASE_VIDEO_SIZE = 734_003_200L
        const val USED_DISK_BYTES = 412_316_860_416L
        const val SIZE_STEP = 12_582_912L
        const val AUDIO_SIZE = 18_874_368L
        const val DOC_SIZE = 4_194_304L
        const val VIDEO_DURATION_SECONDS = 3_600.0
        const val PARTIAL_START_SECONDS = 420.0
        const val AUDIO_DURATION_SECONDS = 240.0
        const val DOWNLOAD_PERCENT = 64.0
        const val COMPLETE_PERCENT = 100.0
        const val SEEDING_RATIO = 1.5
        const val DOWNLOAD_SPEED = 8_388_608.0
        const val ESTIMATED_SECONDS = 45.0
        const val DOWNLOADING_INDEX = 0
        const val SEEDING_INDEX = 1
        const val QUEUED_INDEX = 2
        const val DAY_OFFSET = 10
        const val MOD_EVENT_TYPES = 4
        const val EVENT_UPLOAD_INDEX = 1
        const val EVENT_SHARED_INDEX = 2
        const val EVENT_ZIP_INDEX = 3
        const val HOURS_MOD = 24

        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        const val OK_JSON = """{"status":"OK"}"""
        const val OOB_CODE_JSON =
            """{"code":"BP0001","qr_code_url":"https://put.io/link?code=BP0001","status":"OK"}"""
        const val OOB_MATCH_JSON =
            """{"oauth_token":"BP_OFFLINE_TOKEN_00000001","status":"OK"}"""
        const val VALIDATE_JSON =
            """{"result":true,"token_id":1,"token_scope":"all","user_id":1001}"""
        const val SETTINGS_BODY =
            """{"sort_by":"NAME_ASC","tunnel_route_name":"default","next_episode":true,""" +
                """"use_start_from":true,"history_enabled":true,"trash_enabled":true,""" +
                """"show_optimistic_usage":false,"two_factor_enabled":false,"hide_subtitles":false,""" +
                """"dont_autoselect_subtitles":false,"diagnostics_enabled":false,""" +
                """"product_analytics_enabled":false,"played_threshold_percent":90}"""
        const val ACCOUNT_SETTINGS_JSON = """{"settings":$SETTINGS_BODY,"status":"OK"}"""
        const val ACCOUNT_INFO_JSON =
            """{"info":{"user_id":1001,"username":"baseline-profile",""" +
                """"mail":"baseline-profile@example.invalid","avatar_url":"",""" +
                """"disk":{"avail":687194767360,"size":1099511627776,"used":412316860416},""" +
                """"settings":$SETTINGS_BODY,"account_status":"active","trash_size":0,""" +
                """"account_active":true,"download_token":"BP_DOWNLOAD_TOKEN_00000001",""" +
                """"features":{},"is_sub_account":false},"status":"OK"}"""
        const val APP_CONFIG_JSON =
            """{"config":{"dismissed.product_analytics_prompt":true,"pinned_files":[101,102,103]},"status":"OK"}"""
        const val ROUTES_JSON =
            """{"routes":[{"name":"default","description":"Default","hosts":[]},""" +
                """{"name":"eu","description":"Europe","hosts":[]}],"status":"OK"}"""
        const val GRANTS_JSON = """{"apps":[],"status":"OK"}"""
        const val CLIENTS_JSON = """{"clients":[],"status":"OK"}"""
        const val EMPTY_TRASH_JSON = """{"files":[],"cursor":null,"total":0,"trash_size":0,"status":"OK"}"""
        const val EMPTY_SHARES_JSON = """{"public_shares":[],"status":"OK"}"""
        const val EMPTY_SUBTITLES_JSON = """{"default":null,"subtitles":[],"status":"OK"}"""
        const val START_FROM_JSON = """{"start_from":0.0,"status":"OK"}"""
        const val EMPTY_FILES_JSON = """{"files":[],"cursor":null,"total":0,"status":"OK"}"""
        const val EMPTY_TRANSFERS_JSON = """{"transfers":[],"cursor":null,"total":0,"status":"OK"}"""

        val ROOT_FILES: List<FixtureFile> = buildRootFiles()
        val FILES_BY_ID: Map<Long, FixtureFile> = ROOT_FILES.associateBy { it.id }

        val ROOT_FILES_LIST_JSON: String = buildFilesListJson(
            parent = FixtureFile(
                id = ROOT_ID,
                parentId = -1L,
                name = "Your Files",
                size = USED_DISK_BYTES,
                createdAt = "2026-01-01T00:00:00",
                fileType = "FOLDER",
                contentType = "application/x-directory",
            ),
            files = ROOT_FILES,
        )

        val SEARCH_JSON: String = run {
            val matches = ROOT_FILES.take(CHILD_COUNT).joinToString(",", transform = ::fileJson)
            """{"cursor":null,"files":[$matches],"total":$CHILD_COUNT,"status":"OK"}"""
        }

        val TRANSFERS_LIST_JSON: String = buildTransfersListJson()
        val HISTORY_LIST_JSON: String = buildHistoryListJson()

        val STATIC_GET_ROUTES: Map<String, String> = mapOf(
            "/oauth2/oob/code" to OOB_CODE_JSON,
            "/oauth2/validate" to VALIDATE_JSON,
            "/account/info" to ACCOUNT_INFO_JSON,
            "/account/settings" to ACCOUNT_SETTINGS_JSON,
            "/config" to APP_CONFIG_JSON,
            "/files/search" to SEARCH_JSON,
            "/transfers/list" to TRANSFERS_LIST_JSON,
            "/events/list" to HISTORY_LIST_JSON,
            "/tunnel/routes" to ROUTES_JSON,
            "/oauth/grants" to GRANTS_JSON,
            "/oauth/clients" to CLIENTS_JSON,
            "/trash/list" to EMPTY_TRASH_JSON,
            "/public_share/list" to EMPTY_SHARES_JSON,
        )

        fun filesListJson(parentId: Long): String {
            if (parentId == ROOT_ID) return ROOT_FILES_LIST_JSON
            val parent = FILES_BY_ID[parentId] ?: syntheticFile(parentId, isFolder = true)
            val children = List(CHILD_COUNT) { index ->
                val childId = parentId * FIRST_CHILD_ID_MULTIPLIER + index + 1L
                FixtureFile(
                    id = childId,
                    parentId = parentId,
                    name = "Episode ${index + 1}.mkv",
                    size = BASE_VIDEO_SIZE + index * SIZE_STEP,
                    createdAt = "2026-05-0${index + 1}T12:00:00",
                    fileType = "VIDEO",
                    contentType = "video/x-matroska",
                    isMp4Available = true,
                    durationSeconds = VIDEO_DURATION_SECONDS,
                )
            }
            return buildFilesListJson(parent, children)
        }

        fun fileEnvelopeJson(fileId: Long): String {
            val file = FILES_BY_ID[fileId] ?: syntheticFile(fileId, isFolder = false)
            return """{"file":${fileJson(file)},"status":"OK"}"""
        }

        private fun syntheticFile(id: Long, isFolder: Boolean): FixtureFile =
            if (isFolder) {
                FixtureFile(
                    id = id,
                    parentId = ROOT_ID,
                    name = "Folder $id",
                    size = BASE_VIDEO_SIZE,
                    createdAt = "2026-05-01T10:00:00",
                    fileType = "FOLDER",
                    contentType = "application/x-directory",
                )
            } else {
                FixtureFile(
                    id = id,
                    parentId = ROOT_ID,
                    name = "Sample Video $id.mp4",
                    size = BASE_VIDEO_SIZE,
                    createdAt = "2026-05-01T10:00:00",
                    fileType = "VIDEO",
                    contentType = "video/mp4",
                    isMp4Available = true,
                    durationSeconds = VIDEO_DURATION_SECONDS,
                )
            }

        private fun buildRootFiles(): List<FixtureFile> {
            val folders = List(FOLDER_COUNT) { idx ->
                FixtureFile(
                    id = FIRST_FILE_ID + idx,
                    parentId = ROOT_ID,
                    name = "Collection ${idx + 1}",
                    size = BASE_VIDEO_SIZE * (idx + 1),
                    createdAt = "2026-05-${DAY_OFFSET + idx}T09:00:00",
                    fileType = "FOLDER",
                    contentType = "application/x-directory",
                )
            }
            val videos = List(VIDEO_COUNT) { idx ->
                FixtureFile(
                    id = FIRST_FILE_ID + FOLDER_COUNT + idx,
                    parentId = ROOT_ID,
                    name = "Feature Film ${idx + 1} 1080p.mp4",
                    size = BASE_VIDEO_SIZE + idx * SIZE_STEP,
                    createdAt = "2026-05-${DAY_OFFSET + idx}T14:00:00",
                    fileType = "VIDEO",
                    contentType = "video/mp4",
                    isMp4Available = true,
                    startFrom = if (idx % 2 == 0) PARTIAL_START_SECONDS else 0.0,
                    durationSeconds = VIDEO_DURATION_SECONDS,
                )
            }
            val audio = buildAudio(FIRST_FILE_ID + FOLDER_COUNT + VIDEO_COUNT)
            val extras = buildExtraFiles(FIRST_FILE_ID + FOLDER_COUNT + VIDEO_COUNT + AUDIO_COUNT)
            return folders + videos + audio + extras
        }

        private fun buildAudio(startId: Long): List<FixtureFile> =
            List(AUDIO_COUNT) { idx ->
                FixtureFile(
                    id = startId + idx,
                    parentId = ROOT_ID,
                    name = "Soundtrack Track ${idx + 1}.flac",
                    size = AUDIO_SIZE + idx * DOC_SIZE,
                    createdAt = "2026-05-${DAY_OFFSET + idx}T16:00:00",
                    fileType = "AUDIO",
                    contentType = "audio/flac",
                    durationSeconds = AUDIO_DURATION_SECONDS,
                )
            }

        private fun buildExtraFiles(startId: Long): List<FixtureFile> {
            val extras = listOf(
                Triple("Poster Frame 1.png", "IMAGE", "image/png"),
                Triple("Poster Frame 2.jpg", "IMAGE", "image/jpeg"),
                Triple("Production Notes.pdf", "PDF", "application/pdf"),
                Triple("Release Changelog.txt", "TEXT", "text/plain"),
                Triple("Subtitles Pack.zip", "ARCHIVE", "application/zip"),
                Triple("Checksums.bin", "FILE", "application/octet-stream"),
            )
            return extras.take(EXTRA_FILE_COUNT).mapIndexed { idx, (name, fileType, mime) ->
                FixtureFile(
                    id = startId + idx,
                    parentId = ROOT_ID,
                    name = name,
                    size = DOC_SIZE * (idx + 1),
                    createdAt = "2026-05-${DAY_OFFSET + idx}T18:00:00",
                    fileType = fileType,
                    contentType = mime,
                )
            }
        }

        private fun buildFilesListJson(parent: FixtureFile, files: List<FixtureFile>): String {
            val encodedFiles = files.joinToString(",", transform = ::fileJson)
            val parentJson = fileJson(parent)
            return """{"parent":$parentJson,"files":[$encodedFiles],"cursor":null,""" +
                """"total":${files.size},"status":"OK"}"""
        }

        private fun fileJson(file: FixtureFile): String {
            val startFromField = file.startFrom?.let { ""","start_from":$it""" }.orEmpty()
            val metadataField = file.durationSeconds?.let {
                ""","media_metadata":{"duration":$it,"width":1920,"height":1080,"codec":"h264"}"""
            }.orEmpty()
            val tail = """"content_type":"${file.contentType}"$startFromField$metadataField}"""
            return """{"id":${file.id},"name":"${file.name}","icon":null,"parent_id":${file.parentId},""" +
                """"size":${file.size},"created_at":"${file.createdAt}","file_type":"${file.fileType}",""" +
                """"folder_type":"REGULAR","is_shared":false,"is_mp4_available":${file.isMp4Available},""" +
                """"need_convert":false,"screenshot":null,$tail"""
        }

        private fun buildTransfersListJson(): String {
            val transfers = List(TRANSFER_COUNT) { idx ->
                val id = FIRST_FILE_ID + idx
                val (status, percent, extras) = when (idx) {
                    DOWNLOADING_INDEX -> Triple(
                        "DOWNLOADING",
                        DOWNLOAD_PERCENT,
                        ""","down_speed":$DOWNLOAD_SPEED,"estimated_time":$ESTIMATED_SECONDS""",
                    )
                    SEEDING_INDEX -> Triple(
                        "SEEDING",
                        COMPLETE_PERCENT,
                        ""","current_ratio":$SEEDING_RATIO,"file_id":$id,"userfile_exists":true""",
                    )
                    QUEUED_INDEX -> Triple("IN_QUEUE", 0.0, "")
                    else -> Triple(
                        "COMPLETED",
                        COMPLETE_PERCENT,
                        ""","file_id":$id,"userfile_exists":true,"finished_at":"2026-05-20T12:00:00"""",
                    )
                }
                val size = BASE_VIDEO_SIZE + idx * SIZE_STEP
                val createdAt = "2026-05-${DAY_OFFSET + idx % DAY_OFFSET}T10:00:00"
                """{"id":${id + FIRST_CHILD_ID_MULTIPLIER},"name":"Transfer Package ${idx + 1}",""" +
                    """"source":"magnet:?xt=urn:btih:000000000000000000000000000000000000000$idx",""" +
                    """"type":"TORRENT","status":"$status","save_parent_id":0,"size":$size,""" +
                    """"percent_done":$percent,"created_at":"$createdAt"$extras}"""
            }.joinToString(",")
            return """{"cursor":null,"total":$TRANSFER_COUNT,"transfers":[$transfers],"status":"OK"}"""
        }

        private fun buildHistoryListJson(): String {
            val events = List(EVENT_COUNT) { idx ->
                val file = ROOT_FILES[idx % ROOT_FILES.size]
                val hour = (idx % HOURS_MOD).toString().padStart(2, '0')
                val timestamp = "2026-05-20T$hour:00:00"
                val id = idx + 1L
                when (idx % MOD_EVENT_TYPES) {
                    EVENT_UPLOAD_INDEX ->
                        """{"id":$id,"user_id":$USER_ID,"created_at":"$timestamp","type":"upload",""" +
                            """"file_id":${file.id},"file_name":"${file.name}","file_size":${file.size}}"""
                    EVENT_SHARED_INDEX ->
                        """{"id":$id,"user_id":$USER_ID,"created_at":"$timestamp","type":"file_shared",""" +
                            """"file_id":${file.id},"file_name":"${file.name}","file_size":${file.size},""" +
                            """"sharing_user_name":"teammate"}"""
                    EVENT_ZIP_INDEX ->
                        """{"id":$id,"user_id":$USER_ID,"created_at":"$timestamp","type":"zip_created",""" +
                            """"zip_id":$id,"file_id":${file.id},"file_name":"${file.name}"}"""
                    else ->
                        """{"id":$id,"user_id":$USER_ID,"created_at":"$timestamp","type":"transfer_completed",""" +
                            """"file_id":${file.id},"file_name":"${file.name}",""" +
                            """"transfer_id":${id + FIRST_CHILD_ID_MULTIPLIER},"transfer_name":"${file.name}",""" +
                            """"transfer_size":${file.size}}"""
                }
            }.joinToString(",")
            return """{"events":[$events],"has_more":false,"status":"OK"}"""
        }
    }
}
