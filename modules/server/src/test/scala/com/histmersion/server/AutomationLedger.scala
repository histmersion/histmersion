package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json

object AutomationLedger:
  final case class Answer(answer: String, source: String, resource: String, sha256: String, lines: Int)

  final case class Manifest(master: String, answers: Vector[Answer])

  final case class Section(
      answer: String,
      test: String,
      line: Int,
      sha256: String,
      owner: String,
      prerequisites: Vector[String],
      suite: String,
      state: String,
      requests: Vector[String],
      artifacts: Vector[String],
      capture: String
  )

  private def number(record: Json, name: String): Int =
    DataOracle
      .field(record, name)
      .asNumber
      .flatMap(_.toInt)
      .getOrElse(throw IllegalArgumentException(s"invalid M9 $name"))

  private def strings(record: Json, name: String): Vector[String] =
    DataOracle.array(record, name).map(_.asString.getOrElse(throw IllegalArgumentException(s"invalid M9 $name")))

  def manifest: Manifest =
    val document = DataOracle.json(DataOracle.resource("m9/answers.json"))
    Manifest(
      DataOracle.text(document, "master"),
      DataOracle.array(document, "answers").map { entry =>
        Answer(
          answer = DataOracle.text(entry, "answer"),
          source = DataOracle.text(entry, "source"),
          resource = DataOracle.text(entry, "resource"),
          sha256 = DataOracle.text(entry, "sha256"),
          number(entry, "lines")
        )
      }
    )

  def sections: Vector[Section] =
    val captures = DataOracle.array(DataOracle.json(DataOracle.resource("m9/evidence.json")), "captures")
    DataOracle
      .resource("m9/ledger.jsonl")
      .linesIterator
      .map { line =>
        val entry = DataOracle.json(line)
        val evidence = captures.find(record =>
          DataOracle.text(record, "answer") == DataOracle.text(entry, "answer") &&
            DataOracle.text(record, "test") == DataOracle.text(entry, "test")
        )
        Section(
          answer = DataOracle.text(entry, "answer"),
          test = DataOracle.text(entry, "test"),
          number(entry, "line"),
          sha256 = DataOracle.text(entry, "sha256"),
          owner = DataOracle.text(entry, "owner"),
          prerequisites = strings(entry, "prerequisites"),
          suite = DataOracle.text(entry, "suite"),
          state = DataOracle.text(entry, "state"),
          requests = evidence.fold(strings(entry, "requests"))(strings(_, "requests")),
          strings(entry, "artifacts") ++ evidence.toVector.flatMap(strings(_, "artifacts")),
          capture = evidence.fold(DataOracle.text(entry, "capture"))(DataOracle.text(_, "capture"))
        )
      }
      .toVector

  def blocks(text: String): Vector[(String, String)] =
    val lines = text.linesIterator.toVector
    val starts = lines.indices.filter(index => lines(index).startsWith("=== ")).toVector
    starts.zip(starts.drop(1).appended(lines.size)).map { (start, end) =>
      lines(start).drop(4) -> lines.slice(start, end).mkString("", "\n", "\n")
    }

  def replay(section: Section, executed: Set[String], actual: String): Either[String, String] =
    if section.state != "same" || section.capture != "passing" || section.requests.isEmpty then
      Left(s"${section.answer}: ${section.test} has no executed causal replay")
    else if !section.prerequisites.appended(section.owner).forall(executed.contains) then
      Left(s"${section.answer}: ${section.test} has unexecuted owners")
    else if DataOracle.digest(actual) != section.sha256 then
      Left(s"${section.answer}: ${section.test} differs from the frozen answer")
    else Right(actual)
