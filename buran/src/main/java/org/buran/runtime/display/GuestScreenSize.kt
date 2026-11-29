package org.buran.runtime.display

internal data class GuestScreenSize(val width: Int, val height: Int) {
    override fun toString() = "${width}x$height"

    companion object {
        const val EXTRA = "buranScreenSize"
        const val DISPLAY_KEY = "BURAN_GUEST_SCREEN_SIZE"
        val DEFAULT = GuestScreenSize(1280, 720)

        fun parse(value: String?): GuestScreenSize {
            val parts = value?.split('x', limit = 3) ?: return DEFAULT
            val width = parts.getOrNull(0)?.toIntOrNull() ?: return DEFAULT
            val height = parts.getOrNull(1)?.toIntOrNull() ?: return DEFAULT
            return if (parts.size == 2 && width in 320..4096 && height in 200..4096) {
                GuestScreenSize(width, height)
            } else DEFAULT
        }
    }
}
