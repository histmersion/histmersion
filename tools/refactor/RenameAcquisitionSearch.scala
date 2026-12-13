//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*

object RenameAcquisitionSearch:
  def rewritten(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val positions = tree.collect { case name: Name if name.value == "CandidateSearching" => name.pos }.distinct
    positions
      .sortBy(_.start)
      .reverse
      .foldLeft(source)((text, position) =>
        text.substring(0, position.start) + "Searching" + text.substring(position.end)
      )

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/acquisition-search-fixture")
      val before = Files.readString(root.resolve("input.scala"), UTF_8)
      val expected = Files.readString(root.resolve("expected.scala"), UTF_8)
      require(rewritten(before) == expected)
      require(rewritten(expected) == expected)
      println("acquisition search rename: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(s"renamed search port in $file")
      }
