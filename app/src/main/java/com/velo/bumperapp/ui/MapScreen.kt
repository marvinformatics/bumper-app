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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velo.bumperapp.R
import com.velo.bumperapp.map.Geometry
import com.velo.bumperapp.map.ImagePoint
import com.velo.bumperapp.map.MapCamera
import com.velo.bumperapp.map.MapGesture
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Release
import com.velo.bumperapp.map.Touch
import com.velo.bumperapp.map.Viewport
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.map.ZoneShapes
import kotlin.math.abs

private enum class MapMode(val label: Int, val hint: Int, val drawsRectangle: Boolean) {
  ROOMS(R.string.map_mode_rooms, R.string.map_hint_rooms, false),
  ZONE(R.string.map_mode_zone, R.string.map_hint_zone, true),
  NO_GO(R.string.map_mode_no_go, R.string.map_hint_no_go, false),
}

private class ZoneEditing(
    val draft: ZoneDraft,
    val chosen: Int?,
    val enabled: Boolean,
    val onChange: (ZoneDraft, chosen: Int?) -> Unit,
)

private val ROOM_COLORS =
    listOf(
            0xFF4E79A7,
            0xFFF28E2B,
            0xFF59A14F,
            0xFFB07AA1,
            0xFFEDC948,
            0xFF76B7B2,
            0xFFFF9DA7,
            0xFF9C755F,
        )
        .map { Color(it) }
private val NO_GO = Color(0xFFE15759)
private val DOCK = Color(0xFF2CA02C)
private val ROBOT = Color(0xFF1F5FBF)
private const val HANDLE_DP = 24
private const val HANDLE_RADIUS = 12f

const val MAP_TAG = "map"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  LaunchedEffect(state.device) { session.loadMap() }
  val ui = state.map
  var mode by rememberSaveable { mutableStateOf(MapMode.ROOMS) }
  val mid = ui?.map?.mid
  var picked by rememberSaveable(mid) { mutableStateOf(setOf<String>()) }
  val selected = ui?.map?.rooms.orEmpty().map { it.mssid }.filterTo(mutableSetOf()) { it in picked }
  var rectangle by remember(mid) { mutableStateOf<Pair<PointMm, PointMm>?>(null) }
  var renaming by remember(mid) { mutableStateOf<String?>(null) }
  var deleting by remember(mid) { mutableStateOf(false) }
  val zones = ui?.map?.zones.orEmpty()
  var drafts by remember(mid) { mutableIntStateOf(0) }
  var draft by remember(mid, zones, drafts) { mutableStateOf(ZoneDraft.of(zones)) }
  var chosen by remember(mid, zones, drafts) { mutableStateOf<Int?>(null) }
  val changes = draft.changes
  val saving = state.zonesSaving
  val camera = remember { MapCamera() }

  fun back() =
      MapBack.of(
          mode == MapMode.ROOMS,
          ui?.map?.rooms.orEmpty().any { it.mssid in picked },
          rectangle != null,
          changes.isNotEmpty(),
      )
  BackHandler(enabled = back() != null) {
    when (back() ?: return@BackHandler) {
      MapBack.CLEAR_SELECTION -> picked = emptySet()
      MapBack.CLEAR_RECTANGLE -> rectangle = null
      MapBack.CANCEL_ZONE_EDITS -> if (!saving) drafts++
      MapBack.ROOMS_MODE -> mode = MapMode.ROOMS
    }
  }

  Column(modifier.fillMaxSize()) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      MapMode.entries.forEach {
        FilterChip(
            selected = mode == it,
            enabled = !saving,
            onClick = {
              mode = it
              rectangle = null
              drafts++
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
              camera = camera,
              names = names,
              selected = selected,
              rectangle = rectangle,
              mode = mode,
              editing =
                  ZoneEditing(draft, chosen, !saving) { changed, key ->
                        draft = changed
                        chosen = key
                      }
                      .takeIf { mode == MapMode.NO_GO },
              onTap = { point ->
                when (mode) {
                  MapMode.ROOMS ->
                      ui.map.rooms
                          .find { Geometry.contains(it.polygon, point) }
                          ?.let { room ->
                            picked =
                                if (room.mssid in selected) selected - room.mssid
                                else selected + room.mssid
                          }
                  MapMode.NO_GO -> if (!saving) chosen = draft.under(point)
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
              enabled = mid != null && changes.isNotEmpty() && !saving,
              onClick = { mid?.let { session.saveZones(it, changes) { drafts++ } } },
          ) {
            Text(stringResource(if (saving) R.string.map_zones_saving else R.string.save))
          }
          TextButton(enabled = changes.isNotEmpty() && !saving, onClick = { drafts++ }) {
            Text(stringResource(R.string.cancel))
          }
          TextButton(
              enabled = ui != null && !saving,
              onClick = {
                camera.center()?.let {
                  draft = draft.added(ZoneShapes.centeredOn(it))
                  chosen = draft.zones.last().key
                }
              },
          ) {
            Text(stringResource(R.string.map_add_no_go))
          }
          TextButton(enabled = chosen != null && !saving, onClick = { deleting = true }) {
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
                chosen?.let { draft = draft.deleted(it) }
                chosen = null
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
  LaunchedEffect(frame, canvasSize) {
    if (canvasSize != IntSize.Zero) {
      camera.layout(frame, canvasSize.width.toFloat(), canvasSize.height.toFloat())
    }
  }

  fun Viewport.toScreen(p: PointMm) = toScreen(frame, p).let { Offset(it.x, it.y) }

  Canvas(
      Modifier.fillMaxSize()
          .clipToBounds()
          .testTag(MAP_TAG)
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
                edit?.draft?.grab(
                    mm,
                    ImagePoint(start.x, start.y),
                    edit.chosen,
                    HANDLE_DP.dp.toPx(),
                ) {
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
                        val changed =
                            if (corner == null) {
                              edit.draft.moved(grab.key, it.x - from.x, it.y - from.y)
                            } else {
                              edit.draft.resized(grab.key, corner, it)
                            }
                        edit.onChange(changed, grab.key)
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
      val color =
          ROOM_COLORS[room.mssid.toIntOrNull()?.mod(ROOM_COLORS.size) ?: index % ROOM_COLORS.size]
      val path = polygon(room.polygon.map(::toScreen))
      drawPath(path, color.copy(alpha = if (room.mssid in selected) 0.65f else 0.3f))
      drawPath(path, color, style = Stroke(width = if (room.mssid in selected) 4f else 2f))
    }
    if (editing == null) {
      ui.map.zones.forEach { drawZone(polygon(it.polygon.map(::toScreen))) }
    } else {
      editing.draft.zones.forEach { zone ->
        val chosen = zone.key == editing.chosen
        drawZone(polygon(zone.polygon.map(::toScreen)), chosen, readOnly = zone.rect == null)
        if (chosen) zone.rect?.corners?.forEach { drawCircle(NO_GO, HANDLE_RADIUS, toScreen(it)) }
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
    ui.map.positions.dock?.let { drawCircle(DOCK, radius = 10f, center = toScreen(it)) }
    ui.map.positions.robot?.let {
      drawCircle(Color.White, radius = 13f, center = toScreen(it))
      drawCircle(ROBOT, radius = 10f, center = toScreen(it))
    }
    val pending = dragging ?: rectangle?.let { toScreen(it.first) to toScreen(it.second) }
    pending?.let { (a, b) -> drawRectangle(a, b, ROBOT) }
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
