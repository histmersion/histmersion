package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object PluginRecordings {
  val variables: Seq[String] = Seq("HISTMERSION_PLUGIN_HTTP", "HISTMERSION_PLUGIN_LIVE")
  val resource: String = "histmersion/plugin-http.tsv"

  def table(environment: Map[String, String]): String =
    variables
      .flatMap(name => environment.get(name).filter(_.trim.nonEmpty).map(value => s"$name\t${value.trim}"))
      .mkString("", "\n", "\n")

  val settings: Seq[Setting[?]] = Seq(
    Test / resourceGenerators += Def.task {
      val out = (Test / resourceManaged).value / resource
      Def.uncached {
        IO.write(out, table(sys.env))
        Seq(out)
      }
    }.taskValue
  )
}
