//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AddRecheckFixtures:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val states = tree.collect {
      case application @ Term.Apply(Term.Name("SubjectState"), args) if !args.exists {
            case Term.Assign(Term.Name("autopilot"), _) => true; case _ => false
          } =>
        (application.pos.end - 1, ", autopilot = SubjectState.empty.autopilot, ingested = Vector.empty")
    }
    val exports = tree.collect {
      case exportTree @ Export(List(Importer(Term.Name("delegate"), names)))
          if Set("counts", "create", "detail")
            .subsetOf(names.map(_.syntax).toSet) && !names.exists(_.syntax == "pending") =>
        (exportTree.pos.end - 1, ", pending")
    }
    (states ++ exports)
      .sortBy(_._1)
      .reverse
      .foldLeft(source)((text, edit) => text.substring(0, edit._1) + edit._2 + text.substring(edit._1))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/recheck-fixtures-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("recheck fixtures: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"added recheck fixture support in $file")
      }
