package safety.socket

import java.net.Socket

object SocketProbe:
  def make(host: String, port: Int): Socket = new Socket(host, port)
