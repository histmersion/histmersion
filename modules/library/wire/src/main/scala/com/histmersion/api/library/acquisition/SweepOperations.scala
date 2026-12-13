package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.text.Show.shown

sealed trait SweepOperations[I, O]
object SweepOperations extends Catalogue[SweepOperations], Rendered[SweepOperations]:
  case object Run extends SweepOperations[Swept.Asked, Swept] with Requires[Permission.LibraryWrite]
  override def words[I, O](declared: SweepOperations[I, O]): Vector[Command.Word] = declared match
    case Run => Vector(Command.Word("candidates"), Command.Word("sweep"))
  def markdown[I, O](declared: SweepOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Run =>
      val dry = if answer.dryRun == Rechecked.DryRun(literal = true) then " (dry run: nothing stored)" else ""
      val skipped = if answer.skipped.isEmpty then ""
      else
        " Left out: " + answer.skipped.toVector
          .sortBy(_._1)
          .map((reason, count) => s"${count.shown} ${reason.shown}")
          .mkString(", ") + "."
      val notes = answer.notes.map(note => s"- **${note.shown}**")
      val watches = answer.watches.map { watch =>
        val result = watch.lastError.fold(s"${watch.lastFound.shown} found")(errors =>
          "not read — " + errors.toVector.map(_.text.shown).mkString("; ")
        )
        s"- ${watch.index.shown} ${watch.kind.shown} `${watch.subject.shown}`: $result" +
          watch.watermark.fold("")(day => s" (reads from ${day.toString} next)")
      }
      Markdown.lines(
        Vector(
          s"# Candidate sweep of goal `${answer.goal.shown}`$dry",
          "",
          s"${answer.found.shown} work(s) found by ${answer.watches.size} watch(es): ${answer.added.shown} new candidate(s), ${answer.again.shown} found again.$skipped " +
            s"${answer.unseen.shown} unseen candidate(s) wait for a decision (`histmersion candidates --goal ${answer.goal.shown}`).",
          ""
        ) ++ notes ++ (if notes.isEmpty then Vector.empty else Vector("")) ++ watches
      )
  def operations: Vector[Catalogue.Declared[SweepOperations, ?, ?]] = Vector(declare(Run))
  def operation[I, O](declared: SweepOperations[I, O]): Operation[I, O] = declared match
    case Run =>
      Operation(
        id = Operation.Id("candidates_sweep"),
        summary = Operation.Summary("sweep a goal's saved queries, citations and authors for new source candidates"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Swept.Asked]).at("api", "acquire", "candidates", "sweep"),
          Output.body(Operation.json[Swept])
        )
      )
