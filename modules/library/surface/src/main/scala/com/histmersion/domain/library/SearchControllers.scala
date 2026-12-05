package com.histmersion.domain.library

import com.histmersion.api.kernel.time.Year as WireYear
import com.histmersion.api.library.Citekey as WireCitekey
import com.histmersion.api.library.findings.Finding as WireFinding
import com.histmersion.api.library.search.{
  Facet as WireFacet,
  Histogram as WireHistogram,
  Search as Wire,
  Spot as WireSpot
}
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.api.library.sources.Source as WireSource
import com.histmersion.domain.kernel.geo.{Latitude, Longitude}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.search.{Facet, Filter, Histogram, Search, SearchService, Spot, Tree}
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.{Newtype, Refusal}
import com.histmersion.util.nonempty.NonEmptyVector

final class SearchControllers(search: SearchService, limits: Search.Limits, timeline: Histogram.Limits):
  import SearchControllers.*

  def sources(asked: Wire.Asked): Either[Problems, Wire.Found] =
    for
      filter <- parsed(asked)
      found <- search.sources(
        filter,
        limits.paging(
          limit = asked.limit.map(Paging.Asked.lift.carried(_)),
          from = asked.offset.map(Paging.Asked.lift.carried(_))
        )
      )
    yield Wire.Found.of(
      total = Wire.Count.lift.carried(found.total),
      hits = found.hits.map(wire),
      offset = Wire.Count.lift.carried(found.from)
    )

  def feed(asked: WireSpot.Asked): Either[Problems, Vector[WireSpot]] =
    spots(asked).map(_.hits)

  def spots(asked: WireSpot.Asked): Either[Problems, WireSpot.Page] =
    val page = limits.feed(
      limit = asked.filter.limit.map(Paging.Asked.lift.carried(_)),
      from = asked.filter.offset.map(Paging.Asked.lift.carried(_))
    )
    for
      filter <- spotted(asked)
      found <- search.spots(filter, page)
    yield WireSpot.Page.of(
      total = Wire.Count.lift.carried(found.total),
      hits = found.items.map(spot),
      offset = Wire.Count.lift.carried(page.from)
    )

  def facets(asked: WireFacet.Asked): Either[Problems, Vector[WireFacet]] =
    for
      field <- Facet.FieldWord
        .field(Facet.FieldWord.lift.carried(asked.field))
        .toRight(refused(Facet.FieldWord.typeName))
      filter <- parsed(asked.filter)
      found <- search.facets(
        Facet.Asked(
          field = field,
          prefix = asked.prefix.map(Facet.Prefix.lift.carried(_)),
          filter = filter,
          size = limits.paging(limit = asked.filter.limit.map(Paging.Asked.lift.carried(_)), from = None).size
        )
      )
    yield found.map(facet)

  def histogram(asked: WireHistogram.Asked): Either[Problems, WireHistogram] =
    for
      grouping <- Histogram.AxisWord
        .grouping(asked.by.map(Histogram.AxisWord.lift.carried(_)))
        .toRight(refused(Histogram.AxisWord.typeName))
      unit <- Histogram.UnitWord
        .unit(asked.unit.map(Histogram.UnitWord.lift.carried(_)))
        .toRight(refused(Histogram.UnitWord.typeName))
      filter <- parsed(asked.filter)
      found <- search.histogram(
        Histogram.Asked(
          unit = unit,
          grouping = grouping,
          filter = filter,
          width = asked.size.map(Histogram.Width.lift.carried(_)),
          depth = asked.depth.map(Histogram.Depth.lift.carried(_)),
          samples = asked.samples.map(Histogram.Samples.lift.carried(_)),
          asOf = asked.asOf.map(Histogram.Edge.lift.carried(_))
        ),
        timeline
      )
    yield WireHistogram(
      from = WireYear.lift.carried(found.from),
      to = WireYear.lift.carried(found.to),
      bucket = WireHistogram.Width.lift.carried(found.width),
      buckets = found.bins.map(bin =>
        WireHistogram.Bucket(
          start = WireYear.lift.carried(bin.start),
          end = WireYear.lift.carried(bin.end),
          count = WireHistogram.Count.lift.carried(bin.count)
        )
      ),
      by = found.grouping match
        case Histogram.Grouping.Time       => WireHistogram.Axis.time
        case Histogram.Grouping.Region     => WireHistogram.Axis("region")
        case Histogram.Grouping.TimeRegion => WireHistogram.Axis("time,region")
        case Histogram.Grouping.RegionTime => WireHistogram.Axis("region,time")
      ,
      unit = found.unit match
        case Histogram.Unit.Sources  => WireHistogram.Unit("sources")
        case Histogram.Unit.Findings => WireHistogram.Unit("findings")
        case Histogram.Unit.Starts   => WireHistogram.Unit("starts")
      ,
      total = WireHistogram.Count.lift.carried(found.tree.total),
      depth = WireHistogram.Depth.lift.carried(found.depth),
      asOf = found.tree.asOf.map(WireYear.lift.carried(_)),
      tree = found.tree.buckets.map(node)
    )

  private def node(bucket: Tree.Bucket): WireHistogram.Node =
    val count = WireHistogram.Count.lift.carried(bucket.count)
    val samples = bucket.samples.map(sample =>
      WireHistogram.Node.Sample(
        citekey = WireCitekey.lift.carried(sample.citekey),
        title = WireSource.Title.lift.carried(sample.title)
      )
    )
    val children = bucket.children.map(node)
    val overlap = WireHistogram.Count.lift.carried(bucket.overlap)
    bucket.heading match
      case Tree.Heading.Years(start, end) =>
        WireHistogram.Node.years(
          start = WireYear.lift.carried(start),
          end = WireYear.lift.carried(end),
          count = count,
          overlap = overlap,
          children = children,
          samples = samples
        )
      case Tree.Heading.Unlocated     => WireHistogram.Node.unlocated(count = count, samples = samples)
      case Tree.Heading.Region(place) =>
        val period = place.bounds.closed
        WireHistogram.Node(
          label = WireHistogram.Node.Label.lift.carried(place.label),
          key = WireHistogram.Node.Key.lift.carried(place.id),
          kind = WireHistogram.Node.Kind.region,
          start = period.map((start, _) => WireYear.lift.carried(start)),
          end = period.map((_, end) => WireYear.lift.carried(end)),
          placeId = Some(WireHistogram.Node.PlaceId.lift.carried(place.id)),
          count = count,
          overlap = overlap,
          contested = place.standing match
            case Place.Standing.Contested => WireFacet.Contested.contested
            case Place.Standing.Settled   => WireFacet.Contested.settled
          ,
          alsoUnder = bucket.alsoUnder.map(WireHistogram.Node.Label.lift.carried(_)),
          children = children,
          samples = samples
        )

  def quick(words: Option[Wire.Words], limit: Option[Wire.Count]): Either[Problems, Vector[Wire.Listed]] =
    val filter = Filter(
      words = words.map(Filter.Words.lift.carried(_)).flatMap(Filter.Words.trimmed),
      title = None,
      tags = Vector.empty,
      authors = Vector.empty,
      places = Vector.empty,
      topics = Vector.empty,
      statuses = Vector.empty,
      years = Filter.Bounds.open,
      span = Filter.Bounds.open,
      box = None,
      sort = Filter.Sort.Relevance
    )
    search
      .sources(filter, limits.paging(limit = limit.map(Paging.Asked.lift.carried(_)), from = None))
      .map(_.hits.map(hit => listed(hit.source, hit.text)))

