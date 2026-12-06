package safety.library.oxprobe

import ox.{fork, supervised}

object OxProbe:
  def value: Int = supervised:
    val child = fork(21)
    child.join() * 2
