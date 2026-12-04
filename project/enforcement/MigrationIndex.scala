package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object MigrationIndex {
  val location: String = "db/migration"

  def names(directory: File): Seq[String] =
    Option(directory.listFiles()).toSeq.flatten.map(_.getName).filter(_.endsWith(".sql")).sorted

  val settings: Seq[Setting[?]] = Seq(
    Compile / resourceGenerators += Def.task {
      val out = (Compile / resourceManaged).value / location / "index.txt"
      IO.write(out, names((Compile / resourceDirectory).value / location).mkString("", "\n", "\n"))
      Seq(out)
    }.taskValue
  )
}
