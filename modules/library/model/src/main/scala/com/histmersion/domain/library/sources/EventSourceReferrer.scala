package com.histmersion
package domain.library.sources

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey

final class EventSourceReferrer(references: Event.SourceReferences) extends Source.Referrer:
  def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
      WriteTx
  ): Either[Problems, Source.Referrer.Renamed] =
    references
      .renamed(from = Event.Citekey.lift.carried(rename.from), to = Event.Citekey.lift.carried(rename.to))
      .map(found =>
        Source.Referrer.Renamed(
          columns = Vector(
            Source.Referrer.Column(Source.Referrer.Table("events.citekey"), Rename.Count.lift.carried(found.events)),
            Source.Referrer.Column(
              Source.Referrer.Table("event_datings.citekey"),
              Rename.Count.lift.carried(found.datings)
            ),
            Source.Referrer
              .Column(Source.Referrer.Table("event_edges.citekey"), Rename.Count.lift.carried(found.edges)),
            Source.Referrer.Column(
              Source.Referrer.Table("event_participants.citekey"),
              Rename.Count.lift.carried(found.participants)
            )
          ).filter(_.rows != Rename.Count.zero),
          texts = Vector.empty
        )
      )

  def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
      ReadTx
  ): Either[Problems, Deletion.Report] =
    references
      .referring(keys.map(Event.Citekey.lift.carried(_)))
      .map(found =>
        Deletion.Report(
          blockers = found.events.map(event =>
            Deletion.Blocker(
              kind = Deletion.Kind.Event,
              id = Deletion.Id.lift.carried(event.id),
              title = Some(Deletion.Title.lift.carried(event.label))
            )
          ) ++ found.edges.map(edge =>
            Deletion.Blocker(kind = Deletion.Kind.EventEdge, id = Deletion.Id.lift.carried(edge.shown), title = None)
          ) ++ found.participants.map(acting =>
            Deletion.Blocker(
              kind = Deletion.Kind.EventParticipant,
              id = Deletion.Id.lift.carried(acting.event),
              title = Some(Deletion.Title.lift.carried(acting.actor))
            )
          ),
          counts = Deletion.Count.present(
            Vector(Deletion.Count(part = Deletion.Part.EventDatings, rows = Deletion.Rows.lift.carried(found.datings)))
          ),
          coverage = Vector.empty,
          mentions = Vector.empty
        )
      )

  def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
    references.deleting(keys.map(Event.Citekey.lift.carried(_)))

  def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
    Source.Referrer.unrecorded

object EventSourceReferrer:
  final class Held(references: Event.SourceReferences.InMemory) extends Source.Referrer.Held:
    private val plain = EventSourceReferrer(references)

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
