package com.histmersion
package util.data.exchange
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec

import com.histmersion.api.exchange.Bundle

import com.histmersion.util.data.exchange.BundleImport
import com.histmersion.util.data.exchange.BundleEntities
import com.histmersion.util.data.exchange.BundleEntities.BlobUse
import com.histmersion.util.data.{DataOwner, TableName}
import com.histmersion.util.storage.ContentStore

import com.augustnagro.magnum.DbCon
import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait CarriedKind:
  def owner: DataOwner

  def entry: BundleEntry

  def record: Option[Bundle.Kind] = None

  def table: Option[TableName] = None

  def out(scope: BundleScope, files: ContentStore)(using DbCon): CarriedOut

  def into(scope: BundleScope, files: ContentStore)(using DbCon): BundleEntities => BundleEntities

  def blobIn(use: BlobUse, sha256: Sha256, writer: BundleImport.Writer, files: ContentStore): Option[BlobSink] = None

  def rowsIn: List[RowsIn] = Nil

object CarriedKind:
  type OwnedClock = OwnedClock.T
  object OwnedClock extends Newtype[String, Pure]:
    def of[T](stamp: T)(using RefinedType.Mirror[T] { type BaseType = String }): OwnedClock = OwnedClock(s"$stamp")
  type RecordsClock = RecordsClock.T
  object RecordsClock extends Newtype[String, Pure]:
    def of[T](stamp: T)(using RefinedType.Mirror[T] { type BaseType = String }): RecordsClock = RecordsClock(s"$stamp")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def records[A: JsonValueCodec](owner: DataOwner, kind: Bundle.Kind, table: TableName, steps: List[RowsIn])(
      lines: BundleScope => DbCon ?=> List[A]
  )(clock: A => RecordsClock, set: (BundleEntities, List[A]) => BundleEntities): CarriedKind =
    Lines(
      owner,
      BundleEntry(kind.file),
      Some(kind),
      Some(table),
      steps,
      lines,
      a => BundleFormat.stamp(a).line,
      a => Some(CarriedOut.AsOf(clock(a).value)),
      set
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def owned[A: JsonValueCodec](owner: DataOwner, entry: BundleEntry, steps: List[RowsIn])(
      lines: BundleScope => DbCon ?=> List[A]
  )(clock: A => Option[OwnedClock], set: (BundleEntities, List[A]) => BundleEntities): CarriedKind =
    Lines(
      owner,
      entry,
      None,
      None,
      steps,
      lines,
      a => BundleFormat.line(a),
      a => clock(a).map(c => CarriedOut.AsOf(c.value)),
      set
    )

  final private class Lines[A](
      val owner: DataOwner,
      val entry: BundleEntry,
      override val record: Option[Bundle.Kind],
      override val table: Option[TableName],
      override val rowsIn: List[RowsIn],
      lines: BundleScope => DbCon ?=> List[A],
      line: A => String,
      clock: A => Option[CarriedOut.AsOf],
      set: (BundleEntities, List[A]) => BundleEntities
  ) extends CarriedKind:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def out(scope: BundleScope, files: ContentStore)(using DbCon): CarriedOut =
      val as = lines(scope)
      CarriedOut(CarriedOut.Payload(BundleFormat.ndjson(as.map(line))), as.flatMap(clock).maxByOption(_.value))
    def into(scope: BundleScope, files: ContentStore)(using DbCon): BundleEntities => BundleEntities =
      val as = lines(scope)
      es => set(es, as)
