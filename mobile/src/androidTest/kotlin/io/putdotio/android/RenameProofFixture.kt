package io.putdotio.android

internal data class RenameProofFixture(
    val expectedAccountId: Long,
    val containerId: Long,
    val containerName: String,
    val renameItemId: Long,
    val renameOriginalName: String,
    val renameNewName: String,
    val cancelItemId: Long,
    val cancelOriginalName: String,
) {
    companion object {
        fun parse(encoded: String?): RenameProofFixture {
            val ids = mutableMapOf<String, Long>()
            val names = mutableMapOf<String, String>()
            return parseProofFixture("rename", encoded, readField = { key ->
                when (key) {
                    "expectedAccountId", "containerId", "renameItemId", "cancelItemId" ->
                        ids[key] = nextProofFixtureLong()
                    "containerName", "renameOriginalName", "renameNewName", "cancelOriginalName" ->
                        names[key] = nextProofFixtureString().also { require(it.isNotEmpty()) }
                    else -> error("Unknown fixture field")
                }
            }) {
                require(ids.size == 4 && names.size == 4)
                val fixture = RenameProofFixture(
                    expectedAccountId = ids.getValue("expectedAccountId"),
                    containerId = ids.getValue("containerId"),
                    containerName = names.getValue("containerName"),
                    renameItemId = ids.getValue("renameItemId"),
                    renameOriginalName = names.getValue("renameOriginalName"),
                    renameNewName = names.getValue("renameNewName"),
                    cancelItemId = ids.getValue("cancelItemId"),
                    cancelOriginalName = names.getValue("cancelOriginalName"),
                )
                require(setOf(fixture.containerId, fixture.renameItemId, fixture.cancelItemId).size == 3)
                require(
                    setOf(fixture.renameOriginalName, fixture.renameNewName, fixture.cancelOriginalName).size == 3,
                )
                for (name in listOf(fixture.renameOriginalName, fixture.renameNewName)) {
                    require(' ' in name && name.any { it.code > 127 })
                }
                fixture
            }
        }
    }
}
