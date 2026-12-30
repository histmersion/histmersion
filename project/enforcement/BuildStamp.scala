package histmersion.enforcement

import com.github.sbt.git.SbtGit.git
import sbt.*
import sbt.Keys.*

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.jar.{JarEntry, JarOutputStream}
import scala.util.Using

object BuildStamp {
  val buildStamp =
    taskKey[File]("The commit the build is made from, as a jar only the native image and the relink kit carry")

  val resource: String = "histmersion/build-stamp.properties"
  val jarName: String = "histmersion-build-stamp.jar"
  val metadataPath: String = "META-INF/native-image/histmersion-build-stamp/reachability-metadata.json"
  val entryTime: java.time.LocalDateTime = java.time.LocalDateTime.of(2010, 1, 1, 0, 0)

  private val safe = "[0-9A-Za-z:+.-]+"

  def inUtc(date: String): Option[String] =
    scala.util
      .Try(
        java.time.OffsetDateTime
          .parse(date.trim, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ"))
      )
      .orElse(scala.util.Try(java.time.OffsetDateTime.parse(date.trim)))
      .toOption
      .map(_.toInstant.toString)

  def properties(commit: Option[String], date: Option[String]): String =
    Seq("commit" -> commit, "date" -> date.flatMap(inUtc)).collect {
      case (key, Some(value)) if value.trim.matches(safe) => s"$key=\"${value.trim}\"\n"
    }.mkString

  def metadata: String = "{\n  \"resources\": [\n    {\n      \"glob\": \"" + resource + "\"\n    }\n  ]\n}\n"

  def jar(stamp: String): Array[Byte] = {
    val bytes = ByteArrayOutputStream()
    Using.resource(JarOutputStream(bytes)) { out =>
      Seq(metadataPath -> metadata, resource -> stamp).sortBy(_._1).foreach { case (path, text) =>
        val entry = JarEntry(path)
        entry.setTime(entryTime.atZone(java.time.ZoneId.systemDefault).toInstant.toEpochMilli)
        out.putNextEntry(entry)
        out.write(text.getBytes(StandardCharsets.UTF_8))
        out.closeEntry()
      }
    }
    bytes.toByteArray
  }

  def settings: Seq[Setting[?]] = Seq(
    buildStamp := Def.uncached {
      val stamped = jar(properties(git.gitHeadCommit.value, git.gitHeadCommitDate.value))
      val out = (ThisBuild / baseDirectory).value / "target" / "build-stamp" / jarName
      if !out.isFile || !java.util.Arrays.equals(IO.readBytes(out), stamped) then IO.write(out, stamped)
      out
    }
  )
}
