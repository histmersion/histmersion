package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object TestDatabase {
  val urlVariable: String = "HISTMERSION_TEST_DB_URL"
  val loginVariable: String = "HISTMERSION_TEST_DB_USER"
  val resource: String = "histmersion/test-database.tsv"

  def table(environment: Map[String, String]): String =
    environment.get(urlVariable).filter(_.nonEmpty) match {
      case Some(url) => s"url\t$url\nlogin\t${environment.getOrElse(loginVariable, "histmersion")}\n"
      case None      => ""
    }

  def sharedWith(owner: String): Seq[Setting[?]] = Seq(
    Test / internalDependencyClasspath ++= (LocalProject(owner) / Test / exportedProducts).value,
    Test / internalDependencyAsJars ++= (LocalProject(owner) / Test / exportedProductJars).value
  )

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
