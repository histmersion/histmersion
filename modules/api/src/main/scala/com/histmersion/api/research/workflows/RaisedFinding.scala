package com.histmersion
package api.research.workflows

import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.api.json.Schema
import com.histmersion.api.research.CritiqueRef
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.SName
import sttp.tapir.Schema.annotations.customise

@customise(_.name(SName("Finding")))
final case class RaisedFinding(
    id: RaisedFinding.Id,
    reviewer: Reviewer,
    severity: Severity,
    kind: RaisedFinding.Kind,
    where: RaisedFinding.Where,
    quote: RaisedFinding.Quote,
    problem: RaisedFinding.Defect,
    fix: RaisedFinding.Fix,
    evidence: List[Quotation] = Nil,
    escalated: RaisedFinding.Escalated = RaisedFinding.Escalated(false),
    pair: Option[CritiqueRef] = None
) derives JsonCodec,
      KindlingsSchema,
      Schema

object RaisedFinding:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Where = Where.T
  object Where extends Newtype[String, Pure]
  export Quotation.Quote
  type Defect = Defect.T
  object Defect extends Newtype[String, Pure]
  type Fix = Fix.T
  object Fix extends Newtype[String, Pure]
  type Escalated = Escalated.T
  object Escalated extends Newtype[Boolean, Pure]
