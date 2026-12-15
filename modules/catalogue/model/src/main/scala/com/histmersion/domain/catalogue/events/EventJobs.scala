package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.EventLinkService
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, ZoneOffset}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class EventJobs(
    store: EventImportService,
    catalogues: EventJobs.Catalogues^,
    links: EventLinkService,
    settings: Live[EventJobs.Settings],
    clock: Clock
) extends SharedCapability:
  import EventImportService.{Count, Part}
  import EventJobs.*

  def known(provider: Event.Catalogue): Either[Problems, Event.CatalogueInfo] =
    val configured = settings.current.catalogues
    configured
      .find(info => Event.CatalogueInfo.Id.rawOf(info.id) == Event.Catalogue.rawOf(provider))
      .toRight(
        NonEmptyVector.one(
          Event.Problem.UnknownCatalogue(provider, configured.map(info => Event.Catalogue.lift.carried(info.id)))
        )
      )

  def available(provider: Event.Catalogue): Either[Problems, Catalogues.Description] =
    known(provider).flatMap(_ =>
      catalogues.registered(provider).toRight(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(provider)))
    )

  private def present: Either[Problems, Year] =
    val year = clock.instant().atZone(ZoneOffset.UTC).getYear.toLong
    Year
      .fromLong(year)
      .left
      .map(_ => NonEmptyVector.one(Event.Problem.MalformedYear(Event.Malformed.lifted(year.toString))))

  def run(request: Request, control: Control)(using
      Granted.CatalogueRead,
      Granted.CatalogueWrite
  ): Either[Problems, Outcome[Report]] =
    val current = settings.current
    for
      info <- known(request.provider)
      description <- available(request.provider)
      now <- present
      thresholds = Thresholds.of(request, current)
      query = Catalogues.Query(
        from = request.from,
        to = request.to.getOrElse(current.maxYear),
        area = request.area
      )
      importer = importerOf(request.provider)
      _ <-
        if request.refresh == Refresh.Refresh && request.dryRun == DryRun.Apply then
          store.clearParts(request.provider)(using importer)
        else Right(())
      done <-
        if request.dryRun == DryRun.DryRun then Right(Set.empty[Part])
        else store.partsDone(request.provider).map(Part.within(_, thresholds.scope))
      stored <- store.stored
      kinds <-
        if request.provider == Event.Catalogue.Wikidata && request.dryRun == DryRun.Apply then
          store.storedKinds(request.provider)
        else Right(Map.empty[Event.CatalogueRecord.Key, Event.Kind])
      started = Report.empty(request.provider, request.dryRun, info)
      outcome <- catalogues.parts(request.provider, query) match
        case Left(problems) =>
          Right(Outcome.Finished(started.modify(_.failed).using(_ :+ Report.Failure(None, problems))))
        case Right(parts) =>
          val walk = Walk(
            catalogues = catalogues,
            request = request,
            query = query,
            thresholds = thresholds,
            limits = EventDating.Limits(present = now, floor = description.floor),
            limit = request.limit.getOrElse(current.defaultLimit),
            kinds = kinds,
            each = description.each,
            done = done,
            preRun = stored.map(_.id).toSet,
            importer = importer,
            control = control
          )
          walk.walked(parts.distinct.toList, stored, started).map { (outcome, finished) =>
            val pending =
              if request.dryRun == DryRun.DryRun || description.each == Catalogues.EachImport.EveryPart then Count.zero
              else Count.counted(parts.distinct.count(part => !finished.contains(part)))
            outcome.map(_.modify(_.pending).setTo(pending))
          }
    yield outcome

  final private class Walk(
      catalogues: Catalogues^,
      request: Request,
      query: Catalogues.Query,
      thresholds: Thresholds,
      limits: EventDating.Limits,
      limit: Limit,
      kinds: Map[Event.CatalogueRecord.Key, Event.Kind],
      each: Catalogues.EachImport,
      done: Set[Part],
      preRun: Set[Event.Id],
      importer: Creator,
      control: Control
  )(using Granted.CatalogueWrite)
      extends SharedCapability:
    private def full(report: Report): Boolean = Count.rawOf(report.kept) >= Limit.rawOf(limit)

    private def skipped(part: Part, finished: Set[Part]): Boolean =
      each == Catalogues.EachImport.NewParts && finished.contains(part)

    def walked(
        rest: List[Part],
        known: Vector[EventMerge.Stored],
        report: Report
    ): Either[Problems, (Outcome[Report], Set[Part])] =
      parts(rest, Walked(known, Set.empty, report, done))

    @tailrec
    private def parts(rest: List[Part], at: Walked): Either[Problems, (Outcome[Report], Set[Part])] =
      rest match
        case Nil                                    => Right((Outcome.Finished(at.report), at.read))
        case part :: tail if skipped(part, at.read) => parts(tail, at)
        case part :: tail                           =>
          pages(Some(part), at) match
            case Left(problems)                             => Left(problems)
            case Right((Some(stop), after))                 => Right((Outcome.Stopped(stop, after.report), after.read))
            case Right((None, after)) if full(after.report) => Right((Outcome.Finished(after.report), after.read))
            case Right((None, after))                       => parts(tail, after)

    @tailrec
    private def pages(next: Option[Part], at: Walked): Either[Problems, (Option[Stop], Walked)] =
      next match
        case None                       => Right((None, at))
        case Some(_) if full(at.report) => Right((None, at))
        case Some(part)                 =>
          control.stop match
            case Some(stop) => Right((Some(stop), at))
            case None       =>
              val asked = at.report.modify(_.requests).using(_.more)
              catalogues.read(request.provider, part, query) match
                case Left(problems) =>
                  Right(
                    (
                      None,
                      at.modify(_.report).setTo(asked.modify(_.failed).using(_ :+ Report.Failure(Some(part), problems)))
                    )
                  )
                case Right(page) =>
                  handled(part, page, at.modify(_.report).setTo(asked)) match
                    case Left(problems) => Left(problems)
                    case Right(after)   =>
                      control.progress(Progress.Imported(after.report))
                      val read = after.read + part
                      pages(page.next.filterNot(read.contains), after.modify(_.read).setTo(read))

    private def handled(part: Part, page: Catalogues.Page, at: Walked): Either[Problems, Walked] =
      dated(page.records.toList, Vector.empty).flatMap { records =>
        val report = at.report
        val judged = records.map(record => record -> judge(record))
        val passed = judged.collect { case (record, None) => record }
        val kept = passed.take((Limit.rawOf(limit) - Count.rawOf(report.kept)).max(0))
        val skips =
          judged.collect { case (_, Some(skip)) => skip } ++ Vector.fill(passed.size - kept.size)(Skip.OverLimit)
        val named =
          if request.provider == Event.Catalogue.Wikidata && request.dryRun == DryRun.Apply then
            catalogues.withNames(kept)
          else kept
        val placed = EventMerge.place(named, at.known, thresholds.tolerance)
        val counted = Placements.of(placed, preRun = preRun, seen = at.seen)
        val saved: Either[Problems, Option[EventImportService.Saved]] =
          if request.dryRun == DryRun.DryRun then Right(None)
          else
            store
              .save(
                placed,
                Some(
                  EventImportService.PartRead(
                    request.provider,
                    Part.scoped(part, thresholds.scope),
                    Count.counted(records.size)
                  )
                )
              )(using importer)
              .map(Some(_))
        saved.map { written =>
          val after = report
            .modify(_.records)
            .using(_.plus(Count.counted(records.size)))
            .modify(_.kept)
            .using(_.plus(Count.counted(kept.size)))
            .modify(_.created)
            .using(_.plus(counted.created))
            .modify(_.merged)
            .using(_.plus(counted.merged))
            .modify(_.matched)
            .using(_.plus(counted.matched))
            .modify(_.updated)
            .using(_.plus(written.fold(Count.zero)(_.updated)))
            .modify(_.byKind)
            .using(Tally.added(_, kept.map(record => EventTaxonomy.canonical(record.kind))))
            .modify(_.skipped)
            .using(Tally.added(_, skips))
            .modify(_.matchedEvents)
            .using(events => (events ++ counted.events).distinct.take(Count.rawOf(Report.MatchedListed)))
            .modify(_.parts)
            .using(_.more)
            .modify(_.failed)
            .using(_ ++ page.refused.map(problems => Report.Failure(Some(part), problems)))
            .modify(_.corrections)
            .using(counts => written.fold(counts)(saved => counts.plus(saved.corrections)))
          Walked(
            known = EventJobs.known(at.known, placed),
            seen = counted.seen,
            report = after,
            read = at.read
          )
        }
      }

    @tailrec
    private def dated(
        rest: List[Event.CatalogueRecord],
        done: Vector[Event.CatalogueRecord]
    ): Either[Problems, Vector[Event.CatalogueRecord]] =
      rest match
        case Nil            => Right(done)
        case record :: tail =>
          EventDating.derive(record, limits) match
            case Left(problems) => Left(problems)
            case Right(derived) =>
              val kind = kinds
                .get(derived.key)
                .fold(derived.kind)(stored =>
                  EventJobs.moreSpecific(order = settings.current.kindOrder, stored = stored, read = derived.kind)
                )
              dated(tail, done :+ derived.modify(_.kind).setTo(kind))

    private def judge(record: Event.CatalogueRecord): Option[Skip] =
      val span = record.timeSpan.outer
      val to = query.to
      if span.exists(_._1.rawValue > to.rawValue) then Some(Skip.After(to))
      else
        query.from match
          case Some(from) if span.exists(_._2.rawValue < from.rawValue) => Some(Skip.Before(from))
          case Some(_) | None                                           => thresholds.skip(record)

  def rederive(request: RederiveRequest, control: Control)(using
      Creator
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, RederiveReport] =
    val current = settings.current
    for
      stored <- store.records(request.provider)
      now <- present
      again <- rederived(stored.rows.toList, now, Vector.empty)
      changed = again.filter(changedIn)
      written <-
        if request.dryRun == DryRun.DryRun then Right(Rewritten.none)
        else
          batches(
            again.grouped(Batch.rawOf(current.rederiveBatch).max(1)).toList,
            Count.counted(again.size),
            Rewritten.none,
            control
          )
    yield RederiveReport(
      dryRun = request.dryRun,
      providers =
        request.provider.fold(current.catalogues.map(info => Event.Catalogue.lift.carried(info.id)))(Vector(_)),
      records = Count.counted(again.size),
      changed = Count.counted(changed.size),
      fromRaw = Count.counted(again.count(row => row.before.raw.isDefined && row.source == Rederived.Source.Reread)),
      updated = written.updated,
      before = Tally.of(again.map(row => precisionOf(row.before))),
      after = Tally.of(again.map(row => precisionOf(row.after))),
      offMap = Count.counted(again.count(row => !EventPrecision.mapped(precisionOf(row.after)))),
      examples = changed
        .take(Count.rawOf(RederiveReport.ExamplesListed))
        .map(row =>
          RederiveReport
            .Example(id = row.eventId, before = row.before, after = row.after, precision = precisionOf(row.after))
        ),
      undecodable = stored.undecodable,
      corrections = written.corrections
    )

  private def changedIn(row: Rederived): Boolean =
    (row.before.timeSpan, row.before.central, row.before.plusMinus, row.before.datingMethod, row.before.kind) !=
      (row.after.timeSpan, row.after.central, row.after.plusMinus, row.after.datingMethod, row.after.kind)

  private def precisionOf(record: Event.CatalogueRecord): Event.Precision =
    EventPrecision.of(EventPrecision.uncertainty(record.timeSpan, record.plusMinus))

  @tailrec
  private def rederived(
      rest: List[EventImportService.Records.Row],
      now: Year,
      done: Vector[Rederived]
  ): Either[Problems, Vector[Rederived]] =
    rest match
      case Nil         => Right(done)
      case row :: tail =>
        val reread = catalogues.reread(row.record)
        val floor = catalogues.registered(row.record.provider).flatMap(_.floor)
        EventDating.derive(reread.getOrElse(row.record), EventDating.Limits(present = now, floor = floor)) match
          case Left(problems) => Left(problems)
          case Right(derived) =>
            val kind =
              if row.record.provider == Event.Catalogue.Wikidata then
                EventJobs.moreSpecific(order = settings.current.kindOrder, stored = derived.kind, read = row.kind)
              else derived.kind
            rederived(
              tail,
              now,
              done :+ Rederived(
                eventId = row.eventId,
                before = row.record,
                after = derived.modify(_.kind).setTo(kind),
                source = if reread.isDefined then Rederived.Source.Reread else Rederived.Source.Stored
              )
            )

  @tailrec
  private def batches(rest: List[Vector[Rederived]], total: Count, done: Rewritten, control: Control)(using
      Creator
  )(using Granted.CatalogueWrite): Either[Problems, Rewritten] =
    rest match
      case Nil           => Right(done)
      case batch :: tail =>
        val placed =
          batch.map(row => row.after -> EventMerge.Placement.Existing(row.eventId, EventMerge.Rationale.Rederived))
        store.save(placed, None) match
          case Left(problems) => Left(problems)
          case Right(saved)   =>
            val after = Rewritten(
              rows = done.rows.plus(Count.counted(batch.size)),
              updated = done.updated.plus(saved.updated),
              corrections = done.corrections.plus(saved.corrections)
            )
            control.progress(Progress.Rederived(done = after.rows, total = total))
            batches(tail, total, after, control)

  def candidates(request: CandidatesRequest, control: Control)(using
      Creator
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, Outcome[CandidatesReport]] =
    for
      ids <- links.eventsToCheck(request.selection, request.event, request.limit, request.query)
      report <- checked(
        ids.grouped(Batch.rawOf(settings.current.linksBatch).max(1)).toList,
        Count.counted(ids.size),
        CandidatesReport(events = Count.zero, candidates = Count.zero),
        control
      )
    yield report

  @tailrec
  private def checked(
      rest: List[Vector[Event.Id]],
      total: Count,
      done: CandidatesReport,
      control: Control
  )(using
      Creator
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, Outcome[CandidatesReport]] =
    rest match
      case Nil           => Right(Outcome.Finished(done))
      case batch :: tail =>
        control.stop match
          case Some(stop) => Right(Outcome.Stopped(stop, done))
          case None       =>
            recomputed(batch.toList, done) match
              case Left(problems) => Left(problems)
              case Right(after)   =>
                control.progress(Progress.Checked(report = after, total = total))
                checked(tail, total, after, control)

  @tailrec
  private def recomputed(rest: List[Event.Id], done: CandidatesReport)(using
      Creator
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, CandidatesReport] =
    rest match
      case Nil        => Right(done)
      case id :: tail =>
        links.recompute(id) match
          case Left(problems) => Left(problems)
          case Right(listed)  =>
            recomputed(
              tail,
              CandidatesReport(
                events = done.events.more,
                candidates = done.candidates.plus(Count.counted(listed.candidates.size))
              )
            )

