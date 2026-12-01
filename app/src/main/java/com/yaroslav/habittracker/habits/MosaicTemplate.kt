package com.yaroslav.habittracker.habits

import androidx.annotation.StringRes
import com.yaroslav.habittracker.R
import kotlin.math.abs

internal const val DEFAULT_MOSAIC_TEMPLATE = "growing_square"

internal enum class MosaicTemplate(
    val id: String,
    @get:StringRes val title: Int,
    private val silhouette: List<String> = emptyList(),
) {
    Square(DEFAULT_MOSAIC_TEMPLATE, R.string.mosaic_square),
    Heart("heart", R.string.mosaic_heart, listOf(
        ".##.##.", "#######", "#######", ".#####.", "..###..", "...#...", ".......",
    )),
    Star("star", R.string.mosaic_star, listOf(
        "...#...", "...#...", ".#####.", "..###..", "..###..", ".##.##.", ".#...#.",
    )),
    Moon("moon", R.string.mosaic_moon, listOf(
        "..###..", ".###...", "###....", "###....", "###....", ".###..#", "..####.",
    )),
    Fir("fir", R.string.mosaic_fir, listOf(
        "...#...", "..###..", "...#...", ".#####.", "..###..", "#######", "...#...",
    )),
    Mountains("mountains", R.string.mosaic_mountains, listOf(
        ".......", ".....#.", "..#.###", ".######", ".######", "#######", "#######",
    )),
    Flower("flower", R.string.mosaic_flower, listOf(
        "..###..", ".##.##.", "#######", ".#####.", "...#...", ".#.##..", "..##...",
    )),
    Rocket("rocket", R.string.mosaic_rocket, listOf(
        "...#...", "..###..", "..#.#..", "..###..", ".#####.", ".#.#.#.", "...#...",
    ));

    val initialSide = silhouette.size.takeIf { it > 0 } ?: INITIAL_MOSAIC_SIDE
    val initialCapacity = if (silhouette.isEmpty()) initialSide * initialSide else {
        silhouette.sumOf { row -> row.count { it == '#' } }
    }

    private val tiles = IntArray(initialSide * initialSide).apply {
        val center = initialSide / 2
        val columns = (0 until initialSide).sortedWith(compareBy({ abs(it - center) }, { it }))
        var day = 0
        for (row in silhouette.indices.reversed()) {
            for (column in columns) {
                if (silhouette[row][column] == '#') this[row * initialSide + column] = ++day
            }
        }
    }

    fun tileAt(row: Int, column: Int): Int = tiles[row * initialSide + column]

    companion object {
        fun fromId(id: String): MosaicTemplate? = entries.firstOrNull { it.id == id }
    }
}
