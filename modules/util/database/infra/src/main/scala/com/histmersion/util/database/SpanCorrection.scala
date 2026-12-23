package com.histmersion
package util.database

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.NewtypeDb.given
import kernel.verified.time.AstronomicalYear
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
      private[database] def written(text: String): Span = carry(text)

  final case class Pending(table: Schema.Table, column: Schema.Column, key: Row.Key, before: Row.Span, verdict: Verdict)
      derives CanEqual

  final case class Corrected(rows: Vector[Row], left: Vector[Pending]) derives CanEqual

  enum Verdict derives CanEqual:
    case Correctable(after: Row.Span)
    case Uncorrectable

  def verdict(before: Row.Span): Option[Verdict] =
    val text = Row.Span.text(before)
    if !PeriodDb.outsideHistory(text) then None
    else
      Some(
        rewritten(text)
          .filterNot(PeriodDb.outsideHistory)
          .fold(Verdict.Uncorrectable)(after => Verdict.Correctable(Row.Span.written(after)))
      )

  private def earliest: Long = AstronomicalYear.Earliest

  private def Bounds = """[\[(](-?\d*),(-?\d*)[\])]""".r

  private def rewritten(text: String): Option[String] = text match
    case Bounds(lowerText, upperText) =>
      val lower = lowerText.nn.toLongOption
      val upper = upperText.nn.toLongOption
      val fixedLower = lower.map(start => if start == 0L then 1L else if start < earliest then earliest else start)
      val fixedUpper = upper.map(bound => if bound == 1L then 0L else bound)
      val changed = fixedLower != lower || fixedUpper != upper
      val ordered = fixedLower.zip(fixedUpper).forall((start, bound) => start < bound)
      Option.when(changed && ordered)(
        fixedLower.fold("(")(start => s"[${start.toString}") + "," + fixedUpper.fold(")")(bound =>
          s"${bound.toString})"
        )
      )
    case _ => None

  def pending()(using ReadTx): Either[Problems, Vector[Pending]] =
    sql"""WITH spans AS (
            SELECT c.table_name AS tbl, c.column_name AS col,
                   (SELECT coalesce(string_agg(format('%I::text', a.attname), ', '
                                               ORDER BY array_position(i.indkey::int2[], a.attnum)), 'ctid::text')
                      FROM pg_index i
                      JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY (i.indkey::int2[])
                     WHERE i.indrelid = format('public.%I', c.table_name)::regclass AND i.indisprimary) AS keyed
              FROM information_schema.columns c
              JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name
             WHERE c.table_schema = 'public' AND c.udt_name = 'int8range' AND c.is_generated = 'NEVER'
               AND t.table_type = 'BASE TABLE'
               AND has_table_privilege(format('%I.%I', c.table_schema, c.table_name), 'SELECT'))
          SELECT s.tbl, s.col, r.key, r.span
            FROM spans s
           CROSS JOIN LATERAL xmltable('/table/row' PASSING query_to_xml(
                 format('SELECT concat_ws(%L, %s) AS key, %I::text AS span FROM public.%I '
                        'WHERE lower(%I) = 0 OR lower(%I) < -10000000 OR lower(%I) > 1000000 '
                        'OR upper(%I) = 1 OR upper(%I) <= -10000000 OR upper(%I) > 1000001',
                        '/', s.keyed, s.col, s.tbl, s.col, s.col, s.col, s.col, s.col, s.col),
                 false, false, '') COLUMNS key text PATH 'key', span text PATH 'span') r
           ORDER BY s.tbl COLLATE "C", s.col COLLATE "C", r.key COLLATE "C", r.span COLLATE "C"
      """
      .query[(Schema.Table, Schema.Column, (Row.Key, Row.Span))]
      .rows
      .map(_.flatMap { (table, column, found) =>
        verdict(found._2)
          .map(judged => Pending(table = table, column = column, key = found._1, before = found._2, verdict = judged))
      })

  def corrected()(using WriteTx): Either[Problems, Corrected] =
    pending().flatMap(found =>
      applied().map(rows => Corrected(rows = rows, left = found.filter(_.verdict == Verdict.Uncorrectable)))
    )

  private def applied()(using WriteTx): Either[Problems, Vector[Row]] =
    val _ = sql"""CREATE TEMP TABLE span_corrections (tbl text, col text, key text, before text, after text)
                  ON COMMIT DROP""".update.written
    val _ = sql"""DO $$$$
      DECLARE
        spans record;
        keyed text;
        low text;
        high text;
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
          low := format('CASE WHEN lower(%I) = 0 THEN 1 WHEN lower(%I) < -10000000 THEN -10000000 ELSE lower(%I) END',
                        spans.col, spans.col, spans.col);
          high := format('CASE WHEN upper(%I) = 1 THEN 0 ELSE upper(%I) END', spans.col, spans.col);
          fixed := format('int8range(%s, %s)', low, high);
          wrong := format('(lower(%I) = 0 OR upper(%I) = 1 OR lower(%I) < -10000000) '
                          'AND (%s IS NULL OR %s IS NULL OR %s < %s) AND coalesce(%s <= 1000000, true) '
                          'AND coalesce(%s > -10000000 AND %s <= 1000001, true)',
                          spans.col, spans.col, spans.col, low, high, low, high, low, high, high);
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
