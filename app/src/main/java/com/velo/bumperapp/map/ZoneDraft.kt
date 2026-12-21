package com.velo.bumperapp.map

import kotlin.math.hypot
import kotlin.math.roundToInt

/** An axis-aligned rectangle on the map, in millimetres, with `left < right` and `bottom < top`. */
data class MmRect(val left: Int, val bottom: Int, val right: Int, val top: Int) {
  val corners: List<PointMm>
    get() = Corner.entries.map(::at)

  fun at(corner: Corner) =
      PointMm(if (corner.right) right else left, if (corner.top) top else bottom)

  fun contains(p: PointMm) = p.x in left..right && p.y in bottom..top

  companion object {
    fun of(a: PointMm, b: PointMm) =
        MmRect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))

    fun of(polygon: List<PointMm>): MmRect? {
      if (polygon.size != 4) return null
      val rect = of(polygon.minBy { it.x + it.y }, polygon.maxBy { it.x + it.y })
      return rect.takeIf {
        it.left < it.right && it.bottom < it.top && polygon.toSet() == it.corners.toSet()
      }
    }
  }
}

/** A rectangle's corner, in the order the robot stores a no-go zone's corners. */
enum class Corner(val right: Boolean, val top: Boolean) {
  BOTTOM_LEFT(false, false),
  TOP_LEFT(false, true),
  TOP_RIGHT(true, true),
  BOTTOM_RIGHT(true, false),
}

/** How the editor shapes no-go rectangles: on map cell lines, never smaller than [MIN_MM]. */
object ZoneShapes {
  const val SNAP_MM = MapGrid.MM_PER_CELL
  const val MIN_MM = 300
  const val NEW_MM = 1_000

  fun snap(mm: Int) = (mm.toDouble() / SNAP_MM).roundToInt() * SNAP_MM

  fun moved(rect: MmRect, dx: Int, dy: Int): MmRect {
    val x = snap(dx)
    val y = snap(dy)
    return MmRect(rect.left + x, rect.bottom + y, rect.right + x, rect.top + y)
  }

  fun resized(rect: MmRect, corner: Corner, to: PointMm): MmRect {
    val x = snap(to.x)
    val y = snap(to.y)
    return MmRect(
        left = if (corner.right) rect.left else minOf(x, rect.right - MIN_MM),
        bottom = if (corner.top) rect.bottom else minOf(y, rect.top - MIN_MM),
        right = if (corner.right) maxOf(x, rect.left + MIN_MM) else rect.right,
        top = if (corner.top) maxOf(y, rect.bottom + MIN_MM) else rect.top,
    )
  }

  fun centeredOn(at: PointMm): MmRect {
    val half = NEW_MM / 2
    val x = snap(at.x)
    val y = snap(at.y)
    return MmRect(x - half, y - half, x + half, y + half)
  }
}

/** A no-go zone in the editor; `rect` is null for a shape the editor can only delete. */
data class DraftZone(
    val key: Int,
    val mssid: String?,
    val original: List<PointMm>,
    val rect: MmRect?,
) {
  val polygon: List<PointMm>
    get() = rect?.corners ?: original

  val changed: Boolean
    get() = mssid == null || rect != MmRect.of(original)
}

/** What a touch grabbed: a corner handle of zone `key`, or its body when `corner` is null. */
data class ZoneGrab(val key: Int, val corner: Corner? = null)

/** One write that brings the robot's no-go zones to the editor's. */
sealed interface ZoneChange {
  /** A new zone. */
  data class Add(val rect: MmRect) : ZoneChange

  /** Adds `rect` and deletes `mssid` once the new zone is on the robot. */
  data class Replace(val mssid: String, val rect: MmRect) : ZoneChange

  /** A zone removed in the editor. */
  data class Delete(val mssid: String) : ZoneChange
}

/**
 * The editor's working copy of a map's no-go zones; nothing reaches the robot until it is saved.
 */
data class ZoneDraft(
    val zones: List<DraftZone>,
    val removed: List<String> = emptyList(),
    private val nextKey: Int = zones.size,
) {
  fun zone(key: Int) = zones.find { it.key == key }

  fun added(rect: MmRect) =
      copy(zones = zones + DraftZone(nextKey, null, emptyList(), rect), nextKey = nextKey + 1)

  fun deleted(key: Int): ZoneDraft {
    val zone = zone(key) ?: return this
    return copy(zones = zones - zone, removed = removed + listOfNotNull(zone.mssid))
  }

  fun moved(key: Int, dx: Int, dy: Int) = reshaped(key) { ZoneShapes.moved(it, dx, dy) }

  fun resized(key: Int, corner: Corner, to: PointMm) =
      reshaped(key) { ZoneShapes.resized(it, corner, to) }

  private fun reshaped(key: Int, change: (MmRect) -> MmRect) =
      copy(
          zones =
              zones.map { zone ->
                zone.rect?.takeIf { zone.key == key }?.let { zone.copy(rect = change(it)) } ?: zone
              }
      )

  val changes: List<ZoneChange>
    get() {
      val writes =
          zones
              .filter { it.changed }
              .mapNotNull { zone ->
                val rect = zone.rect ?: return@mapNotNull null
                zone.mssid?.let { ZoneChange.Replace(it, rect) } ?: ZoneChange.Add(rect)
              }
      return writes + removed.map { ZoneChange.Delete(it) }
    }

  fun grab(
      mm: PointMm,
      screen: ImagePoint,
      chosen: Int?,
      handlePx: Float,
      toScreen: (PointMm) -> ImagePoint,
  ): ZoneGrab? {
    fun distance(corner: Corner, rect: MmRect) =
        toScreen(rect.at(corner)).let { hypot(it.x - screen.x, it.y - screen.y) }
    val handle = chosen?.let { key ->
      val rect = zone(key)?.rect ?: return@let null
      Corner.entries
          .filter { distance(it, rect) <= handlePx }
          .minByOrNull { distance(it, rect) }
          ?.let { ZoneGrab(key, it) }
    }
    return handle ?: zones.lastOrNull { it.rect?.contains(mm) == true }?.let { ZoneGrab(it.key) }
  }

  fun under(mm: PointMm): Int? =
      zones
          .lastOrNull { zone -> zone.rect?.contains(mm) ?: Geometry.contains(zone.original, mm) }
          ?.key

  companion object {
    fun of(zones: List<NoGoZone>) =
        ZoneDraft(
            zones.mapIndexed { i, z -> DraftZone(i, z.mssid, z.polygon, MmRect.of(z.polygon)) }
        )
  }
}
