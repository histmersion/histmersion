package com.histmersion
package util.data.exchange
import com.histmersion.util.nonempty.NonEmptyVector

import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.{sentence, sentences}

import com.histmersion.config.*
import com.histmersion.domain.*

import com.augustnagro.magnum.*
import java.util.UUID
import javax.sql.DataSource
import com.histmersion.util.data.exchange.{
  BundleFormat,
  BundleImporter,
  BundlePlan,
  BundleSql,
  CarriedKinds,
  ImportAbort,
  ImportOptions,
  MergeRepo,
  MergeRuleSet
}
import com.histmersion.util.data.exchange.BundlePlan.Decision
import com.histmersion.util.storage.{ByteSource, ContentStore}
import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.util.data.exchange.Bundle
import com.histmersion.api.Api
import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.Unused
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@atBoundary(BoundaryKind.Sql, "writes a bundle's records into the database")
object BundleImport:
  export com.histmersion.util.data.exchange.ImportOptions as Options

  val DeletedRev: BundlePlan.Rev = BundlePlan.Rev(BundlePlan.DeletedRev)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def importing(on: MergeRepo.Importing)(using DbCon): Unit = MergeRepo.importing(on)

  final class Once[A](val make: Writer => A)

  final class Writer(
      val es: BundleEntities,
      decided: List[MergePlanner.Row],
      decisionOf: Map[UUID, Decision],
      val writes: UUID => Boolean,
      val local: BundleEntities,
      skipAliases: Set[Citekey],
      val merged: MergePlanner.Apply,
      val opts: Options,
      kinds: CarriedKinds,
      val at: CreatedAt
  )(using
      val transaction: DbCon
  ):

    private def decision(u: UUID): Option[Decision] = decisionOf.get(u)

    def inserts(u: UUID): Boolean = decision(u).contains(Decision.Insert)

    def skipsAlias(alias: Citekey): Boolean = skipAliases(alias)

    def citekeyOf(u: UUID): Citekey =
      sql"SELECT citekey FROM sources WHERE uid = $u".query[Citekey].run().head

    def citekeyHere(u: UUID): Option[Citekey] =
      sql"SELECT citekey FROM sources WHERE uid = $u".query[Citekey].run().headOption

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def targetLabel(tt: Writer.TargetType, tid: Writer.TargetId, tuid: Option[UUID]): Writer.TargetId =
      tuid
        .flatMap { u =>
          val q = tt.value match
            case "finding" => Some(sql"SELECT id FROM findings WHERE uid = $u")
            case "source"  => Some(sql"SELECT citekey FROM sources WHERE uid = $u")
            case "article" => Some(sql"SELECT slug FROM articles WHERE uid = $u")
            case "event"   => Some(sql"SELECT id FROM events WHERE uid = $u")
            case _         => None
          q.flatMap(_.query[Writer.TargetId].run().headOption)
        }
        .getOrElse(tid)

    def asLocal(work: => Unit): Unit =
      importing(MergeRepo.Importing.Merging)
      work
      importing(MergeRepo.Importing.Importing)

    private val sourcesTouched = scala.collection.mutable.LinkedHashSet.empty[UUID]
    private val sourcesInserted = scala.collection.mutable.LinkedHashSet.empty[UUID]
    private val computed = scala.collection.mutable.Map.empty[Once[?], Any]

    def touchSource(u: UUID): Unit = sourcesTouched += u

    def touchedSources: List[UUID] = sourcesTouched.toList

    def insertSource(u: UUID): Unit = sourcesInserted += u

    def insertedSources: List[UUID] = sourcesInserted.toList

    def once[A](o: Once[A]): A = computed.getOrElseUpdate(o, o.make(this)).asInstanceOf[A]

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    @tolerated(LintRule.G58Raw, "pending G58 (SQL text only through the codecs)")
    def tombstones(): Unit =
      val tombs = es.tombstones.map(t => t.uid -> t).toMap
      decided
        .filter(d => d.tombstone.tombstone && (d.decision == Decision.Delete || d.decision == Decision.RecordTombstone))
        .foreach { d =>
          val t = tombs(d.uid)
          if d.decision == Decision.Delete then
            val table = kinds.tableOf(t.kind).value
            Unused(
              sql"DELETE FROM ${SqlLiteral(table)} WHERE uid = ${t.uid.toString}::uuid".update.run(),
              Unused.Why.Idempotent
            )
          sql"""INSERT INTO tombstones (uid, kind, origin, deleted_at)
                VALUES (${t.uid}, ${t.kind.wire}, ${t.origin}, ${t.deletedAt}::timestamptz)
                ON CONFLICT (uid) DO UPDATE SET deleted_at = EXCLUDED.deleted_at""".update.run()
        }

    def followRenames[A, L](
        lines: List[A],
        uid: A => UUID,
        label: A => L,
        localLabel: Map[UUID, L],
        what: PlanQuestions.LabelTakenWhat
    )(rename: (L, L) => Either[Api.Error, ?]): Unit =
      lines.filter(a => writes(uid(a))).foreach { a =>
        localLabel.get(uid(a)).filter(old => !old.equals(label(a))).foreach { old =>
          importing(MergeRepo.Importing.Merging)
          rename(old, label(a)).left
            .foreach(e => throw ImportAbort(NonEmptyVector.toVector(e.problems).toList))
          importing(MergeRepo.Importing.Importing)
        }
      }

  object Writer:
    type TargetId = TargetId.T
    @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
    object TargetId extends Newtype[String, Pure]
    type TargetType = TargetType.T
    @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
    object TargetType extends Newtype[String, Pure]
