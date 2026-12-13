//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object RenameType:
  def rewritten(source: String, from: String, to: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val positions = tree.collect { case name: Name if name.value == from => name.pos }.distinct
    positions
      .sortBy(_.start)
      .reverse
      .foldLeft(source)((text, position) => text.substring(0, position.start) + to + text.substring(position.end))

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/rename-type-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(source = before, from = "Picture", to = "MediaItem") == expected)
      require(rewritten(source = expected, from = "Picture", to = "MediaItem") == expected)
      println("type rename: fixture and idempotence passed")
    else
      require(arguments.length >= 3, "expected old name, new name and source paths")
      val from = arguments(0)
      val to = arguments(1)
      arguments.drop(2).foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(source = before, from = from, to = to)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          if path.getFileName.toString == s"$from.scala" then
            val _ = Files.move(path, path.resolveSibling(s"$to.scala"))
          println(s"renamed $from in $file")
      }
