package spike.canary

import scala.util.boundary
import scala.util.boundary.break

import spike.caps.*

object BreakInFork:
  def run(): Int =
    boundary:
      Scope.supervised:
        Scope.fork(break(1)).join()
