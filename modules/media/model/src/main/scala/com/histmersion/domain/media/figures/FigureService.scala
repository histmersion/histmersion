package com.histmersion
package domain.media.figures

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.Licence
import domain.media.MediaState
import domain.media.assets.{Asset, Name}
import kernel.Newtype
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

trait FigureService:
  def countLicences(): Either[Problems, FigureService.Report]
  def fillLicences(mode: FigureService.Mode, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, FigureService.Report]

object FigureService:
  enum Mode derives CanEqual:
    case Preview, Apply

  enum Problem extends KernelProblem derives CanEqual:
    case Changed
    def outcome: Outcome = Outcome.Conflict

  final case class SourceLicence(source: Asset.Source, licence: Licence.Statement)
  final case class Candidate(uid: Id[Asset], source: Asset.Source, revision: Revision[Asset])
  final case class Fill(candidate: Candidate, licence: Licence.Statement)
  final case class Tally(source: Asset.Source, count: Count)
  final case class Report(candidates: Count, updated: Count, mode: Mode, bySource: Vector[Tally])

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[figures] def of(size: Int): Count = carry(size)
    private[figures] def add(left: Count, right: Count): Count = carry(unwrap(left) + unwrap(right))
    private[figures] def precedes(left: Count, right: Count): Boolean = unwrap(left) > unwrap(right)

  trait Sources:
    def licences(using ReadTx): Either[Problems, Vector[SourceLicence]]
    def locked(using WriteTx): Either[Problems, Vector[SourceLicence]]

  trait Repository:
    def blank(using ReadTx): Either[Problems, Vector[Candidate]]
    def locked(using WriteTx): Either[Problems, Vector[Candidate]]
    def fill(changes: Vector[Fill], at: Asset.Time)(using WriteTx): Either[Problems, Unit]

  trait Memory[S]:
    def media(state: S): MediaState
    def updated(state: S, media: MediaState): S
    def licences(state: S): Vector[SourceLicence]

  def apply(transactor: Transactor, repository: Repository, sources: Sources, clock: Clock): FigureService =
    Implementation(transactor, repository, sources, clock)

  private def plan(candidates: Vector[Candidate], sources: Vector[SourceLicence]): Vector[Fill] =
    val licences = sources.flatMap(source => Licence.Statement.inherited(source.licence).map(source.source -> _)).toMap
    candidates.flatMap(candidate => licences.get(candidate.source).map(Fill(candidate, _)))

  private def report(changes: Vector[Fill], mode: Mode): Report =
    val tallies =
      changes
        .groupMapReduce(_.candidate.source)(_ => Count(1))((left, right) => Count.add(left = left, right = right))
        .toVector
        .map { case (source, count) => Tally(source, count) }
    val order = Name.ordered(tallies.map(tally => Name.lift.carried(tally.source))).zipWithIndex.toMap
    val bySource = tallies.sortWith { (left, right) =>
      if left.count == right.count then order(Name.lift.carried(left.source)) < order(Name.lift.carried(right.source))
      else Count.precedes(left = left.count, right = right.count)
    }
    Report(
      candidates = Count.of(changes.size),
      updated = if mode == Mode.Apply then Count.of(changes.size) else Count(0),
      mode = mode,
      bySource = bySource
    )

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Sources,
      clock: Clock
  ) extends FigureService:
    def countLicences(): Either[Problems, Report] = transactor.read {
      for
        licences <- sources.licences
        candidates <- repository.blank
      yield report(plan(candidates, licences), Mode.Preview)
    }

    def fillLicences(mode: Mode, creator: Creator)(using Granted.MediaWrite): Either[Problems, Report] = mode match
      case Mode.Preview => countLicences()
      case Mode.Apply   =>
        val at = Asset.Time.of(clock)
        transactor.write {
          for
            licences <- sources.locked
            candidates <- repository.locked
            changes = plan(candidates, licences)
            _ <- repository.fill(changes, at)
          yield report(changes, mode)
        }

  final class InMemory[S](state: SharedState[S], memory: Memory[S], clock: Clock) extends FigureService:
    private def planned(current: S): Vector[Fill] =
      val candidates = memory.media(current).assets.values.toVector.flatMap { asset =>
        asset.origin match
          case Asset.Origin.Source(source, _, _)
              if asset.rights.statement.flatMap(Licence.Statement.inherited).isEmpty =>
            Vector(Candidate(asset.uid, source, asset.revision))
          case Asset.Origin.Source(_, _, _) | Asset.Origin.Provider(_, _, _, _) => Vector.empty
      }
      val sources =
        Name.ordered(candidates.map(candidate => Name.lift.carried(candidate.source)).distinct).zipWithIndex.toMap
      val ordered = candidates.sortWith { (left, right) =>
        if left.source == right.source then left.uid.precedes(right.uid)
        else sources(Name.lift.carried(left.source)) < sources(Name.lift.carried(right.source))
      }
      plan(ordered, memory.licences(current))

    def countLicences(): Either[Problems, Report] = state.readOnly(Right(report(planned(state.get()), Mode.Preview)))

    def fillLicences(mode: Mode, creator: Creator)(using Granted.MediaWrite): Either[Problems, Report] = mode match
      case Mode.Preview => countLicences()
      case Mode.Apply   =>
        val offered = Asset.Time.of(clock)
        state.atomically {
          val current = state.get()
          val changes = planned(current)
          val media = memory.media(current)
          val licences = changes.map(change => change.candidate.uid -> change.licence).toMap
          val assets = media.assets.map { (uid, asset) =>
            uid -> licences
              .get(uid)
              .fold(asset)(licence =>
                val at = Asset.Time.advanced(stored = asset.provenance.updated, offered = offered)
                asset
                  .modify(_.rights.statement)
                  .setTo(Some(licence))
                  .modify(_.revision)
                  .setTo(Asset.revision(at))
                  .modify(_.provenance.updated)
                  .setTo(at)
              )
          }
          state.set(memory.updated(current, media.modify(_.assets).setTo(assets)))
          Right(report(changes, mode))
        }
