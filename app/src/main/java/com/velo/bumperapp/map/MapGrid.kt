package com.velo.bumperapp.map

import kotlin.math.roundToInt

/**
 * The 800x800 occupancy grid, assembled from 8x8 pieces of 100x100 cells. Each cell is 50 mm; cell
 * (400, 400) is the origin, the row follows X and the column follows Y.
 */
class MapGrid(private val cells: ByteArray = ByteArray(SIZE * SIZE)) {

  operator fun get(row: Int, col: Int): Int = cells[row * SIZE + col].toInt()

  operator fun set(row: Int, col: Int, value: Int) {
    cells[row * SIZE + col] = value.toByte()
  }

  fun place(index: Int, piece: ByteArray) {
    require(index in 0 until PIECES * PIECES) { "piece index $index outside the 8x8 grid" }
    require(piece.size == PIECE * PIECE) {
      "piece $index has ${piece.size} cells, not ${PIECE * PIECE}"
    }
    val row0 = index / PIECES * PIECE
    val col0 = index % PIECES * PIECE
    for (r in 0 until PIECE) {
      piece.copyInto(cells, (row0 + r) * SIZE + col0, r * PIECE, (r + 1) * PIECE)
    }
  }

  /** The frame around every non-empty cell plus a margin, or null when the grid is empty. */
  fun frame(margin: Int = 8): MapFrame? {
    var rowMin = SIZE
    var rowMax = -1
    var colMin = SIZE
    var colMax = -1
    for (row in 0 until SIZE) {
      for (col in 0 until SIZE) {
        if (cells[row * SIZE + col].toInt() != EMPTY) {
          rowMin = minOf(rowMin, row)
          rowMax = maxOf(rowMax, row)
          colMin = minOf(colMin, col)
          colMax = maxOf(colMax, col)
        }
      }
    }
    if (rowMax < 0) return null
    return MapFrame(
        (rowMin - margin).coerceAtLeast(0),
        (rowMax + margin).coerceAtMost(SIZE - 1),
        (colMin - margin).coerceAtLeast(0),
        (colMax + margin).coerceAtMost(SIZE - 1),
    )
  }

  /** ARGB pixels of the frame, row-major, coloured by `palette[cell]`. */
  fun pixels(frame: MapFrame, palette: IntArray, unknown: Int): IntArray {
    val out = IntArray(frame.width * frame.height)
    for (y in 0 until frame.height) {
      for (x in 0 until frame.width) {
        val cell = this[frame.rowMin + x, frame.colMax - y]
        out[y * frame.width + x] = palette.getOrElse(cell) { unknown }
      }
    }
    return out
  }

  companion object {
    const val SIZE = 800
    const val PIECES = 8
    const val PIECE = 100
    const val MM_PER_CELL = 50
    const val ORIGIN = 400
    const val EMPTY = 0
    const val FLOOR = 1
    const val WALL = 2
    const val CARPET = 3
  }
}

/** An image point: x grows right, y grows down. */
data class ImagePoint(val x: Float, val y: Float)

/**
 * A crop of the grid drawn as an image with X to the right and Y upward, and the transform between
 * image pixels and millimetres.
 */
data class MapFrame(val rowMin: Int, val rowMax: Int, val colMin: Int, val colMax: Int) {
  val width: Int
    get() = rowMax - rowMin + 1

  val height: Int
    get() = colMax - colMin + 1

  val bounds: MmRect
    get() = MmRect.of(toMm(ImagePoint(0f, height.toFloat())), toMm(ImagePoint(width.toFloat(), 0f)))

  /** Pixel x spans cell row `rowMin + x`, pixel y spans cell column `colMax - y`, edge to edge. */
  fun toImage(p: PointMm) =
      ImagePoint(
          MapGrid.ORIGIN + p.x.toFloat() / MapGrid.MM_PER_CELL - rowMin,
          colMax + 1 - (MapGrid.ORIGIN + p.y.toFloat() / MapGrid.MM_PER_CELL),
      )

  fun toMm(p: ImagePoint) =
      PointMm(
          ((p.x + rowMin - MapGrid.ORIGIN) * MapGrid.MM_PER_CELL).roundToInt(),
          ((colMax + 1 - p.y - MapGrid.ORIGIN) * MapGrid.MM_PER_CELL).roundToInt(),
      )
}

/** How the map image sits on screen: screen = offset + image × scale. */
data class Viewport(val scale: Float, val offsetX: Float, val offsetY: Float) {
  fun toMm(frame: MapFrame, screenX: Float, screenY: Float) =
      frame.toMm(ImagePoint((screenX - offsetX) / scale, (screenY - offsetY) / scale))

  fun toScreen(frame: MapFrame, p: PointMm): ImagePoint {
    val image = frame.toImage(p)
    return ImagePoint(offsetX + image.x * scale, offsetY + image.y * scale)
  }

  /** Zooms by `zoom` around the screen point (x, y), keeping the scale within `limits`. */
  fun zoomed(zoom: Float, x: Float, y: Float, limits: ClosedFloatingPointRange<Float>): Viewport {
    val target = (scale * zoom).coerceIn(limits)
    val applied = target / scale
    return Viewport(target, x - (x - offsetX) * applied, y - (y - offsetY) * applied)
  }

  fun panned(dx: Float, dy: Float) = copy(offsetX = offsetX + dx, offsetY = offsetY + dy)

  companion object {
    /** The viewport that fits the whole frame in a `width` × `height` view, centred. */
    fun fit(frame: MapFrame, width: Float, height: Float): Viewport {
      val scale = minOf(width / frame.width, height / frame.height)
      return Viewport(
          scale,
          (width - frame.width * scale) / 2,
          (height - frame.height * scale) / 2,
      )
    }
  }
}
