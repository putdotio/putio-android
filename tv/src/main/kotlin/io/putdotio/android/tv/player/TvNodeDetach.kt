package io.putdotio.android.tv.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo

internal fun Modifier.onNodeDetach(onDetach: () -> Unit): Modifier = then(OnNodeDetachElement(onDetach))

private class OnNodeDetachElement(
    private val onDetach: () -> Unit,
) : ModifierNodeElement<OnNodeDetachNode>() {
    override fun create(): OnNodeDetachNode = OnNodeDetachNode(onDetach)

    override fun update(node: OnNodeDetachNode) {
        node.onDetach = onDetach
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "onNodeDetach"
    }

    override fun equals(other: Any?): Boolean = other is OnNodeDetachElement && other.onDetach === onDetach

    override fun hashCode(): Int = System.identityHashCode(onDetach)
}

private class OnNodeDetachNode(var onDetach: () -> Unit) : Modifier.Node() {
    override fun onDetach() {
        onDetach.invoke()
    }
}

internal class TvPlayerTeardown(
    private val onDetach: () -> Unit,
    private val onClose: () -> Unit,
) {
    private var detached = false
    private var closed = false

    fun detach() {
        if (detached) return
        detached = true
        onDetach()
    }

    fun close() {
        detach()
        if (closed) return
        closed = true
        onClose()
    }
}
