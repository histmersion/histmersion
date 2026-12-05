package histmersion.enforcement

import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*
import sbt.*
import sbt.Keys.*

object WebAssets {
  val webProject: String = "web"
  val pageSources: String = "modules/web/src/main/scala"
  val served: String = "web"

  val page: Seq[Setting[?]] = Seq(scalaJSUseMainModuleInitializer := true) ++ Stylesheet.checked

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
          copied :+ stylesheet
        }
    }.taskValue
  )
}
