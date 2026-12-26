package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("RepairAcquireResult")
final case class BacklogRepaired(
    dryRun: Rechecked.DryRun,
    moved: Candidate.Count,
    removed: Candidate.Count,
    kept: Candidate.Count,
    untouched: Candidate.Count,
    rows: Vector[BacklogRepaired.Row],
    backlog: Candidate.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object BacklogRepaired:
  type Entry = Entry.T
  object Entry extends Newtype[Long, Pure]

  @encodedName("RepairAcquireRequest")
  final case class Asked(dryRun: Option[Rechecked.DryRun], by: Option[Worklist.Label])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RepairAcquireRow")
  final case class Row(
      item: Worklist.Id,
      doi: Candidate.Doi,
      goal: Option[Worklist.Goal],
      watcher: Worklist.Label,
      action: Worklist.Label,
      detail: Worklist.Label,
      backlogItem: Option[Entry]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  def markdown(answer: BacklogRepaired): Markdown =
    val dry = answer.dryRun == Rechecked.DryRun(literal = true)
    val verb = if dry then "would " else ""
    val rows = answer.rows.map { row =>
      val what = row.action.shown match
        case "move" =>
          s"${verb}move to ${row.watcher.shown}" + row.backlogItem.fold("")(id => s" (backlog item #${id.shown})")
        case "remove" => s"${verb}remove"
        case _        => "keep"
      s"- #${row.item.shown} https://doi.org/${row.doi.shown} · goal ${row.goal.fold("none")(_.shown)} · $what" +
        (if row.detail.shown.isEmpty then "" else s": ${row.detail.shown}")
    }
    Markdown.lines(
      Vector(
        s"# Repair of the acquisition list${if dry then " (dry run: nothing changed)" else ""}",
        "",
        s"- ${verb}move ${answer.moved.shown} legal open-access work(s) into the watchers' ingest backlogs",
        s"- ${verb}remove ${answer.removed.shown} item(s) already in the corpus",
        s"- keep ${answer.kept.shown} sweep item(s) on the list (no legal open-access copy known, a watcher that does not ingest, or a backlog entry settled before)",
        s"- ${answer.untouched.shown} open acquisition item(s) not created by a watcher's sweep: untouched",
        s"- ${answer.backlog.shown} waiting in the watchers' ingest backlogs",
        ""
      ) ++ (if rows.isEmpty then Vector("_No acquisition item created by a watcher's sweep is open._")
            else Vector("## Items", "") ++ rows)
    )
