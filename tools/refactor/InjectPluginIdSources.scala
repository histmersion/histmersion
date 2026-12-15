//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object InjectPluginIdSources:
  final private case class Edit(at: Int, text: String)

  def rewrite(source: String, hostClock: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val calls = tree.collect {
      case call @ Term.Apply(Term.Name("PluginBoot"), arguments) if arguments.size == 4 =>
        call -> arguments(3).syntax
      case call @ Term.Apply(Term.Name("PluginHost"), arguments) if arguments.size == 4 =>
        call -> hostClock
    }
    val imports = calls
      .flatMap { (call, _) =>
        Iterator.iterate(call.parent)(_.flatMap(_.parent)).takeWhile(_.nonEmpty).flatten.collectFirst { case pkg: Pkg =>
          pkg
        }
      }
      .distinct
      .flatMap { pkg =>
        val existing = pkg.stats.collect { case imported: Import => imported }.exists(_.syntax.contains("IdSource"))
        Option.unless(existing) {
          val at = pkg.stats.head.pos.start
          val line = source.lastIndexOf('\n', at - 1) + 1
          val indent = source.substring(line, at)
          Edit(at, s"import domain.kernel.entity.IdSource\n\n$indent")
        }
      }
    val arguments = calls.map { (call, clock) =>
      Edit(call.pos.end - 1, s", IdSource.counting($clock.instant())")
    }
    val result = new java.lang.StringBuilder(source)
    (imports ++ arguments).sortBy(-_.at).foreach(edit => result.insert(edit.at, edit.text))
    result.toString

  def main(arguments: Array[String]): Unit =
    if arguments.headOption.contains("--check-fixture") then
      val root = Path.of(arguments(1))
      val actual = rewrite(Files.readString(root.resolve("input.scala"), UTF_8), "clock")
      assert(actual == Files.readString(root.resolve("expected.scala"), UTF_8), actual)
      assert(rewrite(actual, "clock") == actual)
      println("ok: plugin constructors receive one deterministic ID source, with an idempotent import")
    else
      val clock = arguments.head
      arguments.drop(1).foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewrite(before, clock)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
