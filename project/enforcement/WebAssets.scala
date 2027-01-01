package histmersion.enforcement

import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*
import sbt.*
import sbt.Keys.*

object WebAssets {
  val webProject: String = "web"
  val pageSources: String = "modules/web/src/main/scala"
  val served: String = "web"
  val buildIdFile: String = "build-id.txt"

  def buildId(files: Seq[File]): String = {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    files.foreach(file => digest.update(IO.readBytes(file)))
    digest.digest().map(byte => f"${byte & 0xff}%02x").mkString.take(32)
  }

  val releasedAfterLinking: Seq[Setting[?]] = Seq(
    Compile / fullLinkJS := Def.uncached {
      val report = (Compile / fullLinkJS).tag(HistmersionBuild.serverCompile).value
      (Compile / fullLinkJS / scalaJSLinkerBox).value.foreach(_.clear())
      (Compile / fullLinkJS / scalaJSIRCacheBox).value.foreach(_.free())
      report
    }
  )

  val page: Seq[Setting[?]] =
    Seq(scalaJSUseMainModuleInitializer := true) ++ releasedAfterLinking ++ Stylesheet.checked

  val server: Seq[Setting[?]] = Seq(
    Compile / resourceGenerators += Def.taskDyn {
      val root = (ThisBuild / baseDirectory).value
      val out = (Compile / resourceManaged).value / served
      if ((root / pageSources) ** "*.scala").get().isEmpty then Def.task(Seq.empty[File])
      else
        Def.task {
          val linked = (LocalProject(webProject) / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
          val report = (LocalProject(webProject) / Compile / fullLinkJS).value
          val modules = report.data.publicModules.toSeq
          val copied = modules.map { module =>
            val target = out / module.jsFileName
            IO.copyFile(linked / module.jsFileName, target)
            target
          }
          val stylesheet = out / "style.css"
          IO.copyFile(root / Stylesheet.path, stylesheet)
          val build = out / buildIdFile
          IO.write(build, buildId(copied.sortBy(_.getName) :+ stylesheet))
          copied :+ stylesheet :+ build
        }
    }.taskValue
  )
}
