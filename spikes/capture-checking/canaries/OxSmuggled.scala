package spike.canary

import spike.caps.*

object OxSmuggled:
  def run(): Int =
    val raw = Scope.supervised(summon[Scope].underlying)
    ox.fork(1)(using raw).join()
