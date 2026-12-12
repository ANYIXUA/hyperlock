package dev.hyperlock.core.icon

enum class IconShape { CIRCLE, ROUNDED, SQUARE }

data class IconBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

data class IconStyle(
    val shape: IconShape = IconShape.ROUNDED,
    val background: Int = 0,
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
) {
    fun artwork(width: Int, height: Int, canvas: Int): IconBounds {
        val scale = canvas * 0.75f * zoom / maxOf(width, height)
        val centerX = (1f + x) * canvas / 2
        val centerY = (1f + y) * canvas / 2
        val halfWidth = width * scale / 2
        val halfHeight = height * scale / 2
        return IconBounds(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight)
    }

    companion object {
        fun fromSettings(shape: String?, background: Int, zoom: Float, x: Float, y: Float) = IconStyle(
            IconShape.entries.firstOrNull { it.name == shape } ?: IconShape.ROUNDED,
            background,
            if (zoom.isFinite()) zoom.coerceIn(0.5f, 2f) else 1f,
            if (x.isFinite()) x.coerceIn(-1f, 1f) else 0f,
            if (y.isFinite()) y.coerceIn(-1f, 1f) else 0f,
        )
    }
}
