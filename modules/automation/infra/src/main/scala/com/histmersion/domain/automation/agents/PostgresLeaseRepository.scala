package com.histmersion
package domain.automation.agents

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresLeaseRepository extends LeaseService.Repository:
  def locked(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]] =
    val _ = sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, '', 'epoch'::timestamptz)
      ON CONFLICT (name) DO NOTHING""".update.written
    sql"SELECT name, owner, until FROM agent_leases WHERE name = $name ORDER BY name FOR UPDATE"
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .map(_.headOption.map(PostgresLeaseRepository.lease).filter(PostgresLeaseRepository.held))

  def renewable(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]] =
    val _ = sql"""INSERT INTO agent_leases (name, owner, until) VALUES ($name, '', 'epoch'::timestamptz)
      ON CONFLICT (name) DO NOTHING""".update.written
    sql"SELECT name, owner, until FROM agent_leases WHERE name = $name ORDER BY name FOR NO KEY UPDATE"
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .map(_.headOption.map(PostgresLeaseRepository.lease).filter(PostgresLeaseRepository.held))

  def renewed(lease: Lease)(using WriteTx): Either[Problems, Lease] =
    val held = Lease.Held.of(lease.owner, lease.fence)
    sql"""UPDATE agent_leases SET until = ${lease.until} WHERE name = ${lease.name} AND owner = $held
      RETURNING name, owner, until"""
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .flatMap(
        _.headOption
          .map(PostgresLeaseRepository.lease)
          .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_leases"), Schema.Column("name"))))
      )

  def shared(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]] =
    sql"SELECT name, owner, until FROM agent_leases WHERE name = $name ORDER BY name FOR KEY SHARE"
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .map(_.headOption.map(PostgresLeaseRepository.lease).filter(PostgresLeaseRepository.held))

  def holder(name: Lease.Name)(using ReadTx): Either[Problems, Option[Lease]] =
    sql"SELECT name, owner, until FROM agent_leases WHERE name = $name ORDER BY name"
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .map(_.headOption.map(PostgresLeaseRepository.lease).filter(PostgresLeaseRepository.held))

  def stored(lease: Lease)(using WriteTx): Either[Problems, Lease] =
    val held = Lease.Held.of(lease.owner, lease.fence)
    sql"""INSERT INTO agent_leases (name, owner, until) VALUES (${lease.name}, $held, ${lease.until})
      ON CONFLICT (name) DO UPDATE SET owner = EXCLUDED.owner, until = EXCLUDED.until
      RETURNING name, owner, until"""
      .query[(Lease.Name, Lease.Held, Lease.Until)]
      .rows
      .flatMap(
        _.headOption
          .map(PostgresLeaseRepository.lease)
          .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_leases"), Schema.Column("name"))))
      )

object PostgresLeaseRepository:
  private def lease(row: (Lease.Name, Lease.Held, Lease.Until)): Lease =
    val (name, held, until) = row
    Lease(name, Lease.Held.owner(held), Lease.Held.fence(held), until)

  private def held(lease: Lease): Boolean = lease.owner != Lease.Owner("")
