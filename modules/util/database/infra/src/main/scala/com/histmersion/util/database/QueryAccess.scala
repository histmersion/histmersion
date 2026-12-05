package com.histmersion.util.database

import com.augustnagro.magnum.{connect, sql, DbCon}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.JdbcSource
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.database.stored.ColumnRow
import com.histmersion.util.nonempty.NonEmptyVector
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}
import javax.sql.DataSource

final class QueryAccess private (source: DataSource, val role: QueryAccess.Role, limits: Statement.Limits)
    extends Statement.Reader:
  val statements: ReadOnlyStatements = ReadOnlyStatements(source, limits)

  def run(statement: Statement): Either[Problems, Statement.Result] = statements.run(statement)

  def relations(): Either[Problems, Vector[Schema.Relation]] =
    PostgresTransactor(source, None)
      .read(
        sql"""SELECT t.table_name, t.table_type, c.column_name, c.data_type, c.is_nullable
                FROM information_schema.tables t
                JOIN information_schema.columns c
                  ON c.table_schema = t.table_schema AND c.table_name = t.table_name
               WHERE t.table_schema = 'public'
                 AND t.table_name NOT IN ('spatial_ref_sys', 'geometry_columns', 'geography_columns',
                                          'flyway_schema_history')
               ORDER BY t.table_name, c.ordinal_position"""
          .query[ColumnRow]
          .rows
      )
      .map(found => ColumnRow.relations(found.toList))

object QueryAccess:
  enum Role:
    case Dedicated(provisioning: Option[Problems])
    case Application(refused: Problems)

  private[database] def opened[A](
      application: DataSource,
      settings: DatabaseSettings,
      holder: Instance.Holder
  )(use: QueryAccess => A): A =
    val provisioning = provisioned(application, settings.query)
    reached(settings, holder) match
      case Right(pool) =>
        try use(QueryAccess(pool, Role.Dedicated(provisioning.left.toOption), settings.query.limits))
        finally pool.close()
      case Left(refused) => use(QueryAccess(application, Role.Application(refused), settings.query.limits))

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
          Left(NonEmptyVector.one(DatabaseProblem.Unreachable(settings.url, fault)))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Unreachable(settings.url, fault)))

  private def provisioned(application: DataSource, query: DatabaseSettings.Query): Either[Problems, Unit] =
    try
      connect(application) {
        created(query.login)
        JdbcSource.loginWithPassword(summon[DbCon].connection, query.login, query.password)
        granted(query)
      }
      Right(())
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))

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
      sql"SELECT format('REVOKE CREATE ON SCHEMA public FROM %I', $login)"
    ).foreach(formatted => formatted.query[String].run().foreach(executed))

  private def executed(statement: String)(using connection: DbCon): Unit =
    val running = connection.connection.createStatement()
    try
      val _ = running.execute(statement)
    finally running.close()
