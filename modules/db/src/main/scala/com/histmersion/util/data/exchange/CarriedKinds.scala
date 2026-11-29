package com.histmersion
package util.data.exchange
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.sentence

import com.histmersion.api.exchange.Bundle

import com.histmersion.util.data.exchange.BundleImport
import com.histmersion.util.data.exchange.BundleEntities
import com.histmersion.util.data.exchange.BundleEntities.BlobUse
import com.histmersion.util.data.TableName
import com.histmersion.util.storage.ContentStore

import com.augustnagro.magnum.DbCon
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
final class CarriedKinds private (val inBundleOrder: List[CarriedKind]):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tableOf(kind: Bundle.Kind): TableName =
    inBundleOrder
      .collectFirst { case k if k.record.contains(kind) && k.table.isDefined => k.table.get }
      .getOrElse(throw IllegalStateException(s"no carried kind keeps ${kind.wire} records"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def steps(stage: ImportStage): List[RowsIn] =
    inBundleOrder.flatMap(_.rowsIn).filter(_.stage == stage).sortBy(s => (s.rank.value: Int))

  def entities(scope: BundleScope, files: ContentStore)(using DbCon): BundleEntities =
    @annotation.tailrec
    def loop(rest: List[CarriedKind], acc: BundleEntities): BundleEntities = rest match
      case k :: tail => loop(tail, k.into(scope, files)(acc))
      case Nil       => acc
    loop(inBundleOrder, BundleEntities())

  def sink(use: BlobUse, sha256: Sha256, writer: BundleImport.Writer, files: ContentStore): Option[BlobSink] =
    inBundleOrder.iterator.flatMap(_.blobIn(use, sha256, writer, files)).nextOption()

object CarriedKinds:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(kinds: List[CarriedKind]): Either[List[Problem], CarriedKinds] =
    val entries = kinds.map(_.entry.value)
    def entry(e: String, fault: Problem.Io.Fault): Problem =
      Problem.Io.Entry(Problem.Io.Format.Bundle, Problem.Io.Path(e), fault)
    val missing = Bundle.Files.all.filterNot(entries.contains).map(entry(_, Problem.Io.Fault.Missing))
    val twice = entries.diff(entries.distinct).distinct.map(entry(_, Problem.Io.Fault.Repeated))
    val unknown = entries.filterNot(Bundle.Files.all.contains).map(entry(_, Problem.Io.Fault.Foreign))
    val problems = missing ++ twice ++ unknown
    Either.cond(
      problems.isEmpty,
      new CarriedKinds(kinds.sortBy(k => Bundle.Files.all.indexOf(k.entry.value))),
      problems
    )

  def apply(kinds: List[CarriedKind]): CarriedKinds =
    of(kinds).fold(ps => throw IllegalStateException(ps.map(_.sentence).mkString("; ")), identity)
