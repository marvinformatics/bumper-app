package com.velo.bumperapp.map

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** An axis-aligned rectangle on the map, in millimetres, with `left < right` and `bottom < top`. */
data class MmRect(val left: Int, val bottom: Int, val right: Int, val top: Int) {
  val corners: List<PointMm>
    get() = Corner.entries.map(::at)

  fun at(corner: Corner) =
      PointMm(if (corner.right) right else left, if (corner.top) top else bottom)

  fun contains(p: PointMm) = p.x in left..right && p.y in bottom..top

  fun union(other: MmRect) =
      MmRect(
          minOf(left, other.left),
          minOf(bottom, other.bottom),
          maxOf(right, other.right),
          maxOf(top, other.top),
      )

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

/**
 * How the editor shapes no-go rectangles: on map cell lines, inside `bounds`, never below [MIN_MM].
 */
object ZoneShapes {
  const val SNAP_MM = MapGrid.MM_PER_CELL
  const val MIN_MM = 300
  const val NEW_MM = 1_000

  fun snap(mm: Int) = (mm.toDouble() / SNAP_MM).roundToInt() * SNAP_MM

  fun moved(rect: MmRect, dx: Int, dy: Int, bounds: MmRect): MmRect {
    val x = snap(dx).coerceAtMost(bounds.right - rect.right).coerceAtLeast(bounds.left - rect.left)
    val y = snap(dy).coerceAtMost(bounds.top - rect.top).coerceAtLeast(bounds.bottom - rect.bottom)
    return MmRect(rect.left + x, rect.bottom + y, rect.right + x, rect.top + y)
  }

  fun resized(rect: MmRect, corner: Corner, to: PointMm, bounds: MmRect): MmRect {
    val x = snap(to.x).coerceIn(bounds.left, bounds.right)
    val y = snap(to.y).coerceIn(bounds.bottom, bounds.top)
    return MmRect(
        left = if (corner.right) rect.left else minOf(x, rect.right - MIN_MM),
        bottom = if (corner.top) rect.bottom else minOf(y, rect.top - MIN_MM),
        right = if (corner.right) maxOf(x, rect.left + MIN_MM) else rect.right,
        top = if (corner.top) maxOf(y, rect.bottom + MIN_MM) else rect.top,
    )
  }

  fun grown(rect: MmRect, by: Int, bounds: MmRect): MmRect {
    fun spare(side: Int) = ((side - MIN_MM) / 2 / SNAP_MM * SNAP_MM).coerceAtLeast(0)
    val x = maxOf(by, -spare(rect.right - rect.left))
    val y = maxOf(by, -spare(rect.top - rect.bottom))
    return MmRect(
        maxOf(rect.left - x, bounds.left),
        maxOf(rect.bottom - y, bounds.bottom),
        minOf(rect.right + x, bounds.right),
        minOf(rect.top + y, bounds.top),
    )
  }

  fun centeredOn(at: PointMm, bounds: MmRect): MmRect {
    val half = NEW_MM / 2
    val square = MmRect(snap(at.x) - half, snap(at.y) - half, snap(at.x) + half, snap(at.y) + half)
    return moved(square, 0, 0, bounds)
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
  data class Replace(val mssid: String, val original: List<PointMm>, val rect: MmRect) : ZoneChange

  /** A zone removed in the editor. */
  data class Delete(val mssid: String, val original: List<PointMm>) : ZoneChange

  fun isStillOn(robot: List<NoGoZone>) =
      when (this) {
        is Add -> true
        is Replace -> NoGoZone(mssid, original) in robot
        is Delete -> NoGoZone(mssid, original) in robot
      }
}

/** Unsaved edits to the no-go zones of map `mid`, made from the robot's `base` zones. */
data class ZoneDraft(
    val mid: String,
    val base: List<NoGoZone>,
    val bounds: MmRect,
    val etag: String? = null,
    val zones: List<DraftZone> = base.mapIndexed { i, z ->
      DraftZone(i, z.mssid, z.polygon, MmRect.of(z.polygon))
    },
    val removed: List<DraftZone> = emptyList(),
    val chosen: Int? = null,
    private val nextKey: Int = base.size,
) {
  fun zone(key: Int) = zones.find { it.key == key }

  fun chose(key: Int?) = copy(chosen = key)

  fun next(): ZoneDraft {
    val keys = zones.map { it.key }
    return chose(keys.getOrNull((keys.indexOf(chosen) + 1) % keys.size.coerceAtLeast(1)))
  }

  fun added(at: PointMm) =
      copy(
          zones = zones + DraftZone(nextKey, null, emptyList(), ZoneShapes.centeredOn(at, bounds)),
          chosen = nextKey,
          nextKey = nextKey + 1,
      )

  fun deleted(key: Int): ZoneDraft {
    val zone = zone(key) ?: return this
    return copy(
        zones = zones - zone,
        removed = removed + listOfNotNull(zone.takeIf { it.mssid != null }),
        chosen = chosen.takeIf { it != key },
    )
  }

  fun moved(key: Int, dx: Int, dy: Int) = reshaped(key) { ZoneShapes.moved(it, dx, dy, bounds) }

  fun resized(key: Int, corner: Corner, dx: Int, dy: Int) =
      reshaped(key) {
        val from = it.at(corner)
        ZoneShapes.resized(it, corner, PointMm(from.x + dx, from.y + dy), bounds)
      }

  fun grown(key: Int, by: Int) = reshaped(key) { ZoneShapes.grown(it, by, bounds) }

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
                zone.mssid?.let { ZoneChange.Replace(it, zone.original, rect) }
                    ?: ZoneChange.Add(rect)
              }
      return writes + removed.mapNotNull { z -> z.mssid?.let { ZoneChange.Delete(it, z.original) } }
    }

  fun grab(
      mm: PointMm,
      screen: ImagePoint,
      handlePx: Float,
      toScreen: (PointMm) -> ImagePoint,
  ): ZoneGrab? {
    val handle = chosen?.let { key ->
      val rect = zone(key)?.rect ?: return@let null
      val corners = Corner.entries.associateWith { toScreen(rect.at(it)) }
      val a = corners.getValue(Corner.BOTTOM_LEFT)
      val b = corners.getValue(Corner.TOP_RIGHT)
      val side = minOf(abs(b.x - a.x), abs(b.y - a.y))
      val reach = if (rect.contains(mm)) minOf(handlePx, side / 3) else handlePx
      corners.entries
          .map { (corner, p) -> corner to hypot(p.x - screen.x, p.y - screen.y) }
          .filter { it.second <= reach }
          .minByOrNull { it.second }
          ?.let { ZoneGrab(key, it.first) }
    }
    return handle ?: under(mm)?.takeIf { zone(it)?.rect != null }?.let { ZoneGrab(it) }
  }

  fun under(mm: PointMm): Int? =
      zones
          .lastOrNull { zone -> zone.rect?.contains(mm) ?: Geometry.contains(zone.original, mm) }
          ?.key

  companion object {
    fun of(mid: String, zones: List<NoGoZone>, frame: MmRect, etag: String? = null) =
        ZoneDraft(
            mid,
            zones,
            zones
                .filter { it.polygon.isNotEmpty() }
                .map { z ->
                  MmRect(
                      z.polygon.minOf { it.x },
                      z.polygon.minOf { it.y },
                      z.polygon.maxOf { it.x },
                      z.polygon.maxOf { it.y },
                  )
                }
                .fold(frame) { all, zone -> all.union(zone) },
            etag,
        )
  }
}
