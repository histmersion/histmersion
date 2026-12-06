package safety.library.tapirprobe

import sttp.tapir.*

object TapirProbe:
  def route: PublicEndpoint[String, String, String, Any] =
    endpoint.get.in("sources" / path[String]("name")).errorOut(stringBody).out(stringBody)
