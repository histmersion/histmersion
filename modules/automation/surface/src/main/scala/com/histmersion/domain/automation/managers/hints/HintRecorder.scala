package com.histmersion
package domain.automation.managers.hints

import domain.automation.agents.{Checkpoint, RunOptions, RunService, RunSteps}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.AgentRun
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class HintRecorder(managers: ManagerService, book: HintBook, options: RunOptions.Reader, codec: HintBook.Codec)
    extends HintReading.Owner:
  def load(record: RunService.Record): Either[Problems, HintReading.Loaded] =
    for
      manager <- managers.found(Manager.Id.lift.carried(record.row.target))
      read <- options.read(record.row.params)
      id <- read.hint
        .map(Manager.Hint.Id.lift.rewrapped(_))
        .toRight(NonEmptyVector.one(HintRecorder.Refused.NoHint))
      hint <- managers.hint(id)
      _ <-
        if hint.manager == manager.id then Right(())
        else Left(NonEmptyVector.one(HintEffect.Refused.Elsewhere(hint.id, manager.id)))
      items <- managers.items(manager.id, Set.empty)
      shown = items.sorted(using Manager.Item.listed).take(HintRecorder.shown)
    yield HintReading.Loaded(
      manager = manager.id,
      kind = manager.kind,
      goal = manager.goal,
      hint = hint.id,
      text = hint.text,
      item = hint.item.flatMap(id => items.find(_.id == id)).map(_.target),
      items = shown.map(item =>
        HintRecorder.Text.line(
          s"${item.target.shown} (${item.kind.shown}, ${item.status.wire.shown}, priority ${item.priority.shown})"
        )
      ),
      known = (shown.map(_.target) ++ manager.goal.map(Manager.Item.Target.lift.carried(_)).toVector).distinct,
      settings = HintRecorder.Text.line(
        Manager.Config.specs(manager.config).map(_.shown).mkString(", ") match
          case ""    => "the defaults"
          case found => found
      )
    )

  def record(
      record: RunService.Record,
      loaded: HintReading.Loaded,
      proposed: HintProposals.Proposed,
      writes: RunSteps.Writes
  )(using Creator): Either[Problems, RunJobs.Progress] =
    proposed.effect match
      case None =>
        Right(
          HintRecorder.Text.progress(
            if proposed.dropped.isEmpty then "the hint asks for no structured action"
            else s"nothing proposed: ${proposed.dropped.map(_.shown).mkString("; ").take(600)}"
          )
        )
      case Some(effect) =>
        val proposal = HintBook.Proposal(
          manager = loaded.manager,
          hint = loaded.hint,
          text = loaded.text,
          effect = effect,
          by = HintRecorder.Text.author(s"model (hint-effect run ${record.row.id.shown.take(8)})"),
          why = proposed.why
        )
        writes.write(Checkpoint.Output.lift.carried(codec.payload(proposal)))(
          book
            .proposed(proposal, Some(AgentRun.Id.lift.carried(HintRecorder.Text.line(record.row.id.shown))))
            .map(approval =>
              HintRecorder.Text.progress(
                s"approval ${approval.id.shown} waits for a person: ${effect.action.shown}"
              )
            )
        )(HintRecorder.Text.progress(s"no approval opened (a dry run): ${effect.action.shown}"))

object HintRecorder:
  private def shown: Int = 60

  enum Refused extends Problem derives CanEqual:
    case NoHint

    def outcome: Outcome = Outcome.Usage

  private object Text extends Newtype[String, Pure]:
    private[HintRecorder] def line(text: String): HintReading.Line = HintReading.Line.lift.carried(carry(text))
    private[HintRecorder] def progress(text: String): RunJobs.Progress = RunJobs.Progress.lift.carried(carry(text))
    private[HintRecorder] def author(text: String): Manager.Hint.Author = Manager.Hint.Author.lift.carried(carry(text))
