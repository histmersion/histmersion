package com.histmersion.server

import scala.io.Source

object CatalogueOracle:
  def files: Vector[String] =
    Vector("data", "events", "evidence", "exchange", "gazetteer", "map", "passages", "places", "periods", "written")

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

  def allSteps: Vector[Step] = files.flatMap(steps)

  def s3WriteHeaders: Set[String] = Set(
    "places add",
    "places add, refused",
    "places name add",
    "places name add 2",
    "places name remove",
    "places name remove, imported",
    "places override kind and period",
    "places override point",
    "places merge",
    "places remove",
    "places rename"
  )

  private def reads(file: String, back: String): Vector[(Step, Verdict)] =
    steps(file).map { step =>
      val verdict =
        if step.header.startsWith("GET ") || step.header.startsWith("tool ") then Verdict.NotYet(back = back)
        else Verdict.Written(back = back)
      step -> verdict
    }

  def plan: Vector[(Step, Verdict)] =
    val periods = steps("periods").map(_ -> Verdict.Same)
    val places = steps("places").map(_ -> Verdict.Same)
    val events = reads(file = "events", back = "S8")
    val evidence = reads(file = "evidence", back = "S9+S10")
    val passages = reads(file = "passages", back = "S10")
    val map = steps("map").map { step =>
      val verdict =
        if step.header.startsWith("tiles:") then Verdict.NotYet(back = "S11")
        else if step.header.startsWith("GET ") || step.header.startsWith("tool ") then Verdict.NotYet(back = "M3+S2")
        else Verdict.Written(back = "S11")
      step -> verdict
    }
    val gazetteer = steps("gazetteer").map(_ -> Verdict.NotYet(back = "S3+S4+S7"))
    val written = steps("written").map { step =>
      val verdict =
        if step.header.startsWith("periods ") then Verdict.Written(back = "periods, done in #399")
        else if step.header.startsWith("source ") then Verdict.Written(back = "library M4")
        else if step.header.startsWith("figure") then Verdict.Written(back = "media M7")
        else if step.header.startsWith("event") || step.header.startsWith("attestation") then
          Verdict.Written(back = "S9+S10")
        else if s3WriteHeaders.contains(step.header) then Verdict.Same
        else Verdict.Written(back = "S4")
      step -> verdict
    }
    val data = steps("data").map { step =>
      val verdict =
        if step.header == "lint" then Verdict.NotYet(back = "S3/S9")
        else Verdict.Written(back = "M8")
      step -> verdict
    }
    val exchange = steps("exchange").map(_ -> Verdict.Written(back = "M8"))
    periods ++ places ++ events ++ evidence ++ passages ++ map ++ gazetteer ++ written ++ data ++ exchange
