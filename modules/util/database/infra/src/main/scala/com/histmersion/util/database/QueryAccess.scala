package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.boundary.db.{ConcurrentUpdate, JdbcSource}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.faults.Faults
import util.database.Sql.rows
import util.database.stored.ColumnRow
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{connect, sql, DbCon}
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}

import java.util.concurrent.atomic.AtomicReference
import javax.sql.DataSource

import scala.annotation.tailrec

final class QueryAccess private (
    source: DataSource,
    initial: QueryAccess.Role,
    limits: Statement.Limits,
    gate: WriteGate,
    application: DataSource,
    settings: DatabaseSettings.Query
) extends Statement.Reader:
  private val current = AtomicReference(initial)
  private val statements: ReadOnlyStatements = ReadOnlyStatements(source, limits)

  def role: QueryAccess.Role = current.get()

  private[database] def restored(): Either[Problems, Unit] =
    QueryAccess.evict(source)
    val result = QueryAccess.provisioned(application, settings)
    val _ = current.updateAndGet {
      case QueryAccess.Role.Dedicated(_) => QueryAccess.Role.Dedicated(result.left.toOption)
      case unavailable @ (QueryAccess.Role.Dedicated(Some(_)) | QueryAccess.Role.Application(_)) => unavailable
    }
    QueryAccess.evict(source)
    result

  def run(statement: Statement): Either[Problems, Statement.Result] = gate.connected(allowed(statement)).flatten

  private def allowed(statement: Statement): Either[Problems, Statement.Result] = role match
    case QueryAccess.Role.Dedicated(None)           => statements.run(statement)
    case QueryAccess.Role.Dedicated(Some(problems)) => Left(problems)
    case QueryAccess.Role.Application(problems)     => Left(problems)

  def relations(): Either[Problems, Vector[Schema.Relation]] = gate.connected(allowedRelations()).flatten

  private def allowedRelations(): Either[Problems, Vector[Schema.Relation]] = role match
    case QueryAccess.Role.Dedicated(None)           => readableRelations()
    case QueryAccess.Role.Dedicated(Some(problems)) => Left(problems)
    case QueryAccess.Role.Application(problems)     => Left(problems)

  private def readableRelations(): Either[Problems, Vector[Schema.Relation]] =
    PostgresTransactor(source, None)
      .read(
        sql"""SELECT t.table_name, t.table_type, c.column_name, c.data_type, c.is_nullable
                FROM information_schema.tables t
                JOIN information_schema.columns c
                  ON c.table_schema = t.table_schema AND c.table_name = t.table_name
               WHERE t.table_schema = 'public'
                 AND t.table_name NOT IN ('spatial_ref_sys', 'geometry_columns', 'geography_columns',
                                          'flyway_schema_history')
               ORDER BY t.table_name COLLATE "C", c.ordinal_position"""
          .query[ColumnRow.Tuple]
          .rows
          .map(_.map(ColumnRow.fromTuple))
      )
      .map(found => ColumnRow.relations(found.toList))

object QueryAccess:
  enum Role:
    case Dedicated(provisioning: Option[Problems])
    case Application(refused: Problems)

  private[database] def opened[A](
      application: DataSource,
      settings: DatabaseSettings,
      holder: Instance.Holder,
      gate: WriteGate
  )(use: QueryAccess => A): A =
    val provisioning = provisioned(application, settings.query)
    reached(settings, holder) match
      case Right(pool) =>
        try
          use(
            QueryAccess(
              source = pool,
              initial = Role.Dedicated(provisioning.left.toOption),
              limits = settings.query.limits,
              gate = gate,
              application = application,
              settings = settings.query
            )
          )
        finally pool.close()
      case Left(refused) =>
        use(
          QueryAccess(
            source = application,
            initial = Role.Application(refused),
            limits = settings.query.limits,
            gate = gate,
            application = application,
            settings = settings.query
          )
        )

  private def evict(source: DataSource): Unit = source match
    case pool: HikariDataSource => pool.getHikariPoolMXBean.softEvictConnections()
    case _                      => ()

  private def reached(settings: DatabaseSettings, holder: Instance.Holder): Either[Problems, HikariDataSource] =
    try
      val pool = HikariDataSource(
        HikariConfig(
          JdbcSource.pool(settings.url, settings.query.login, settings.query.password, holder, settings.poolSize)
        )
      )
      try
        val _ = connect(pool)(sql"SELECT 1".query[Int].run())
        Right(pool)
      catch
        case Faults.Caught(fault) =>
          pool.close()
          Left(NonEmptyVector.one(DatabaseProblem.QueryRoleUnavailable(settings.query.login, fault)))
    catch
      case Faults.Caught(fault) =>
        Left(NonEmptyVector.one(DatabaseProblem.QueryRoleUnavailable(settings.query.login, fault)))

  @tailrec
  private def provisioned(application: DataSource, query: DatabaseSettings.Query): Either[Problems, Unit] =
    val settled: Option[Either[Problems, Unit]] =
      try
        connect(application) {
          created(query.login)
          JdbcSource.loginWithPassword(summon[DbCon].connection, query.login, query.password)
          granted(query)
        }
        Some(Right(()))
      catch
        case ConcurrentUpdate()   => None
        case Faults.Caught(fault) =>
          Some(Left(NonEmptyVector.one(DatabaseProblem.QueryRoleUnavailable(query.login, fault))))
    settled match
      case Some(result) => result
      case None         => provisioned(application, query)

  private def created(login: DatabaseSettings.Login)(using DbCon): Unit =
    sql"""SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION', $login)
           WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = $login)"""
      .query[String]
      .run()
      .foreach(executed)

  private def granted(query: DatabaseSettings.Query)(using DbCon): Unit =
    val login = query.login
    val timeout = Statement.Timeout.millis(query.limits.timeout)
    Vector(
      sql"SELECT format('ALTER ROLE %I SET statement_timeout = %L', $login, $timeout::text)",
      sql"SELECT format('ALTER ROLE %I SET default_transaction_read_only = on', $login)",
      sql"SELECT format('ALTER ROLE %I SET search_path = public', $login)",
      sql"SELECT format('GRANT USAGE ON SCHEMA public TO %I', $login)",
      sql"SELECT format('GRANT SELECT ON ALL TABLES IN SCHEMA public TO %I', $login)",
      sql"SELECT format('ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO %I', $login)",
      sql"SELECT format('REVOKE ALL ON public.log_events, public.log_writes, public.log_counts FROM %I', $login)",
      sql"SELECT format('REVOKE ALL ON public.bookmarks, public.notes, public.read_marks FROM %I', $login)",
      sql"SELECT format('REVOKE CREATE ON SCHEMA public FROM %I', $login)"
    ).foreach(formatted => formatted.query[String].run().foreach(executed))

  private def executed(statement: String)(using connection: DbCon): Unit =
    val running = connection.connection.createStatement()
    try
      val _ = running.execute(statement)
    finally running.close()
