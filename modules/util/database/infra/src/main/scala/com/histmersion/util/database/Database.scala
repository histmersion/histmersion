package com.histmersion.util.database

import com.augustnagro.magnum.{connect, sql, DbCon}
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.JdbcSource
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}
import java.time.Duration
import javax.sql.DataSource

final class Database private (pool: HikariDataSource, session: HikariDataSource, gate: WriteGate, key: Instance.Key):
  val transactor: Transactor = PostgresTransactor(pool, Some(gate))

  def quiesce[A](patience: Duration)(work: Transactor => A): Either[Problems, A] =
    gate.quiesce(patience)(work(PostgresTransactor(pool, None)))

  def migrate(): Either[Problems, Schema.Version] = Migrator.migrate(pool)

  private[database] def dataSource: DataSource = pool

  def holding[A](work: => A): Either[Problems, A] =
    connect(session) {
      if locked then
        try Right(work)
        finally
          val _ = sql"SELECT pg_advisory_unlock(${key.space}, ${key.server})".query[Boolean].run()
      else Left(NonEmptyVector.one(DatabaseProblem.Held(holder)))
    }

  private def locked(using DbCon): Boolean =
    sql"SELECT pg_try_advisory_lock(${key.space}, ${key.server})".query[Boolean].run().contains(true)

  private def holder(using DbCon): Instance.Holder =
    sql"""SELECT coalesce(nullif(a.application_name, ''), 'a session with no name') || ', Postgres session ' ||
                 a.pid || ' from ' || coalesce(host(a.client_addr), 'a local socket')
            FROM pg_locks l JOIN pg_stat_activity a ON a.pid = l.pid
           WHERE l.locktype = 'advisory' AND l.granted AND l.objsubid = 2
             AND l.classid::bigint = ${key.space} AND l.objid::bigint = ${key.server}
             AND l.database = (SELECT oid FROM pg_database WHERE datname = current_database())
           ORDER BY a.pid"""
      .query[String]
      .run()
      .headOption
      .map(Instance.Holder.written)
      .getOrElse(Instance.Holder("a session that has ended since"))

object Database:
  def open[A](settings: DatabaseSettings, application: Instance.Holder)(use: Database => A): A =
    def pooled(size: DatabaseSettings.PoolSize): HikariDataSource =
      HikariDataSource(
        HikariConfig(JdbcSource.pool(settings.url, settings.login, settings.password, application, size))
      )
    val pool = pooled(settings.poolSize)
    try
      val session = pooled(DatabaseSettings.PoolSize(1))
      try use(Database(pool = pool, session = session, gate = WriteGate(), key = settings.instance))
      finally session.close()
    finally pool.close()
