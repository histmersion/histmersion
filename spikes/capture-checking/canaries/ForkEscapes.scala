package spike.canary

import spike.caps.*

object ForkEscapes:
  def run(): Int =
    val escaped = Scope.supervised(Scope.fork(1))
    escaped.join()
