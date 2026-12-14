//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AddProjectionConfirmation:
  def rewritten(source: String, field: String = "confirmation"): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val insertions = tree.collect {
      case application @ Term.Apply(Term.Name("Projection"), arguments) if !arguments.exists {
            case Term.Assign(Term.Name(name), _) if name == field => true
            case _                                                => false
          } =>
        (application.pos.end - 1, (if arguments.isEmpty then "" else ", ") + field + " = None")
    }
    insertions.sortBy(_._1).reverse.foldLeft(source) { case (text, (at, added)) =>
      text.substring(0, at) + added + text.substring(at)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/projection-confirmation-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      require(rewritten("val p = Projection()", "job") == "val p = Projection(job = None)")
      require(rewritten("val p = Projection(job = Some(plan))", "job") == "val p = Projection(job = Some(plan))")
      println("Projection confirmation: fixture and idempotence passed")
    else
      val (field, paths) = arguments.toVector match
        case Vector("--field", name, rest*) => (name, rest.toVector)
        case rest                           => ("confirmation", rest)
      paths.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before, field)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"made projection $field explicit in $file")
      }
