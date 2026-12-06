package safety.parameter

trait Port:
  def get(): String

object Consumer:
  def use(port: Port): String = port.get()
