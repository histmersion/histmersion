package com.histmersion
package domain.automation.agents

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.Bundle
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresAgentStateRepository extends AgentStateService.Repository:
  def listed(using ReadTx): Either[Problems, Vector[Scratch]] =
    sql"""SELECT key, value::text, updated_at FROM agent_state ORDER BY key COLLATE "C""""
      .query[(Scratch.Key, Scratch.Value, Bundle.Time)]
      .rows
      .map(_.map(Scratch.apply.tupled))

  def found(key: Scratch.Key)(using ReadTx): Either[Problems, Option[Scratch]] =
    sql"SELECT key, value::text, updated_at FROM agent_state WHERE key = $key ORDER BY key"
      .query[(Scratch.Key, Scratch.Value, Bundle.Time)]
      .rows
      .map(_.headOption.map(Scratch.apply.tupled))

  def put(written: Scratch)(using WriteTx): Either[Problems, Scratch] =
    sql"""INSERT INTO agent_state (key, value, updated_at) VALUES (${written.key}, ${written.value}::jsonb, ${written.updated})
      ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at
      RETURNING key, value::text, updated_at"""
      .query[(Scratch.Key, Scratch.Value, Bundle.Time)]
      .rows
      .flatMap(
        _.headOption
          .map(Scratch.apply.tupled)
          .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_state"), Schema.Column("key"))))
      )

  def delete(key: Scratch.Key)(using WriteTx): Either[Problems, Boolean] =
    Right(sql"DELETE FROM agent_state WHERE key = $key".update.written == 1)
