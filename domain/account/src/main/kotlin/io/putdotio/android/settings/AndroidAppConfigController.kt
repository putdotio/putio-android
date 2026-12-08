package io.putdotio.android.settings

import io.putdotio.android.PutioFailure
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

public class AndroidAppConfigController(
    repository: AndroidAppConfigRepository,
    parentScope: CoroutineScope,
) : Closeable {
    private val controller =
        SingleActiveJobController<AndroidAppConfigState, AndroidAppConfigEvent, AndroidAppConfigEffect>(
            parentScope = parentScope,
            initial = AndroidAppConfigReducer.start().toStep(),
            reduce = { state, event -> AndroidAppConfigReducer.reduce(state, event).toStep() },
            execute = { effect -> repository.execute(effect) },
            hasRequest = { state, effect -> state.hasRequest(effect.requestId) },
            unexpectedFailure = { effect, error -> effect.unexpectedFailure(error) },
        )

    public val state: StateFlow<AndroidAppConfigState> = controller.state

    public fun dispatch(event: AndroidAppConfigEvent): Boolean = controller.dispatch(event)

    override fun close() {
        controller.close()
    }
}

private fun AndroidAppConfigTransition.toStep() =
    SingleActiveJobStep(state = state, effect = effect, consumed = consumed)

private fun AndroidAppConfigEffect.unexpectedFailure(error: Exception): AndroidAppConfigEvent =
    when (this) {
        is AndroidAppConfigEffect.Load ->
            AndroidAppConfigEvent.LoadFailed(requestId, PutioFailure.Unexpected(error))
        is AndroidAppConfigEffect.Save ->
            AndroidAppConfigEvent.SaveFailed(requestId, PutioFailure.Unexpected(error))
        is AndroidAppConfigEffect.Refresh ->
            AndroidAppConfigEvent.RefreshFailed(requestId, PutioFailure.Unexpected(error))
    }

private fun AndroidAppConfigState.hasRequest(requestId: AndroidAppConfigRequestId): Boolean =
    (content as? AndroidAppConfigContent.Loading)?.requestId == requestId ||
        (mutation as? AndroidAppConfigMutation.Saving)?.requestId == requestId
