package com.histmersion.config.settings

import munit.FunSuite

final class McpConfigSuite extends FunSuite:
  private def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  test("the bundled caps are master's, and the environment overrides them"):
    val read = Layers
      .of(bundled, Layers.UserFile.none, Map("HISTMERSION_MCP_RESULT_MAX_CHARS" -> "5000"))
      .left
      .map(_.toString)
      .flatMap(layers => McpConfig.settings(layers.resolved).left.map(_.toString))
    assertEquals(
      read,
      Right(McpConfig(McpConfig.ResultMaxChars(5000), McpConfig.ArgumentsMaxChars(67108864)))
    )
