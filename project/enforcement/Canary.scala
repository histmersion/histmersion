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

  val unparseableSource: String =
    "package com.histmersion.domain.library\n\nfinal class Unparseable:\n  def run(f: Int ->{this} Int): Int = f(1)\n"

  def extraSourceDirectories(part: Part): Seq[File] =
    if is(Formatting.ruleId) && part.id == target then {
      val directory = java.nio.file.Files.createTempDirectory("histmersion-canary-format")
      java.nio.file.Files.writeString(directory.resolve("Unparseable.scala"), unparseableSource)
      Seq(directory.toFile)
    } else Seq.empty

  def commentedRepository(): Option[File] =
    Option.when(is(AssetComments.ruleId)) {
      val directory = java.nio.file.Files.createTempDirectory("histmersion-canary-comments").toFile
      IO.write(directory / "canary.sh", "#!/usr/bin/env bash\n# a remark the scan must refuse\necho canary\n")
      scala.sys.process.Process(Seq("git", "init", "-q"), directory).!
      scala.sys.process.Process(Seq("git", "add", "canary.sh"), directory).!
      directory
    }

  def extraMigrations(): Seq[(String, java.nio.file.Path)] =
    if is("E-MIG") then {
      val directory = java.nio.file.Files.createTempDirectory("histmersion-canary")
      val file = directory.resolve("V109__schema.sql")
      java.nio.file.Files.writeString(file, "SELECT 1;\n")
      Seq(Migrations.pinnedHome -> file)
    } else Seq.empty
}
