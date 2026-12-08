package io.putdotio.android

internal data class DeleteProofFixture(
    val expectedAccountId: Long,
    val containerId: Long,
    val containerName: String,
    val actionItemId: Long,
    val actionName: String,
    val expectedTrashEnabled: Boolean,
    val cancelItemId: Long,
    val cancelName: String,
) {
    companion object {
        fun parse(encoded: String?): DeleteProofFixture {
            val ids = mutableMapOf<String, Long>()
            val names = mutableMapOf<String, String>()
            var trash: Boolean? = null
            return parseProofFixture("delete", encoded, readField = { key ->
                when (key) {
                    "expectedAccountId", "containerId", "actionItemId", "cancelItemId" ->
                        ids[key] = nextProofFixtureLong()
                    "containerName", "actionName", "cancelName" ->
                        names[key] = nextProofFixtureString().also { require(it.isNotEmpty()) }
                    "expectedTrashEnabled" -> trash = nextProofFixtureBoolean()
                    else -> error("Unknown fixture field")
                }
            }) { keys ->
                require(ids.size == 4 && names.size == 3 && keys.size == 8)
                val fixture = DeleteProofFixture(
                    expectedAccountId = ids.getValue("expectedAccountId"),
                    containerId = ids.getValue("containerId"),
                    containerName = names.getValue("containerName"),
                    actionItemId = ids.getValue("actionItemId"),
                    actionName = names.getValue("actionName"),
                    expectedTrashEnabled = requireNotNull(trash),
                    cancelItemId = ids.getValue("cancelItemId"),
                    cancelName = names.getValue("cancelName"),
                )
                require(setOf(fixture.containerId, fixture.actionItemId, fixture.cancelItemId).size == 3)
                require(setOf(fixture.containerName, fixture.actionName, fixture.cancelName).size == 3)
                fixture
            }
        }
    }
}
