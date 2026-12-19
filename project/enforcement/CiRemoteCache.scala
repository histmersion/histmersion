package histmersion.enforcement

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import sbt.*
import sbt.Keys.*

object CiRemoteCache {
  val keyVariable: String = "BUILDBUDDY_API_KEY"
  val uploadVariable: String = "HISTMERSION_REMOTE_CACHE_UPLOAD"
  val localVariable: String = "HISTMERSION_REMOTE_CACHE_LOCAL"
  val localKeyFile: Seq[String] = Seq(".config", "histmersion-dev", "buildbuddy-read-key")
  val endpoint: URI = uri("grpcs://remote.buildbuddy.io")
  val keyHeader: String = "x-buildbuddy-api-key"

  def settings(environment: Map[String, String], home: Option[String]): Seq[Setting[?]] =
    ciKey(environment) match {
      case Some(key) => reading(key, upload = environment.get(uploadVariable).contains("true") && !local(environment))
      case None      =>
        localKey(environment, home) match {
          case Some(key) => reading(key, upload = false)
          case None      => Seq.empty
        }
    }

  private def ciKey(environment: Map[String, String]): Option[String] =
    environment.get(keyVariable).map(_.trim).filter(_.nonEmpty)

  private def local(environment: Map[String, String]): Boolean =
    environment.get(localVariable).contains("1")

  private def localKey(environment: Map[String, String], home: Option[String]): Option[String] =
    for {
      directory <- home
      if local(environment)
      file = Paths.get(directory, localKeyFile*)
      if Files.isRegularFile(file)
      key <- Some(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim).filter(_.nonEmpty)
    } yield key

  private def reading(key: String, upload: Boolean): Seq[Setting[?]] =
    Seq(
      Global / remoteCache := Some(endpoint),
      Global / remoteCacheHeaders := List(s"$keyHeader=$key"),
      Global / remoteCacheUploadResults := upload
    )
}
