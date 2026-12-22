package com.histmersion
package domain.automation.stored

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class ApprovalDecision(
    approved: ApprovalDecision.Approved,
    approval: Option[ApprovalDecision.Id],
    note: Option[ApprovalDecision.Note]
) derives KindlingsJsonValueCodec

object ApprovalDecision:
  type Approved = Approved.T
  object Approved extends Newtype[Boolean, Pure]
  type Id = Id.T
  object Id extends Newtype[Long, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
