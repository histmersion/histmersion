package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.boundary.db.JdbcSource
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{connect, sql, DbCon}
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}

final class Provisioning(settings: DatabaseSettings):
  def ensured(): Either[Problems, Provisioning.Outcome] =
    for
      name <- PgTarget.database(settings.url)
      administration <- PgTarget.administering(settings.url)
      pool <- opened(administration)
      outcome <-
        try
          Right(connect(pool) {
            val present = sql"SELECT 1 FROM pg_database WHERE datname = $name::text ORDER BY 1".query[Int].run()
            if present.nonEmpty then Provisioning.Outcome.Present
            else
              sql"SELECT format('CREATE DATABASE %I', $name::text)".query[String].run().foreach { statement =>
                val running = summon[DbCon].connection.createStatement()
                try
                  val _ = running.execute(statement)
                finally running.close()
              }
              Provisioning.Outcome.Created
          })
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Unreachable(administration, fault)))
        finally pool.close()
    yield outcome

  private def opened(url: DatabaseSettings.Url): Either[Problems, HikariDataSource] =
    try
      val config = HikariConfig(
        JdbcSource.pool(
          url,
          settings.login,
          settings.password,
          Instance.Holder.written("histmersion-cluster"),
          DatabaseSettings.PoolSize(1)
        )
      )
      config.setMinimumIdle(0)
      Right(HikariDataSource(config))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Unreachable(url, fault)))

object Provisioning:
  enum Outcome derives CanEqual:
    case Created, Present
