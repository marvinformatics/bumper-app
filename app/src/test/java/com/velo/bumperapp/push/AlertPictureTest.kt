package com.velo.bumperapp.push

import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.hub.HubClient
import com.velo.bumperapp.map.MapColors
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Room
import com.velo.bumperapp.model.HubLink
import java.io.IOException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The alert picture, from a made-up two-room map and from the hub's contract examples. */
class AlertPictureTest {
  private val robot = PointMm(1500, 1200)
  private val dock = PointMm(500, 300)
  private val link = HubLink("https://hub.example.test", "token-for-tests")
  private val maps = mutableMapOf<String, RobotMap>()

  private fun map(rooms: List<Room> = ROOMS): RobotMap {
    val grid = MapGrid()
    for (row in 400 until 480) {
      for (col in 400 until 440) {
        val edge = row == 400 || row == 479 || col == 400 || col == 439
        grid[row, col] = if (edge) MapGrid.WALL else MapGrid.FLOOR
      }
    }
    return RobotMap("mid-1", grid, rooms, emptyList<NoGoZone>(), Positions(null, null))
  }

  private fun AlertImage.at(x: Int, y: Int) = pixels[y * width + x]

  @Test
  fun givenARobotInARoom_whenDrawn_thenTheImageIsFourMetresAcrossAtEightPixelsACell() {
    val underTest = AlertPicture.render(map(), robot, dock)

    assertThat(underTest.width to underTest.height).isEqualTo(640 to 640)
  }

  @Test
  fun givenARobotInARoom_whenDrawn_thenItIsAtTheCentreWithAWhiteRingAndARedHalo() {
    val underTest = AlertPicture.render(map(), robot, dock)

    assertThat(underTest.at(320, 320)).isEqualTo(MapColors.ROBOT)
    assertThat(underTest.at(339, 320)).isEqualTo(0xFFFFFFFF.toInt())
    assertThat(underTest.at(356, 320)).isEqualTo(AlertPicture.HALO)
  }

  @Test
  fun givenTheDockNearby_whenDrawn_thenItIsGreen() {
    val underTest = AlertPicture.render(map(), robot, dock)

    assertThat(underTest.at(160, 464)).isEqualTo(MapColors.DOCK)
  }

  @Test
  fun givenTwoRooms_whenDrawn_thenEachFloorHasItsRoomsTint() {
    val underTest = AlertPicture.render(map(), robot, dock)

    val kitchen = underTest.at(100, 228)
    val hall = underTest.at(420, 228)
    assertThat(kitchen).isNotEqualTo(MapColors.CELLS[MapGrid.FLOOR])
    assertThat(hall).isNotEqualTo(MapColors.CELLS[MapGrid.FLOOR])
    assertThat(kitchen).isNotEqualTo(hall)
  }

  @Test
  fun givenWallsAndUnmappedSpace_whenDrawn_thenWallsAreDarkAndTheRestWhite() {
    val underTest = AlertPicture.render(map(), robot, dock)

    assertThat(underTest.at(84, 228)).isEqualTo(MapColors.CELLS[MapGrid.WALL])
    assertThat(underTest.at(2, 2)).isEqualTo(AlertPicture.BACKGROUND)
  }

  @Test
  fun givenARobotAtTheGridsEdge_whenDrawn_thenTheCropStaysInsideAndStillShowsIt() {
    val underTest = AlertPicture.render(map(), PointMm(-19_900, 0), null)

    assertThat(underTest.width).isEqualTo(640)
    assertThat(underTest.at(20, 320)).isEqualTo(MapColors.ROBOT)
  }

  @Test
  fun givenARobotInANamedRoom_whenPlaced_thenGivesTheRoomAndItsSquare() {
    assertThat(AlertPicture.place(map(), robot)).isEqualTo(AlertPlace("Kitchen", "B2"))
  }

  @Test
  fun givenARobotOutsideEveryRoom_whenPlaced_thenGivesOnlyTheSquare() {
    assertThat(AlertPicture.place(map(), PointMm(5_200, 300))).isEqualTo(AlertPlace(null, "F1"))
  }

  @Test
  fun givenARobotWestOfTheRooms_whenPlaced_thenHasNoSquare() {
    assertThat(AlertPicture.place(map(), PointMm(-100, 300)).square).isNull()
  }

  @Test
  fun givenAMapWithoutRooms_whenPlaced_thenSaysNothing() {
    assertThat(AlertPicture.place(map(emptyList()), robot).text).isNull()
  }

  @Test
  fun givenARoomAndASquare_whenWritten_thenJoinsThem() {
    assertThat(AlertPlace("Kitchen", "B2").text).isEqualTo("Kitchen · B2")
  }

  private fun pictures(hub: FakeHub) = AlertPictures({ HubClient(it, hub) }, maps)

  private fun alertWith(change: (String) -> String) = { call: String ->
    if (call == "GET /api/v1/alerts/alert-1") Answer(200, change(FakeHub.example("api", "alert")))
    else null
  }

  @Test
  fun givenTheAlertAndMapExamples_whenRead_thenDrawsTheRobotAndNamesItsRoomAndSquare() {
    val view = pictures(FakeHub()).of(link, "alert-1")

    assertThat(view?.place).isEqualTo(AlertPlace("Room 1", "A1"))
    assertThat(view?.image?.pixels).contains(MapColors.ROBOT)
  }

  @Test
  fun givenTheMapAlreadyRead_whenAnotherAlertComes_thenTheMapIsNotReadAgain() {
    val hub = FakeHub()

    pictures(hub).of(link, "alert-1")
    pictures(hub).of(link, "alert-1")

    assertThat(hub.calls.filter { it.endsWith("/map") }).hasSize(1)
  }

  @Test
  fun givenAnAlertWithoutAPosition_whenRead_thenNoPictureAndNoMapRead() {
    val hub = FakeHub(alertWith { it.replace("[10, 20]", "null") })

    assertThat(pictures(hub).of(link, "alert-1")).isNull()
    assertThat(hub.calls).containsExactly("GET /api/v1/alerts/alert-1")
  }

  @Test
  fun givenTheRobotOnAnotherMapSinceTheAlert_whenRead_thenNoPicture() {
    val hub = FakeHub(alertWith { it.replace("\"mid-1\"", "\"mid-2\"") })

    assertThat(pictures(hub).of(link, "alert-1")).isNull()
  }

  @Test
  fun givenTheHubAnsweringWithAnError_whenReadInTime_thenNoPicture() {
    val hub = FakeHub { FakeHub.error(502, "unreachable") }

    assertThat(pictures(hub).within(link, "alert-1", 5_000)).isNull()
  }

  @Test
  fun givenNoNetwork_whenReadInTime_thenNoPicture() {
    val hub = FakeHub { throw IOException("no network") }

    assertThat(pictures(hub).within(link, "alert-1", 5_000)).isNull()
  }

  @Test
  fun givenAHubSlowerThanTheDeadline_whenReadInTime_thenNoPicture() {
    val hub = FakeHub {
      Thread.sleep(2_000)
      null
    }

    assertThat(pictures(hub).within(link, "alert-1", 100)).isNull()
  }

  private companion object {
    val ROOMS =
        listOf(
            Room(
                "1",
                emptyList(),
                PointMm(1000, 1000),
                "Kitchen",
                listOf(MmRect(0, 0, 2000, 2000)),
            ),
            Room("2", emptyList(), PointMm(3000, 1000), null, listOf(MmRect(2000, 0, 4000, 2000))),
        )
  }
}