object SearchControllers:
  private def malformed[T](refusal: Refusal[T]): Problems =
    NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype))

  private def refused(name: Newtype.Name): Problems = NonEmptyVector.one(LibraryControllers.Problem.Malformed(name))

  private def year(asked: Option[WireYear]): Either[Problems, Option[Year]] =
    asked.fold[Either[Problems, Option[Year]]](Right(None))(one =>
      Year.lift.parsed(one).map(Some(_)).left.map(malformed)
    )

  private def box(asked: Wire.Asked): Either[Problems, Option[Filter.Box]] =
    (asked.minLon, asked.minLat, asked.maxLon, asked.maxLat) match
      case (Some(west), Some(south), Some(east), Some(north)) =>
        for
          w <- Longitude.lift.parsed(west).left.map(malformed)
          s <- Latitude.lift.parsed(south).left.map(malformed)
          e <- Longitude.lift.parsed(east).left.map(malformed)
          n <- Latitude.lift.parsed(north).left.map(malformed)
        yield Some(Filter.Box(west = w, south = s, east = e, north = n))
      case _ => Right(None)

  private def statuses(asked: Wire.Asked): Either[Problems, Vector[Source.Status]] =
    val words = asked.status.toVector.flatMap(word => Filter.StatusWord.listed(Filter.StatusWord.lift.carried(word)))
    val known = words.flatMap(Filter.StatusWord.status)
    if known.size == words.size then Right(known) else Left(refused(Filter.StatusWord.typeName))

  private def sort(asked: Wire.Asked): Either[Problems, Filter.Sort] =
    asked.sort.fold[Either[Problems, Filter.Sort]](Right(Filter.Sort.Relevance))(word =>
      Filter.SortWord.sort(Filter.SortWord.lift.carried(word)).toRight(refused(Filter.SortWord.typeName))
    )

  def parsed(asked: Wire.Asked): Either[Problems, Filter] =
    for
      yearFrom <- year(asked.yearFrom)
      yearTo <- year(asked.yearTo)
      from <- year(asked.from)
      to <- year(asked.to)
      within <- box(asked)
      standing <- statuses(asked)
      order <- sort(asked)
    yield Filter(
      words = asked.q.map(Filter.Words.lift.carried(_)).flatMap(Filter.Words.trimmed),
      title = asked.title.map(Filter.TitlePart.lift.carried(_)).flatMap(Filter.TitlePart.trimmed),
      tags = asked.tag.toVector.flatMap(tag => Filter.Tag.listed(Filter.Tag.lift.carried(tag))),
      authors =
        asked.author.toVector.flatMap(author => Filter.AuthorPart.listed(Filter.AuthorPart.lift.carried(author))),
      places = asked.place.toVector.flatMap(place => Filter.PlaceWord.listed(Filter.PlaceWord.lift.carried(place))),
      topics = asked.topic.toVector.flatMap(topic => Filter.Topic.listed(Filter.Topic.lift.carried(topic))),
      statuses = standing,
      years = Filter.Bounds(lower = yearFrom, upper = yearTo),
      span = Filter.Bounds(lower = from, upper = to),
      box = within,
      sort = order
    )

  private def status(status: Source.Status): WireSource.Status = status match
    case Source.Status.Foundational => WireSource.Status.Foundational
    case Source.Status.Current      => WireSource.Status.Current
    case Source.Status.Contested    => WireSource.Status.Contested
    case Source.Status.Superseded   => WireSource.Status.Superseded
    case Source.Status.Debunked     => WireSource.Status.Debunked
    case Source.Status.Retracted    => WireSource.Status.Retracted
    case Source.Status.Unassessed   => WireSource.Status.Unassessed

  private def listed(source: Source, text: Search.Text): Wire.Listed =
    val (snippet, heading) = text match
      case Search.Text.Matched(snippet, heading) => (snippet, heading)
      case Search.Text.Unmatched                 => (None, None)
    Wire.Listed(
      citekey = WireCitekey.lift.carried(source.citekey),
      title = WireSource.Title.lift.carried(source.title),
      year = source.year.map(WireYear.lift.carried(_)),
      status = status(source.status),
      topics = source.topics.map(WireSource.Topic.lift.carried(_)),
      regions = source.regions.map(WireSource.Region.lift.carried(_)),
      periodStart = source.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = source.period.map(period => WireYear.lift.carried(period.end)),
      summary = source.summary.map(WireSource.Summary.lift.carried(_)),
      snippet = snippet.map(Wire.Snippet.lift.carried(_)),
      matchedHeading = heading.map(Wire.Heading.lift.carried(_)),
      doi = source.doi.map(WireSource.Doi.lift.carried(_)),
      authors = source.authors.map(WireSource.Author.lift.carried(_))
    )

  private def reason(why: Search.Why): Wire.Reason = why match
    case Search.Why.TitleMatches(words)   => Wire.Reason.titleMatches(Wire.Words.lift.carried(words))
    case Search.Why.SummaryMatches(words) => Wire.Reason.summaryMatches(Wire.Words.lift.carried(words))
    case Search.Why.TextMatches(words)    => Wire.Reason.textMatches(Wire.Words.lift.carried(words))
    case Search.Why.Tagged(tag)           => Wire.Reason.tagged(Wire.Tag.lift.carried(tag))
    case Search.Why.Authored(author)      => Wire.Reason.authored(WireSource.Author.lift.carried(author))
    case Search.Why.InRegion(region)      => Wire.Reason.inRegion(WireSource.Region.lift.carried(region))
    case Search.Why.OnTopic(topic)        => Wire.Reason.onTopic(Wire.Topic.lift.carried(topic))
    case Search.Why.HasStatus(standing)   => Wire.Reason.hasStatus(status(standing))
    case Search.Why.Published(year)       => Wire.Reason.published(WireYear.lift.carried(year))
    case Search.Why.InPeriod(period)      =>
      Wire.Reason.inPeriod(start = WireYear.lift.carried(period.start), end = WireYear.lift.carried(period.end))

  private def reason(why: Search.Match.Why): Wire.Reason = why match
    case Search.Match.Why.InPeriod       => Wire.Reason.inSpan
    case Search.Match.Why.InBox          => Wire.Reason.inBox
    case Search.Match.Why.AtPlace(label) => Wire.Reason.atPlace(Wire.Match.Place.lift.carried(label))
    case Search.Match.Why.Tagged(tag)    => Wire.Reason.tagged(Wire.Tag.lift.carried(tag))

  private def matched(found: Search.Match): Wire.Match =
    val finding = found.finding
    Wire.Match(
      id = Wire.Match.Id.lift.carried(finding.id),
      claim = WireFinding.Claim.lift.carried(finding.claim),
      regionName = finding.region.map(WireFinding.Region.lift.carried(_)),
      lon = finding.point.map(point => WireFinding.Degrees.lift.carried(point.longitude)),
      lat = finding.point.map(point => WireFinding.Degrees.lift.carried(point.latitude)),
      periodStart = finding.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = finding.period.map(period => WireYear.lift.carried(period.end)),
      periodName = finding.periodName.map(WireFinding.PeriodName.lift.carried(_)),
      tags = finding.tags.map(WireFinding.Tag.lift.carried(_)),
      why = found.why.map(reason),
      places = found.places.map(Wire.Match.Place.lift.carried(_))
    )

  private def confidence(level: Finding.Confidence): WireFinding.Confidence = level match
    case Finding.Confidence.High      => WireFinding.Confidence.High
    case Finding.Confidence.Medium    => WireFinding.Confidence.Medium
    case Finding.Confidence.Low       => WireFinding.Confidence.Low
    case Finding.Confidence.Contested => WireFinding.Confidence.Contested

  private def significance(weight: Finding.Significance): WireFinding.Significance = weight match
    case Finding.Significance.Mention      => WireFinding.Significance.Mention
    case Finding.Significance.Discussion   => WireFinding.Significance.Discussion
    case Finding.Significance.Analysis     => WireFinding.Significance.Analysis
    case Finding.Significance.PrimaryTopic => WireFinding.Significance.PrimaryTopic

  private def spot(found: Spot): WireSpot =
    val finding = found.finding
    val source = found.source
    val doi = source.doi.map(WireSource.Doi.lift.carried(_))
    WireSpot(
      citekey = WireCitekey.lift.carried(finding.citekey),
      title = WireSource.Title.lift.carried(source.title),
      claim = WireFinding.Claim.lift.carried(finding.claim),
      regionName = finding.region.map(WireFinding.Region.lift.carried(_)),
      lon = finding.point.map(point => WireFinding.Degrees.lift.carried(point.longitude)),
      lat = finding.point.map(point => WireFinding.Degrees.lift.carried(point.latitude)),
      periodStart = finding.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = finding.period.map(period => WireYear.lift.carried(period.end)),
      confidence = finding.confidence.map(confidence),
      significance = finding.significance.map(significance),
      doi = doi,
      sourceKind = Some(
        WireSpot.kindOf(
          doi = doi,
          venue = source.venue.map(WireSource.Venue.lift.carried(_)),
          provenance = source.provenance.map(WireSource.Provenance.lift.carried(_)),
          tags = source.tags.map(WireSource.Tag.lift.carried(_)),
          topics = source.topics.map(WireSource.Topic.lift.carried(_))
        )
      )
    )

  private def spotted(asked: WireSpot.Asked): Either[Problems, Filter] =
    parsed(asked.filter).map { filter =>
      val region = asked.region
        .map(Filter.PlaceWord.lift.carried(_))
        .flatMap(Filter.PlaceWord.trimmed)
        .toVector
      Filter(
        words = filter.words,
        title = filter.title,
        tags = filter.tags,
        authors = filter.authors,
        places = filter.places ++ region,
        topics = filter.topics,
        statuses = filter.statuses,
        years = filter.years,
        span = filter.span,
        box = filter.box,
        sort = filter.sort
      )
    }

  private def facet(found: Facet): WireFacet =
    WireFacet(
      value = WireFacet.Value.lift.carried(found.value),
      count = WireFacet.Count.lift.carried(found.count),
      id = found.place.map(place => WireFacet.Id.lift.carried(place.id)),
      contested = found.place.map(_.standing) match
        case Some(Place.Standing.Contested)      => WireFacet.Contested.contested
        case Some(Place.Standing.Settled) | None => WireFacet.Contested.settled
    )

  private def wire(hit: Search.Hit): Wire.Hit =
    Wire.Hit(source = listed(hit.source, hit.text), matched = hit.matched.map(matched), why = hit.why.map(reason))
