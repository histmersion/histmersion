package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Source, SourceService}
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector
import util.runtime.Serial

import hearth.kindlings.optics.syntax.*

import java.time.Clock

trait AssessmentService:
  def carried(source: Source)(using ReadTx): Either[Problems, Option[Assessment.Recorded]]
  def changed(since: Option[Bundle.Time], after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]]
  def mirrored()(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Retraction.Count]
  def noticed(doi: Work.Doi)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Vector[Assessment.Notice]]
  def recorded(citekey: Citekey)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Option[Assessment.Recorded]]
  def mirror(rows: Vector[Retraction])(using Granted.LibraryWrite): Either[Problems, Retraction.Count]
  def record(record: Assessment.Record, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Assessment.Checked]
  def imported(record: Assessment.Record, checked: Assessment.Checked, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]

object AssessmentService:
  trait Repository:
    def mirrored()(using ReadTx): Either[Problems, Retraction.Count]
    def noticed(doi: Work.Doi)(using ReadTx): Either[Problems, Vector[Assessment.Notice]]
    def recorded(citekey: Citekey)(using ReadTx): Either[Problems, Option[Assessment.Recorded]]
    def changed(since: Option[Bundle.Time], after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]]
    def mirror(rows: Vector[Retraction])(using WriteTx): Either[Problems, Retraction.Count]
    def record(record: Assessment.Record, creator: Creator, checked: Assessment.Checked)(using
        WriteTx
    ): Either[Problems, Assessment.Checked]

  final case class State(
      retractions: Map[Work.Doi, Assessment.Notice],
      recorded: Map[Id[Record], (Assessment.Recorded, Creator)]
  )
  object State:
    def empty: State = State(Map.empty, Map.empty)

  def apply(transactor: Transactor, repository: Repository, clock: Clock): AssessmentService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock)
      extends AssessmentService:
    def carried(source: Source)(using ReadTx): Either[Problems, Option[Assessment.Recorded]] =
      repository.recorded(source.citekey)
    def changed(since: Option[Bundle.Time], after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]] = repository.changed(since, after, size)
    def mirrored()(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Retraction.Count] =
      transactor.read(repository.mirrored())
    def noticed(doi: Work.Doi)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Assessment.Notice]] = transactor.read(repository.noticed(doi))
    def recorded(citekey: Citekey)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Option[Assessment.Recorded]] = transactor.read(repository.recorded(citekey))
    def mirror(rows: Vector[Retraction])(using Granted.LibraryWrite): Either[Problems, Retraction.Count] =
      transactor.write(repository.mirror(rows))
    def record(record: Assessment.Record, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Assessment.Checked] =
      transactor.write(repository.record(record, creator, Assessment.Checked.of(clock)))

    def imported(record: Assessment.Record, checked: Assessment.Checked, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = repository.record(record, creator, checked).map(_ => ())

  final class InMemory(state: SharedState[State], sources: SourceService, clock: Clock) extends AssessmentService:
    private val serial = Serial()
    def carried(source: Source)(using ReadTx): Either[Problems, Option[Assessment.Recorded]] =
      serial(Right(state.get().recorded.get(source.uid).map(_._1.modify(_.record.citekey).setTo(source.citekey))))
    def changed(since: Option[Bundle.Time], after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[(Id[Record], Assessment.Recorded, Creator)]] =
      serial {
        val recorded = state.get().recorded
        sources.known(citekeys = Set.empty, uids = recorded.keySet).map { known =>
          Bundle.PageSize.first(
            size,
            known.sources
              .flatMap(source =>
                recorded
                  .get(source.uid)
                  .map(pair => (source.uid, pair._1.modify(_.record.citekey).setTo(source.citekey), pair._2))
              )
              .filter(found =>
                after.forall(_.precedes(found._1)) &&
                  Bundle.Time.newer(found, Bundle.Time.lift.carried(found._2.checked), since).nonEmpty
              )
              .sortWith((one, other) => one._1.precedes(other._1))
          )
        }
      }
    def mirrored()(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Retraction.Count] =
      serial(
        Right(Retraction.Count.of(state.get().retractions.toVector.map((doi, notice) => Retraction(doi, notice))))
      )
    def noticed(doi: Work.Doi)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Assessment.Notice]] =
      serial(Right(state.get().retractions.get(doi).toVector))
    def recorded(citekey: Citekey)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Option[Assessment.Recorded]] = serial {
      sources.known(citekeys = Set(citekey), uids = Set.empty).map { known =>
        known.sources
          .find(_.citekey == citekey)
          .flatMap(source => state.get().recorded.get(source.uid).map(_._1.modify(_.record.citekey).setTo(citekey)))
      }
    }
    def mirror(rows: Vector[Retraction])(using Granted.LibraryWrite): Either[Problems, Retraction.Count] = state.joined {
      serial {
        val mirrored = rows.map(row => row.doi -> row.notice).toMap
        val before = state.get()
        state.set(State(mirrored, before.recorded))
        Right(Retraction.Count.of(mirrored.toVector.map((doi, notice) => Retraction(doi, notice))))
      }
    }
    def record(record: Assessment.Record, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Assessment.Checked] = recordAt(record, creator, Assessment.Checked.of(clock))

    def imported(record: Assessment.Record, checked: Assessment.Checked, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = recordAt(record, creator, checked).map(_ => ())

    private def recordAt(
        record: Assessment.Record,
        creator: Creator,
        checked: Assessment.Checked
    ): Either[Problems, Assessment.Checked] = state.joined {
      serial {
        sources.get(record.citekey).flatMap { source =>
          if source.citekey != record.citekey then Left(NonEmptyVector.one(Source.Problem.Missing(record.citekey)))
          else
            val before: State = state.get()
            val kept = before.recorded.get(source.uid).fold(creator)(_._2)
            state.set(
              before.modify(_.recorded).using(_.updated(source.uid, (Assessment.Recorded(record, checked), kept)))
            )
            Right(checked)
        }
      }
    }
