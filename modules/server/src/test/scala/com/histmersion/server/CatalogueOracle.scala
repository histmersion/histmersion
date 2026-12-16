package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json

import scala.io.Source

object CatalogueOracle:
  def currentJobShape(recorded: Json): Json =
    recorded.asObject match
      case Some(job) if job("kind").flatMap(_.asString).nonEmpty =>
        job("detail").flatMap(_.asObject) match
          case Some(detail) =>
            val additions = Vector("basemap", "mergeApply").filter(detail(_).isEmpty).map(_ -> Json.Null)
            Json.obj(job.fields.map { (key, value) =>
              key -> (if key == "detail" then Json.obj((detail.fields ++ additions)*) else value)
            }*)
          case None => recorded
      case Some(fields) => Json.obj(fields.fields.map((key, value) => key -> currentJobShape(value))*)
      case None         => recorded.asArray.fold(recorded)(values => Json.fromValues(values.map(currentJobShape)))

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

  def s4WrittenHeaders: Set[String] = Set(
    "places import regions",
    "places import sites",
    "places build-hierarchy",
    "places build-hierarchy job",
    "places rebuild"
  )

  def isGazetteerSame(header: String): Boolean = gazetteerVerdict(header) == Verdict.Same

  def gazetteerVerdict(header: String): Verdict = header match
    case "lint"                                => Verdict.NotYet(back = "M8")
    case "load tgn, its file missing, the job" =>
      Verdict.Intended(
        "the wire Problem carries no data yet (kubuszok/kindlings#415): the entry is {group: gazetteer, case: ExtractMissing, text}, where master's oracle has {group: Unclassified, case: Unclassified, data: {text}, text}"
      )
    case "load, unknown source" =>
      Verdict.Intended(
        "next's Error is {outcome: Usage, problems: [{group: gazetteer, case: UnknownSource, text}]}; master's is {code: invalid, problems: [{case, data, group, text}]} (OpenApiContractSuite.problemData)"
      )
    case h if h.startsWith("tool place_names") && h.contains("name") =>
      Verdict.Intended(
        "adding and removing a name by hand are the REST/CLI writes place_name_add/place_name_remove (S3), not MCP tools; the tool place_names lists them read-only"
      )
    case _ => Verdict.Same

  def plan: Vector[(Step, Verdict)] =
    val periods = steps("periods").map(_ -> Verdict.Same)
    val places = steps("places").map(_ -> Verdict.Same)
    val events = steps("events").map { step =>
      val verdict =
        if step.header.startsWith("GET ") || step.header.startsWith("tool ") then
          if step.header.contains("status=open") || step.header.contains("\"status\":\"open\"") then
            Verdict.Intended(
              "the refusal's wire shape differs: master's 400 carries {code, problems: [{case, data, group, text}]} and the tool " +
                "renders the message in italics; next's Error is {outcome, problems: [{group, case, text}]} and the tool renders it plain"
            )
          else Verdict.Same
        else Verdict.Written(back = "S9+S10")
      step -> verdict
    }
    val evidence = steps("evidence").map(_ -> Verdict.Same)
    val passages = steps("passages").map(_ -> Verdict.Same)
    val map = steps("map").map { step =>
      val verdict =
        if step.header.startsWith("tiles:") then
          Verdict.Intended(
            "all layers replay; media retains captured bytes and ETags, with the existing catalogue feature-order and Usage/maptiles refusal differences"
          )
        else if step.header.startsWith("GET ") || step.header.startsWith("tool ") then Verdict.Same
        else Verdict.Written(back = "S11")
      step -> verdict
    }
    val gazetteer = steps("gazetteer").map(step => step -> gazetteerVerdict(step.header))
    val written = steps("written").map { step =>
      val verdict =
        if step.header.startsWith("periods ") then Verdict.Written(back = "periods, done in #399")
        else if step.header.startsWith("source ") then Verdict.Written(back = "library M4")
        else if step.header.startsWith("figure") then Verdict.Written(back = "media M7")
        else if step.header == "events import gvp" || step.header == "event patch imported" then Verdict.Same
        else if step.header.startsWith("event") then Verdict.Same
        else if step.header.startsWith("attestation") then Verdict.Same
        else if s3WriteHeaders.contains(step.header) || s4WrittenHeaders.contains(step.header) then Verdict.Same
        else Verdict.Written(back = "S4")
      step -> verdict
    }
    val data = steps("data").map { step =>
      val verdict =
        if step.header == "lint" then Verdict.NotYet(back = "M8 full lint; catalogue rows replay in CatalogueLintSuite")
        else Verdict.Written(back = "M8")
      step -> verdict
    }
    val exchange = steps("exchange").map(_ -> Verdict.Written(back = "M8"))
    periods ++ places ++ events ++ evidence ++ passages ++ map ++ gazetteer ++ written ++ data ++ exchange
