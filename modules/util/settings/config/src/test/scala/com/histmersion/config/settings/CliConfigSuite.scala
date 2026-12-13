package com.histmersion
package config.settings

import util.settings.Cli

import munit.FunSuite

final class CliConfigSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  cli {
      |    # The server.
      |    server-url = "http://localhost:8000"
      |    server-url = ${?HISTMERSION_SERVER_URL}
      |    # The token file.
      |    token-file = ""
      |    token-file = ${?HISTMERSION_TOKEN_FILE}
      |    # How long to follow.
      |    follow-timeout-seconds = 21600
      |    follow-timeout-seconds = ${?HISTMERSION_FOLLOW_TIMEOUT}
      |    # How often to ask.
      |    follow-poll-millis = 1000
      |    # The longest wait after a failed check.
      |    follow-backoff-seconds = 30
      |    # How many checks may fail in a row.
      |    follow-failed-polls = 5
      |  }
      |}
      |""".stripMargin

  private def read(user: Option[String], environment: Map[String, String]): Either[String, Cli] =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), environment)
      .left
      .map(_.toString)
      .flatMap(layers => CliConfig.settings(layers.resolved).left.map(_.getMessage))

  private def following(user: Option[String], environment: Map[String, String]): Either[String, Cli.Following] =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), environment)
      .left
      .map(_.toString)
      .flatMap(layers => CliConfig.read(layers.resolved).left.map(_.getMessage))
      .map(_.following)

  test("following a job waits six hours, asks every second, backs off to 30 s and bears five failed checks"):
    assertEquals(
      following(user = None, environment = Map.empty),
      Right(
        Cli.Following(
          timeout = Cli.Following.Timeout(21600L),
          poll = Cli.Following.Poll(1000L),
          backoff = Cli.Following.Backoff(30L),
          failedPolls = Cli.Following.FailedPolls(5)
        )
      )
    )

  test("the follow timeout is set by its variable, and a timeout of 0 is refused naming the setting"):
    assertEquals(
      following(user = None, environment = Map("HISTMERSION_FOLLOW_TIMEOUT" -> "60")).map(_.timeout),
      Right(Cli.Following.Timeout(60L))
    )
    val refused = following(user = Some("histmersion.cli.follow-timeout-seconds = 0"), environment = Map.empty)
    assert(refused.left.exists(_.contains("follow-timeout-seconds")), refused.toString)

  test("the reference names the local server and no token file"):
    assertEquals(
      read(user = None, environment = Map.empty),
      Right(Cli(serverUrl = Cli.ServerUrl("http://localhost:8000"), tokenFile = Cli.TokenFile("")))
    )

  test("a nonpositive follow deadline is refused while the existing reference remains valid"):
    assert(read(Some("histmersion.cli.follow-timeout-seconds = 0"), Map.empty).isLeft)
    assert(read(Some("histmersion.cli.follow-timeout-seconds = -1"), Map.empty).isLeft)

  test("the user's file names the server and the token file"):
    val written = """histmersion.cli { server-url = "http://10.0.0.2:8000", token-file = "/keys/histmersion" }"""
    assertEquals(
      read(user = Some(written), environment = Map.empty),
      Right(Cli(serverUrl = Cli.ServerUrl("http://10.0.0.2:8000"), tokenFile = Cli.TokenFile("/keys/histmersion")))
    )

  test("the environment wins over the user's file"):
    val written = """histmersion.cli.server-url = "http://10.0.0.2:8000""""
    assertEquals(
      read(
        user = Some(written),
        environment = Map("HISTMERSION_SERVER_URL" -> "http://10.0.0.3:8000", "HISTMERSION_TOKEN_FILE" -> "/t")
      ),
      Right(Cli(serverUrl = Cli.ServerUrl("http://10.0.0.3:8000"), tokenFile = Cli.TokenFile("/t")))
    )
