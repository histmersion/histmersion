package com.histmersion
package domain.library.oracle

import scala.io.Source

object LibraryOracle:
  enum Snapshot:
    case Crafted, Resolved

  enum Planned:
    case Replayed(snapshot: Snapshot)
    case Written
    case AfterWrites

  final case class Step(file: String, name: String)

  def files: Vector[String] = Vector("sources", "citations", "search")

  def resource(name: String): String =
    val source = Source.fromResource(s"oracle/library/$name")
    try source.mkString
    finally source.close()

  def steps(file: String): Vector[Step] =
    resource(s"$file.txt").linesIterator.collect {
      case line if line.startsWith("== ") => Step(file = file, name = line.drop(3))
    }.toVector

  private def writePrefixes: Vector[String] =
    Vector(
      "PATCH ",
      "POST ",
      "PUT ",
      "edges resolve",
      "import a note",
      "reindex",
      "tool patch_source",
      "tool put_source"
    )

  private def writes(step: Step): Boolean =
    writePrefixes.exists(step.name.startsWith) && !step.name.startsWith("POST /api/query")

  def planned(file: String): Vector[(Step, Planned)] =
    val all = steps(file)
    val firstWrite = all.indexWhere(writes)
    file match
      case "citations" =>
        all.zipWithIndex.map { (step, index) =>
          if index == firstWrite then (step, Planned.Written)
          else if firstWrite < 0 || index < firstWrite then (step, Planned.Replayed(Snapshot.Crafted))
          else (step, Planned.Replayed(Snapshot.Resolved))
        }
      case _ =>
        all.zipWithIndex.map { (step, index) =>
          if firstWrite >= 0 && index >= firstWrite then
            (step, if writes(step) then Planned.Written else Planned.AfterWrites)
          else (step, Planned.Replayed(Snapshot.Resolved))
        }

  def notYet: Set[String] = files.toSet
