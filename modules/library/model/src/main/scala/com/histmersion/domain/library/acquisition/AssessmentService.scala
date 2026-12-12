package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, Transactor, WriteTx}
import com.histmersion.domain.kernel.grant.{Granted, Permission}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.SourceService
import com.histmersion.util.runtime.Serial
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait AssessmentService:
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

object AssessmentService:
  trait Repository:
    def mirrored()(using ReadTx): Either[Problems, Retraction.Count]
    def noticed(doi: Work.Doi)(using ReadTx): Either[Problems, Vector[Assessment.Notice]]
    def recorded(citekey: Citekey)(using ReadTx): Either[Problems, Option[Assessment.Recorded]]
    def mirror(rows: Vector[Retraction])(using WriteTx): Either[Problems, Retraction.Count]
    def record(record: Assessment.Record, creator: Creator, checked: Assessment.Checked)(using
        WriteTx
    ): Either[Problems, Assessment.Checked]

  final case class State(
      retractions: Map[Work.Doi, Assessment.Notice],
      recorded: Map[Citekey, (Assessment.Recorded, Creator)]
  )
  object State:
    def empty: State = State(Map.empty, Map.empty)

  def apply(transactor: Transactor, repository: Repository, clock: Clock): AssessmentService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock)
      extends AssessmentService:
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

  final class InMemory(state: AtomicReference[State], sources: SourceService, clock: Clock) extends AssessmentService:
    private val serial = Serial()
    def mirrored()(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Retraction.Count] =
      serial(Right(Retraction.Count.of(state.get().retractions.toVector.map((doi, notice) => Retraction(doi, notice)))))
    def noticed(doi: Work.Doi)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Assessment.Notice]] = serial(Right(state.get().retractions.get(doi).toVector))
    def recorded(citekey: Citekey)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Option[Assessment.Recorded]] = serial(Right(state.get().recorded.get(citekey).map(_._1)))
    def mirror(rows: Vector[Retraction])(using Granted.LibraryWrite): Either[Problems, Retraction.Count] = serial {
      val mirrored = rows.map(row => row.doi -> row.notice).toMap
      val before = state.get()
      state.set(State(mirrored, before.recorded))
      Right(Retraction.Count.of(mirrored.toVector.map((doi, notice) => Retraction(doi, notice))))
    }
    def record(record: Assessment.Record, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Assessment.Checked] = serial {
      sources.get(record.citekey).map { _ =>
        val checked = Assessment.Checked.of(clock)
        val before = state.get()
        val kept = before.recorded.get(record.citekey).fold(creator)(_._2)
        state.set(
          State(
            before.retractions,
            before.recorded.updated(record.citekey, (Assessment.Recorded(record, checked), kept))
          )
        )
        checked
      }
    }
