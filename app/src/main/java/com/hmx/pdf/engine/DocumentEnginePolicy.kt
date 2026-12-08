package com.hmx.pdf.engine

import com.hmx.pdf.utils.DocumentFormat

/** Pure JVM policy for deterministic engine ordering and fallback. */
object DocumentEnginePolicy {

    fun select(
        format: DocumentFormat?,
        capability: DocumentEngineCapability,
        descriptors: Collection<DocumentEngineDescriptor>,
        availableIds: Set<String>,
        excludedIds: Set<String> = emptySet()
    ): List<DocumentEngineDescriptor> {
        if (format == null) return emptyList()
        return descriptors
            .asSequence()
            .filter { it.id in availableIds && it.id !in excludedIds }
            .filter { capability in it.capabilities && format in it.formats }
            .sortedWith(compareByDescending<DocumentEngineDescriptor> { it.priority }.thenBy { it.id })
            .toList()
    }

    /**
     * Execute candidates in policy order. Unsupported and failed attempts fall through; a
     * successful value stops the chain. Exceptions are returned (not swallowed) if every engine
     * fails, allowing the caller to surface a useful failure after fallback is exhausted.
     */
    fun <T> firstSuccess(
        candidates: List<DocumentEngineDescriptor>,
        attempt: (DocumentEngineDescriptor) -> DocumentEngineAttempt<T>
    ): DocumentEngineExecution<T> {
        val failures = ArrayList<Pair<String, Exception>>()
        for (candidate in candidates) {
            when (val result = attempt(candidate)) {
                is DocumentEngineAttempt.Success ->
                    return DocumentEngineExecution.Success(candidate.id, result.value)
                DocumentEngineAttempt.Unsupported -> Unit
                is DocumentEngineAttempt.Failure -> failures += candidate.id to result.cause
            }
        }
        return if (failures.isEmpty()) {
            DocumentEngineExecution.NoEngine
        } else {
            DocumentEngineExecution.Failed(failures)
        }
    }
}

sealed interface DocumentEngineExecution<out T> {
    data class Success<T>(val engineId: String, val value: T) : DocumentEngineExecution<T>
    data object NoEngine : DocumentEngineExecution<Nothing>
    data class Failed(val failures: List<Pair<String, Exception>>) : DocumentEngineExecution<Nothing>
}

