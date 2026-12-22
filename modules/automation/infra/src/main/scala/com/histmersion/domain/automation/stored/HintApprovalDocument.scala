package com.histmersion
package domain.automation.stored

import domain.automation.approvals.ApprovalService
import domain.automation.managers.Manager
import domain.automation.managers.hints.{HintBook, HintProposals}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final private[automation] case class HintApprovalDocument(
    managerId: Manager.Id,
    hint: Manager.Hint.Id,
    text: Manager.Hint.Text,
    effect: HintEffectDocument,
    by: Manager.Hint.Author,
    why: Option[HintProposals.Why]
) derives KindlingsJsonValueCodec:
  def domain: HintBook.Proposal = HintBook.Proposal(
    manager = managerId,
    hint = hint,
    text = text,
    effect = effect.domain,
    by = by,
    why = why.getOrElse(HintProposals.Why.none)
  )

private[automation] object HintApprovalDocument:
  def codec: HintBook.Codec = Codec()

  final private class Codec extends HintBook.Codec:
    def read(record: ApprovalService.Record): Either[Problems, HintBook.Proposal] =
      try
        Option(readFromString[HintApprovalDocument](Payload.text(record.proposed.payload)))
          .map(_.domain)
          .toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
      catch case _: JsonReaderException => Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))

    def payload(proposal: HintBook.Proposal): ApprovalService.Payload =
      Payload.of(
        writeToString(
          proposal
            .into[HintApprovalDocument]
            .withFieldRenamed(_.manager, _.managerId)
            .withFieldComputed(_.effect, found => HintEffectDocument.of(found.effect))
            .withFieldComputed(_.why, found => Some(found.why))
            .transform
        )
      )

  private object Payload extends Newtype[String, Pure]:
    private[HintApprovalDocument] def text(payload: ApprovalService.Payload): String = unwrap(lift.carried(payload))
    private[HintApprovalDocument] def of(document: String): ApprovalService.Payload =
      ApprovalService.Payload.lift.carried(carry(document))
