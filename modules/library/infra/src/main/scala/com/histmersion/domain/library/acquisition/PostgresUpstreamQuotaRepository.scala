package com.histmersion
package domain.library.acquisition

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.acquisition.stored.QuotaRow
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresUpstreamQuotaRepository extends UpstreamQuotaService.Repository:
  def load()(using ReadTx): Either[Problems, Option[CoreQuota.State]] =
    sql"""SELECT day, lookup_tokens::bigint, search_tokens::bigint, blocked_until, blocked_why,
                 rate_limit::bigint, rate_remaining::bigint, observed_at
          FROM upstream_quota WHERE upstream = ${CoreQuota.upstream} ORDER BY upstream COLLATE "C""""
      .query[QuotaRow.Tuple]
      .rows
      .map(_.map(QuotaRow.fromTuple))
      .map(_.headOption.map(_.state))

  def locked(now: CoreQuota.Time)(using WriteTx): Either[Problems, CoreQuota.State] =
    val fresh = CoreQuota.State.fresh(now)
    val _ = sql"""INSERT INTO upstream_quota (upstream, day, lookup_tokens, search_tokens, updated_at)
          VALUES (${CoreQuota.upstream}, ${fresh.day}, ${fresh.lookupTokens}, ${fresh.searchTokens}, $now)
          ON CONFLICT (upstream) DO NOTHING""".update.written
    sql"""SELECT day, lookup_tokens::bigint, search_tokens::bigint, blocked_until, blocked_why,
                 rate_limit::bigint, rate_remaining::bigint, observed_at
          FROM upstream_quota WHERE upstream = ${CoreQuota.upstream} ORDER BY upstream COLLATE "C" FOR UPDATE"""
      .query[QuotaRow.Tuple]
      .rows
      .map(_.map(QuotaRow.fromTuple))
      .flatMap(_.headOption.map(_.state).toRight(missing))

  def save(state: CoreQuota.State)(using WriteTx): Either[Problems, CoreQuota.State] =
    sql"""WITH updated AS (UPDATE upstream_quota SET day = ${state.day}, lookup_tokens = ${state.lookupTokens},
          search_tokens = ${state.searchTokens}, blocked_until = ${state.block.map(_.until)},
          blocked_why = ${state.block.map(_.why)}, rate_limit = ${state.window.flatMap(_.limit)},
          rate_remaining = ${state.window.flatMap(_.remaining)}, observed_at = ${state.window.map(
        _.at
      )}, updated_at = now()
          WHERE upstream = ${CoreQuota.upstream} RETURNING upstream) SELECT upstream FROM updated ORDER BY upstream COLLATE "C""""
      .query[CoreQuota.Upstream]
      .rows
      .flatMap(_.headOption.toRight(missing).map(_ => state))

  private def missing: Problems = NonEmptyVector.one(
    DatabaseProblem.Unreadable(table = Schema.Table("upstream_quota"), column = Schema.Column("upstream"))
  )
