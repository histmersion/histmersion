package com.histmersion
package domain.catalogue.events

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import api.catalogue.places.Place as WirePlace
import api.jobs.{EventImportReport, EventRederiveReport, EventReports, JobDetail, JobInfo}
import api.kernel.Markdown
import api.kernel.contribution.PluginStanding
import api.kernel.creator.Creation
import api.kernel.problem.Problem as WireProblem
import api.kernel.time.Year as WireYear
import domain.catalogue.evidence.EventLinkService
import domain.catalogue.gazetteer.RawText
import domain.catalogue.places.{Place, PlaceScopeService}
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.Job
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.Try

final class EventsControllers(
    events: EventService,
    placeScope: PlaceScopeService,
    limits: EventsControllers.Limits,
    geometry: Event.Geometry.Codec,
    standing: CatalogueStanding,
    citing: Event.ArticleRef.Citing
):
  import EventsControllers.*

  def nearby(asked: Event.Lead.Nearby.Asked): Either[Problems, Vector[Event.Lead.Nearby]] =
    events.nearby(asked, limits.nearby)

  def markdown[I, O](operation: EventsOperations[I, O], input: I, answer: O): Markdown = operation match
    case EventsOperations.Events =>
      answer.markdownList(Some(WireEvent.Page.FullSetMax.lift.carried(limits.fullSetMax)))
    case EventsOperations.Geo | EventsOperations.Show | EventsOperations.Corrections | EventsOperations.Leads |
        EventsOperations.Put | EventsOperations.Patch | EventsOperations.Rename | EventsOperations.Delete |
        EventsOperations.Import | EventsOperations.Rederive | EventsOperations.Candidates =>
      EventsOperations.markdown(operation, input, answer)

  private[catalogue] def queryOf(input: EventsOperations.ListInput): Either[Problems, Event.Query] =
    val (
      q,
      tags,
      places,
      from,
      to,
      limit,
      offset,
      title,
      text,
      kind,
      historicity,
      placeId,
      tier,
      context,
      area,
      facets
    ) =
      input
    for
      fromYear <- yearOf(from)
      toYear <- yearOf(to)
      publishedFrom <- yearOf(facets.yearFrom)
      publishedTo <- yearOf(facets.yearTo)
      asked = Event
        .Query(
          filter = Event.Query.Filter(
            q = q.map(v => Event.Query.Filter.Q.lifted(v.shown)),
            tags = tags.map(t => Event.Query.Filter.Tags.lifted(t.shown)),
            places = places.map(p => Event.Query.Filter.Places.lifted(p.shown)),
            from = fromYear,
            to = toYear,
            title = title.map(t => Event.Query.Filter.Title.lifted(t.shown)),
            limit = Some(Event.Query.Filter.Limit.lifted(page(limits, limit.map(l => l.shown.toInt), limits.pageSize))),
            offset = Some(Event.Query.Filter.Offset.lifted(offset.map(o => o.shown.toInt).getOrElse(0))),
            authors = facets.author.map(Event.Query.Filter.Author.lift.carried(_)),
            topics = facets.topic.map(Event.Query.Filter.Topic.lift.carried(_)),
            statuses = facets.status.map(Event.Query.Filter.Status.lift.carried(_)),
            published = Event.Query.Filter.Published(from = publishedFrom, to = publishedTo),
            box = boxOf(facets),
            goal = facets.goal.map(Event.Query.Filter.Goal.lift.carried(_))
          ),
          text = text.map(t => Event.Query.Text.lifted(t.shown)),
          kind = kind.map(k => Event.Query.Kind.lifted(k.shown)),
          historicity = historicity.map(h => Event.Query.Historicity.lifted(h.shown)),
          placeId = placeId.map(p => Place.Id.lift.carried(p)),
          tier = tier.map(t => Event.Query.Tier.lifted(t.shown)),
          context = if context.contains(true) then Event.Query.Context.On else Event.Query.Context.Off,
          area = area.flatMap(a => Event.Query.Area.parse(Event.Query.Area.Raw.lifted(a.shown)))
        )
        .normalized
      scope <- placeScope.scopeOf(
        asked.filter.places.map(p => Place.Id.lift.carried(p)),
        periodOf(from = asked.filter.from, to = asked.filter.to)
      )
      named <- placeScope.named(asked.filter.places.map(p => Place.Name.Value.lift.carried(p)))
    yield asked
      .modify(_.scope)
      .setTo(scope)
      .modify(_.filter.namedPlaces)
      .setTo(named)

  def list(input: EventsOperations.ListInput)(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Page] =
    for
      asked <- queryOf(input)
      found <- events.list(asked)
    yield wirePage(found)

  def show(id: WireEvent.Id)(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Entry] =
    events.get(Event.Id.lift.carried(id)).flatMap {
      case Some(entry) => cited(entry).flatMap(attributed)
      case None        => Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id.lift.carried(id))))
    }

  private def cited(entry: Event.Entry): Either[Problems, WireEvent.Entry] =
    citing
      .citing(entry.sources.map(_.citekey).distinct)
      .map(found =>
        wireEntry(entry)
          .modify(_.articles)
          .setTo(
            limits.citingArticles
              .first(found)
              .map(
                _.into[WireEvent.Article]
                  .withFieldComputed(_.slug, ref => WireEvent.ArticleSlug.lift.carried(ref.slug))
                  .withFieldComputed(_.title, ref => WireEvent.ArticleTitle.lift.carried(ref.title))
                  .transform
              )
          )
      )

  def geo(
      input: EventsOperations.ListInput
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Geo.List] =
    for
      asked <- queryOf(input)
      found <- events.geo(
        asked,
        limit = Event.Geo.Limit.lift.carried(limits.mapLimit),
        tolerance =
          EventService.GeoTolerance.lifted(EventsControllers.Limits.OutlineTolerance.rawOf(limits.outlineTolerance))
      )
    yield wireGeoList(found)

  def corrections(
      event: Option[WireEvent.Id],
      status: Option[EventsOperations.Status],
      limit: Option[EventsOperations.Limit],
      offset: Option[EventsOperations.Offset]
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Correction.Page] =
    for
      parsed <- status match
        case None    => Right(None)
        case Some(s) =>
          Event.Correction.Status.parse(Event.Correction.Status.Raw.lifted(s.shown)) match
            case Some(found) => Right(Some(found))
            case None        =>
              Left(
                NonEmptyVector.one(
                  Event.Problem.UnknownStatus(
                    Event.Malformed.lifted(s.shown),
                    Event.Correction.Status.known.map(r => Event.Malformed.lifted(Event.Correction.Status.Raw.rawOf(r)))
                  )
                )
              )
      found <- events.corrections(
        status = parsed,
        event = event.map(e => Event.Id.lift.carried(e)),
        limit = EventService.Limit.lifted(page(limits, limit.map(l => l.shown.toInt), limits.correctionsPageSize)),
        offset = EventService.Offset.counted(offset.map(o => o.shown.toInt).getOrElse(0))
      )
    yield wireCorrectionPage(found)

  def conflicts()(using granted: Granted.CatalogueRead): Either[Problems, Vector[EventsControllers.Conflict]] =
    events.correctionConflicts.map(_.map(EventsControllers.Conflict.of))

  def catalogues()(using granted: Granted.CatalogueRead): Either[Problems, Vector[WireEvent.CatalogueInfo]] =
    for
      installed <- standing.registeredCatalogues
      listed <- events.catalogues(installed)
      reported <- standing.reported
    yield listed.map(listing => wireListing(listing, reported, standing.of(Event.Catalogue.lift.carried(listing.id))))

  private def attributed(entry: WireEvent.Entry): Either[Problems, WireEvent.Entry] =
    val absent = entry.catalogue.filterNot(ref => standing.installed(Event.Catalogue.lift.carried(ref.provider)))
    if absent.isEmpty then Right(entry)
    else
      standing.reported.map(reported =>
        entry
          .modify(_.catalogue)
          .using(_.map { ref =>
            val provider = Event.Catalogue.lift.carried(ref.provider)
            reported
              .get(provider)
              .filterNot(_ => standing.installed(provider))
              .fold(ref)(terms =>
                ref
                  .modify(_.licence)
                  .setTo(WireEvent.Licence.lift.carried(terms.licence))
                  .modify(_.citation)
                  .setTo(WireEvent.Citation.lift.carried(terms.citation))
              )
          })
      )

  def leads(
      input: EventsOperations.ListInput
  )(using granted: Granted.CatalogueRead): Either[Problems, WireEvent.Lead.Page] =
    for
      asked <- queryOf(input)
      found <- events.leads(
        asked,
        km = EventService.Tolerance.Km.lift.carried(limits.leadsKm),
        years = EventService.Tolerance.Years.lift.carried(limits.leadsYears),
        limit = asked.filter.limit.fold(EventService.Limit.lifted(page(limits, None, limits.pageSize)))(value =>
          EventService.Limit.lift.carried(value)
        ),
        offset =
          asked.filter.offset.fold(EventService.Offset.counted(0))(value => EventService.Offset.lift.carried(value))
      )
    yield wireLeadPage(found)

  def put(input: (WireEvent.Id, WireEvent.Put))(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, WireEvent.Entry] =
    val (id, body) = input
    for
      scale <- body.scale.fold[Either[Problems, Option[Event.Scale]]](Right(None))(asked =>
        scaleOf(asked).map(Event.Patch.Change.kept)
      )
      in <- putOf(Event.Id.lift.carried(id), body, scale)
      entry <- events.put(Event.Id.lift.carried(id), in)(using creator)(using granted)
      answered <- cited(entry)
    yield answered

  def patch(input: (WireEvent.Id, WireEvent.Patch))(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, WireEvent.Entry] =
    val (id, body) = input
    for
      in <- patchOf(Event.Id.lift.carried(id), body)
      entry <- events.patch(Event.Id.lift.carried(id), in)(using creator)(using granted)
      answered <- cited(entry)
    yield answered

  def rename(input: (WireEvent.Id, WireEvent.RenameBody))(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, WireEvent.Renamed] =
    val (id, body) = input
    events
      .rename(Event.Id.lift.carried(id), Event.Id.lift.carried(body.to))(using creator)(using
        granted
      )
      .map(renamed =>
        WireEvent.Renamed(
          entity = WireEvent.Entity.lift.carried(RawText.lifted("event")),
          from = WireEvent.Id.lift.carried(renamed.from),
          to = WireEvent.Id.lift.carried(renamed.to),
          rewritten = Vector.empty
        )
      )

  def delete(id: WireEvent.Id)(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, WireEvent.Deleted] =
    events
      .delete(Event.Id.lift.carried(id))(using creator)(using granted)
      .map(gone =>
        WireEvent.Deleted(id = WireEvent.Id.lift.carried(gone), deleted = WireEvent.Deleted.Flag(literal = true))
      )

  def importJob(body: WireEvent.ImportRequest, writes: EventsControllers.Writes)(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, JobInfo] =
    val _ = granted
    for
      request <- requestOf(body)
      _ <- writes.work.available(request.provider)
      info <- writes.work.known(request.provider)
      job <- writes.runner.start(EventsJobRunner.Asked.Import(request, info.title))(using creator)
    yield wireJob(job)

  def rederiveJob(body: WireEvent.RederiveRequest, writes: EventsControllers.Writes)(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, JobInfo] =
    val _ = granted
    val request = rederiveRequestOf(body)
    for
      _ <- request.provider.fold[Either[Problems, Unit]](Right(()))(provider =>
        writes.work.known(provider).map(_ => ())
      )
      job <- writes.runner.start(EventsJobRunner.Asked.Rederive(request))(using creator)
    yield wireJob(job)

  def candidatesJob(body: WireEvent.CandidatesRequest, writes: EventsControllers.Writes)(using
      granted: Granted.CatalogueWrite,
      creator: Creator
  ): Either[Problems, JobInfo] =
    val _ = granted
    writes.runner
      .start(EventsJobRunner.Asked.Candidates(candidatesRequestOf(body)))(using creator)
      .map(wireJob)

  private def scaleOf(value: WireEvent.Scale): Either[Problems, Event.Patch.Change[Event.Scale]] =
    val text = value.shown.trim
    if text.equalsIgnoreCase("auto") then Right(Event.Patch.Change.Clear)
    else
      EventScale.parse(EventScale.Raw.lifted(text)) match
        case Some(found) => Right(Event.Patch.Change.Set(found))
        case None        =>
          Left(
            NonEmptyVector.one(
              Event.Problem.UnknownScale(
                Event.Malformed.lifted(text),
                Vector("local", "regional", "auto").map(Event.Malformed.lifted)
              )
            )
          )

  private def timeSpanOf(asked: Option[WireEvent.TimeSpan]): Either[Problems, Event.TimeSpan] =
    asked match
      case None        => Right(Event.TimeSpan())
      case Some(value) =>
        for
          notBefore <- yearOf(value.notBefore)
          beginBy <- yearOf(value.beginBy)
          endFrom <- yearOf(value.endFrom)
          notAfter <- yearOf(value.notAfter)
        yield Event.TimeSpan(notBefore = notBefore, beginBy = beginBy, endFrom = endFrom, notAfter = notAfter)

  private def datingOf(id: Event.Id, d: WireEvent.Dating): Either[Problems, Event.Dating] =
    timeSpanOf(Some(d.timeSpan)).map { span =>
      Event.Dating(
        eventId = id,
        citekey = Event.Citekey.lift.carried(d.citekey),
        timeSpan = span,
        method = d.method.map(m => Event.Dating.Method.lift.carried(m)),
        note = d.note.map(n => Event.Dating.Note.lift.carried(n))
      )
    }

  private def allOf[A](results: Vector[Either[Problems, A]]): Either[Problems, Vector[A]] =
    @tailrec
    def loop(rest: List[Either[Problems, A]], done: Vector[A]): Either[Problems, Vector[A]] =
      rest match
        case Nil                  => Right(done)
        case Left(problems) :: _  => Left(problems)
        case Right(value) :: tail => loop(tail, done :+ value)
    loop(results.toList, Vector.empty)

  private def putOf(id: Event.Id, body: WireEvent.Put, scale: Option[Event.Scale]): Either[Problems, Event.Put] =
    for
      span <- timeSpanOf(body.timeSpan)
      datings <- allOf(body.datings.getOrElse(Vector.empty).map(datingOf(id, _)))
    yield Event.Put(
      label = Event.Label.lift.carried(body.label),
      kind = body.kind.map(k => Event.Kind.lift.carried(k)).getOrElse(Event.Kind.lifted("event")),
      timeSpan = span,
      historicity = body.historicity.map(h => Event.Historicity.lift.carried(h)).getOrElse(Event.Historicity.Attested),
      geometry = body.geometry.map(g => Event.Geometry.lift.carried(g)),
      placeId = body.placeId.map(p => Place.Id.lift.carried(p)),
      parentId = body.parentId.map(p => Event.Id.lift.carried(p)),
      description = body.description.map(d => Event.Description.lift.carried(d)),
      citekey = body.citekey.map(c => Event.Citekey.lift.carried(c)),
      scale = scale,
      datings = datings,
      edges = body.edges
        .getOrElse(Vector.empty)
        .map(e =>
          Event.Edge(
            srcId = Event.Id.lift.carried(e.srcId),
            dstId = Event.Id.lift.carried(e.dstId),
            kind = Event.Edge.Kind.lift.carried(e.kind),
            citekey = Event.Citekey.lift.carried(e.citekey),
            note = e.note.map(n => Event.Edge.Note.lift.carried(n))
          )
        ),
      participants = body.participants
        .getOrElse(Vector.empty)
        .map(p =>
          Event.Participant(
            eventId = id,
            actor = Event.Participant.Actor.lift.carried(p.actor),
            role = Event.Participant.Role.lift.carried(p.role),
            citekey = p.citekey.map(c => Event.Citekey.lift.carried(c))
          )
        )
    )

  private def patchOf(id: Event.Id, body: WireEvent.Patch): Either[Problems, Event.Patch] =
    for
      span <- body.timeSpan.fold[Either[Problems, Option[Event.TimeSpan]]](Right(None))(ts =>
        timeSpanOf(Some(ts)).map(Some(_))
      )
      datings <- body.datings.fold[Either[Problems, Option[Vector[Event.Dating]]]](Right(None))(ds =>
        allOf(ds.map(datingOf(id, _))).map(Some(_))
      )
      scale <- body.scale.fold[Either[Problems, Option[Event.Patch.Change[Event.Scale]]]](Right(None))(asked =>
        scaleOf(asked).map(Some(_))
      )
      stated <- Event.Geometry.stated(
        geometry = body.geometry.map(g => Event.Geometry.lift.carried(g)),
        lat = body.lat.map(l => Place.Lat.lift.carried(l)),
        lon = body.lon.map(l => Place.Lon.lift.carried(l)),
        codec = geometry
      )
      wikidata <- body.wikidata.fold[Either[Problems, Option[Event.Patch.Change[Event.Wikidata]]]](Right(None))(w =>
        if w.shown.trim.isEmpty then Right(Some(Event.Patch.Change.Clear))
        else Event.Wikidata.checked(Event.Wikidata.lift.carried(w)).map(found => Some(Event.Patch.Change.Set(found)))
      )
    yield Event.Patch(
      label = body.label.map(l => Event.Label.lift.carried(l)),
      kind = body.kind.map(k => Event.Kind.lift.carried(k)),
      timeSpan = span,
      historicity = body.historicity.map(h => Event.Historicity.lift.carried(h)),
      geometry = (body.geometry.map(_.shown.trim), body.lat, body.lon) match
        case (Some(""), None, None) => Some(Event.Patch.Change.Clear)
        case _                      => stated.map(Event.Patch.Change.Set(_)),
      placeId = body.placeId.map(p => Place.Id.lift.carried(p)),
      parentId = body.parentId.map(p => Event.Id.lift.carried(p)),
      description = body.description.map(d => Event.Patch.Change.Set(Event.Description.lift.carried(d))),
      citekey = body.citekey.map(c => Event.Citekey.lift.carried(c)),
      scale = scale,
      wikidata = wikidata,
      datings = datings,
      edges = body.edges.map(es =>
        es.map(e =>
          Event.Edge(
            srcId = Event.Id.lift.carried(e.srcId),
            dstId = Event.Id.lift.carried(e.dstId),
            kind = Event.Edge.Kind.lift.carried(e.kind),
            citekey = Event.Citekey.lift.carried(e.citekey),
            note = e.note.map(n => Event.Edge.Note.lift.carried(n))
          )
        )
      ),
      participants = body.participants.map(ps =>
        ps.map(p =>
          Event.Participant(
            eventId = id,
            actor = Event.Participant.Actor.lift.carried(p.actor),
            role = Event.Participant.Role.lift.carried(p.role),
            citekey = p.citekey.map(c => Event.Citekey.lift.carried(c))
          )
        )
      )
    )

