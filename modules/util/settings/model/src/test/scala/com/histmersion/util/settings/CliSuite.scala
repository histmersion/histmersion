package com.histmersion.util.settings

import com.histmersion.util.storage.{Key, Root}
import munit.FunSuite

final class CliSuite extends FunSuite:
  test("an empty token file names no file"):
    assertEquals(Cli.TokenFile("").located, None)
    assertEquals(Cli.TokenFile("   ").located, None)

  test("a token file is its directory and its name"):
    assertEquals(
      Cli.TokenFile("/home/someone/.config/histmersion/token").located,
      Some(Right(Cli.Located(directory = Root("/home/someone/.config/histmersion"), name = Key("token"))))
    )

  test("a file in the root directory and a bare name are located too"):
    assertEquals(Cli.TokenFile("/token").located, Some(Right(Cli.Located(directory = Root("/"), name = Key("token")))))
    assertEquals(Cli.TokenFile("token").located, Some(Right(Cli.Located(directory = Root("."), name = Key("token")))))

  test("a path that ends in a parent or the directory itself names no file"):
    assert(Cli.TokenFile("/home/someone/..").located.exists(_.isLeft))
    assert(Cli.TokenFile("/home/someone/.").located.exists(_.isLeft))
