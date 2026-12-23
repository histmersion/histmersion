package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

object TableCensus:
  type Rows = Rows.T
  object Rows extends Newtype[Long, Pure]

  final case class Counted(table: Schema.Table, rows: Rows) derives CanEqual

  final case class Role(
      login: DatabaseSettings.Login,
      superuser: Boolean,
      creates: Boolean,
      writable: Vector[Schema.Table],
      unreadable: Vector[Schema.Table]
  ) derives CanEqual:
    def selectOnly: Boolean = !superuser && !creates && writable.isEmpty

  def counted()(using ReadTx): Either[Problems, Vector[Counted]] =
    sql"""SELECT tablename,
                 (xpath('/row/n/text()',
                        query_to_xml(format('SELECT count(*) AS n FROM public.%I', tablename), false, true, ''))
                 )[1]::text::bigint
            FROM pg_tables
           WHERE schemaname = 'public' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT')
           ORDER BY tablename COLLATE "C""""
      .query[(Schema.Table, Rows)]
      .rows
      .map(_.map((table, rows) => Counted(table, rows)))

  def role()(using ReadTx): Either[Problems, Role] =
    for
      found <- sql"""SELECT current_user::text, rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb,
                            has_schema_privilege('public', 'CREATE')
                       FROM pg_roles WHERE rolname = current_user ORDER BY rolname"""
        .query[(DatabaseSettings.Login, Boolean, Boolean)]
        .rows
      writable <- sql"""SELECT tablename FROM pg_tables
                         WHERE schemaname = 'public'
                           AND (has_table_privilege(format('%I.%I', schemaname, tablename), 'INSERT')
                             OR has_table_privilege(format('%I.%I', schemaname, tablename), 'UPDATE')
                             OR has_table_privilege(format('%I.%I', schemaname, tablename), 'DELETE')
                             OR has_table_privilege(format('%I.%I', schemaname, tablename), 'TRUNCATE'))
                         ORDER BY tablename COLLATE "C""""
        .query[Schema.Table]
        .rows
      unreadable <- sql"""SELECT tablename FROM pg_tables
                           WHERE schemaname = 'public'
                             AND NOT has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT')
                           ORDER BY tablename COLLATE "C""""
        .query[Schema.Table]
        .rows
    yield found.headOption.fold(
      Role(DatabaseSettings.Login("?"), superuser = true, creates = true, writable = writable, unreadable = unreadable)
    )((login, superuser, creates) =>
      Role(login, superuser = superuser, creates = creates, writable = writable, unreadable = unreadable)
    )

  def history()(using ReadTx): Either[Problems, Vector[Schema.Version]] =
    sql"""SELECT version FROM flyway_schema_history
           WHERE success AND version IS NOT NULL
           ORDER BY installed_rank"""
      .query[Schema.Version]
      .rows
