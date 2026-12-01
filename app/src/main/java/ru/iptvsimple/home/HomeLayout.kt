package ru.iptvsimple.home

import kotlin.math.max

/** Отдельная строка сетки тоже живёт в ленивом списке. Строки «Остальных» — по номеру, как раньше:
 * ключ по первой плитке пересоздавал бы строку при установке приложения и терял фокус. */
internal class TileLine(val id: String, val title: String?, val apps: List<InstalledApp>, val dock: Boolean = false, val scrollable: Boolean = true) {
    fun focusPackage(column: Int): String? = apps.getOrNull(column.coerceIn(0, (apps.size - 1).coerceAtLeast(0)))?.pkg
}

/** Метрики сетки «Остальных», dp на дизайн-экране 960×540. Общие для homeLines() и рядов HomeScreen.
 * Учитывает пиковый масштаб LiftSpec.Tile + overshoot, чтобы плитка не клипалась по краям. */
internal object TileGrid {
    const val Screen = 960f
    const val SidePad = 88f          // существующий внешний отступ
    const val Gap = 20f             // == spacedBy(20.dp) в LazyRow (раньше в метрике стояло 18f)
    const val PeakScale = 1.115f     // LiftSpec.Tile + overshoot pop-пружины
    fun edge(tileWidth: Float): Float = max(14f, tileWidth * (PeakScale - 1f) / 2f + 2f)
    fun columns(tileWidth: Float): Int =
        ((Screen - SidePad - 2 * edge(tileWidth) + Gap) / (tileWidth + Gap)).toInt().coerceAtLeast(1)
}

internal fun homeLines(config: HomeConfig, apps: Map<String, InstalledApp>, othersTitle: String): List<TileLine> {
    val placed = config.placed
    return buildList {
        config.rows.forEachIndexed { i, row ->
            add(TileLine("row:${row.id}", row.title.takeIf { i != 0 }, row.apps.mapNotNull { apps[it] }, dock = i == 0))
        }
        if (config.showOthers) {
            val others = apps.values.filter { it.pkg !in placed && it.pkg !in config.hidden }.sortedBy { it.label.lowercase() }
            // Сеткой: столько плиток в строке, сколько помещается по ширине.
            val perLine = TileGrid.columns(config.tileSize.width)
            others.chunked(perLine).forEachIndexed { i, line ->
                add(TileLine("others:$i", othersTitle.takeIf { i == 0 }, line, scrollable = false))
            }
        }
    }
}

/** Пустые ряды видны, но не становятся остановками D-pad. */
internal fun nextFocusLine(lines: List<TileLine>, row: Int, up: Boolean): Int? =
    (if (up) row - 1 downTo 0 else row + 1..lines.lastIndex).firstOrNull { lines[it].apps.isNotEmpty() }
