package io.putdotio.android.settings

import io.putdotio.android.PutioFailure
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

public class AccountSettingsController(
    repository: AccountSettingsRepository,
    parentScope: CoroutineScope,
) : Closeable {
    private val controller =
        SingleActiveJobController<AccountSettingsState, AccountSettingsEvent, AccountSettingsEffect>(
            parentScope = parentScope,
            initial = AccountSettingsReducer.start().toStep(),
            reduce = { state, event -> AccountSettingsReducer.reduce(state, event).toStep() },
            execute = { effect -> repository.execute(effect) },
            hasRequest = { state, effect -> state.hasRequest(effect.requestId) },
            unexpectedFailure = { effect, error -> effect.unexpectedFailure(error) },
        )

    public val state: StateFlow<AccountSettingsState> = controller.state

    public fun dispatch(event: AccountSettingsEvent): Boolean = controller.dispatch(event)

    override fun close() {
        controller.close()
    }
}

private fun AccountSettingsTransition.toStep() =
    SingleActiveJobStep(state = state, effect = effect, consumed = consumed)

private fun AccountSettingsEffect.unexpectedFailure(error: Exception): AccountSettingsEvent {
    val failure = AccountSettingsFailure.Putio(PutioFailure.Unexpected(error))
    return when (this) {
        is AccountSettingsEffect.Load -> AccountSettingsEvent.LoadFailed(requestId, failure)
        is AccountSettingsEffect.Save -> AccountSettingsEvent.SaveFailed(requestId, failure)
        is AccountSettingsEffect.Refresh -> AccountSettingsEvent.RefreshFailed(requestId, failure)
    }
}

private fun AccountSettingsState.hasRequest(requestId: AccountSettingsRequestId): Boolean =
    (content as? AccountSettingsContent.Loading)?.requestId == requestId ||
        (mutation as? AccountSettingsMutation.Saving)?.requestId == requestId
