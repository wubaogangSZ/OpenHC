package io.github.gcbond.openhc.wireless

/** ACL evidence is process-local: a saved pairing or a previous ignition is not a live link. */
internal class ConnectedPhoneGate {
    private val linked = mutableSetOf<String>()

    fun observe(address: String, connected: Boolean) {
        if (connected) linked.add(address.uppercase()) else linked.remove(address.uppercase())
    }

    fun reset() = linked.clear()

    fun allows(last: String?, target: String, live: Boolean?): Boolean {
        if (live == false) observe(target, false)
        return target.equals(last, ignoreCase = true) && (live ?: (target.uppercase() in linked))
    }
}
