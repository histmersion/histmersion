package com.histmersion
package domain.research.articles

import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.citations.Edge as WireEdge
import api.library.sources.Source as WireSource
import api.research.articles.{Coverage as Wire, Slug as WireSlug}
import domain.catalogue.events.Event
import domain.kernel.problem.Problems
import domain.library.citations.Edge
import domain.library.sources.Source
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

final class CoverageControllers(articles: ArticleService, coverage: CoverageService, nearby: Coverage.Nearby):
  import CoverageControllers.*

  def coverage(asked: WireSlug): Either[Problems, Wire] =
    for
      slug <- Slug
        .parsed(Slug.Asked.lift.carried(asked))
        .left
        .map(refusal => NonEmptyVector.one(ArticlesControllers.Problem.Malformed(refusal.newtype)))
      current <- articles.canonical(slug)
      stored <- articles.load(current)
      found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
      covered <- coverage.of(found)
      shown <- covered.toRight[Problems](NonEmptyVector.one(Coverage.Problem.Unrecorded(found.slug)))
      led <- led(shown, found.body, nearby)
    yield led

object CoverageControllers:
  def wire(coverage: Coverage, leads: Vector[Event.Lead.Nearby]): Wire =
    wire(coverage).modify(_.eventLeads).setTo(leads.map(lead))

  def led(coverage: Coverage, body: Article.Body, nearby: Coverage.Nearby): Either[Problems, Wire] =
    nearby.events(Coverage.Nearby.asked(coverage, body)).map(wire(coverage, _))

  private def lead(found: Event.Lead.Nearby): Wire.Lead =
    Wire.Lead(
      eventId = Wire.Lead.Event.lift.carried(found.eventId),
      label = Wire.Lead.Label.lift.carried(found.label),
      kind = Wire.Lead.Kind.lift.carried(found.kind),
      years = Wire.Lead.Years.lift.carried(found.years),
      size = found.size.map(Wire.Lead.Size.lift.carried(_)),
      findingsNear = Wire.Count.lift.carried(found.findingsNear),
      provider = Wire.Lead.Provider.lift.carried(found.provider)
    )

  def wire(coverage: Coverage): Wire =
    val filter = wire(coverage.filter)
    Wire(
      slug = WireSlug.lift.carried(coverage.slug),
      filter = filter,
      filterLine = filter.line,
      total = Wire.Count.lift.carried(coverage.total),
      checked = Wire.Count.lift.carried(coverage.checked),
      cited = coverage.cited.map(source),
      notUsed = coverage.notUsed.map(entry =>
        Wire.Entry(source = source(entry.source), reason = entry.reason.map(Wire.Rationale.lift.carried(_)))
      ),
      citedOutside = coverage.citedOutside.map(WireCitekey.lift.carried(_)),
      statuses = coverage.statuses.map(tally =>
        Wire.Tally(status = wire(tally.status), count = Wire.Count.lift.carried(tally.count))
      ),
      edges = coverage.edges.map(edge =>
        Wire.Edge(
          from = WireCitekey.lift.carried(edge.from),
          kind = wire(edge.kind),
          to = WireCitekey.lift.carried(edge.to)
        )
      ),
      searches = coverage.searches.map(search =>
        Wire.Search(
          query = Wire.Filter.Query.lift.carried(search.query),
          total = Wire.Count.lift.carried(search.total),
          cited = search.cited.map(WireCitekey.lift.carried(_))
        )
      ),
      reasons = coverage.reasons.map(reason =>
        Wire
          .Reason(citekey = WireCitekey.lift.carried(reason.target), reason = Wire.Rationale.lift.carried(reason.text))
      ),
      drift = coverage.drift.map(drift =>
        Wire.Drift(kind = wire(drift.kind), citekeys = drift.targets.map(WireCitekey.lift.carried(_)))
      ),
      eventLeads = Vector.empty,
      critiques = coverage.critiques.map(critique)
    )

  private def wire(filter: Article.Filter): Wire.Filter =
    Wire.Filter(
      query = filter.query.map(Wire.Filter.Query.lift.carried(_)),
      topics = filter.topics.map(Wire.Filter.Topic.lift.carried(_)),
      tags = filter.tags.map(Wire.Filter.Tag.lift.carried(_)),
      status = filter.status.map(Wire.Filter.Status.lift.carried(_)),
      places = filter.places.map(Wire.Filter.Place.lift.carried(_)),
      authors = filter.authors.map(Wire.Filter.Author.lift.carried(_)),
      from = filter.from.map(WireYear.lift.carried(_)),
      to = filter.to.map(WireYear.lift.carried(_)),
      extraQueries = filter.extraQueries.map(Wire.Filter.Query.lift.carried(_))
    )

  private def wire(kind: Coverage.Drift.Kind): Wire.Drift.Kind = kind match
    case Coverage.Drift.Kind.Unplaced       => Wire.Drift.Kind.Unplaced
    case Coverage.Drift.Kind.ReasonForCited => Wire.Drift.Kind.ReasonForCited
    case Coverage.Drift.Kind.ReasonOutside  => Wire.Drift.Kind.ReasonOutside

  private[articles] def wire(status: Source.Status): WireSource.Status = status match
    case Source.Status.Foundational => WireSource.Status.Foundational
    case Source.Status.Current      => WireSource.Status.Current
    case Source.Status.Contested    => WireSource.Status.Contested
    case Source.Status.Superseded   => WireSource.Status.Superseded
    case Source.Status.Debunked     => WireSource.Status.Debunked
    case Source.Status.Retracted    => WireSource.Status.Retracted
    case Source.Status.Unassessed   => WireSource.Status.Unassessed

  private[articles] def wire(kind: Edge.Kind): WireEdge.Kind = kind match
    case Edge.Kind.References      => WireEdge.Kind.References
    case Edge.Kind.Challenges      => WireEdge.Kind.Challenges
    case Edge.Kind.Refutes         => WireEdge.Kind.Refutes
    case Edge.Kind.Updates         => WireEdge.Kind.Updates
    case Edge.Kind.SupersededBy    => WireEdge.Kind.SupersededBy
    case Edge.Kind.Supersedes      => WireEdge.Kind.Supersedes
    case Edge.Kind.Confirms        => WireEdge.Kind.Confirms
    case Edge.Kind.Cites           => WireEdge.Kind.Cites
    case Edge.Kind.FoundationalFor => WireEdge.Kind.FoundationalFor
    case Edge.Kind.CompilationOf   => WireEdge.Kind.CompilationOf
    case Edge.Kind.ReviewOf        => WireEdge.Kind.ReviewOf
    case Edge.Kind.Verifies        => WireEdge.Kind.Verifies

  private def source(source: Source): Wire.Source =
    Wire.Source(
      citekey = WireCitekey.lift.carried(source.citekey),
      title = WireSource.Title.lift.carried(source.title),
      year = source.year.map(WireYear.lift.carried(_)),
      status = wire(source.status),
      authors = source.authors.map(WireSource.Author.lift.carried(_))
    )

  private[articles] def critique(critique: Critique): Wire.Pair =
    Wire.Pair(
      src = side(critique.src),
      kinds = critique.kinds.map(kind => wire(kind)),
      dst = side(critique.dst),
      state = critique.state match
        case Critique.State.Addressed => Wire.Pair.State.Addressed
        case Critique.State.Reasoned  => Wire.Pair.State.Reasoned
        case Critique.State.Open      => Wire.Pair.State.Open
      ,
      reason = critique.reason.map(reason => Wire.Rationale.lift.carried(reason.text)),
      reasonBy = critique.reason.map(reason => Wire.Setter.lift.carried(reason.by))
    )

  private def side(side: Critique.Side): Wire.Side =
    Wire.Side(
      citekey = WireCitekey.lift.carried(side.citekey),
      title = side.title.map(WireSource.Title.lift.carried(_)),
      year = side.year.map(WireYear.lift.carried(_)),
      cited = side.citing match
        case Critique.Citing.Cited   => Wire.Side.Cited.cited
        case Critique.Citing.Uncited => Wire.Side.Cited.uncited
      ,
      mentions = Wire.Count.lift.carried(side.mentions)
    )
