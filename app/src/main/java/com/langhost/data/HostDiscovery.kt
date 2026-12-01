package com.langhost.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Bounded host discovery orchestration.
 *
 * The probe must return true only when it has positive evidence that the host responded.
 * A failed probe is treated as unknown/unconfirmed, not proof that the host is offline.
 */
internal object HostDiscovery {
    /**
     * Maps items through a sliding concurrency window. A completed task immediately frees
     * a slot for the next item; no fixed batch waits for its slowest member.
     */
    suspend fun <T, R> mapBounded(
        items: List<T>,
        maxConcurrency: Int,
        beforeBatch: suspend () -> Unit = {},
        onCompleted: (completed: Int, total: Int) -> Unit = { _, _ -> },
        transform: suspend (T) -> R
    ): List<R> {
        require(maxConcurrency > 0) { "maxConcurrency must be positive" }
        if (items.isEmpty()) return emptyList()

        return coroutineScope {
            val results = arrayOfNulls<Any?>(items.size)
            val completed = Channel<Pair<Int, Result<R>>>(Channel.UNLIMITED)
            var nextIndex = 0
            var active = 0
            var scheduled = 0
            var finished = 0

            suspend fun scheduleNext() {
                if (nextIndex >= items.size) return
                if (scheduled % maxConcurrency == 0) beforeBatch()
                val index = nextIndex++
                active++
                scheduled++
                launch {
                    val outcome = try {
                        Result.success(transform(items[index]))
                    } catch (error: Throwable) {
                        Result.failure(error)
                    }
                    // A cancelled child must report its terminal outcome even if send would suspend.
                    completed.trySend(index to outcome)
                }
            }

            try {
                while (active < maxConcurrency && nextIndex < items.size) scheduleNext()
                while (active > 0) {
                    val (index, outcome) = completed.receive()
                    results[index] = outcome.getOrThrow()
                    active--
                    onCompleted(++finished, items.size)
                    if (nextIndex < items.size) scheduleNext()
                }
            } finally {
                completed.close()
            }

            @Suppress("UNCHECKED_CAST")
            results.map { it as R }
        }
    }

    suspend fun discover(
        candidates: List<String>,
        localIp: String,
        maxConcurrency: Int,
        timeoutMs: Int,
        beforeBatch: suspend () -> Unit = {},
        probe: suspend (ip: String, budgetMs: Int) -> Boolean
    ): Set<String> = discoverDetailed(candidates, localIp, maxConcurrency, timeoutMs, beforeBatch) { ip, budget ->
        if (probe(ip, budget)) HostProbeOutcome.RESPONDED else HostProbeOutcome.NO_RESPONSE
    }.responsiveIps

    suspend fun discoverDetailed(
        candidates: List<String>,
        localIp: String,
        maxConcurrency: Int,
        timeoutMs: Int,
        beforeBatch: suspend () -> Unit = {},
        onProgress: (retry: Boolean, completed: Int, total: Int) -> Unit = { _, _, _ -> },
        probe: suspend (ip: String, budgetMs: Int) -> HostProbeOutcome
    ): HostDiscoveryResult {
        require(maxConcurrency > 0)
        val budget = timeoutMs.coerceIn(100, 500) * 2
        val uniqueCandidates = candidates.filter { it.isNotBlank() }.distinct()
        val outcomes = linkedMapOf<String, HostProbeOutcome>()
        val localIncluded = localIp in uniqueCandidates
        var attempts = 0
        suspend fun runPass(targets: List<String>, passBudget: Int, retry: Boolean) {
            onProgress(retry, 0, targets.size)
            val pass = mapBounded(targets, maxConcurrency, beforeBatch, { done, total -> onProgress(retry, done, total) }) { ip ->
                currentCoroutineContext().ensureActive()
                val outcome = if (ip == localIp) HostProbeOutcome.LOCAL else try {
                    probe(ip, passBudget)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    HostProbeOutcome.UNAVAILABLE
                }
                ip to outcome
            }
            attempts += pass.count { it.second != HostProbeOutcome.LOCAL }
            pass.forEach { (ip, outcome) ->
                val previous = outcomes[ip]
                // A retry must not erase a completed first attempt.
                if (previous != HostProbeOutcome.RESPONDED &&
                    (previous != HostProbeOutcome.NO_RESPONSE || outcome == HostProbeOutcome.RESPONDED)) {
                    outcomes[ip] = outcome
                }
            }
        }
        runPass(uniqueCandidates, budget, false)
        val retry = uniqueCandidates.filter { it != localIp && outcomes[it] != HostProbeOutcome.RESPONDED }
        if (retry.isNotEmpty()) runPass(retry, budget.coerceAtMost(500), true)
        return HostDiscoveryResult(outcomes, attempts, localIncluded)
    }
}

internal enum class HostProbeOutcome { LOCAL, RESPONDED, NO_RESPONSE, UNAVAILABLE }

internal data class HostDiscoveryResult(
    val outcomes: Map<String, HostProbeOutcome>,
    val hostAttempts: Int,
    val localIncluded: Boolean
) {
    val responsiveIps: Set<String> get() = outcomes.filterValues {
        it == HostProbeOutcome.RESPONDED || it == HostProbeOutcome.LOCAL
    }.keys
    val checkedAddresses: Int get() = outcomes.count { it.value != HostProbeOutcome.UNAVAILABLE }
    val unavailableAddresses: Int get() = outcomes.count { it.value == HostProbeOutcome.UNAVAILABLE }
    val tcpCheckedAddresses: Int get() = checkedAddresses - if (localIncluded) 1 else 0
}
