package com.histmersion.server

import munit.FunSuite

final class ServerExitSuite extends FunSuite:
  test("a server that could not start exits 3, a wrong argument 1, a stop 0, as master's did"):
    assertEquals(
      ServerExit.values.map(exit => exit -> exit.code).toVector,
      Vector(
        ServerExit.Stopped -> 0,
        ServerExit.Usage -> 1,
        ServerExit.Failed -> 3
      )
    )
