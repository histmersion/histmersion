package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object CiRemoteCache {
  val keyVariable: String = "BUILDBUDDY_API_KEY"
  val uploadVariable: String = "HISTMERSION_REMOTE_CACHE_UPLOAD"
  val endpoint: URI = uri("grpcs://remote.buildbuddy.io")
  val keyHeader: String = "x-buildbuddy-api-key"

  def settings(environment: Map[String, String]): Seq[Setting[?]] =
    environment.get(keyVariable).map(_.trim).filter(_.nonEmpty) match {
      case Some(key) =>
        Seq(
          Global / remoteCache := Some(endpoint),
          Global / remoteCacheHeaders := List(s"$keyHeader=$key"),
          Global / remoteCacheUploadResults := environment.get(uploadVariable).contains("true")
        )
      case None => Seq.empty
    }
}
