package spike.canary

import spike.caps.*

object ForkingClosureEscapes:
  def run(): Int =
    val later = Scope.supervised(() => Scope.fork(1))
    later().join()
