//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AddAboutInspections:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val insertions = tree.collect {
      case application @ Term.Apply(Term.Name("About"), arguments) if !arguments.exists {
            case Term.Assign(Term.Name("acquireRecheck"), _) => true
            case _                                           => false
          } =>
        application.pos.end - 1
    }
    insertions.sorted.reverse.foldLeft(source)((text, at) =>
      text.substring(0, at) + ", acquireRecheck = None, upstreams = Vector.empty" + text.substring(at)
    )

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/about-inspections-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("About inspections: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"added About inspection arguments in $file")
      }
