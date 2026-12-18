package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.media.assets.Asset
import domain.media.links.MediaReferences
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

import java.time.Clock

sealed trait MediaReferrer extends Source.Referrer:
  def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
    Source.Referrer.unrecorded

object MediaReferrer:
  def apply(references: MediaReferences, clock: Clock): MediaReferrer = Implementation(references, clock)

  private def reported(report: MediaReferences.Report): Deletion.Report = Deletion.Report.counted(
    Vector(
      Deletion.Count(Deletion.Part.Assets, Deletion.Rows.lift.carried(report.assets)),
      Deletion.Count(Deletion.Part.AssetLinks, Deletion.Rows.lift.carried(report.owned)),
      Deletion.Count(Deletion.Part.AssetLinksTo, Deletion.Rows.lift.carried(report.incoming))
    )
  )

  private def renamed(result: MediaReferences.Renamed): Source.Referrer.Renamed = Source.Referrer.Renamed(
    columns = Vector(
      Source.Referrer
        .Column(Source.Referrer.Table("asset_links.target_id (finding)"), Rename.Count.lift.carried(result.findings)),
      Source.Referrer
        .Column(Source.Referrer.Table("asset_links.target_id (source)"), Rename.Count.lift.carried(result.sources))
    ).filter(_.rows != Rename.Count.zero),
    texts = Vector.empty
  )

  final private class Implementation(references: MediaReferences, clock: Clock) extends MediaReferrer:
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      references
        .renamed(
          from = Asset.Source.lift.carried(rename.from),
          to = Asset.Source.lift.carried(rename.to),
          at = Asset.Time.of(clock)
        )
        .map(MediaReferrer.renamed)

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] =
      references
        .report(Asset.Source.lift.carried(source.citekey), keys.map(Asset.Source.lift.carried(_)).toSet)
        .map(reported)

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      references.deleting(
        Asset.Source.lift.carried(source.citekey),
        keys.map(Asset.Source.lift.carried(_)).toSet,
        Asset.Time.of(clock)
      )

  final class InMemory(state: SharedState[LibraryState], clock: Clock) extends MediaReferrer, Source.Referrer.Held:
    def saved: Source.Referrer.Saved = Unchanged
    override def updated(update: Source.Referrer.Update): LibraryState = update match
      case Source.Referrer.Update.Rekeyed(current, rename) =>
        current
          .modify(_.media)
          .using(
            _.renamed(
              from = Asset.Source.lift.carried(rename.from),
              to = Asset.Source.lift.carried(rename.to),
              at = Asset.Time.of(clock)
            )
          )
      case Source.Referrer.Update.Removed(current, source, keys) =>
        current
          .modify(_.media)
          .using(
            _.deleting(
              source = Asset.Source.lift.carried(source.citekey),
              keys = keys.map(Asset.Source.lift.carried(_)).toSet,
              at = Asset.Time.of(clock)
            )
          )
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] =
      Right(MediaReferrer.renamed(state.get().media.renaming(Asset.Source.lift.carried(rename.from))))
    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] =
      Right(
        reported(
          state
            .get()
            .media
            .report(Asset.Source.lift.carried(source.citekey), keys.map(Asset.Source.lift.carried(_)).toSet)
        )
      )
    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      Right(())

  private object Unchanged extends Source.Referrer.Saved:
    def restore(): Unit = ()
