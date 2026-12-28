package com.velo.bumperapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velo.bumperapp.R
import com.velo.bumperapp.map.ImagePoint
import com.velo.bumperapp.map.MapCamera
import com.velo.bumperapp.map.MapColors
import com.velo.bumperapp.map.MapGesture
import com.velo.bumperapp.map.MmToScreen
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Release
import com.velo.bumperapp.map.Room
import com.velo.bumperapp.map.Touch
import com.velo.bumperapp.map.Viewport
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.push.AlertPicture
import kotlin.math.abs

private enum class MapMode(
    val label: Int,
    val hint: Int,
    val drawsRectangle: Boolean,
    val capability: String,
) {
  ROOMS(R.string.map_mode_rooms, R.string.map_hint_rooms, false, Device.ROOMS),
  ZONE(R.string.map_mode_zone, R.string.map_hint_zone, true, Device.AREA),
  NO_GO(R.string.map_mode_no_go, R.string.map_hint_no_go, false, Device.ZONES),
}

private class ZoneEditing(
    val draft: ZoneDraft,
    val enabled: Boolean,
    val onChange: (ZoneDraft) -> Unit,
    val onDelete: () -> Unit,
)

private val NO_GO = Color(0xFFE15759)
private val DOCK = Color(MapColors.DOCK)
private val ROBOT = Color(MapColors.ROBOT)
private val HALO = Color(AlertPicture.HALO)
private val TRAIL = Color(MapColors.TRAIL)
private const val TRAIL_WIDTH_DP = 2
private const val HANDLE_REACH_DP = 24
private const val HANDLE_RADIUS_DP = 6
private const val NUDGE_MM = 50

