package com.histmersion
package api.library.acquisition

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Swept(
    goal: Worklist.Goal,
    watches: Vector[Candidate.Watch],
    found: Candidate.Count,
    added: Candidate.Count,
    again: Candidate.Count,
    skipped: Map[Swept.Reason, Candidate.Count],
    unseen: Candidate.Count,
    dryRun: Rechecked.DryRun,
    notes: Vector[Worklist.Label]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Swept:
  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]
  final case class Asked(goal: Option[Worklist.Goal], dryRun: Option[Rechecked.DryRun])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
