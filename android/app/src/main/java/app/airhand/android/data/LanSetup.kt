package app.airhand.android.data

/** Explicitly pasted setup line from a local relay. Parsing never changes settings or trust. */
data class LanSetup(val server: String, val fingerprint: String) {
    companion object {
        private val line = Regex(
            """airhand-lan-v1 ([0-9]{1,3}(?:\.[0-9]{1,3}){3}):([0-9]{1,5}) ([a-fA-F0-9]{64})""",
        )

        fun parse(value: String): LanSetup? {
            val match = line.matchEntire(value.trim()) ?: return null
            val (host, portText, fp) = match.destructured
            val octets = host.split('.').map { part ->
                val o = part.toIntOrNull() ?: return null
                if (o !in 0..255 || o.toString() != part) return null
                o
            }
            val a = octets[0]
            val b = octets[1]
            if (!(a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168)) return null
            val port = portText.toIntOrNull() ?: return null
            if (port !in 1..65535 || port.toString() != portText) return null
            return LanSetup("$host:$port", fp.lowercase())
        }
    }
}
