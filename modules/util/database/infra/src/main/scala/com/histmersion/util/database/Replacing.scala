package com.histmersion
package util.database

import domain.kernel.problem.Problems
import kernel.boundary.db.JdbcSource
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{connect, sql, DbCon, Frag}
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}

final class Replacing private (
    settings: DatabaseSettings,
    val names: Replacement.Names,
    administration: DatabaseSettings.Url,
    scratch: DatabaseSettings.Url
):
  def created(): Either[Problems, Unit] =
    administered {
      for
        _ <- cleared(names.scratch, Replacing.Mark.Scratch)
        _ <- vacant(names.replaced, Replacing.Mark.Replaced)
      yield
        executed(sql"""SELECT format('CREATE DATABASE %I TEMPLATE template0 ENCODING %L LC_COLLATE %L LC_CTYPE %L
                                      LOCALE_PROVIDER %s%s',
                                     ${names.scratch}::text, pg_encoding_to_char(encoding), datcollate, datctype,
                                     CASE datlocprovider WHEN 'i' THEN 'icu' WHEN 'b' THEN 'builtin' ELSE 'libc' END,
                                     CASE datlocprovider
                                       WHEN 'i' THEN format(' ICU_LOCALE %L', datlocale)
                                       WHEN 'b' THEN format(' BUILTIN_LOCALE %L', datlocale)
                                       ELSE '' END)
                    FROM pg_database WHERE datname = ${names.live}::text""")
        marked(names.scratch, Replacing.Mark.Scratch)
    }.flatten

  def checked(expected: Replacement.Objects): Either[Problems, Schema.Version] =
    Replacing
      .connected(settings, scratch) {
        val version =
          sql"""SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL
                 ORDER BY installed_rank DESC LIMIT 1""".query[Schema.Version].run().headOption
        val missing: Vector[Replacement.Entry] = Replacing.missing(expected)
        if missing.nonEmpty then Left(NonEmptyVector.one(Replacement.Refused.Incomplete(missing)))
        else Migrator.compatible(version)
      }
      .flatten

  def swapped(): Either[Problems, Unit] =
    administered(cleared(names.replaced, Replacing.Mark.Replaced)).flatten.flatMap(_ => replaced())

  private def replaced(): Either[Problems, Unit] =
    administered {
      executed(sql"SELECT format('ALTER DATABASE %I WITH ALLOW_CONNECTIONS false', ${names.live}::text)")
      try
        val _ = sql"""SELECT pg_terminate_backend(pid, 10000) FROM pg_stat_activity
                       WHERE datname = ${names.live}::text AND pid <> pg_backend_pid() ORDER BY pid"""
          .query[Boolean]
          .run()
        val connection = summon[DbCon].connection
        connection.setAutoCommit(false)
        try
          executed(sql"SELECT format('ALTER DATABASE %I RENAME TO %I', ${names.live}::text, ${names.replaced}::text)")
          executed(sql"SELECT format('ALTER DATABASE %I RENAME TO %I', ${names.scratch}::text, ${names.live}::text)")
          connection.commit()
          Right(())
        catch
          case Faults.Caught(fault) =>
            connection.rollback()
            Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
        finally connection.setAutoCommit(true)
      finally
        executed(sql"SELECT format('ALTER DATABASE %I WITH ALLOW_CONNECTIONS true', ${names.live}::text)")
        executed(sql"""SELECT format('ALTER DATABASE %I WITH ALLOW_CONNECTIONS true', datname) FROM pg_database
                       WHERE datname = ${names.replaced}::text""")
    }.flatten.map { _ =>
      val _ = administered {
        marked(names.replaced, Replacing.Mark.Replaced)
        executed(sql"SELECT format('COMMENT ON DATABASE %I IS NULL', ${names.live}::text)")
      }
    }

  def discarded(): Either[Problems, Unit] = administered(cleared(names.scratch, Replacing.Mark.Scratch)).flatten

  private def administered[A](work: DbCon ?=> A): Either[Problems, A] =
    Replacing.connected(settings, administration)(work)

  private def vacant(name: Replacement.Name, mark: Replacing.Mark)(using DbCon): Either[Problems, Boolean] =
    sql"SELECT shobj_description(oid, 'pg_database') FROM pg_database WHERE datname = $name::text ORDER BY oid"
      .query[Option[String]]
      .run()
      .headOption match
      case None                                         => Right(false)
      case Some(Some(found)) if found == mark.statement => Right(true)
      case Some(_)                                      => Left(NonEmptyVector.one(Replacement.Refused.Occupied(name)))

  private def cleared(name: Replacement.Name, mark: Replacing.Mark)(using DbCon): Either[Problems, Unit] =
    vacant(name, mark).map(ours =>
      if ours then executed(sql"SELECT format('DROP DATABASE %I WITH (FORCE)', $name::text)")
    )

  private def marked(name: Replacement.Name, mark: Replacing.Mark)(using DbCon): Unit =
    executed(sql"SELECT format('COMMENT ON DATABASE %I IS %L', $name::text, ${mark.statement})")

  private def executed(statement: Frag)(using DbCon): Unit =
    statement.query[String].run().foreach { text =>
      val running = summon[DbCon].connection.createStatement()
      try
        val _ = running.execute(text)
      finally running.close()
    }

object Replacing:
  enum Mark(val statement: String):
    case Scratch extends Mark("histmersion: a restore in progress")
    case Replaced extends Mark("histmersion: the database a restore replaced")

  def of(settings: DatabaseSettings): Either[Problems, Replacing] =
    for
      live <- Replacement.Name.of(settings.url)
      names = Replacement.Names.of(live)
      administration <- PgTarget.administering(settings.url)
      scratch <- PgTarget.on(settings.url, names.scratch)
    yield Replacing(settings, names, administration = administration, scratch = scratch)

  private def missing(expected: Replacement.Objects)(using DbCon): Vector[Replacement.Entry] =
    def listed(entries: Vector[Replacement.Entry]): String = entries.map(Replacement.Entry.text).mkString("\n")
    val relations = sql"""SELECT n FROM string_to_table(${listed(expected.tables ++ expected.indexes)}, E'\n') n
                           WHERE to_regclass(format('public.%I', n)) IS NULL ORDER BY n COLLATE "C""""
      .query[Replacement.Entry]
      .run()
    val constraints = sql"""SELECT n FROM string_to_table(${listed(expected.constraints)}, E'\n') n
                             WHERE NOT EXISTS (
                               SELECT 1 FROM pg_constraint c JOIN pg_class r ON r.oid = c.conrelid
                                 JOIN pg_namespace s ON s.oid = r.relnamespace
                                WHERE s.nspname = 'public' AND r.relname || '.' || c.conname = n)
                           ORDER BY n COLLATE "C""""
      .query[Replacement.Entry]
      .run()
    Vector.concat(relations, constraints)

  private def opened(settings: DatabaseSettings, url: DatabaseSettings.Url): Either[Problems, HikariDataSource] =
    try
      val config = HikariConfig(
        JdbcSource.pool(
          url,
          settings.login,
          settings.password,
          Instance.Holder.written("histmersion-restore"),
          DatabaseSettings.PoolSize(1)
        )
      )
      config.setMinimumIdle(0)
      Right(HikariDataSource(config))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Unreachable(url, fault)))

  private def connected[A](settings: DatabaseSettings, url: DatabaseSettings.Url)(
      work: DbCon ?=> A
  ): Either[Problems, A] =
    opened(settings, url).flatMap { pool =>
      try Right(connect(pool)(work))
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(DatabaseProblem.Disconnected(fault)))
      finally pool.close()
    }
