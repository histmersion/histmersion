//> using scala 3.7.4

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

object NameReportedArguments:
  final case class Site(file: String, line: Int, column: Int, parameter: String)

  private val ansi = "\u001b\\[[0-9;]*[A-Za-z]".r
  private val header = """^\[error\] -- (?:\[E\d+\] )?[A-Za-z ]*Error: (.+):(\d+):(\d+)\s*$""".r
  private val finding = """\[E-ARG\] pass ([A-Za-z_][A-Za-z0-9_]*) by name""".r.unanchored
  private val underline = """^\[error\] +\|( *)\^+\s*$""".r
  private val shownLine = """^\[error\] +(\d+) \|.*$""".r

  def sites(log: List[String]): List[Site] =
    val lines = log.map(line => ansi.replaceAllIn(line, ""))
    val headers = lines.zipWithIndex.collect { case (header(file, _, _), at) => (at, file) }
    val ends = headers.drop(1).map(_._1) :+ lines.size
    headers
      .zip(ends)
      .flatMap { case ((at, file), end) =>
        val block = lines.slice(at + 1, end)
        for
          parameter <- block.collectFirst { case finding(parameter) => parameter }
          line <- block.collectFirst { case shownLine(number) => number.toInt }
          start <- block.collectFirst { case underline(indent) => indent.length }
        yield Site(file, line, start, parameter)
      }
      .distinct

  private def offset(source: String, site: Site): Int =
    val lineStarts = 0 :: source.indices.filter(source.charAt(_) == '\n').map(_ + 1).toList
    lineStarts(site.line - 1) + site.column

  def placeholder(source: String, site: Site): Boolean =
    val at = offset(source, site)
    source.charAt(at) == '_' && (at + 1 == source.length || !source.charAt(at + 1).isLetterOrDigit)

  def rewrite(source: String, found: List[Site]): String =
    val edits = found
      .filterNot(placeholder(source, _))
      .map(site => (offset(source, site), site.parameter))
      .distinct
      .filterNot((at, parameter) => source.startsWith(parameter + " =", at))
      .sortBy(-_._1)
    val result = new java.lang.StringBuilder(source)
    edits.foreach((at, parameter) => result.insert(at, parameter + " = "))
    result.toString

  def main(arguments: Array[String]): Unit =
    if arguments.headOption.contains("--check-fixture") then
      val directory = Path.of(arguments(1))
      val input = Files.readString(directory.resolve("input.scala"), UTF_8)
      val expected = Files.readString(directory.resolve("expected.scala"), UTF_8)
      val found = sites(Files.readAllLines(directory.resolve("compile.log"), UTF_8).asScala.toList)
      val actual = rewrite(input, found)
      assert(actual == expected, actual)
      assert(found.count(placeholder(input, _)) == 1)
      println(s"ok: ${found.size} reported arguments, duplicates, named ones and placeholders skipped")
    else
      val found = arguments.toList.flatMap(log => sites(Files.readAllLines(Path.of(log), UTF_8).asScala.toList))
      found.groupBy(_.file).toList.sortBy(_._1).foreach { (file, inFile) =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        inFile
          .filter(placeholder(before, _))
          .foreach(site => println(s"placeholder, name it by hand: $file:${site.line}:${site.column}"))
        val after = rewrite(before, inFile)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
