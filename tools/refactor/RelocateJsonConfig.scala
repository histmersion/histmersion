//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object RelocateJsonConfig:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val edits = tree.collect { case importer: Importer => importer }.flatMap { importer =>
      val old = importer.syntax.stripPrefix("com.histmersion.")
      val replacement =
        if old.startsWith("api.kernel.WireConfig") then
          Some(old.replace("api.kernel.WireConfig", "kernel.boundary.json.WireConfig"))
        else if old == "api.kernel.{Markdown, WireConfig}" then
          Some("api.kernel.Markdown\nimport kernel.boundary.json.WireConfig")
        else None
      replacement.map(text => (importer.pos.start, importer.pos.end, text))
    }
    edits.sortBy(_._1).reverse.foldLeft(source) { case (text, (start, end, replacement)) =>
      text.substring(0, start) + replacement + text.substring(end)
    }

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/relocate-json-config-fixture")
      val before = Files.readString(root.resolve("before.scala.txt"), UTF_8)
      val after = Files.readString(root.resolve("after.scala.txt"), UTF_8)
      require(rewritten(before) == after)
      require(rewritten(after) == after)
      println("JSON config relocation: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"relocated JSON config imports in $file")
      }
