package io.putdotio.android

internal data class MoveProofFixture(
    val expectedAccountId: Long,
    val containerId: Long,
    val containerName: String,
    val sourceId: Long,
    val sourceName: String,
    val destinationId: Long,
    val destinationName: String,
    val folderItemId: Long,
    val folderName: String,
    val fileItemId: Long,
    val fileName: String,
    val fileSize: Long,
    val collisionItemId: Long,
    val collisionPeerId: Long,
    val collisionName: String,
) {
    companion object {
        fun parse(encoded: String?): MoveProofFixture {
            val numbers = mutableMapOf<String, Long>()
            val names = mutableMapOf<String, String>()
            return parseProofFixture("move", encoded, readField = { key ->
                when (key) {
                    "expectedAccountId", "containerId", "sourceId", "destinationId", "folderItemId",
                    "fileItemId", "fileSize", "collisionItemId", "collisionPeerId" ->
                        numbers[key] = nextProofFixtureLong()
                    "containerName", "sourceName", "destinationName",
                    "folderName", "fileName", "collisionName" ->
                        names[key] = nextProofFixtureString().also { name ->
                            require(name.isNotBlank() && name.none { it.isISOControl() })
                        }
                    else -> error("Unknown fixture field")
                }
            }) { keys ->
                require(numbers.size == 9 && names.size == 6 && keys.size == 15)
                require(numbers.getValue("fileSize") <= 128)
                require(numbers.filterKeys { it != "expectedAccountId" && it != "fileSize" }.values.toSet().size == 7)
                require(names.values.toSet().size == 6)
                require(names.getValue("folderName").any { it.code > 127 })
                require(names.getValue("fileName").any { it.code > 127 })
                MoveProofFixture(
                    numbers.getValue("expectedAccountId"),
                    numbers.getValue("containerId"), names.getValue("containerName"),
                    numbers.getValue("sourceId"), names.getValue("sourceName"),
                    numbers.getValue("destinationId"), names.getValue("destinationName"),
                    numbers.getValue("folderItemId"), names.getValue("folderName"),
                    numbers.getValue("fileItemId"), names.getValue("fileName"), numbers.getValue("fileSize"),
                    numbers.getValue("collisionItemId"), numbers.getValue("collisionPeerId"),
                    names.getValue("collisionName"),
                )
            }
        }
    }
}
