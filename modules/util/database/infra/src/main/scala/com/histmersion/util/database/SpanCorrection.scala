package com.histmersion
package util.database

import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

object SpanCorrection:
  final case class Row(table: Schema.Table, column: Schema.Column, key: Row.Key, before: Row.Span, after: Row.Span)
      derives CanEqual

  object Row:
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[SpanCorrection] def written(text: String): Key = carry(text)

    type Span = Span.T
    object Span extends Newtype[String, Pure]:
      private[SpanCorrection] def text(span: Span): String = unwrap(span)

  def corrected()(using WriteTx): Either[Problems, Vector[Row]] =
    val _ = sql"""CREATE TEMP TABLE span_corrections (tbl text, col text, key text, before text, after text)
                  ON COMMIT DROP""".update.written
    val _ = sql"""DO $$$$
      DECLARE
        spans record;
        keyed text;
        fixed text;
        wrong text;
      BEGIN
        FOR spans IN
          SELECT c.table_name AS tbl, c.column_name AS col
            FROM information_schema.columns c
            JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name
           WHERE c.table_schema = 'public' AND c.udt_name = 'int8range' AND c.is_generated = 'NEVER'
             AND t.table_type = 'BASE TABLE'
           ORDER BY c.table_name, c.column_name
        LOOP
          SELECT coalesce(string_agg(format('%I::text', a.attname), ', ' ORDER BY array_position(i.indkey::int2[], a.attnum)),
                          'ctid::text')
            INTO keyed
            FROM pg_index i
            JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY (i.indkey::int2[])
           WHERE i.indrelid = format('public.%I', spans.tbl)::regclass AND i.indisprimary;
          fixed := format('int8range(CASE WHEN lower(%I) = 0 THEN 1 WHEN lower(%I) < -10000000 THEN -10000000 '
                          'ELSE lower(%I) END, CASE WHEN upper(%I) = 1 THEN 0 ELSE upper(%I) END)',
                          spans.col, spans.col, spans.col, spans.col, spans.col);
          wrong := format('lower(%I) = 0 OR upper(%I) = 1 OR lower(%I) < -10000000', spans.col, spans.col, spans.col);
          EXECUTE format('INSERT INTO span_corrections SELECT %L, %L, concat_ws(%L, %s), %I::text, (%s)::text '
                         'FROM public.%I WHERE %s',
                         spans.tbl, spans.col, '/', keyed, spans.col, fixed, spans.tbl, wrong);
          EXECUTE format('UPDATE public.%I SET %I = %s WHERE %s', spans.tbl, spans.col, fixed, wrong);
        END LOOP;
      END
      $$$$""".update.written
    sql"SELECT tbl, col, key, before, after FROM span_corrections ORDER BY tbl, col, key, before"
      .query[(Schema.Table, Schema.Column, (Row.Key, Row.Span, Row.Span))]
      .rows
      .map(_.map { (table, column, change) =>
        Row(table = table, column = column, key = change._1, before = change._2, after = change._3)
      })

  extension (row: Row)
    def change: Row.Key = Row.Key.written(s"${Row.Span.text(row.before)} -> ${Row.Span.text(row.after)}")
