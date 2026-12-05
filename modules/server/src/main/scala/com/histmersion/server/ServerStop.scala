package com.histmersion.server

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.settings.{Page, Restarter}
import java.util.concurrent.CountDownLatch

final class ServerStop(val restartable: Page.Restart, code: ServerExit.Code) extends Restarter:
  private val asked = CountDownLatch(1)

  def restart(): Either[Problems, Restarter.Asked] = restartable match
    case Page.Restart.Manual      => Restarter.manual.restart()
    case Page.Restart.Restartable =>
      asked.countDown()
      Right(Restarter.Asked.Restarting)

  def awaited(): ServerExit =
    asked.await()
    ServerExit.Restarting(code)
