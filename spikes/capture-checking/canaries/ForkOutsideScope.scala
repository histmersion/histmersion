package spike.canary

import spike.caps.*

object ForkOutsideScope:
  def run(): Int = Scope.fork(1).join()
