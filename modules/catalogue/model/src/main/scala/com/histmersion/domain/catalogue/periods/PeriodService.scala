package com.histmersion
package domain.catalogue.periods

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}

import scala.annotation.tailrec

trait PeriodService:
  def get(id: HistoricalPeriod.Id)(using Granted.CatalogueRead): Either[Problems, HistoricalPeriod]
  def children(id: HistoricalPeriod.Id)(using Granted.CatalogueRead): Either[Problems, Vector[HistoricalPeriod]]
  def search(asked: PeriodSearch)(using Granted.CatalogueRead): Either[Problems, Vector[HistoricalPeriod]]
  def placement(
      ids: Vector[HistoricalPeriod.Id]
  ): Either[Problems, Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]]]
  def presetCount: Either[Problems, PeriodService.Count]
  def figures: Either[Problems, PeriodService.Figures]
  def write(rows: Vector[HistoricalPeriod], dataset: Dataset)(using
      Creator
  )(using Granted.CatalogueWrite): Either[Problems, PeriodService.Count]
  def retainPresets(ids: Vector[HistoricalPeriod.Id])(using
      Granted.CatalogueWrite
  ): Either[Problems, PeriodService.Count]
  def deleteSeedExcept(ids: Vector[HistoricalPeriod.Id])(using
      Granted.CatalogueWrite
  ): Either[Problems, PeriodService.Count]
  def seedVersion(name: PeriodService.SeedName): Either[Problems, Option[PeriodService.SeedVersion]]
  def setSeedVersion(name: PeriodService.SeedName, version: PeriodService.SeedVersion)(using
      Granted.CatalogueWrite
  ): Either[Problems, Unit]