object EventsControllers:
  final case class Writes(work: EventJobs^, runner: EventsJobRunner) extends SharedCapability

  private def dryRunOf(asked: WireEvent.DryRun): EventJobs.DryRun =
    if asked == WireEvent.DryRun(literal = true) then EventJobs.DryRun.DryRun else EventJobs.DryRun.Apply

  private[catalogue] def requestOf(body: WireEvent.ImportRequest): Either[Problems, EventJobs.Request] =
    for
      from <- yearOf(body.from)
      to <- yearOf(body.to)
      area <- body.bbox.fold[Either[Problems, Option[Event.Query.Area]]](Right(None))(box =>
        Event.Query.Area
          .parse(Event.Query.Area.Raw.lift.carried(box))
          .map(Some(_))
          .toRight(NonEmptyVector.one(Event.Problem.MalformedArea(Event.Malformed.lift.carried(box))))
      )
    yield EventJobs.Request(
      provider = Event.Catalogue.lift.carried(body.provider),
      dryRun = dryRunOf(body.dryRun),
      from = from,
      to = to,
      limit = body.limit.map(l => EventJobs.Limit.lift.carried(l)),
      area = area,
      minVei = body.minVei.map(v => EventJobs.Vei.lift.carried(v)),
      minMagnitude = body.minMagnitude.map(m => EventJobs.Magnitude.lift.carried(m)),
      refresh =
        if body.refresh == WireEvent.Refresh(literal = true) then EventJobs.Refresh.Refresh else EventJobs.Refresh.Reuse
    )

  private[catalogue] def rederiveRequestOf(body: WireEvent.RederiveRequest): EventJobs.RederiveRequest =
    EventJobs.RederiveRequest(
      provider = body.provider.map(p => Event.Catalogue.lift.carried(p)),
      dryRun = dryRunOf(body.dryRun)
    )

  private[catalogue] def candidatesRequestOf(body: WireEvent.CandidatesRequest): EventJobs.CandidatesRequest =
    EventJobs.CandidatesRequest(
      selection =
        if body.all == WireEvent.All(literal = true) then EventLinkService.Selection.All
        else EventLinkService.Selection.Due,
      event = body.event.map(e => Event.Id.lift.carried(e)),
      limit = body.limit.map(l => EventLinkService.Limit.lift.carried(l)),
      query = Event.Query()
    )

  private def countOf(value: EventImportService.Count): EventReports.Count =
    EventReports.Count.lift.carried(value)

  private def textOf(text: String): EventReports.Text = EventReports.Text.lift.carried(RawText.lifted(text))

  private def wireDryRun(dryRun: EventJobs.DryRun): EventReports.DryRun = dryRun match
    case EventJobs.DryRun.DryRun => EventReports.DryRun(literal = true)
    case EventJobs.DryRun.Apply  => EventReports.DryRun(literal = false)

  private def correctionsOf(counts: Event.Correction.Counts): EventReports.Corrections =
    EventReports.Corrections(
      kept = EventReports.Count.lift.carried(counts.kept),
      retired = EventReports.Count.lift.carried(counts.retired),
      conflicts = EventReports.Count.lift.carried(counts.conflicts)
    )

  private[catalogue] def skipText(skip: EventJobs.Skip): String = skip match
    case EventJobs.Skip.OutsideArea                => "outside --bbox"
    case EventJobs.Skip.VeiBelowRegion(min)        => s"VEI below ${EventJobs.Vei.rawOf(min)}"
    case EventJobs.Skip.VeiBelowOutside(min)       => s"VEI below ${EventJobs.Vei.rawOf(min)} outside the region"
    case EventJobs.Skip.MagnitudeBelowRegion(min)  => s"magnitude below ${EventJobs.Magnitude.rawOf(min)}"
    case EventJobs.Skip.MagnitudeBelowOutside(min) =>
      s"magnitude below ${EventJobs.Magnitude.rawOf(min)} outside the region"
    case EventJobs.Skip.NoPosition => "no position"
    case EventJobs.Skip.After(to)  => s"after ${to.rawValue}"
    case EventJobs.Skip.Before(at) => s"before ${at.rawValue}"
    case EventJobs.Skip.OverLimit  => "over --limit"

  private[catalogue] def failureText(failure: EventJobs.Report.Failure, answers: Answers): String =
    val where = failure.part.fold("parts")(part => EventImportService.Part.rawOf(part))
    s"$where: ${failure.problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"

  private[catalogue] def wireImportReport(report: EventJobs.Report, answers: Answers): EventImportReport =
    EventImportReport(
      provider = EventReports.Provider.lift.carried(report.provider),
      licence = EventReports.Licence.lift.carried(report.licence),
      citation = EventReports.Citation.lift.carried(report.citation),
      dryRun = wireDryRun(report.dryRun),
      records = countOf(report.records),
      kept = countOf(report.kept),
      created = countOf(report.created),
      merged = countOf(report.merged),
      matched = countOf(report.matched),
      updated = countOf(report.updated),
      pending = countOf(report.pending),
      failed = report.failed.map(failure => textOf(failureText(failure, answers))),
      skipped =
        report.skipped.map(tally => EventReports.Skipped(key = textOf(skipText(tally.key)), n = countOf(tally.n))),
      byKind = report.byKind.map(tally =>
        EventReports.ByKind(key = textOf(Event.Kind.rawOf(tally.key)), n = countOf(tally.n))
      ),
      parts = countOf(report.parts),
      requests = countOf(report.requests),
      corrections = correctionsOf(report.corrections),
      matchedEvents = report.matchedEvents.map(matched =>
        EventReports.EventId.lift.carried(
          RawText.lifted(s"${Event.Label.rawOf(matched.label)} → ${Event.Id.rawOf(matched.id)}")
        )
      )
    )

  private def yearsOf(record: Event.CatalogueRecord): String =
    record.timeSpan.outer.fold("undated")((from, to) =>
      s"${EventPrecision.yearText(from)}…${EventPrecision.yearText(to)}"
    )

  private[catalogue] def exampleText(example: EventJobs.RederiveReport.Example): String =
    val note = EventPrecision
      .note(example.after.central, example.after.plusMinus, example.after.datingMethod)
      .fold("")(found => s" (${Event.Geo.Dating.rawOf(found)})")
    s"${Event.Id.rawOf(example.id)}: ${yearsOf(example.before)} → ${yearsOf(example.after)}$note, " +
      Event.Precision.rawOf(example.precision)

  private[catalogue] def wireRederiveReport(report: EventJobs.RederiveReport): EventRederiveReport =
    def precisions(tallies: Vector[EventJobs.Tally[Event.Precision]]): Vector[EventReports.Precision] =
      tallies.map(tally => EventReports.Precision(key = textOf(Event.Precision.rawOf(tally.key)), n = countOf(tally.n)))
    val undecodable = EventImportService.Count.rawOf(report.undecodable)
    EventRederiveReport(
      dryRun = wireDryRun(report.dryRun),
      providers = report.providers.map(p => EventReports.Provider.lift.carried(p)),
      records = countOf(report.records),
      changed = countOf(report.changed),
      fromRaw = countOf(report.fromRaw),
      updated = countOf(report.updated),
      before = precisions(report.before),
      after = precisions(report.after),
      offMap = countOf(report.offMap),
      examples = report.examples.map(example => textOf(exampleText(example))) ++
        Option.when(undecodable > 0)(textOf(s"$undecodable stored record(s) no longer decode — left alone")).toVector,
      corrections = correctionsOf(report.corrections)
    )

  private def n(count: EventImportService.Count): Int = EventImportService.Count.rawOf(count)

  private def correctionsSummary(counts: Event.Correction.Counts): Option[String] =
    val kept = Event.Correction.Counts.Kept.rawOf(counts.kept)
    val retired = Event.Correction.Counts.Retired.rawOf(counts.retired)
    val conflicts = Event.Correction.Counts.Conflicts.rawOf(counts.conflicts)
    Option.when(kept + retired + conflicts > 0)(
      s"corrections by hand: $kept kept, $retired retired (the catalogue agrees now), $conflicts in conflict"
    )

  private[catalogue] def importSummary(report: EventJobs.Report, answers: Answers): String =
    val dry = report.dryRun == EventJobs.DryRun.DryRun
    Vector(
      Some(s"${Event.Catalogue.rawOf(report.provider)}: ${n(report.records)} record(s) read, ${n(report.kept)} kept"),
      Some(
        s"${if dry then "would create" else "created"} ${n(report.created)} event(s), ${n(report.merged)} " +
          s"merged with another record of the same thing, ${n(report.matched)} matched to stored events"
      ),
      Option.when(report.byKind.nonEmpty)(
        "kinds: " + report.byKind.map(tally => s"${Event.Kind.rawOf(tally.key)} ${n(tally.n)}").mkString(", ")
      ),
      Option.when(report.skipped.nonEmpty)(
        "skipped: " + report.skipped.map(tally => s"${skipText(tally.key)} ${n(tally.n)}").mkString(", ")
      ),
      Option.when(n(report.pending) > 0)(s"${n(report.pending)} part(s) not read yet"),
      Option.when(report.failed.nonEmpty)(
        s"${report.failed.size} failed: ${report.failed.take(3).map(failureText(_, answers)).mkString("; ")}"
      ),
      correctionsSummary(report.corrections)
    ).flatten.mkString(" · ")

  private[catalogue] def rederiveSummary(report: EventJobs.RederiveReport): String =
    val dry = report.dryRun == EventJobs.DryRun.DryRun
    def counts(tallies: Vector[EventJobs.Tally[Event.Precision]]): String =
      tallies.map(tally => s"${Event.Precision.rawOf(tally.key)} ${n(tally.n)}").mkString(", ")
    Vector(
      Some(
        s"${report.providers.map(Event.Catalogue.rawOf).mkString(", ")}: ${n(report.records)} record(s) re-derived " +
          s"(${n(report.fromRaw)} from the catalogue's own record)"
      ),
      Some(
        s"${n(report.changed)} dating(s) ${if dry then "would change" else "changed"}, " +
          s"${n(report.updated)} event(s) refreshed"
      ),
      Option.when(report.after.nonEmpty)(s"precision ${counts(report.before)} → ${counts(report.after)}"),
      Option.when(n(report.offMap) > 0)(s"${n(report.offMap)} imprecise (off the map, on the list)"),
      correctionsSummary(report.corrections)
    ).flatten.mkString(" · ")

  private[catalogue] def correctionText(value: Event.Correction.Value): String = value match
    case Event.Correction.Value.Label(label)             => writeToString(WireEvent.Label.lift.carried(label))
    case Event.Correction.Value.Kind(kind)               => writeToString(WireEvent.Kind.lift.carried(kind))
    case Event.Correction.Value.Historicity(historicity) =>
      writeToString(WireEvent.Historicity.lift.carried(historicity))
    case Event.Correction.Value.Description(None)              => writeToString[Json](Json.Null)
    case Event.Correction.Value.Description(Some(description)) =>
      writeToString(WireEvent.Description.lift.carried(description))
    case Event.Correction.Value.TimeSpan(span)    => writeToString(wireTimeSpan(span))
    case Event.Correction.Value.Geometry(None)    => writeToString[Json](Json.Null)
    case Event.Correction.Value.Geometry(Some(g)) =>
      val document = WireEvent.Geometry.lift.carried(g)
      Try(readFromString[Json](document.shown)).fold(_ => writeToString(document), writeToString[Json](_))

  private[catalogue] def scalarText(value: Event.Correction.Value): String = value match
    case Event.Correction.Value.Label(label)             => Event.Label.rawOf(label)
    case Event.Correction.Value.Kind(kind)               => Event.Kind.rawOf(kind)
    case Event.Correction.Value.Historicity(historicity) => Event.Historicity.rawOf(historicity)
    case Event.Correction.Value.Description(Some(found)) => Event.Description.rawOf(found)
    case Event.Correction.Value.Description(None) | Event.Correction.Value.TimeSpan(_) |
        Event.Correction.Value.Geometry(_) =>
      correctionText(value)

  final case class Conflict(target: WireEvent.TargetId, detail: Conflict.Detail)

  object Conflict:
    type Detail = Detail.T
    object Detail extends Newtype[String, Pure]:
      private[events] def lifted(raw: String): Detail = carry(raw)

    def of(correction: Event.Correction): Conflict =
      def quoted(value: Option[Event.Correction.Value]): String =
        value.fold("?")(found => scalarText(found).take(60))
      Conflict(
        target = WireEvent.TargetId.lift.carried(correction.targetId),
        detail = Detail.lifted(
          s"${correction.field.wire.shown}: kept “${quoted(Some(correction.value))}” by hand; the catalogue " +
            s"(${correction.upstream.fold("?")(Event.Catalogue.rawOf)}) said “${quoted(Some(correction.upstreamValue))}” " +
            s"and now says “${quoted(correction.upstreamNow)}”"
        )
      )

  private[catalogue] def wireJob(job: Job): JobInfo =
    JobInfo(
      id = JobInfo.Id.lift.carried(RawText.lifted(job.id.shown)),
      kind = JobInfo.Kind.lift.carried(RawText.lifted(job.kind.shown)),
      status = JobInfo.Status.lift.carried(RawText.lifted(stageWire(job.stage))),
      citekey = None,
      progress = job.progress.map(note => JobInfo.Progress.lift.carried(RawText.lifted(note.shown))),
      problems = job.problems.map(entries =>
        entries.map(entry =>
          WireProblem(
            group = WireProblem.Group.lift.carried(RawText.lifted(entry.group.shown)),
            `case` = WireProblem.Case.lift.carried(RawText.lifted(entry.`case`.shown)),
            text = WireProblem.Text.lift.carried(RawText.lifted(entry.text.shown))
          )
        )
      ),
      sha256 = None,
      createdAt = JobInfo.CreatedAt.lift.carried(RawText.lifted(job.created.shown)),
      updatedAt = JobInfo.UpdatedAt.lift.carried(RawText.lifted(job.updated.shown)),
      acquireItem = None,
      detail = job.detail.flatMap(raw =>
        Try(readFromString[JobDetail](raw.shown)(using summon[KindlingsJsonValueCodec[JobDetail]])).toOption
      )
    )

  private def stageWire(stage: Stage): String = stage match
    case Stage.Queued    => "queued"
    case Stage.Running   => "running"
    case Stage.Paused    => "paused"
    case Stage.Done      => "done"
    case Stage.Failed    => "failed"
    case Stage.Cancelled => "cancelled"

  final case class Limits(
      pageSize: Limits.PageSize,
      correctionsPageSize: Limits.PageSize,
      maxPage: Limits.MaxPage,
      fullSetMax: Limits.FullSetMax,
      citingArticles: Limits.CitingArticles,
      mapLimit: Limits.MapLimit,
      outlineTolerance: Limits.OutlineTolerance,
      leadsKm: Limits.LeadsKm,
      leadsYears: Limits.LeadsYears,
      nearby: Event.Lead.Nearby.Settings
  )

  object Limits:
    type PageSize = PageSize.T
    object PageSize extends Newtype[Int, Pure]:
      private[events] def rawOf(value: PageSize): Int = unwrap(value)

    type MaxPage = MaxPage.T
    object MaxPage extends Newtype[Int, Pure]:
      private[events] def rawOf(value: MaxPage): Int = unwrap(value)

    type FullSetMax = FullSetMax.T
    object FullSetMax extends Newtype[Int, Pure]

    type CitingArticles = CitingArticles.T
    object CitingArticles extends Newtype[Int, Pure]:
      extension (most: CitingArticles) private[events] def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(most))

    type MapLimit = MapLimit.T
    object MapLimit extends Newtype[Int, Pure]

    type OutlineTolerance = OutlineTolerance.T
    object OutlineTolerance extends Newtype[Double, Pure]:
      private[events] def rawOf(value: OutlineTolerance): Double = unwrap(value)

    type LeadsKm = LeadsKm.T
    object LeadsKm extends Newtype[Double, Pure]

    type LeadsYears = LeadsYears.T
    object LeadsYears extends Newtype[Long, Pure]

  private def page(limits: Limits, asked: Option[Int], defaultSize: Limits.PageSize): Int =
    asked
      .filter(_ > 0)
      .getOrElse(Limits.PageSize.rawOf(defaultSize).max(1))
      .min(Limits.MaxPage.rawOf(limits.maxPage).max(1))

  private def boxOf(facets: EventsOperations.SourceFacets): Option[Event.Query.Area] =
    for
      west <- facets.minLon
      south <- facets.minLat
      east <- facets.maxLon
      north <- facets.maxLat
    yield Event.Query.Area(
      minLon = Place.Lon.lift.carried(west),
      minLat = Place.Lat.lift.carried(south),
      maxLon = Place.Lon.lift.carried(east),
      maxLat = Place.Lat.lift.carried(north)
    )

  private def yearOf(value: Option[WireYear]): Either[Problems, Option[Year]] =
    value match
      case None       => Right(None)
      case Some(read) =>
        Year.lift
          .parsed(read)
          .map(Some(_))
          .left
          .map(refusal =>
            NonEmptyVector.one(
              Event.Problem.MalformedYear(
                Event.Malformed.lifted(s"${read.shown}: ${refusal.reason.text}")
              )
            )
          )

  private def periodOf(from: Option[Year], to: Option[Year]): Option[Period] =
    (from, to) match
      case (Some(a), Some(b)) => Period.from(start = a, end = b).toOption
      case _                  => None

  def wireTimeSpan(ts: Event.TimeSpan): WireEvent.TimeSpan =
    WireEvent.TimeSpan(
      notBefore = ts.notBefore.map(WireYear.lift.carried(_)),
      beginBy = ts.beginBy.map(WireYear.lift.carried(_)),
      endFrom = ts.endFrom.map(WireYear.lift.carried(_)),
      notAfter = ts.notAfter.map(WireYear.lift.carried(_))
    )

  def wireSummary(e: Event): WireEvent.Summary =
    WireEvent.Summary(
      id = WireEvent.Id.lift.carried(e.id),
      label = WireEvent.Label.lift.carried(e.label),
      kind = WireEvent.Kind.lift.carried(e.kind),
      timeSpan = wireTimeSpan(e.timeSpan),
      historicity = WireEvent.Historicity.lift.carried(e.historicity),
      placeId = e.placeId.map(WirePlace.Id.lift.carried(_)),
      parentId = e.parentId.map(WireEvent.Id.lift.carried(_)),
      description = e.description.map(WireEvent.Description.lift.carried(_)),
      citekey = e.citekey.map(WireEvent.Citekey.lift.carried(_)),
      scale = WireEvent.Scale.lift.carried(e.scale),
      scaleStated = if e.scaleStated == Event.ScaleStated.Stated then WireEvent.ScaleStated(literal = true)
      else WireEvent.ScaleStated(literal = false),
      tier = WireEvent.Tier.lift.carried(e.tier),
      precision = WireEvent.Precision.lift.carried(e.precision),
      central = e.central.map(WireEvent.Central.lift.carried(_)),
      plusMinus = e.plusMinus.map(WireEvent.PlusMinus.lift.carried(_)),
      datingMethod = e.datingMethod.map(WireEvent.DatingMethod.lift.carried(_))
    )

  def wirePage(page: Event.Page): WireEvent.Page =
    WireEvent.Page(
      total = WireEvent.Page.Total.lift.carried(page.total),
      events = page.events.map(wireSummary),
      offset = WireEvent.Page.Offset.lift.carried(page.offset),
      next = page.next.map(WireEvent.Page.Offset.lift.carried(_))
    )

  def wireDating(d: Event.Dating): WireEvent.Dating =
    WireEvent.Dating(
      eventId = WireEvent.Id.lift.carried(d.eventId),
      citekey = WireEvent.Citekey.lift.carried(d.citekey),
      timeSpan = wireTimeSpan(d.timeSpan),
      method = d.method.map(WireEvent.Method.lift.carried(_)),
      note = d.note.map(WireEvent.Note.lift.carried(_))
    )

  def wireEdge(e: Event.Edge): WireEvent.Edge =
    WireEvent.Edge(
      srcId = WireEvent.Id.lift.carried(e.srcId),
      dstId = WireEvent.Id.lift.carried(e.dstId),
      kind = WireEvent.EdgeKind.lift.carried(e.kind),
      citekey = WireEvent.Citekey.lift.carried(e.citekey),
      note = e.note.map(WireEvent.Note.lift.carried(_))
    )

  def wireParticipant(p: Event.Participant): WireEvent.Participant =
    WireEvent.Participant(
      eventId = WireEvent.Id.lift.carried(p.eventId),
      actor = WireEvent.Actor.lift.carried(p.actor),
      role = WireEvent.Role.lift.carried(p.role),
      citekey = p.citekey.map(WireEvent.Citekey.lift.carried(_))
    )

  def wireSourceRef(s: Event.SourceRef): WireEvent.SourceRef =
    WireEvent.SourceRef(
      citekey = WireEvent.Citekey.lift.carried(s.citekey),
      title = s.title.map(WireEvent.SourceRefTitle.lift.carried(_)),
      year = s.year.map(WireYear.lift.carried(_)),
      via = WireEvent.Via.lift.carried(s.via),
      quote = s.quote.map(WireEvent.Quote.lift.carried(_))
    )

  def wireFindingRef(f: Event.FindingRef): WireEvent.FindingRef =
    WireEvent.FindingRef(
      id = WireEvent.Id.lift.carried(f.id),
      citekey = WireEvent.Citekey.lift.carried(f.citekey),
      claim = WireEvent.Claim.lift.carried(f.claim),
      km = WireEvent.Km.lift.carried(f.km),
      yearGap = WireEvent.YearGap.lift.carried(f.yearGap),
      periodStart = f.periodStart.map(WireYear.lift.carried(_)),
      periodEnd = f.periodEnd.map(WireYear.lift.carried(_))
    )

  def wireCandidate(c: Event.Candidate): WireEvent.Candidate =
    WireEvent.Candidate(
      eventId = WireEvent.Id.lift.carried(c.eventId),
      citekey = WireEvent.Citekey.lift.carried(c.citekey),
      score = WireEvent.Score.lift.carried(c.score),
      status = c.status match
        case Event.Candidate.Status.Proposed  => WireEvent.CandidateStatus("proposed")
        case Event.Candidate.Status.Confirmed => WireEvent.CandidateStatus("confirmed")
        case Event.Candidate.Status.Rejected  => WireEvent.CandidateStatus("rejected"),
      findings = c.findings.map(WireEvent.Finding.lift.carried(_)),
      passages = c.passages.map(wirePassage),
      reasons = c.reasons.map(WireEvent.Reason.lift.carried(_)),
      title = c.title.map(WireEvent.CandidateTitle.lift.carried(_))
    )

  private def wirePassage(passage: Event.Candidate.Passage): WireEvent.Passage =
    WireEvent.Passage(
      name = WireEvent.Passage.Name.lift.carried(passage.name),
      quote = WireEvent.Passage.Quote.lift.carried(passage.quote),
      start = WireEvent.Passage.Start.lift.carried(passage.start),
      end = WireEvent.Passage.End.lift.carried(passage.end),
      context = WireEvent.Passage.Context.lift.carried(passage.context)
    )

  def wireCorrection(c: Event.Correction): WireEvent.Correction =
    WireEvent.Correction(
      id = WireEvent.CorrectionId.lift.carried(c.id),
      targetKind = WireEvent.TargetKind.lift.carried(c.targetKind),
      targetId = WireEvent.TargetId.lift.carried(c.targetId),
      field = WireEvent.Field.lift.carried(c.field.wire),
      value = WireEvent.Value.lift.carried(RawText.lifted(correctionText(c.value))),
      upstreamValue = WireEvent.UpstreamValue.lift.carried(RawText.lifted(correctionText(c.upstreamValue))),
      status = WireEvent.StatusValue.lift.carried(c.status.wire),
      upstream = c.upstream.map(WireEvent.Upstream.lift.carried(_)),
      upstreamNow = c.upstreamNow.map(now => WireEvent.UpstreamNow.lift.carried(RawText.lifted(correctionText(now)))),
      label = c.label.map(WireEvent.CorrectionLabel.lift.carried(_)),
      createdAt = WireEvent.CreatedAt.lift.carried(c.createdAt),
      checkedAt = c.checkedAt.map(WireEvent.CheckedAt.lift.carried(_))
    )

  def wireCorrectionPage(page: Event.Correction.Page): WireEvent.Correction.Page =
    WireEvent.Correction.Page(
      total = WireEvent.Correction.Page.Total.lift.carried(page.total),
      corrections = page.corrections.map(wireCorrection)
    )

  def wireCatalogueRef(r: Event.CatalogueRef): WireEvent.CatalogueRef =
    WireEvent.CatalogueRef(
      provider = WireEvent.Provider.lift.carried(r.provider),
      providerId = WireEvent.ProviderId.lift.carried(r.providerId),
      url = r.url.map(WireEvent.Url.lift.carried(_)),
      title = WireEvent.RefTitle.lift.carried(r.title),
      licence = WireEvent.Licence.lift.carried(r.licence),
      citation = WireEvent.Citation.lift.carried(r.citation),
      vei = r.vei.map(v => WireEvent.Vei.lift.carried(v)),
      magnitude = r.magnitude.map(m => WireEvent.Magnitude.lift.carried(m)),
      deaths = r.deaths.map(d => WireEvent.Deaths.lift.carried(d)),
      retrievedAt = r.retrievedAt.map(WireEvent.RetrievedAt.lift.carried(_))
    )

  def wireListing(
      listing: Event.CatalogueListing,
      reported: Map[Event.Catalogue, CatalogueStanding.Terms],
      found: PluginContribution.Standing
  ): WireEvent.CatalogueInfo =
    val provider = Event.Catalogue.lift.carried(listing.id)
    val terms = reported.get(provider)
    WireEvent.CatalogueInfo(
      id = WireEvent.CatalogueId.lift.carried(listing.id),
      title = listing.info.fold(WireEvent.CatalogueTitle.lift.carried(listing.id))(info =>
        WireEvent.CatalogueTitle.lift.carried(info.title)
      ),
      licence = listing.info
        .map(info => WireEvent.Licence.lift.carried(info.licence))
        .orElse(terms.map(found => WireEvent.Licence.lift.carried(found.licence)))
        .getOrElse(WireEvent.Licence.lift.carried(Event.CatalogueRef.Licence.unregistered)),
      citation = listing.info
        .map(info => WireEvent.Citation.lift.carried(info.citation))
        .orElse(terms.map(found => WireEvent.Citation.lift.carried(found.citation)))
        .getOrElse(WireEvent.Citation.lift.carried(Event.CatalogueRef.Citation.unregistered(provider))),
      home = listing.info.map(info => WireEvent.Home.lift.carried(info.home)),
      records = WireEvent.CatalogueRecords.lift.carried(listing.records),
      configured = listing.configuration match
        case Event.CatalogueListing.Configuration.Configured   => WireEvent.CatalogueConfigured.yes
        case Event.CatalogueListing.Configuration.Unconfigured => WireEvent.CatalogueConfigured.no
      ,
      standing = found match
        case PluginContribution.Standing.Installed(plugin) =>
          PluginStanding.Installed(PluginStanding.Plugin.lift.carried(plugin))
        case PluginContribution.Standing.Known(plugin) =>
          PluginStanding.Known(PluginStanding.Plugin.lift.carried(plugin))
        case PluginContribution.Standing.NotInstalled => PluginStanding.NotInstalled
    )

  def wireAction(a: Event.Lead.Action): WireEvent.Lead.Action =
    WireEvent.Lead.Action(
      kind = WireEvent.ActionKind.lift.carried(a.kind),
      label = WireEvent.ActionLabel.lift.carried(a.label),
      command = WireEvent.Command.lift.carried(a.command),
      query = a.query.map(WireEvent.ActionQuery.lift.carried(_))
    )

  def wireLead(l: Event.Lead): WireEvent.Lead =
    WireEvent.Lead(
      eventId = WireEvent.Id.lift.carried(l.eventId),
      label = WireEvent.Label.lift.carried(l.label),
      kind = WireEvent.Kind.lift.carried(l.kind),
      tier = l.tier.transformInto[WireEvent.Tier],
      years = WireEvent.Years.lift.carried(l.years),
      text = WireEvent.LeadText.lift.carried(l.text),
      actions = l.actions.map(wireAction),
      findingsNear = WireEvent.FindingsNear.lift.carried(l.findingsNear),
      candidates = WireEvent.Candidates.lift.carried(l.candidates)
    )

  def wireLeadPage(page: Event.Lead.Page): WireEvent.Lead.Page =
    WireEvent.Lead.Page(
      total = WireEvent.Lead.Page.Total.lift.carried(page.total),
      leads = page.leads.map(wireLead)
    )

  def wireGeo(g: Event.Geo): WireEvent.Geo =
    WireEvent.Geo(
      id = WireEvent.Id.lift.carried(g.event.id),
      label = WireEvent.Label.lift.carried(g.event.label),
      kind = WireEvent.Kind.lift.carried(g.event.kind),
      scale = g.event.scale.transformInto[WireEvent.Scale],
      historicity = WireEvent.Historicity.lift.carried(g.event.historicity),
      timeSpan = wireTimeSpan(g.event.timeSpan),
      lat = WireEvent.Lat.lift.carried(g.lat),
      lon = WireEvent.Lon.lift.carried(g.lon),
      anchor = WireEvent.Anchor.lift.carried(g.anchor),
      placeId = g.event.placeId.map(WirePlace.Id.lift.carried(_)),
      placeLabel = g.placeLabel.map(WireEvent.PlaceLabel.lift.carried(_)),
      parentId = g.event.parentId.map(WireEvent.Id.lift.carried(_)),
      outline = g.outline.map(WireEvent.Outline.lift.carried(_)),
      tier = g.event.tier.transformInto[WireEvent.Tier],
      size = g.size.map(WireEvent.Size.lift.carried(_)),
      precision = g.event.precision.transformInto[WireEvent.Precision],
      dating = g.dating.map(WireEvent.GeoDating.lift.carried(_))
    )

  def wireGeoList(list: Event.Geo.List): WireEvent.Geo.List =
    WireEvent.Geo.List(
      events = list.events.map(wireGeo),
      unplaced = WireEvent.Geo.List.Unplaced.lift.carried(list.unplaced),
      imprecise = WireEvent.Geo.List.Imprecise.lift.carried(list.imprecise)
    )

  def wireEntry(entry: Event.Entry): WireEvent.Entry =
    val e = entry.event
    WireEvent.Entry(
      event = wireSummary(e),
      geometry = e.geometry.map(WireEvent.Geometry.lift.carried(_)),
      parent = entry.parent.map(wireSummary),
      children = entry.children.map(wireSummary),
      datings = entry.datings.map(wireDating),
      edges = entry.edges.map(wireEdge),
      participants = entry.participants.map(wireParticipant),
      wikidata = e.wikidata.map(WireEvent.Wikidata.lift.carried(_)),
      media = Vector.empty,
      tier = e.tier.transformInto[WireEvent.Tier],
      names = e.names.map(WireEvent.Names.lift.carried(_)),
      catalogue = entry.catalogueRefs.map(wireCatalogueRef),
      sources = entry.sources.map(wireSourceRef),
      findings = entry.findings.map(wireFindingRef),
      articles = Vector.empty,
      candidates = entry.candidates.map(wireCandidate),
      leads = entry.lead.toVector.map(wireLead),
      corrections = entry.corrections.map(wireCorrection),
      creator = e.creator.map(wireCreator),
      createdAt = e.createdAt.map(WireEvent.CreatedAt.lift.carried(_))
    )

  private def wireCreator(creator: Creator): Creation =
    creator match
      case Creator.Unattributed(surface) =>
        Creation(
          kind = Creation.Kind.Unattributed,
          surface = Some(wireSurface(surface)),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Manual(surface) =>
        Creation(
          kind = Creation.Kind.Manual,
          surface = wireSurfacePart(surface),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Automated(plugin, workflow, agent, surface) =>
        Creation(
          kind = Creation.Kind.Automated,
          surface = wireSurfacePart(surface),
          plugin = known(plugin).map(Creation.Plugin.lift.carried(_)),
          workflow = known(workflow).map(Creation.Workflow.lift.carried(_)),
          agent = wireAgentPart(agent),
          job = None
        )
      case Creator.Unknown(job) =>
        Creation(
          kind = Creation.Kind.Unknown,
          surface = None,
          plugin = None,
          workflow = None,
          agent = None,
          job = job.map(part => Creation.Job.lift.carried(part))
        )

  private def wireSurface(surface: Creator.Surface): Creation.Surface =
    surface match
      case Creator.Surface.Rest     => Creation.Surface.Rest
      case Creator.Surface.Mcp      => Creation.Surface.Mcp
      case Creator.Surface.Cli      => Creation.Surface.Cli
      case Creator.Surface.Web      => Creation.Surface.Web
      case Creator.Surface.Internal => Creation.Surface.Internal

  private def wireSurfacePart(part: Creator.Part[Creator.Surface]): Option[Creation.Surface] =
    part match
      case Creator.Part.Known(surface) => Some(wireSurface(surface))
      case Creator.Part.Unrecorded     => None

  private def known[A](part: Creator.Part[A]): Option[A] =
    part match
      case Creator.Part.Known(name) => Some(name)
      case Creator.Part.Unrecorded  => None

  private def wireAgentPart(part: Creator.Part[Creator.Agent]): Option[Creation.Agent] =
    part match
      case Creator.Part.Known(agent) =>
        agent match
          case Creator.Agent.Model(definition, provider, model) =>
            Some(
              Creation.Agent(
                Creation.Agent.Runner.Model,
                Some(Creation.Definition.lift.carried(definition)),
                Some(Creation.Provider.lift.carried(provider)),
                Some(Creation.Model.lift.carried(model))
              )
            )
          case Creator.Agent.RunModels(definition) =>
            Some(
              Creation.Agent(
                Creation.Agent.Runner.Model,
                definition.map(Creation.Definition.lift.carried(_)),
                None,
                None
              )
            )
          case Creator.Agent.Code => Some(Creation.Agent(Creation.Agent.Runner.Code, None, None, None))
      case Creator.Part.Unrecorded => None
