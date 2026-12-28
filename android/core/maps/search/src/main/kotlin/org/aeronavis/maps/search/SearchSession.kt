package org.aeronavis.maps.search

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** No query text or positions in progress or timing events. */
sealed interface LookupState {
    data object Idle : LookupState
    data class Loading(val revision: Long) : LookupState
    data class Complete(val revision: Long, val results: Results, val elapsedNanos: Long) : LookupState
}

class SearchSession internal constructor(
    private val scope: CoroutineScope,
    private val lookup: suspend (String) -> Results
) : AutoCloseable {
    constructor(scope: CoroutineScope, search: LocalSearch) : this(scope, search::lookup)

    private val current = MutableStateFlow<LookupState>(LookupState.Idle)
    val state = current.asStateFlow()
    private var revision = 0L
    private var pending: Job? = null
    private var closed = false

    @Synchronized
    fun submit(query: String): Long {
        check(!closed)
        val request = ++revision
        pending?.cancel()
        current.value = LookupState.Loading(request)
        val started = System.nanoTime()
        pending = scope.launch(Dispatchers.Default) {
            val results = lookup(query)
            synchronized(this@SearchSession) {
                if (isActive && !closed && request == revision) {
                    current.value = LookupState.Complete(request, results, System.nanoTime() - started)
                }
            }
        }
        return request
    }

    @Synchronized
    override fun close() {
        closed = true
        pending?.cancel()
        current.value = LookupState.Idle
    }
}
