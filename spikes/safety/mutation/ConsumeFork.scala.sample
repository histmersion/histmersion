package safety.consumefork

object ConsumeFork:
  def launch(consume body: () => Unit): Unit = body()
  def forbidden(): Int =
    var state = 0
    launch(() => state += 1)
    state
