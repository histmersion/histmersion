package safety.library.sttpprobe

import sttp.client4.*

object SttpProbe:
  def request(url: String): Request[Either[String, String]] = basicRequest.get(uri"$url")
