package io.github.nanamochi.gsdem.export

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

internal object ExportAvailability {
    private val probes = ConcurrentHashMap<ExportBackend, CompletableFuture<Boolean>>()

    fun prefetch() {
        ExportBackend.entries.forEach(::probe)
    }

    fun awaitAll() {
        ExportBackend.entries.forEach { probe(it).join() }
    }

    fun cached(backend: ExportBackend): Boolean? = probe(backend).takeIf { it.isDone }?.join()

    private fun probe(backend: ExportBackend): CompletableFuture<Boolean> =
        probes.computeIfAbsent(backend) {
            if (backend == ExportBackend.CPU) {
                CompletableFuture.completedFuture(true)
            } else {
                CompletableFuture.supplyAsync {
                    runCatching { backend.isAvailable() }.getOrDefault(false)
                }
            }
        }
}
