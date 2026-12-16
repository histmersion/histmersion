//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.17.4

import scala.meta.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

object ReplaceReportedCopies:
  private val ansi = "\u001b\\[[0-9;]*[A-Za-z]".r
  private val header = """^\[error\] -- (?:\[E\d+\] )?[A-Za-z ]*Error: (.+):(\d+):(\d+)\s*$""".r

  def sites(log: List[String]): Map[String, Set[Int]] =
    val lines = log.map(line => ansi.replaceAllIn(line, ""))
    val headers = lines.zipWithIndex.collect { case (header(file, line, _), at) => (at, file, line.toInt) }
    headers
      .zip(headers.drop(1).map(_._1) :+ lines.size)
      .collect {
        case ((at, file, line), end) if lines.slice(at + 1, end).exists(_.contains("[E-COPY]")) =>
          file -> line
      }
      .groupMap(_._1)(_._2)
      .view
      .mapValues(_.toSet)
      .toMap

  def rewrite(source: String, reported: Set[Int]): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    def receiver(application: Term.Apply): Option[Term] = application.fun match
      case Term.Name("copy")                     => Some(Term.This(Name.Anonymous()))
      case Term.Select(value, Term.Name("copy")) => Some(value)
      case _                                     => None
    def copies(tree: Tree): List[Term.Apply] = tree.collect {
      case application: Term.Apply if receiver(application).nonEmpty => application
    }
    def encloses(outer: Tree, inner: Tree): Boolean =
      outer.pos.start <= inner.pos.start && outer.pos.end >= inner.pos.end &&
        (outer.pos.start != inner.pos.start || outer.pos.end != inner.pos.end)
    def render(tree: Tree): String =
      val nested = copies(tree)
      val roots = nested.filterNot(inner => nested.exists(outer => encloses(outer, inner)))
      val output = new java.lang.StringBuilder(source.substring(tree.pos.start, tree.pos.end))
      roots.sortBy(-_.pos.start).foreach { application =>
        val value = receiver(application).get
        val base = value match
          case _: Term.This                  => value.syntax
          case _: Term.Name | _: Term.Select => render(value)
          case _                             => "(" + render(value) + ")"
        val replacement = application.argClause.values.foldLeft(base) {
          case (previous, Term.Assign(Term.Name(field), argument)) =>
            previous + ".modify(_." + field + ").setTo(" + render(argument) + ")"
          case (_, argument) => throw new IllegalArgumentException("name the copied field first: " + argument.syntax)
        }
        output.replace(application.pos.start - tree.pos.start, application.pos.end - tree.pos.start, replacement)
      }
      output.toString
    val selected = copies(tree).filter(application =>
      (application.fun.pos.startLine to application.fun.pos.endLine).exists(line => reported(line + 1))
    )
    val roots = selected.filterNot(inner => selected.exists(outer => encloses(outer, inner)))
    val output = new java.lang.StringBuilder(source)
    roots
      .sortBy(-_.pos.start)
      .foreach(application => output.replace(application.pos.start, application.pos.end, render(application)))
    output.toString

  def main(arguments: Array[String]): Unit =
    if arguments.headOption.contains("--check-fixture") then
      val directory = Path.of(arguments(1))
      val input = Files.readString(directory.resolve("input.scala"), UTF_8)
      val expected = Files.readString(directory.resolve("expected.scala"), UTF_8)
      val found = sites(Files.readAllLines(directory.resolve("compile.log"), UTF_8).asScala.toList)
      assert(found == Map("input.scala" -> Set(5, 6)))
      val actual = rewrite(input, found("input.scala"))
      assert(actual == expected, actual)
      assert(rewrite(actual, found("input.scala")) == actual)
      println("ok: reported copies, nested updates, unrelated calls and idempotence")
    else
      val found = arguments.toList.flatMap(log => sites(Files.readAllLines(Path.of(log), UTF_8).asScala.toList).toList)
      found.groupMapReduce(_._1)(_._2)(_ ++ _).toList.sortBy(_._1).foreach { (file, lines) =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewrite(before, lines)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
