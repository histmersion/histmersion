package com.histmersion
package domain.automation.goals

import com.histmersion.util.problem.Problem

import com.histmersion.util.database.RangeSql

import com.histmersion.api.Write
import com.histmersion.config.*
import com.histmersion.domain.*

import com.augustnagro.magnum.*
import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.api.automation.Goal
import com.histmersion.api.Api
import com.histmersion.api.RowCount
import com.histmersion.api.personal.UnreadPage
import com.histmersion.domain.DeepTime
import com.histmersion.util.identity.AliasTable
import com.histmersion.util.database.Unused
import com.histmersion.domain.Creator
import com.histmersion.util.database.StoredCreator
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@atBoundary(BoundaryKind.Sql, "reads and writes the goal tables and their row codecs")
object GoalRepo:

  private val cols =
    sql"""g.slug, g.title, g.status, g.notes, g.tags, g.regions, ${RangeSql.cols(sql"g.period")}, g.parent_slug,
          g.updated_at::text, g.creator::text, ${StoredCreator.at(sql"g.created_at")}"""

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def listIn(status: Option[GoalRow.Status], limit: PageSize, offset: Offset)(using DbCon): Goal.List =
    val st = status.map(_.value.trim.toLowerCase(java.util.Locale.ROOT)).filter(_.nonEmpty)
    locally:
      val total = sql"""SELECT count(*)::int FROM goals g
            WHERE ($st::text IS NULL OR g.status = $st)""".query[Int].run().head
      val rows = sql"""SELECT $cols FROM goals g
            WHERE ($st::text IS NULL OR g.status = $st)
            ORDER BY g.slug
            LIMIT ${limit.value.max(1)} OFFSET ${offset.value.max(0)}
            """.query[GoalRow].run().toList.map(_.toDto)
      Goal.List.of(
        RowCount(total),
        rows,
        UnreadPage.Offset(offset.value.max(0))
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def get(slug: domain.automation.Goal.Slug)(using DbCon): Option[Goal] =
    sql"""SELECT $cols FROM goals g WHERE g.slug = $slug"""
      .query[GoalRow]
      .run()
      .headOption
      .map(_.toDto)

  def all()(using DbCon): List[Goal] =
    sql"""SELECT $cols FROM goals g ORDER BY g.slug""".query[GoalRow].run().toList.map(_.toDto)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def children(slug: domain.automation.Goal.Slug)(using DbCon): List[Goal] =
    sql"""SELECT $cols FROM goals g WHERE g.parent_slug = $slug ORDER BY g.slug"""
      .query[GoalRow]
      .run()
      .toList
      .map(_.toDto)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def exists(slug: domain.automation.Goal.Slug)(using DbCon): Boolean =
    (sql"SELECT 1 FROM goals WHERE slug = $slug".query[Int].run().nonEmpty)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def put(slug: domain.automation.Goal.Slug, in: Goal.Put)(using
      DbCon
  )(using
      Creator.New,
      CreatedAt
  ): Either[Api.Error, Unit] =
    periodOf(slug, in).map(putIn(slug, in, _))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def createIn(slug: domain.automation.Goal.Slug, in: Goal.Put)(using
      DbCon
  )(using creator: Creator.New, at: CreatedAt): Either[Api.Error, Unit] =
    periodOf(slug, in).flatMap { period =>
      val conflict = Api.Error(Problem.Conflict.AlreadyExists(Problem.TypeName.of(Goal.Slug), Problem.Raw.of(slug)))
      renamedTo(slug) match
        case Some(to) =>
          Left(
            Api.Error(
              Problem.Conflict.Aliased(Problem.TypeName.of(Goal.Slug), Problem.Raw.of(slug), Problem.Raw.of(to))
            )
          )
        case None =>
          val made =
            sql"""INSERT INTO goals (slug, title, status, notes, tags, regions, period, parent_slug, updated_at, creator,
                                     created_at)
                  VALUES ($slug, ${in.title}, ${in.status}, ${in.notes},
                          ${in.tags}::text[], ${in.regions}::text[],
                          $period::int8range, ${in.parentSlug}, now(), ${StoredCreator.column(creator)}::jsonb,
                          $at::timestamptz)
                  ON CONFLICT (slug) DO NOTHING""".update.run()
          Either.cond(made > 0, (), conflict)
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def periodOf(slug: domain.automation.Goal.Slug, in: Goal.Put): Either[Api.Error, Option[String]] =
    RangeSql
      .merge(
        (None, None),
        in.periodStart.map(y => y),
        in.periodEnd.map(y => y),
        s"goal '${slug.value}'"
      )
      .getOrElse(Right((None, None)))
      .map((s, e) => RangeSql.literal(s, e))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def putIn(slug: domain.automation.Goal.Slug, in: Goal.Put, period: Option[String])(using
      DbCon
  )(using creator: Creator.New, at: CreatedAt): Unit =
    sql"""INSERT INTO goals (slug, title, status, notes, tags, regions, period, parent_slug, updated_at, creator,
                             created_at)
          VALUES ($slug, ${in.title}, ${in.status}, ${in.notes},
                  ${in.tags}::text[], ${in.regions}::text[],
                  $period::int8range, ${in.parentSlug}, now(), ${StoredCreator.column(creator)}::jsonb,
                  $at::timestamptz)
          ON CONFLICT (slug) DO UPDATE SET
            title = EXCLUDED.title, status = EXCLUDED.status, notes = EXCLUDED.notes,
            tags = EXCLUDED.tags, regions = EXCLUDED.regions, period = EXCLUDED.period,
            parent_slug = EXCLUDED.parent_slug, updated_at = now()""".update.run()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def patchIn(slug: domain.automation.Goal.Slug, p: Goal.Patch)(using DbCon): Either[Api.Error, Unit] =
    locally:
      val exists = sql"SELECT 1 FROM goals WHERE slug = $slug".query[Int].run().nonEmpty
      if !exists then
        Left(
          Api.Error(
            Problem.NotFound.Entity(Problem.TypeName.of(Goal.Slug), Problem.Raw(s"${slug.value}")),
            Some(Api.Error.Code(Write.CodeNotFound))
          )
        )
      else
        p.title.foreach(v =>
          Unused(sql"UPDATE goals SET title = $v, updated_at = now() WHERE slug = $slug".update.run(), Unused.Why.Held)
        )
        p.status.foreach(v =>
          Unused(sql"UPDATE goals SET status = $v, updated_at = now() WHERE slug = $slug".update.run(), Unused.Why.Held)
        )
        p.notes.foreach(v =>
          Unused(sql"UPDATE goals SET notes = $v, updated_at = now() WHERE slug = $slug".update.run(), Unused.Why.Held)
        )
        p.tags.foreach { v =>
          Unused(
            sql"""UPDATE goals SET tags = $v::text[],
                updated_at = now() WHERE slug = $slug""".update.run(),
            Unused.Why.Held
          )
        }
        p.regions.foreach { v =>
          Unused(
            sql"""UPDATE goals SET regions = $v::text[],
                updated_at = now() WHERE slug = $slug""".update.run(),
            Unused.Why.Held
          )
        }
        p.parentSlug.foreach(v =>
          Unused(
            sql"UPDATE goals SET parent_slug = $v, updated_at = now() WHERE slug = $slug".update.run(),
            Unused.Why.Held
          )
        )
        p.budgetUsd.foreach { v =>
          val usd = Option.when(v.value > 0)(BigDecimal(v.value))
          Unused(
            sql"UPDATE goals SET budget_usd = $usd, updated_at = now() WHERE slug = $slug".update.run(),
            Unused.Why.Held
          )
        }
        val storedRaw = sql"SELECT ${RangeSql.cols(sql"period")} FROM goals WHERE slug = $slug"
          .query[(Option[Long], Option[Long])]
          .run()
          .head
        val stored = (storedRaw._1.map(DeepTime.SignedYear(_)), storedRaw._2.map(DeepTime.SignedYear(_)))
        RangeSql
          .merge(
            stored,
            p.periodStart.map(y => y),
            p.periodEnd.map(y => y),
            s"goal '${slug.value}'"
          )
          .getOrElse(Right(stored))
          .map { (s, e) =>
            if (s, e) != stored then
              val range = RangeSql.literal(s, e)
              sql"UPDATE goals SET period = $range::int8range, updated_at = now() WHERE slug = $slug".update.run()
          }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private[histmersion] def renameIn(
      oldSlug: domain.automation.Goal.Slug,
      newSlug: domain.automation.Goal.Slug
  )(using DbCon): Either[Api.Error, Unit] =
    def exists(s: domain.automation.Goal.Slug) =
      sql"SELECT 1 FROM goals WHERE slug = $s".query[Int].run().nonEmpty
    val aliasOf = sql"SELECT goal_slug FROM goal_aliases WHERE alias = $newSlug"
      .query[String]
      .run()
      .headOption
      .map(domain.automation.Goal.Slug.assume(_))
    if !exists(oldSlug) then
      Left(
        Api.Error(
          Problem.NotFound.Entity(Problem.TypeName.of(Goal.Slug), Problem.Raw(s"${oldSlug.value}")),
          Some(Api.Error.Code(Write.CodeNotFound))
        )
      )
    else if exists(newSlug) then
      Left(
        Api.Error(
          Problem.Conflict.AlreadyExists(Problem.TypeName.of(Goal.Slug), Problem.Raw.of(newSlug)),
          Some(Api.Error.Code(Write.CodeInvalid))
        )
      )
    else if aliasOf.exists(_ != oldSlug) then
      Left(
        Api.Error(
          Problem.Conflict.Aliased(
            Problem.TypeName.of(Goal.Slug),
            Problem.Raw.of(newSlug),
            Problem.Raw.of(aliasOf.get)
          ),
          Some(Api.Error.Code(Write.CodeInvalid))
        )
      )
    else
      Unused(sql"DELETE FROM goal_aliases WHERE alias = $newSlug".update.run(), Unused.Why.Idempotent)
      Unused(sql"UPDATE goals SET slug = $newSlug WHERE slug = $oldSlug".update.run(), Unused.Why.Held)
      sql"""INSERT INTO goal_aliases (alias, goal_slug) VALUES ($oldSlug, $newSlug)
            ON CONFLICT (alias) DO UPDATE SET goal_slug = EXCLUDED.goal_slug""".update.run()
      Right(())

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def renamedTo(
      slug: domain.automation.Goal.Slug
  )(using DbCon): Option[domain.automation.Goal.Slug] =
    GoalAliasTable.table
      .renamedToIn(AliasTable.Id(slug.value))
      .map(id => domain.automation.Goal.Slug.assume(id.value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def deleteIn(slug: domain.automation.Goal.Slug)(using DbCon): Boolean =
    sql"DELETE FROM goals WHERE slug = $slug".update.run() > 0
