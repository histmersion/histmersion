package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

final case class SourcePair(
    right: Id[Record],
    left: Id[Record],
    gate: Option[PlanQuestions.Id],
    basis: PlanQuestions.Text,
    method: SourcePair.Method,
    rightBody: Option[Bundle.Digest] = None,
    leftBody: Option[Bundle.Digest] = None,
    rightSide: Option[PlanQuestions.Side] = None,
    leftSide: Option[PlanQuestions.Side] = None,
    score: Option[MatchWeights.Weight] = None,
    rationale: Vector[PlanQuestions.Text] = Vector.empty
) derives CanEqual

object SourcePair:
  enum Method derives CanEqual:
    case StrongKey, Score
