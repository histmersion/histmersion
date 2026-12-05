package com.histmersion.config.settings

import com.histmersion.util.settings.Cli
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
      |  }
      |}
      |""".stripMargin

  private def read(user: Option[String], environment: Map[String, String]): Either[String, Cli] =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), environment)
      .left
      .map(_.toString)
      .flatMap(layers => CliConfig.settings(layers.resolved).left.map(_.getMessage))

  test("the reference names the local server and no token file"):
    assertEquals(
      read(user = None, environment = Map.empty),
      Right(Cli(serverUrl = Cli.ServerUrl("http://localhost:8000"), tokenFile = Cli.TokenFile("")))
    )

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
