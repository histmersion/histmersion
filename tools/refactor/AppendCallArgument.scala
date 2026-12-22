//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object AppendCallArgument:
  def rewritten(source: String, callee: String, arity: Int, argument: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val _ = argument.parse[Term].get
    val tree = source.parse[Source].get
    val positions = tree.collect {
      case application: Term.Apply if application.fun.syntax == callee && application.argClause.values.size == arity =>
        require(arity > 0, "an existing last argument is required")
        application.argClause.values.last.pos.end
    }
    positions.sorted.reverse.foldLeft(source)((text, at) => text.take(at) + ", " + argument + text.drop(at))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/append-call-argument-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      given Dialect = dialects.Scala3
      val actual = rewritten(before, "RunStorage.postgres", 3, "documents = RunServiceContract.documents")
      require(actual.parse[Source].get.structure == expected.parse[Source].get.structure)
      require(rewritten(expected, "RunStorage.postgres", 3, "documents = RunServiceContract.documents") == expected)
      println("Append call argument: exact callee, arity, nesting and idempotence passed")
    else
      require(arguments.length >= 4, "callee, arity, argument and paths are required")
      arguments.drop(3).foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before, arguments(0), arguments(1).toInt, arguments(2))
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"appended argument in $file")
      }
