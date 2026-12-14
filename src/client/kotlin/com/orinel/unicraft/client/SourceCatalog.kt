package com.orinel.unicraft.client

/**
 * Shared, rate-limited source discovery for background consumers (monitors, reconnect).
 * Native discovery is asynchronous: request, then poll until the list arrives.
 */
object SourceCatalog {
    var latest: List<Source> = emptyList()
        private set
    private var pending = false
    private var stamp = 0L

    /** Ask for a fresh list at most every `interval` nanoseconds. */
    fun request(interval: Long = 3_000_000_000L) {
        val now = System.nanoTime()
        if (pending || now - stamp < interval) return
        pending = true
        stamp = now
        NativeBridge.refresh()
    }

    fun tick() {
        if (!pending) return
        val data = NativeBridge.listSources()?.decodeToString() ?: return
        if (data.isEmpty()) return
        pending = false
        latest = runCatching { Vms.resolve(Desktop.json.fromJson(data, Array<Source>::class.java).toList()) }
            .getOrDefault(latest)
    }
}