const val MAP_TAG = "map"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  LaunchedEffect(state.device) { session.loadMap() }
  val ui = state.map
  val modes = MapMode.entries.filter { state.device?.can(it.capability) != false }
  var chosenMode by rememberSaveable { mutableStateOf(MapMode.ROOMS) }
  fun shownMode() = chosenMode.takeIf { it in modes } ?: modes.firstOrNull() ?: MapMode.ROOMS
  val mode = shownMode()
  val mid = ui?.map?.mid
  var picked by rememberSaveable(mid) { mutableStateOf(setOf<String>()) }
  val selected = ui?.map?.rooms.orEmpty().map { it.mssid }.filterTo(mutableSetOf()) { it in picked }
  var rectangle by remember(mid) { mutableStateOf<Pair<PointMm, PointMm>?>(null) }
  var renaming by remember(mid) { mutableStateOf<String?>(null) }
  var deleting by remember(mid) { mutableStateOf(false) }
  val zones = ui?.map?.zones.orEmpty()
  val fresh =
      remember(ui?.frame, mid, zones) {
        ui?.let { ZoneDraft.of(it.map.mid, zones, it.frame.bounds, it.map.zonesEtag) }
      }
  val draft = state.zoneDraft?.takeIf { it.mid == mid && it.base == zones } ?: fresh
  val changes = draft?.changes.orEmpty()
  val saving = state.zonesSaving
  val camera = remember { MapCamera() }

  fun back() =
      MapBack.of(
          shownMode() == MapMode.ROOMS,
          ui?.map?.rooms.orEmpty().any { it.mssid in picked },
          rectangle != null,
          hasZoneEdits = changes.isNotEmpty(),
      )
  BackHandler(enabled = back() != null) {
    when (back() ?: return@BackHandler) {
      MapBack.CLEAR_SELECTION -> picked = emptySet()
      MapBack.CLEAR_RECTANGLE -> rectangle = null
      MapBack.CANCEL_ZONE_EDITS -> if (!saving) session.editZones(null)
      MapBack.ROOMS_MODE -> chosenMode = MapMode.ROOMS
    }
  }

  Column(modifier.fillMaxSize()) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      modes.forEach {
        FilterChip(
            selected = mode == it,
            enabled = !saving,
            onClick = {
              if (it != mode) {
                if (mode == MapMode.NO_GO) session.editZones(null)
                chosenMode = it
                rectangle = null
              }
            },
            label = { Text(stringResource(it.label)) },
        )
      }
      TextButton(enabled = !saving, onClick = { session.loadMap(force = true) }) {
        Text(stringResource(R.string.map_reload))
      }
    }
    Text(
        stringResource(mode.hint),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp),
    )

    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
      when {
        ui != null -> {
          val names =
              ui.map.rooms.associate {
                it.mssid to
                    (state.roomNames[it.mssid]
                        ?: stringResource(R.string.map_room_default, it.mssid))
              }
          MapCanvas(
              ui = ui,
              alertSpot = state.alertSpot(),
              camera = camera,
              names = names,
              selected = selected,
              rectangle = rectangle,
              mode = mode,
              editing =
                  draft
                      ?.takeIf { mode == MapMode.NO_GO }
                      ?.let { ZoneEditing(it, !saving, session::editZones) { deleting = true } },
              onTap = { point ->
                when (mode) {
                  MapMode.ROOMS ->
                      ui.map.rooms
                          .find { it.contains(point) }
                          ?.let { room ->
                            picked =
                                if (room.mssid in selected) selected - room.mssid
                                else selected + room.mssid
                          }
                  MapMode.NO_GO ->
                      if (!saving) draft?.let { session.editZones(it.chose(it.under(point))) }
                  else -> rectangle = null
                }
              },
              onRectangle = { a, b -> rectangle = a to b },
              onDropped = session::gestureDropped,
          )
        }
        state.mapLoading ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              CircularProgressIndicator()
              Text(stringResource(R.string.map_loading))
            }
        state.mapError != null ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                  stringResource(
                      R.string.map_error,
                      Labels.of(LocalContext.current, state.mapError),
                  )
              )
              Button(onClick = { session.loadMap(force = true) }) {
                Text(stringResource(R.string.retry))
              }
            }
        state.mapEmpty -> Text(stringResource(R.string.map_empty))
      }
    }

    FlowRow(
        Modifier.fillMaxWidth().padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val area = rectangle
      when (mode) {
        MapMode.ROOMS -> {
          Button(enabled = selected.isNotEmpty(), onClick = { session.cleanRooms(selected) }) {
            Text(stringResource(R.string.map_clean_selected, selected.size))
          }
          if (selected.size == 1) {
            TextButton(onClick = { renaming = selected.single() }) {
              Text(stringResource(R.string.map_rename))
            }
          }
        }
        MapMode.ZONE ->
            Button(
                enabled = area != null,
                onClick = {
                  area?.let { session.cleanZone(it.first, it.second) }
                  rectangle = null
                },
            ) {
              Text(stringResource(R.string.map_clean_zone))
            }
        MapMode.NO_GO -> {
          Button(
              enabled = changes.isNotEmpty() && !saving && !state.mapLoading,
              onClick = { draft?.let(session::saveZones) },
          ) {
            Text(stringResource(if (saving) R.string.map_zones_saving else R.string.save))
          }
          TextButton(
              enabled = changes.isNotEmpty() && !saving,
              onClick = { session.editZones(null) },
          ) {
            Text(stringResource(R.string.cancel))
          }
          TextButton(
              enabled = draft != null && !saving,
              onClick = {
                camera.center()?.let { at -> draft?.let { session.editZones(it.added(at)) } }
              },
          ) {
            Text(stringResource(R.string.map_add_no_go))
          }
          TextButton(enabled = draft?.chosen != null && !saving, onClick = { deleting = true }) {
            Text(stringResource(R.string.map_delete_zone))
          }
        }
      }
    }
  }

  renaming?.let { mssid ->
    var name by remember(mssid) { mutableStateOf(state.roomNames[mssid].orEmpty()) }
    AlertDialog(
        onDismissRequest = { renaming = null },
        title = { Text(stringResource(R.string.map_room_name)) },
        text = {
          OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
        },
        confirmButton = {
          TextButton(
              onClick = {
                session.renameRoom(mssid, name)
                renaming = null
              }
          ) {
            Text(stringResource(R.string.save))
          }
        },
        dismissButton = {
          TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }

  if (deleting) {
    AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.map_delete_no_go)) },
        confirmButton = {
          TextButton(
              onClick = {
                draft?.let { d -> d.chosen?.let { session.editZones(d.deleted(it)) } }
                deleting = false
              }
          ) {
            Text(stringResource(R.string.delete))
          }
        },
        dismissButton = {
          TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

@Composable
private fun MapCanvas(
    ui: MapUi,
    alertSpot: PointMm?,
    camera: MapCamera,
    names: Map<String, String>,
    selected: Set<String>,
    rectangle: Pair<PointMm, PointMm>?,
    mode: MapMode,
    editing: ZoneEditing?,
    onTap: (PointMm) -> Unit,
    onRectangle: (PointMm, PointMm) -> Unit,
    onDropped: () -> Unit,
) {
  val frame = ui.frame
  val textMeasurer = rememberTextMeasurer()
  val labelStyle =
      MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, color = Color(0xFF1D1D1F))
  var dragging by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
  val currentFrame by rememberUpdatedState(frame)
  val currentEditing by rememberUpdatedState(editing)
  val currentOnTap by rememberUpdatedState(onTap)
  val currentOnRectangle by rememberUpdatedState(onRectangle)
  val currentOnDropped by rememberUpdatedState(onDropped)
  var canvasSize by remember { mutableStateOf(IntSize.Zero) }
  val trail =
      remember(ui.map.trail) {
        Path().apply {
          ui.map.trail.lines.forEach { line ->
            moveTo(line[0].x.toFloat(), line[0].y.toFloat())
            line.drop(1).forEach { lineTo(it.x.toFloat(), it.y.toFloat()) }
          }
        }
      }
  LaunchedEffect(frame, canvasSize) {
    if (canvasSize != IntSize.Zero) {
      camera.layout(frame, canvasSize.width.toFloat(), canvasSize.height.toFloat())
    }
  }

  fun Viewport.toScreen(p: PointMm) = toScreen(frame, p).let { Offset(it.x, it.y) }

  val description = editing?.let { zoneDescription(it.draft) }
  val actions = editing?.takeIf { it.enabled }?.let { zoneActions(it) }

  Canvas(
      Modifier.fillMaxSize()
          .clipToBounds()
          .testTag(MAP_TAG)
          .semantics {
            description?.let { contentDescription = it }
            actions?.let { customActions = it }
          }
          .onSizeChanged { canvasSize = it }
          .pointerInput(mode) {
            awaitEachGesture {
              val down = awaitFirstDown()
              fun width() = size.width.toFloat()
              fun height() = size.height.toFloat()
              val gesture = MapGesture(camera, currentFrame, width(), height())
              val start = down.position
              var last = start
              var multiTouch = false
              var moved = false
              val edit = currentEditing?.takeIf { it.enabled }
              val from = gesture.toMm(currentFrame, width(), height(), start.x, start.y)
              val viewport = camera.viewportFor(currentFrame, width(), height())
              val grab = from?.let { mm ->
                edit?.draft?.grab(mm, ImagePoint(start.x, start.y), HANDLE_REACH_DP.dp.toPx()) {
                  viewport.toScreen(currentFrame, it)
                }
              }
              while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size > 1) {
                  multiTouch = true
                  dragging = null
                  val centroid = event.calculateCentroid()
                  val pan = event.calculatePan()
                  gesture.pinch(
                      currentFrame,
                      width(),
                      height(),
                      event.calculateZoom(),
                      centroid.x,
                      centroid.y,
                      pan.x,
                      pan.y,
                  )
                } else if (!multiTouch) {
                  val position = pressed.first().position
                  if ((position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                  if (moved) {
                    if (mode.drawsRectangle) {
                      dragging = start to position
                    } else if (edit != null && from != null && grab != null) {
                      gesture.toMm(currentFrame, width(), height(), position.x, position.y)?.let {
                        val corner = grab.corner
                        val dx = it.x - from.x
                        val dy = it.y - from.y
                        val changed =
                            if (corner == null) edit.draft.moved(grab.key, dx, dy)
                            else edit.draft.resized(grab.key, corner, dx, dy)
                        edit.onChange(changed.chose(grab.key))
                      }
                    } else {
                      val delta = position - last
                      gesture.pan(currentFrame, width(), height(), delta.x, delta.y)
                    }
                  }
                  last = position
                }
                event.changes.forEach { it.consume() }
              }
              dragging = null
              val touch = Touch(start.x, start.y, last.x, last.y, moved, multiTouch)
              val release =
                  gesture.release(currentFrame, width(), height(), touch, mode.drawsRectangle) {
                    camera.doubleTapped(
                        start.x,
                        start.y,
                        down.uptimeMillis,
                        viewConfiguration.doubleTapTimeoutMillis,
                        viewConfiguration.touchSlop * 4,
                    )
                  }
              when (release) {
                is Release.Tap -> currentOnTap(release.at)
                is Release.Rectangle -> currentOnRectangle(release.a, release.b)
                Release.Dropped -> currentOnDropped()
                Release.None -> {}
              }
            }
          }
  ) {
    val viewport = camera.viewportFor(frame, size.width, size.height)
    fun toScreen(p: PointMm) = viewport.toScreen(p)
    withTransform({
      translate(viewport.offsetX, viewport.offsetY)
      scale(viewport.scale, viewport.scale, pivot = Offset.Zero)
    }) {
      drawImage(ui.image, filterQuality = FilterQuality.None)
    }
    ui.map.rooms.forEachIndexed { index, room ->
      val color = Color(MapColors.room(room, index))
      val path = shape(room, ::toScreen)
      drawPath(path, color.copy(alpha = if (room.mssid in selected) 0.65f else 0.3f))
      if (room.area.isEmpty()) {
        drawPath(path, color, style = Stroke(width = if (room.mssid in selected) 4f else 2f))
      }
    }
    if (editing == null) {
      ui.map.zones.forEach { drawZone(polygon(it.polygon.map(::toScreen))) }
    } else {
      editing.draft.zones.forEach { zone ->
        val chosen = zone.key == editing.draft.chosen
        drawZone(polygon(zone.polygon.map(::toScreen)), chosen, readOnly = zone.rect == null)
        if (chosen) {
          zone.rect?.corners?.forEach {
            drawCircle(NO_GO, HANDLE_RADIUS_DP.dp.toPx(), toScreen(it))
          }
        }
      }
    }
    ui.map.rooms.forEach { room ->
      val text = textMeasurer.measure(names[room.mssid].orEmpty(), labelStyle)
      val center = toScreen(room.center)
      drawText(
          text,
          topLeft = center - Offset(text.size.width / 2f, text.size.height / 2f),
      )
    }
    val mm = MmToScreen.of(viewport, frame)
    withTransform({
      translate(mm.x0, mm.y0)
      scale(mm.perMm, -mm.perMm, pivot = Offset.Zero)
    }) {
      val width = TRAIL_WIDTH_DP.dp.toPx() / mm.perMm
      drawPath(trail, TRAIL, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    ui.map.positions.dock?.let { drawCircle(DOCK, radius = 10f, center = toScreen(it)) }
    alertSpot?.let {
      drawCircle(HALO, radius = 22f, center = toScreen(it), style = Stroke(6f))
    }
    ui.map.positions.robot?.let {
      drawCircle(Color.White, radius = 13f, center = toScreen(it))
      drawCircle(ROBOT, radius = 10f, center = toScreen(it))
    }
    val pending = dragging ?: rectangle?.let { toScreen(it.first) to toScreen(it.second) }
    pending?.let { (a, b) -> drawRectangle(a, b, ROBOT) }
  }
}

@Composable
private fun zoneDescription(draft: ZoneDraft): String {
  val count = draft.zones.size
  val zones = pluralStringResource(R.plurals.map_zones_count, count, count)
  val index = draft.zones.indexOfFirst { it.key == draft.chosen }
  if (index < 0) return zones
  return zones + ". " + stringResource(R.string.map_zone_chosen, index + 1, count)
}

@Composable
private fun zoneActions(editing: ZoneEditing): List<CustomAccessibilityAction> {
  val draft = editing.draft
  fun action(label: String, change: () -> ZoneDraft) =
      CustomAccessibilityAction(label) {
        editing.onChange(change())
        true
      }
  val next = action(stringResource(R.string.map_zone_next)) { draft.next() }
  val key = draft.chosen ?: return listOf(next)
  val delete =
      CustomAccessibilityAction(stringResource(R.string.map_delete_zone)) {
        editing.onDelete()
        true
      }
  if (draft.zone(key)?.rect == null) return listOf(next, delete)
  return listOf(
      next,
      action(stringResource(R.string.map_zone_left)) { draft.moved(key, -NUDGE_MM, 0) },
      action(stringResource(R.string.map_zone_right)) { draft.moved(key, NUDGE_MM, 0) },
      action(stringResource(R.string.map_zone_up)) { draft.moved(key, 0, NUDGE_MM) },
      action(stringResource(R.string.map_zone_down)) { draft.moved(key, 0, -NUDGE_MM) },
      action(stringResource(R.string.map_zone_grow)) { draft.grown(key, NUDGE_MM) },
      action(stringResource(R.string.map_zone_shrink)) { draft.grown(key, -NUDGE_MM) },
      delete,
  )
}

private fun shape(room: Room, toScreen: (PointMm) -> Offset): Path {
  if (room.area.isEmpty()) return polygon(room.polygon.map(toScreen))
  return Path().apply {
    room.area.forEach { rect ->
      val a = toScreen(PointMm(rect.left, rect.top))
      val b = toScreen(PointMm(rect.right, rect.bottom))
      addRect(Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)))
    }
  }
}

private fun polygon(points: List<Offset>) =
    Path().apply {
      points.firstOrNull()?.let { moveTo(it.x, it.y) }
      points.drop(1).forEach { lineTo(it.x, it.y) }
      close()
    }

private fun DrawScope.drawZone(path: Path, chosen: Boolean = false, readOnly: Boolean = false) {
  drawPath(path, NO_GO.copy(alpha = if (chosen) 0.5f else 0.3f))
  val dashes = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)).takeIf { readOnly }
  drawPath(path, NO_GO, style = Stroke(width = if (chosen) 5f else 3f, pathEffect = dashes))
}

private fun DrawScope.drawRectangle(a: Offset, b: Offset, color: Color) {
  val topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y))
  val size = Size(abs(a.x - b.x), abs(a.y - b.y))
  drawRect(color.copy(alpha = 0.25f), topLeft, size)
  drawRect(color, topLeft, size, style = Stroke(width = 3f))
}
