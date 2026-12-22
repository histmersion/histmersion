package com.histmersion
package server

import scala.io.Source

object CatalogueOracle:
  final case class Step(file: String, header: String, body: String)

  enum Verdict derives CanEqual:
    case Same
    case NotYet(back: String)
    case Intended(reason: String)
    case Written(back: String)

  def resource(name: String): String =
    val source = Source.fromResource(s"oracle/catalogue/$name")
    try source.mkString
    finally source.close()

  def gvpFixture: String =
    val source = Source.fromResource("events/gvp.json")
    try source.mkString
    finally source.close()

  def steps(file: String): Vector[Step] =
    val lines = resource(s"$file.txt").linesIterator.toVector
    val starts = lines.indices.filter(lines(_).startsWith("== "))
    val preamble =
      if starts.isEmpty || starts.head > 0 then
        Vector(
          Step(
            file = file,
            header = lines(0).stripPrefix("# ").trim,
            body = lines.slice(0, starts.headOption.getOrElse(lines.size)).mkString("\n")
          )
        )
      else Vector.empty
    preamble ++ starts.map { start =>
      val end = starts.find(_ > start).getOrElse(lines.size)
      Step(
        file = file,
        header = lines(start).stripPrefix("== ").trim,
        body = lines.slice(start + 1, end).mkString("\n")
      )
    }
