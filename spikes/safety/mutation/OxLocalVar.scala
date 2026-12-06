package safety.oxlocalvar

import ox.{fork, supervised}

object OxLocalVar:
  def unsafe(): Int = supervised:
    var state = 0
    val child = fork { state += 1 }
    state += 1
    child.join()
    state
