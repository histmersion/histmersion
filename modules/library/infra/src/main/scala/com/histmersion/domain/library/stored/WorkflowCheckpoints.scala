package com.histmersion
package domain.library.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.library.Citekey
import domain.library.acquisition.Work
import domain.library.workflows.CurrencyCheck
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[library] object WorkflowCheckpoints:
  def currency: CurrencyCheck.Codecs = Currency()

  final private class Currency extends CurrencyCheck.Codecs:
    def targets: RunSteps.Codec[Vector[CurrencyCheck.Target]] =
      codec[Vector[Currency.Target], Vector[CurrencyCheck.Target]](
        _.transformInto[Vector[CurrencyCheck.Target]],
        _.transformInto[Vector[Currency.Target]]
      )(using summon[KindlingsJsonValueCodec[Vector[Currency.Target]]])
    def assessed: RunSteps.Codec[CurrencyCheck.Assessed] = codec[Currency.Assessed, CurrencyCheck.Assessed](
      _.transformInto[CurrencyCheck.Assessed],
      _.transformInto[Currency.Assessed]
    )
    def followed: RunSteps.Codec[CurrencyCheck.Followed] = codec[Currency.Followed, CurrencyCheck.Followed](
      _.transformInto[CurrencyCheck.Followed],
      _.transformInto[Currency.Followed]
    )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](identity, identity)

  private object Currency:
    final case class Target(citekey: Citekey, doi: Option[Work.Doi]) derives KindlingsJsonValueCodec
    final case class Assessed(checked: CurrencyCheck.Assessed.Checked, retracted: Vector[Citekey])
        derives KindlingsJsonValueCodec
    final case class Followed(
        citing: CurrencyCheck.Followed.Citing,
        proposed: CurrencyCheck.Followed.Proposed,
        queued: CurrencyCheck.Followed.Queued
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
