package com.histmersion.server

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Page, Restarter}
import munit.FunSuite

final class ServerExitSuite extends FunSuite:
  test("a server that could not start exits 3, a wrong argument 1, a stop 0, as master's did"):
    assertEquals(
      Vector(ServerExit.Stopped, ServerExit.Usage, ServerExit.Failed).map(exit => exit -> exit.code),
      Vector(
        ServerExit.Stopped -> 0,
        ServerExit.Usage -> 1,
        ServerExit.Failed -> 3
      )
    )

  test("a restart exits with the code the service starts the server again on"):
    assertEquals(ServerExit.Restarting(ServerExit.Code(75)).code, 75)

  test("a server under its service stops for a restart when asked, ending with the restart's code"):
    val stop = ServerStop(Page.Restart.Restartable, ServerExit.Code(75))
    assertEquals(stop.restart(), Right(Restarter.Asked.Restarting))
    assertEquals(stop.awaited(), ServerExit.Restarting(ServerExit.Code(75)))

  test("a server under no service refuses a restart"):
    val stop = ServerStop(Page.Restart.Manual, ServerExit.Code(75))
    assertEquals(
      stop.restart(),
      Left[Problems, Restarter.Asked](NonEmptyVector.one(Restarter.Problem.NoService))
    )
