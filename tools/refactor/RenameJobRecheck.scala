//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object RenameJobRecheck:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val owned = tree.collect {
      case owner: Defn.Object if owner.name.value == "JobDetail" =>
        owner.collect { case name: Name if name.value == "Recheck" => name.pos }
    }.flatten
    val selected = tree.collect {
      case Term.Select(Term.Name("JobDetail"), name) if name.value == "Recheck" => name.pos
      case Type.Select(Term.Name("JobDetail"), name) if name.value == "Recheck" => name.pos
    }
    (owned ++ selected).distinct
      .sortBy(_.start)
      .reverse
      .foldLeft(source)((text, position) =>
        text.substring(0, position.start) + "RecheckJob" + text.substring(position.end)
      )

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/job-recheck-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("job recheck rename: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"renamed recheck job in $file")
      }
