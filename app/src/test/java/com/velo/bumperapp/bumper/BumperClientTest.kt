package com.velo.bumperapp.bumper

import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.model.Server
import java.io.IOException
import java.util.Base64
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class BumperClientTest {

  @Test
  fun givenCommand_whenSent_thenBodyCarriesHeaderDataAndTarget() {
    val fake = FakeBumper { _, _ -> FakeBumper.ok("""{"enable":1}""") }

    fake.client().command(FakeBumper.DEVICE, "setSpeed", mapOf("speed" to 1000))

    val request = fake.requests.single()
    assertThat(request.httpMethod().name).isEqualTo("POST")
    assertThat(request.url()).isEqualTo("http://bumper.test/api/iot/devmanager.do")
    val body = FakeBumper.body(request)
    assertThat(body.get("cmdName").asString).isEqualTo("setSpeed")
    assertThat(body.get("toId").asString).isEqualTo("did-1")
    assertThat(body.get("toType").asString).isEqualTo("cls-1")
    assertThat(body.get("toRes").asString).isEqualTo("res-1")
    assertThat(body.get("payloadType").asString).isEqualTo("j")
    assertThat(body.get("td").asString).isEqualTo("q")
    val payload = body.getAsJsonObject("payload")
    val header = payload.getAsJsonObject("header")
    assertThat(header.get("pri").asString).isEqualTo("1")
    assertThat(header.get("ts").asString).isEqualTo("1700000000000")
    assertThat(header.get("tzm").asInt).isEqualTo(330)
    assertThat(header.get("ver").asString).isEqualTo("0.0.50")
    assertThat(payload.getAsJsonObject("body").getAsJsonObject("data").get("speed").asInt)
        .isEqualTo(1000)
  }

  @Test
  fun givenCommandWithoutArguments_whenSent_thenDataIsAnEmptyObject() {
    val fake = FakeBumper { _, _ -> FakeBumper.ok("{}") }

    fake.client().command(FakeBumper.DEVICE, "playSound")

    val data =
        FakeBumper.body(fake.requests.single())
            .getAsJsonObject("payload")
            .getAsJsonObject("body")
            .get("data")
    assertThat(data.isJsonObject).isTrue()
    assertThat(data.asJsonObject.size()).isZero()
  }

  @Test
  fun givenCredentials_whenSent_thenUsesBasicAuth() {
    val fake = FakeBumper { _, _ -> 200 to """{"devices":[]}""" }

    fake.client(Server("http://bumper.test/", "user", "secret")).devices()

    val expected = "Basic " + Base64.getEncoder().encodeToString("user:secret".toByteArray())
    assertThat(fake.requests.single().headers()["Authorization"]).containsExactly(expected)
    assertThat(fake.requests.single().url()).isEqualTo("http://bumper.test/api/appsvr/app.do")
  }

  @Test
  fun givenConnectionFails_whenSent_thenUnreachable() {
    val fake = FakeBumper { _, _ -> throw IOException("connection refused") }

    assertThatThrownBy { fake.client().devices() }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isEqualTo(Reason.Unreachable("connection refused"))
        }
  }

  @Test
  fun givenPassword_whenServerPrinted_thenPasswordIsMasked() {
    val underTest = Server("http://bumper.test", "user", "secret").toString()

    assertThat(underTest).isEqualTo("Server(url=http://bumper.test, user=user, password=***)")
  }

  @Test
  fun givenNonAsciiPassword_whenSent_thenBasicAuthIsUtf8() {
    val fake = FakeBumper { _, _ -> 200 to """{"devices":[]}""" }

    fake.client(Server("http://bumper.test", "usuário", "senhaçã")).devices()

    val expected =
        "Basic " + Base64.getEncoder().encodeToString("usuário:senhaçã".toByteArray(Charsets.UTF_8))
    assertThat(fake.requests.single().headers()["Authorization"]).containsExactly(expected)
  }

  @Test
  fun givenNoCredentials_whenSent_thenSendsNoAuthorization() {
    val fake = FakeBumper { _, _ -> 200 to """{"devices":[]}""" }

    fake.client().devices()

    assertThat(fake.requests.single().headers()).doesNotContainKey("Authorization")
    assertThat(FakeBumper.body(fake.requests.single()).get("todo").asString)
        .isEqualTo("GetGlobalDeviceList")
  }

  @Test
  fun givenServerRejectsTheCredentials_whenCalled_thenUnauthorized() {
    val fake = FakeBumper { _, _ -> 401 to "" }

    assertThatThrownBy { fake.client().devices() }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isEqualTo(Reason.Unauthorized)
        }
  }

  @Test
  fun givenServerError_whenCalled_thenHttpStatusIsKept() {
    val fake = FakeBumper { _, _ -> 502 to "bad gateway" }

    assertThatThrownBy { fake.client().devices() }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isEqualTo(Reason.Http(502))
        }
  }

  @Test
  fun givenRobotDoesNotAnswer_whenCommanded_thenRobotReasonNamesTheCommand() {
    val fake = FakeBumper { _, _ ->
      200 to """{"ret":"fail","debug":"wait for response timed out"}"""
    }

    assertThatThrownBy { fake.client().command(FakeBumper.DEVICE, "getBattery") }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isEqualTo(Reason.Robot("getBattery", "wait for response timed out"))
        }
  }

  @Test
  fun givenRobotAnswersWithAnErrorCode_whenCommanded_thenRobotReasonCarriesIt() {
    val fake = FakeBumper { _, _ ->
      200 to """{"ret":"ok","resp":{"body":{"code":3,"msg":"fail"}}}"""
    }

    assertThatThrownBy { fake.client().command(FakeBumper.DEVICE, "setVolume") }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isEqualTo(Reason.Robot("setVolume", "fail (3)"))
        }
  }

  @Test
  fun givenServerNotAnsweringJson_whenCalled_thenBadResponse() {
    val fake = FakeBumper { _, _ -> 200 to "<html>" }

    assertThatThrownBy { fake.client().devices() }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isInstanceOf(Reason.BadResponse::class.java)
        }
  }
}
