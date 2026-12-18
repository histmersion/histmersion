package com.histmersion
package domain.library.sources

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey

final class AttestationSourceReferrer(references: Attestation.SourceReferences) extends Source.Referrer:
  def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
      WriteTx
  ): Either[Problems, Source.Referrer.Renamed] =
    references
      .renamed(from = Event.Citekey.lift.carried(rename.from), to = Event.Citekey.lift.carried(rename.to))
      .map(found =>
        Source.Referrer.Renamed(
          columns = Vector(
            Source.Referrer.Column(
              table = Source.Referrer.Table("attestations.target_id (finding)"),
              rows = Rename.Count.lift.carried(found.findings)
            ),
            Source.Referrer.Column(
              table = Source.Referrer.Table("attestations.target_id (edge, event_dating)"),
              rows = Rename.Count.lift.carried(found.embedded)
            )
          ).filter(_.rows != Rename.Count.zero),
          texts = Vector.empty
        )
      )

  def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
      ReadTx
  ): Either[Problems, Deletion.Report] =
    references
      .counted(Event.Citekey.lift.carried(source.citekey))
      .map(found =>
        Deletion.Report.counted(
          Vector(
            Deletion.Count(part = Deletion.Part.Attestations, rows = Deletion.Rows.lift.carried(found.own)),
            Deletion.Count(part = Deletion.Part.AttestationsOf, rows = Deletion.Rows.lift.carried(found.pointing))
          )
        )
      )

  def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
    references.deleting(Event.Citekey.lift.carried(source.citekey))

  def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
    Source.Referrer.unrecorded

object AttestationSourceReferrer:
  final class Held(references: Attestation.SourceReferences.InMemory) extends Source.Referrer.Held:
    private val plain = AttestationSourceReferrer(references)

    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] = plain.renamed(rename, shorts, creator)

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = plain.report(source, keys, shorts)

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      plain.deleting(source, keys)

    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      plain.recorded(deletion)

    def saved: Source.Referrer.Saved =
      val kept = references.kept
      () => kept.restore()