object PeriodService:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(rows: Vector[?]): Count = carry(rows.size)

    private[periods] def counted(raw: Int): Count = carry(raw)

  final case class Figures(periods: Figure.Count, presets: Figure.Count) derives CanEqual

  type SeedName = SeedName.T
  object SeedName extends Newtype[String, Pure]

  type SeedVersion = SeedVersion.T
  object SeedVersion extends Newtype[Int, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[periods] def of(clock: Clock): Time = carry(clock.instant())

  final case class Site(clock: Clock, identity: Option[Site.Identity] = None):
    def marked(period: HistoricalPeriod, dataset: Dataset)(using creator: Creator): StoredPeriod =
      val mark = identity.map(here =>
        Carried.Mark(here.ids.next[Record](), here.origin, Bundle.Time.lift.carried(Time.of(clock)), creator)
      )
      StoredPeriod(period, dataset, mark)

  object Site:
    final case class Identity(ids: IdSource, origin: Id[Origin])

  final case class State(periods: Vector[StoredPeriod], seedVersions: Map[SeedName, SeedVersion])

  trait Repository:
    def get(id: HistoricalPeriod.Id)(using ReadTx): Either[Problems, Option[HistoricalPeriod]]
    def children(id: HistoricalPeriod.Id)(using ReadTx): Either[Problems, Vector[HistoricalPeriod]]
    def search(asked: PeriodSearch)(using ReadTx): Either[Problems, Vector[HistoricalPeriod]]
    def placement(ids: Vector[HistoricalPeriod.Id])(using
        ReadTx
    ): Either[Problems, Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]]]
    def presetCount(using ReadTx): Either[Problems, Count]
    def figures(using ReadTx): Either[Problems, Figures]
    def write(rows: Vector[StoredPeriod], at: Time)(using WriteTx)(using Creator): Either[Problems, Count]
    def retainPresets(ids: Vector[HistoricalPeriod.Id])(using WriteTx): Either[Problems, Count]
    def deleteSeedExcept(ids: Vector[HistoricalPeriod.Id])(using WriteTx): Either[Problems, Count]
    def seedVersion(name: SeedName)(using ReadTx): Either[Problems, Option[SeedVersion]]
    def setSeedVersion(name: SeedName, version: SeedVersion)(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository, site: Site): PeriodService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def present(id: HistoricalPeriod.Id, found: Option[HistoricalPeriod]): Either[Problems, HistoricalPeriod] =
    found.toRight(NonEmptyVector.one(HistoricalPeriod.Problem.Missing(id)))

  private def orphans(
      rows: Vector[HistoricalPeriod],
      stored: Set[HistoricalPeriod.Id]
  ): Vector[HistoricalPeriod.Problem] =
    val start: (Set[HistoricalPeriod.Id], Vector[HistoricalPeriod.Problem]) =
      (stored, Vector.empty[HistoricalPeriod.Problem])
    val (_, problems) = rows.foldLeft(start) {
      (acc: (Set[HistoricalPeriod.Id], Vector[HistoricalPeriod.Problem]), row: HistoricalPeriod) =>
        val known: Set[HistoricalPeriod.Id] = acc._1
        val found: Vector[HistoricalPeriod.Problem] = acc._2
        val refused =
          row.parentId
            .filterNot(known.contains)
            .map(parent => HistoricalPeriod.Problem.Orphaned(row.id, parent))
            .toVector
        (known + row.id, found ++ refused)
    }
    problems

  private def ordered(periods: Vector[HistoricalPeriod]): Vector[HistoricalPeriod] =
    periods.sortWith { (left, right) =>
      val span = summon[Ordering[Option[Year]]].compare(left.period.start, right.period.start)
      val label = HistoricalPeriod.Label.compare(left = left.label, right = right.label)
      if span != 0 then span < 0
      else if label != 0 then label < 0
      else
        HistoricalPeriod.Label.compare(
          left = HistoricalPeriod.Label.lift.carried(left.id),
          right = HistoricalPeriod.Label.lift.carried(right.id)
        ) < 0
    }

  final private class Implementation(transactor: Transactor, repository: Repository, site: Site) extends PeriodService:
    def get(id: HistoricalPeriod.Id)(using grant: Granted.CatalogueRead): Either[Problems, HistoricalPeriod] =
      transactor.read(repository.get(id)).flatMap(found => present(id, found))

    def children(id: HistoricalPeriod.Id)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[HistoricalPeriod]] =
      transactor.read(repository.children(id))

    def search(asked: PeriodSearch)(using grant: Granted.CatalogueRead): Either[Problems, Vector[HistoricalPeriod]] =
      transactor.read(repository.search(asked))

    def placement(
        ids: Vector[HistoricalPeriod.Id]
    ): Either[Problems, Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]]] =
      transactor.read(repository.placement(ids))

    def presetCount: Either[Problems, Count] =
      transactor.read(repository.presetCount)

    def figures: Either[Problems, Figures] = transactor.read(repository.figures)

    def write(rows: Vector[HistoricalPeriod], dataset: Dataset)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Count] =
      val at = Time.of(site.clock)
      transactor.write:
        val parents = rows.flatMap(_.parentId).distinct
        repository.placement(parents).flatMap { existing =>
          NonEmptyVector.from(orphans(rows, existing.keySet)) match
            case Some(problems) => Left(problems)
            case None           => repository.write(rows.map(site.marked(_, dataset)), at)
        }

    def retainPresets(ids: Vector[HistoricalPeriod.Id])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Count] =
      transactor.write(repository.retainPresets(ids))

    def deleteSeedExcept(ids: Vector[HistoricalPeriod.Id])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Count] =
      transactor.write(repository.deleteSeedExcept(ids))

    def seedVersion(name: SeedName): Either[Problems, Option[SeedVersion]] =
      transactor.read(repository.seedVersion(name))

    def setSeedVersion(name: SeedName, version: SeedVersion)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      transactor.write(repository.setSeedVersion(name, version))

  final class InMemory(state: SharedState[State], site: Option[Site] = None) extends PeriodService:
    private def all: Vector[StoredPeriod] = state.get().periods

    private def periods: Vector[HistoricalPeriod] = all.map(_.period)

    def get(id: HistoricalPeriod.Id)(using grant: Granted.CatalogueRead): Either[Problems, HistoricalPeriod] =
      present(id, periods.find(_.id == id))

    def children(id: HistoricalPeriod.Id)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[HistoricalPeriod]] =
      Right(ordered(periods.filter(_.parentId.contains(id))))

    def search(asked: PeriodSearch)(using grant: Granted.CatalogueRead): Either[Problems, Vector[HistoricalPeriod]] =
      Right(ordered(periods.filter(period => PeriodSearch.matches(asked, period))))

    def placement(
        ids: Vector[HistoricalPeriod.Id]
    ): Either[Problems, Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]]] =
      Right(
        all
          .filter(stored => ids.contains(stored.period.id))
          .map(stored => stored.period.id -> stored.period.parentId)
          .toMap
      )

    def presetCount: Either[Problems, Count] =
      Right(Count.of(all.filter(_.period.preset.isDefined)))

    def figures: Either[Problems, Figures] =
      val periods = all
      Right(
        Figures(
          periods = Figure.Count.size(periods),
          presets = Figure.Count.size(periods.filter(_.period.preset.isDefined))
        )
      )

    def write(rows: Vector[HistoricalPeriod], dataset: Dataset)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Count] =
      state.joined {
        NonEmptyVector.from(orphans(rows, periods.map(_.id).toSet)) match
          case Some(problems) => Left(problems)
          case None           =>
            val _ = state.updateAndGet(current => written(current, rows, dataset))
            Right(Count.of(rows))
      }

    def retainPresets(ids: Vector[HistoricalPeriod.Id])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Count] =
      state.joined {
        val lost = all.filter(stored => stored.period.preset.isDefined && !ids.contains(stored.period.id))
        val _ = state.updateAndGet(current => presetsKept(current, ids))
        Right(Count.of(lost))
      }

    def deleteSeedExcept(ids: Vector[HistoricalPeriod.Id])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Count] =
      state.joined {
        val gone = all.filter(stored => stored.dataset == Dataset.Seed && !ids.contains(stored.period.id))
        val goneIds = gone.map(_.period.id).toSet
        val _ = state.updateAndGet(current => seedKept(current, goneIds))
        Right(Count.of(gone))
      }

    def seedVersion(name: SeedName): Either[Problems, Option[SeedVersion]] =
      Right(state.get().seedVersions.get(name))

    def setSeedVersion(name: SeedName, version: SeedVersion)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      state.joined {
        val _ = state.updateAndGet(current => versioned(current, name, version))
        Right(())
      }

    private def written(current: State, rows: Vector[HistoricalPeriod], dataset: Dataset)(using Creator): State =
      current.modify(_.periods).using(upsert(rows, dataset, _))

    private def presetsKept(current: State, ids: Vector[HistoricalPeriod.Id]): State =
      current
        .modify(_.periods)
        .using(
          _.map(stored => if ids.contains(stored.period.id) then stored else stored.modify(_.period.preset).setTo(None))
        )

    private def seedKept(current: State, goneIds: Set[HistoricalPeriod.Id]): State =
      current
        .modify(_.periods)
        .using(
          _.filterNot(stored => goneIds.contains(stored.period.id))
            .map(stored =>
              if stored.period.parentId.exists(goneIds.contains) then stored.modify(_.period.parentId).setTo(None)
              else stored
            )
        )

    private def versioned(current: State, name: SeedName, version: SeedVersion): State =
      current.modify(_.seedVersions).using(_.updated(name, version))

    @tailrec private def upsert(
        rest: Vector[HistoricalPeriod],
        dataset: Dataset,
        held: Vector[StoredPeriod]
    )(using Creator): Vector[StoredPeriod] =
      rest match
        case row +: tail =>
          val at = held.indexWhere(_.period.id == row.id)
          val kept =
            if at < 0 then row
            else row.modify(_.preset).using(_.orElse(held(at).period.preset))
          val offered = site.fold(StoredPeriod(kept, dataset))(_.marked(kept, dataset))
          val stored = if at < 0 then offered
          else
            offered
              .modify(_.mark)
              .using(mark =>
                held(at).mark.fold(mark)(before =>
                  Some(before.modify(_.updated).setTo(mark.fold(before.updated)(_.updated)))
                )
              )
          upsert(
            tail,
            dataset,
            if at < 0 then held :+ stored else held.updated(at, stored)
          )
        case _ => held
