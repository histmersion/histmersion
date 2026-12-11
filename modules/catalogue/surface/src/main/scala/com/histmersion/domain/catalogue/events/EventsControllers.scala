package com.histmersion
package domain.catalogue.events

import api.catalogue.events.{Event as WireEvent, EventsOperations}
import api.catalogue.places.Place as WirePlace
import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import domain.catalogue.places.{Place, PlaceScopeService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final class EventsControllers(
    events: EventService,
    placeScope: PlaceScopeService,
    limits: EventsControllers.Limits
):
  import EventsControllers.*

  def markdown[I, O](operation: EventsOperations[I, O], input: I, answer: O): Markdown = operation match
    case EventsOperations.Events =>
      answer.markdownList(Some(WireEvent.Page.FullSetMax.lift.carried(limits.fullSetMax)))
    case EventsOperations.Geo | EventsOperations.Show | EventsOperations.Corrections | EventsOperations.Catalogues |
        EventsOperations.Leads =>
      EventsOperations.markdown(operation, input, answer)

  private def queryOf(input: EventsOperations.ListInput): Either[Problems, Event.Query] =
    val (q, tags, places, from, to, limit, offset, title, text, kind, historicity, placeId, tier, context, area) =
      input
    for
      fromYear <- yearOf(from)
      toYear <- yearOf(to)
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
            offset = Some(Event.Query.Filter.Offset.lifted(offset.map(o => o.shown.toInt).getOrElse(0)))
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
        periodOf(asked.filter.from, asked.filter.to)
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
      case Some(entry) => Right(wireEntry(entry))
      case None        => Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id.lift.carried(id))))
    }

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

  def catalogues()(using granted: Granted.CatalogueRead): Either[Problems, Vector[WireEvent.CatalogueInfo]] =
    events.catalogues.map(_.map(wireCatalogue))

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

object EventsControllers:
  final case class Limits(
      pageSize: Limits.PageSize,
      correctionsPageSize: Limits.PageSize,
      maxPage: Limits.MaxPage,
      fullSetMax: Limits.FullSetMax,
      mapLimit: Limits.MapLimit,
      outlineTolerance: Limits.OutlineTolerance,
      leadsKm: Limits.LeadsKm,
      leadsYears: Limits.LeadsYears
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
      field = WireEvent.Field.lift.carried(c.field),
      value = WireEvent.Value.lift.carried(c.value),
      upstreamValue = WireEvent.UpstreamValue.lift.carried(c.upstreamValue),
      status = statusWire(c.status),
      upstream = c.upstream.map(WireEvent.Upstream.lift.carried(_)),
      upstreamNow = c.upstreamNow.map(WireEvent.UpstreamNow.lift.carried(_)),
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

  def wireCatalogue(c: Event.CatalogueInfo): WireEvent.CatalogueInfo =
    WireEvent.CatalogueInfo(
      id = WireEvent.CatalogueId.lift.carried(c.id),
      title = WireEvent.CatalogueTitle.lift.carried(c.title),
      licence = WireEvent.Licence.lift.carried(c.licence),
      citation = WireEvent.Citation.lift.carried(c.citation),
      home = WireEvent.Home.lift.carried(c.home)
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

  private def statusWire(status: Event.Correction.Status): WireEvent.StatusValue =
    status match
      case Event.Correction.Status.Active   => WireEvent.StatusValue("active")
      case Event.Correction.Status.Agreed   => WireEvent.StatusValue("agreed")
      case Event.Correction.Status.Conflict => WireEvent.StatusValue("conflict")
