package com.histmersion
package domain.automation.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.managers.Manager
import domain.automation.managers.hints.{HintProposals, HintReading}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[automation] object HintCheckpoints:
  def codecs: HintReading.Codecs = Codecs()

  final private class Codecs extends HintReading.Codecs:
    def answer: RunSteps.Codec[HintProposals.Answer] = codec[Answer, HintProposals.Answer](
      _.transformInto[HintProposals.Answer],
      _.transformInto[Answer]
    )
    def loaded: RunSteps.Codec[HintReading.Loaded] = codec[Loaded, HintReading.Loaded](
      _.transformInto[HintReading.Loaded],
      _.transformInto[Loaded]
    )
    def proposed: RunSteps.Codec[HintProposals.Proposed] = codec[Proposed, HintProposals.Proposed](
      found => HintProposals.Proposed(found.effect.map(_.domain), found.why, found.dropped),
      found => Proposed(found.effect.map(HintEffectDocument.of), found.why, found.dropped)
    )
    def line: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](identity, identity)

  final private case class Answer(
      action: Manager.Hint.Effect.Action,
      why: HintProposals.Why,
      targets: Vector[Manager.Hint.Effect.Target],
      tag: Option[Manager.Hint.Effect.Tag],
      until: Option[Manager.Item.Hold.Until],
      untilSource: Option[Manager.Item.Hold.Source],
      priority: Option[Manager.Item.Priority],
      settings: Vector[Manager.Config.Spec]
  ) derives KindlingsJsonValueCodec

  final private case class Loaded(
      manager: Manager.Id,
      kind: ManagerKindDefinition.Kind,
      goal: Option[Goal.Slug],
      hint: Manager.Hint.Id,
      text: Manager.Hint.Text,
      item: Option[Manager.Item.Target],
      items: Vector[HintReading.Line],
      known: Vector[Manager.Item.Target],
      settings: HintReading.Line
  ) derives KindlingsJsonValueCodec

  final private case class Proposed(
      effect: Option[HintEffectDocument],
      why: HintProposals.Why,
      dropped: Vector[HintProposals.Why]
  ) derives KindlingsJsonValueCodec

  private def codec[S, A](decoded: S -> A, encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          readFromString[Option[S]](Text.raw(output))(using summon[KindlingsJsonValueCodec[Option[S]]])
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
            .map(decoded)
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
