package io.putdotio.android.search

import io.putdotio.android.PutioFailure
import kotlinx.coroutines.flow.MutableStateFlow

public class FakeRecentSearchStore(
    initial: List<SearchTerm> = emptyList(),
    enabled: Boolean? = true,
    private val onRecord: (SearchTerm) -> Unit = {},
) : RecentSearchStoreOwner {
    override val terms: MutableStateFlow<List<SearchTerm>> = MutableStateFlow(initial)
    override val enabled: MutableStateFlow<Boolean?> = MutableStateFlow(enabled)
    override val failure: MutableStateFlow<PutioFailure?> = MutableStateFlow(null)
    public val recorded: MutableList<SearchTerm> = mutableListOf()
    public val removed: MutableList<SearchTerm> = mutableListOf()
    public val enabledChanges: MutableList<Boolean> = mutableListOf()
    public var clearCount: Int = 0
        private set
    public var closed: Boolean = false
        private set

    override fun record(term: SearchTerm) {
        recorded += term
        onRecord(term)
        terms.value = listOf(term) + terms.value.filterNot { it == term }
    }

    override fun remove(term: SearchTerm) {
        removed += term
        terms.value = terms.value.filterNot { it == term }
    }

    override fun clear() {
        clearCount += 1
        terms.value = emptyList()
    }

    override fun setEnabled(enabled: Boolean) {
        enabledChanges += enabled
        this.enabled.value = enabled
    }

    override fun retry(): Unit = Unit

    override fun close() {
        closed = true
    }
}
