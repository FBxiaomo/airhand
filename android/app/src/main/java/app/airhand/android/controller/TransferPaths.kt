package app.airhand.android.controller

import java.util.Locale

/** Files are only addressed by validated, relative path components inside an explicit remote offer. */
internal object TransferPaths {
    const val MAX_OFFER = 10_000
    const val MAX_TREE = 100_000
    const val MAX_DEPTH = 64

    fun validPart(part: String): Boolean =
        part.isNotEmpty() && part != "." && part != ".." &&
            part.toByteArray(Charsets.UTF_8).size <= 255 &&
            part.none { it == '/' || it == '\\' || it.isISOControl() }

    fun valid(path: List<String>): Boolean = path.size in 1..MAX_DEPTH && path.all(::validPart)

    fun child(parent: List<String>, relative: List<String>, immediate: Boolean): List<String>? {
        if (immediate && relative.size != 1) return null
        if (!valid(relative) || (parent.isNotEmpty() && !valid(parent))) return null
        return (parent + relative).takeIf(::valid)
    }

    /** Number colliding output names rather than overwriting. */
    fun numberedName(original: String, attempt: Int): String {
        require(validPart(original) && attempt >= 0)
        if (attempt == 0) return original
        val dot = original.lastIndexOf('.').takeIf { it > 0 } ?: original.length
        val suffix = " (${attempt + 1})" + original.substring(dot)
        val name = original.substring(0, dot) + suffix
        return if (validPart(name)) name else "file-${java.util.UUID.randomUUID()}"
    }

    // The destination may be case insensitive; never silently map two sources to one output path.
    fun destinationKey(path: List<String>) = path.joinToString("/") { it.lowercase(Locale.ROOT) }
}
