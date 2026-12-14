//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.lang.StringBuilder as TextBuilder
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

object RenameExchangeLink:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val positions = tree.collect { case name: Name if name.value == "Links" => name.pos }.distinct
    val result = new TextBuilder(source)
    positions
      .sortBy(_.start)
      .reverse
      .foreach(position =>
        val _ = result.replace(position.start, position.end, "Link")
      )
    result.toString

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val fixture = Path.of("tools/refactor/exchange-link-fixture")
      val before = Files.readString(fixture.resolve("before.scala.txt"), UTF_8)
      val after = Files.readString(fixture.resolve("after.scala.txt"), UTF_8)
      require(rewritten(before) == after)
      require(rewritten(after) == after)
      println("exchange link rename: syntax fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if after != before then
          val _ = Files.writeString(path, after, UTF_8)
        if path.getFileName.toString == "Links.scala" then
          val _ = Files.move(path, path.resolveSibling("Link.scala"))
      }
