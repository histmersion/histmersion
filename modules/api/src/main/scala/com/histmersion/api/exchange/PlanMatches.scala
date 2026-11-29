package com.histmersion
package api.exchange
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.JsonCodec
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.api.RegisteredPlanMatches
import sttp.tapir.Schema
import com.histmersion.lint.{tolerated, LintRule}

final case class PlanMatches(rows: List[Json]):
  def isEmpty: Boolean = (rows.isEmpty)

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object PlanMatches:

  val empty: PlanMatches = PlanMatches(Nil)

  given JsonValueCodec[PlanMatches] =
    JsonCodec.mapped[PlanMatches, List[Json]](_.rows, rows => Right(PlanMatches(rows)))
  given Schema[PlanMatches] = RegisteredPlanMatches.kind.schema