object EventJobs:
  import EventImportService.{Count, Part}

  trait Catalogues extends SharedCapability:
    def registered(provider: Event.Catalogue): Option[Catalogues.Description]
    def parts(provider: Event.Catalogue, query: Catalogues.Query): Either[Problems, Vector[Part]]
    def read(provider: Event.Catalogue, part: Part, query: Catalogues.Query): Either[Problems, Catalogues.Page]
    def reread(record: Event.CatalogueRecord): Option[Event.CatalogueRecord]
    def withNames(records: Vector[Event.CatalogueRecord]): Vector[Event.CatalogueRecord] = records

  object Catalogues:
    enum EachImport derives CanEqual:
      case EveryPart, NewParts

    final case class Description(floor: Option[Year], each: EachImport)

    final case class Query(from: Option[Year], to: Year, area: Option[Event.Query.Area])

    final case class Page(records: Vector[Event.CatalogueRecord], refused: Vector[Problems], next: Option[Part])

    def unregistered: Catalogues = new Catalogues:
      def registered(provider: Event.Catalogue): Option[Description] = None
      def parts(provider: Event.Catalogue, query: Query): Either[Problems, Vector[Part]] =
        Left(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(provider)))
      def read(provider: Event.Catalogue, part: Part, query: Query): Either[Problems, Page] =
        Left(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(provider)))
      def reread(record: Event.CatalogueRecord): Option[Event.CatalogueRecord] = None

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Limit = carry(raw)
    private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Batch = carry(raw)
    private[catalogue] def rawOf(value: Batch): Int = unwrap(value)

  type Vei = Vei.T
  object Vei extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Vei = carry(raw)
    private[catalogue] def rawOf(value: Vei): Int = unwrap(value)

  type Magnitude = Magnitude.T
  object Magnitude extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): Magnitude = carry(raw)
    private[catalogue] def rawOf(value: Magnitude): Double = unwrap(value)

  final case class Settings(
      catalogues: Vector[Event.CatalogueInfo],
      maxYear: Year,
      defaultLimit: Limit,
      tolerance: EventMerge.Tolerance,
      region: Option[Event.Query.Area],
      regionVei: Vei,
      outsideVei: Vei,
      regionMagnitude: Magnitude,
      outsideMagnitude: Magnitude,
      rederiveBatch: Batch,
      linksBatch: Batch,
      kindOrder: Vector[Event.Kind]
  )

  enum DryRun derives CanEqual:
    case DryRun, Apply

  enum Refresh derives CanEqual:
    case Refresh, Reuse

  final case class Request(
      provider: Event.Catalogue,
      dryRun: DryRun,
      from: Option[Year],
      to: Option[Year],
      limit: Option[Limit],
      area: Option[Event.Query.Area],
      minVei: Option[Vei],
      minMagnitude: Option[Magnitude],
      refresh: Refresh
  )

  final case class RederiveRequest(provider: Option[Event.Catalogue], dryRun: DryRun)

  final case class CandidatesRequest(
      selection: EventLinkService.Selection,
      event: Option[Event.Id],
      limit: Option[EventLinkService.Limit],
      query: Event.Query
  )

  enum Stop derives CanEqual:
    case Pause, Cancel

  enum Progress:
    case Imported(report: Report)
    case Rederived(done: Count, total: Count)
    case Checked(report: CandidatesReport, total: Count)

  trait Control:
    def stop: Option[Stop]
    def progress(note: Progress): Unit

  enum Outcome[+A]:
    case Finished(result: A)
    case Stopped(stop: Stop, result: A)

    def map[B](f: A -> B): Outcome[B] = this match
      case Finished(result)      => Finished(f(result))
      case Stopped(stop, result) => Stopped(stop, f(result))

  enum Skip derives CanEqual:
    case OutsideArea
    case VeiBelowRegion(min: Vei)
    case VeiBelowOutside(min: Vei)
    case MagnitudeBelowRegion(min: Magnitude)
    case MagnitudeBelowOutside(min: Magnitude)
    case NoPosition
    case After(to: Year)
    case Before(from: Year)
    case OverLimit

  final case class Tally[K](key: K, n: Count)

  object Tally:
    def of[K](keys: Vector[K]): Vector[Tally[K]] = added(Vector.empty, keys)

    def added[K](tallies: Vector[Tally[K]], keys: Vector[K]): Vector[Tally[K]] =
      val counted = tallies.map(tally => tally.key -> Count.rawOf(tally.n)) ++ keys.map(_ -> 1)
      val sums = counted.groupMapReduce(_._1)(_._2)(_ + _)
      counted.map(_._1).distinct.map(key => Tally(key, Count.counted(sums.getOrElse(key, 0))))

  final case class Report(
      provider: Event.Catalogue,
      dryRun: DryRun,
      licence: Event.CatalogueInfo.Licence,
      citation: Event.CatalogueInfo.Citation,
      records: Count,
      kept: Count,
      created: Count,
      merged: Count,
      matched: Count,
      updated: Count,
      byKind: Vector[Tally[Event.Kind]],
      skipped: Vector[Tally[Skip]],
      matchedEvents: Vector[Report.Matched],
      parts: Count,
      pending: Count,
      requests: Count,
      failed: Vector[Report.Failure],
      corrections: Event.Correction.Counts
  )

  object Report:
    final case class Matched(label: Event.Label, id: Event.Id) derives CanEqual

    final case class Failure(part: Option[Part], problems: Problems)

    val MatchedListed: Count = Count.counted(20)

    def empty(provider: Event.Catalogue, dryRun: DryRun, info: Event.CatalogueInfo): Report =
      Report(
        provider = provider,
        dryRun = dryRun,
        licence = info.licence,
        citation = info.citation,
        records = Count.zero,
        kept = Count.zero,
        created = Count.zero,
        merged = Count.zero,
        matched = Count.zero,
        updated = Count.zero,
        byKind = Vector.empty,
        skipped = Vector.empty,
        matchedEvents = Vector.empty,
        parts = Count.zero,
        pending = Count.zero,
        requests = Count.zero,
        failed = Vector.empty,
        corrections = Event.Correction.Counts.none
      )

  final case class RederiveReport(
      dryRun: DryRun,
      providers: Vector[Event.Catalogue],
      records: Count,
      changed: Count,
      fromRaw: Count,
      updated: Count,
      before: Vector[Tally[Event.Precision]],
      after: Vector[Tally[Event.Precision]],
      offMap: Count,
      examples: Vector[RederiveReport.Example],
      undecodable: Count,
      corrections: Event.Correction.Counts
  )

  object RederiveReport:
    final case class Example(
        id: Event.Id,
        before: Event.CatalogueRecord,
        after: Event.CatalogueRecord,
        precision: Event.Precision
    )

    val ExamplesListed: Count = Count.counted(5)

  final case class CandidatesReport(events: Count, candidates: Count)

  final private case class Rederived(
      eventId: Event.Id,
      before: Event.CatalogueRecord,
      after: Event.CatalogueRecord,
      source: Rederived.Source
  )

  private object Rederived:
    enum Source derives CanEqual:
      case Reread, Stored

  final private case class Rewritten(rows: Count, updated: Count, corrections: Event.Correction.Counts)

  private object Rewritten:
    def none: Rewritten = Rewritten(rows = Count.zero, updated = Count.zero, corrections = Event.Correction.Counts.none)

  final private case class Walked(
      known: Vector[EventMerge.Stored],
      seen: Set[Event.Id],
      report: Report,
      read: Set[Part]
  )

  final case class Thresholds(
      region: Option[Event.Query.Area],
      regionVei: Vei,
      outsideVei: Vei,
      regionMagnitude: Magnitude,
      outsideMagnitude: Magnitude,
      area: Option[Event.Query.Area],
      tolerance: EventMerge.Tolerance
  ):
    def scope: EventImportService.Scope =
      def box(found: Event.Query.Area): String =
        s"${Place.Lon.rawOf(found.minLon)},${Place.Lat.rawOf(found.minLat)}," +
          s"${Place.Lon.rawOf(found.maxLon)},${Place.Lat.rawOf(found.maxLat)}"
      EventImportService.Scope.lifted(
        s"region=${region.fold("world")(box)};vei=${Vei.rawOf(regionVei)}/${Vei.rawOf(outsideVei)};" +
          s"mag=${Magnitude.rawOf(regionMagnitude)}/${Magnitude.rawOf(outsideMagnitude)};area=${area.fold("all")(box)}"
      )

    def skip(record: Event.CatalogueRecord): Option[Skip] =
      record.point match
        case None        => Some(Skip.NoPosition)
        case Some(point) =>
          val inRegion = region.forall(EventJobs.contains(_, point))
          if area.exists(box => !EventJobs.contains(box, point)) then Some(Skip.OutsideArea)
          else
            val kind = EventTaxonomy.canonical(record.kind)
            if kind == Event.Kind("eruption") then
              val min = if inRegion then regionVei else outsideVei
              val low = record.vei.forall(vei => Event.CatalogueRecord.Vei.rawOf(vei) < Vei.rawOf(min))
              Option.when(Vei.rawOf(min) > 0 && low)(
                if inRegion then Skip.VeiBelowRegion(regionVei) else Skip.VeiBelowOutside(outsideVei)
              )
            else if kind == Event.Kind("earthquake") then
              val min = if inRegion then regionMagnitude else outsideMagnitude
              val low = record.magnitude.forall(magnitude =>
                Event.CatalogueRecord.Magnitude.rawOf(magnitude) < Magnitude.rawOf(min)
              )
              Option.when(Magnitude.rawOf(min) > 0 && low)(
                if inRegion then Skip.MagnitudeBelowRegion(regionMagnitude)
                else Skip.MagnitudeBelowOutside(outsideMagnitude)
              )
            else None

  object Thresholds:
    def of(request: Request, settings: Settings): Thresholds =
      Thresholds(
        region = settings.region,
        regionVei = request.minVei.getOrElse(settings.regionVei),
        outsideVei = request.minVei.getOrElse(settings.outsideVei),
        regionMagnitude = request.minMagnitude.getOrElse(settings.regionMagnitude),
        outsideMagnitude = request.minMagnitude.getOrElse(settings.outsideMagnitude),
        area = request.area,
        tolerance = settings.tolerance
      )

  final private case class Placements(
      created: Count,
      merged: Count,
      matched: Count,
      events: Vector[Report.Matched],
      seen: Set[Event.Id]
  )

  private object Placements:
    def of(
        placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)],
        preRun: Set[Event.Id],
        seen: Set[Event.Id]
    ): Placements =
      def fresh(at: Placements, id: Event.Id): Placements =
        if at.seen.contains(id) then at.modify(_.merged).using(_.more) else at.modify(_.created).using(_.more)
      @tailrec
      def loop(rest: List[(Event.CatalogueRecord, EventMerge.Placement)], at: Placements): Placements =
        rest match
          case Nil                         => at
          case (record, placement) :: tail =>
            val counted = placement match
              case EventMerge.Placement.Existing(id, _) if preRun.contains(id) =>
                at.modify(_.matched).using(_.more).modify(_.events).using(_ :+ Report.Matched(record.label, id))
              case EventMerge.Placement.Existing(id, _) => fresh(at, id)
              case EventMerge.Placement.New(id, _)      => fresh(at, id)
            loop(tail, counted.modify(_.seen).using(_ + placement.eventId))
      loop(
        placed.toList,
        Placements(created = Count.zero, merged = Count.zero, matched = Count.zero, events = Vector.empty, seen = seen)
      )

  private def known(
      stored: Vector[EventMerge.Stored],
      placed: Vector[(Event.CatalogueRecord, EventMerge.Placement)]
  ): Vector[EventMerge.Stored] =
    val created = placed
      .collect { case (record, EventMerge.Placement.New(id, _)) => id -> record }
      .groupBy(_._1)
      .toVector
      .sortBy((id, _) => Event.Id.rawOf(id))
      .flatMap((id: Event.Id, rows: Vector[(Event.Id, Event.CatalogueRecord)]) =>
        rows.headOption.map((_, first) =>
          EventMerge.Stored(
            id = id,
            kind = first.kind,
            timeSpan = first.timeSpan,
            point = first.point,
            wikidata = first.wikidata,
            keys = rows.map(_._2.key).toSet
          )
        )
      )
    stored.filterNot(event => created.exists(_.id == event.id)) ++ created

  private[events] def contains(area: Event.Query.Area, point: Place.Point): Boolean =
    val lat = Place.Lat.rawOf(point.lat)
    val lon = Place.Lon.rawOf(point.lon)
    val latOk = lat >= Place.Lat.rawOf(area.minLat) && lat <= Place.Lat.rawOf(area.maxLat)
    val crosses = Place.Lon.rawOf(area.minLon) > Place.Lon.rawOf(area.maxLon)
    val lonOk =
      if crosses then lon >= Place.Lon.rawOf(area.minLon) || lon <= Place.Lon.rawOf(area.maxLon)
      else lon >= Place.Lon.rawOf(area.minLon) && lon <= Place.Lon.rawOf(area.maxLon)
    latOk && lonOk

  type Classes = Classes.T
  object Classes extends Newtype[String, Pure]:
    private[events] def rawOf(value: Classes): String = unwrap(value)

  def kindOrder(classes: Classes): Vector[Event.Kind] =
    Classes
      .rawOf(classes)
      .split(",")
      .toVector
      .flatMap(entry =>
        entry.split(":", 2) match
          case Array(_, kind) if kind.trim.nonEmpty => Vector(EventTaxonomy.canonical(Event.Kind.lifted(kind.trim)))
          case _                                    => Vector.empty
      )
      .distinct

  def moreSpecific(order: Vector[Event.Kind], stored: Event.Kind, read: Event.Kind): Event.Kind =
    def rank(kind: Event.Kind): Int = order.indexOf(EventTaxonomy.canonical(kind)) match
      case -1    => Int.MaxValue
      case found => found
    if rank(read) < rank(stored) then read else stored

  private def importerOf(provider: Event.Catalogue): Creator =
    Creator.Automated(
      plugin = Creator.Plugin.lift
        .parsed(Event.Catalogue.lifted(s"events-${Event.Catalogue.rawOf(provider)}"))
        .fold(_ => Creator.Part.Unrecorded, Creator.Part.Known(_)),
      workflow = Creator.Workflow.lift
        .parsed(Event.Catalogue.lifted("event-import"))
        .fold(_ => Creator.Part.Unrecorded, Creator.Part.Known(_)),
      agent = Creator.Part.Known(Creator.Agent.Code),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )
