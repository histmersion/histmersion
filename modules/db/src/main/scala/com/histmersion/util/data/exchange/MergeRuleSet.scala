package com.histmersion
package util.data.exchange

import com.histmersion.domain.{MergePlanner, MergeSettings}
import com.histmersion.util.data.exchange.BundleEntities
import com.histmersion.util.data.TableName

import com.augustnagro.magnum.{sql, DbCon, Frag}
import com.histmersion.util.database.joined
import com.histmersion.util.database.NewtypeColumns.given

final class MergeRuleSet(val all: List[MergeRules]):

  def ledgerLabelSql: Frag =
    val whens = all.flatMap(r => r.ledgerLabel.map(label => sql"WHEN ${r.kind.wire} THEN ($label)"))
    sql"CASE l.kind ${whens.joined(sql"\n                       ")} END"

  def referableTables(carried: CarriedKinds): List[TableName] =
    all.filter(_.referable).map(r => carried.tableOf(r.kind)).distinct

  def planning: List[PlanRules] = all.flatMap(_.planning).distinct

  def gather(
      bundle: BundleEntities,
      localized: BundleEntities,
      in: MergePlanner.Input,
      settings: MergeSettings
  )(using DbCon): MergePlanner.Input =
    @annotation.tailrec
    def loop(rest: List[MergeRules], acc: MergePlanner.Input): MergePlanner.Input = rest match
      case r :: tail => loop(tail, r.gather(bundle, localized, acc, settings))
      case Nil       => acc
    loop(all, in)
