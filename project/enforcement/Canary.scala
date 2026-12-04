package histmersion.enforcement

import sbt.*

object Canary {
  val active: Option[String] = sys.props.get("histmersion.canary").filter(BuildRules.ids.contains)
  val target: String = "library-model"

  def is(id: String): Boolean = active.contains(id)

  def extraEdges(part: Part): Seq[String] =
    if is("E-GRAPH") && part.id == target then Seq("personal-model") else Seq.empty

  def extraLibraries(part: Part): Seq[ModuleID] =
    if part.id != target then Seq.empty
    else if is("E-LIB") then Seq("com.augustnagro" %% "magnum" % Versions.magnum)
    else if is("E-ALTERNATIVE") then Seq("com.softwaremill.quicklens" %% "quicklens" % "1.9.12")
    else Seq.empty

  def extraMigrations(): Seq[(String, java.nio.file.Path)] =
    if is("E-MIG") then {
      val directory = java.nio.file.Files.createTempDirectory("histmersion-canary")
      val file = directory.resolve("V109__schema.sql")
      java.nio.file.Files.writeString(file, "SELECT 1;\n")
      Seq(Migrations.pinnedHome -> file)
    } else Seq.empty
}
