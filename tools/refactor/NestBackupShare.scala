//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object NestBackupShare:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val imported = tree.collect {
      case Importer(
            Term.Select(Term.Select(Term.Name("util"), Term.Name("data")), Term.Name("backup")),
            List(Importee.Name(name))
          ) if name.value == "BackupShare" =>
        name.pos
    }.toSet
    tree
      .collect { case name: Name if name.value == "BackupShare" => name.pos }
      .distinct
      .sortBy(_.start)
      .reverse
      .foldLeft(source) { (text, position) =>
        val replacement = if imported(position) then "Backup" else "Backup.Share"
        text.substring(0, position.start) + replacement + text.substring(position.end)
      }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/backup-share-fixture")
      val input = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(input) == expected)
      require(rewritten(expected) == expected)
      println("backup share nesting: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"nested backup share references in $file")
      }
