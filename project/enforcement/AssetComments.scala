package histmersion.enforcement

import scala.sys.process.{Process, ProcessLogger}

import sbt.*
import sbt.Keys.*

object AssetComments {
  val ruleId: String = "E-ASSETCOMMENT"
  val script: String = "scripts/comments/comments.py"

  val check = taskKey[Unit]("E-ASSETCOMMENT: no comment in a tracked SQL, CSS, JS, HTML, shell or Python file")

  def pinnedMigration(repository: File, tracked: String): Boolean = {
    val file = (repository / tracked).toPath
    Migrations.pins
      .get(file.getFileName.toString)
      .exists(pin => java.nio.file.Files.isRegularFile(file) && Migrations.sha256(file) == pin)
  }

  def scanned(repository: File): Seq[String] =
    Process(Seq("git", "ls-files"), repository).!!.linesIterator.filterNot(pinnedMigration(repository, _)).toSeq

  def scan(root: File, repository: File): Seq[String] = {
    val lines = Vector.newBuilder[String]
    val code = Process(Seq("python3", (root / script).getAbsolutePath, "check") ++ scanned(repository), repository)
      .!(ProcessLogger(line => lines += line, line => lines += line))
    if code == 0 then Seq.empty
    else
      lines
        .result() :+ s"[$ruleId] a comment in a non-Scala file of $repository: say it in code, an ADR or an issue (rewrite/enforcement.md §5.7)"
  }

  val settings: Seq[Setting[?]] = Seq(
    check := Def.uncached {
      val root = (ThisBuild / baseDirectory).value
      val found = (root +: Canary.commentedRepository().toSeq).flatMap(repository => scan(root, repository))
      if found.nonEmpty then throw new MessageOnlyException(found.mkString("\n"))
      streams.value.log.info(s"[$ruleId] no comment in the tracked non-Scala files")
    },
    Test / compile := (Test / compile).dependsOn(check).value
  )
}
