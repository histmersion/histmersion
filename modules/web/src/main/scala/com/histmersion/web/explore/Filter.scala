package com.histmersion
package web.explore

import api.catalogue.events.EventsOperations
import api.catalogue.places.Place as CataloguePlace
import api.kernel.time.Year
import api.library.findings.Finding
import api.library.search.{Facet, Search}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.timeline.Interval
import web.kernel.map.Bounds
import web.kernel.route.Hashed

import java.util.Locale

import scala.math.abs

final case class Filter(
    words: Option[Search.Words],
    title: Option[Search.TitlePart],
    chips: Vector[Filter.Chip],
    yearFrom: Option[Year],
    yearTo: Option[Year],
    from: Option[Year],
    to: Option[Year],
    order: Option[Filter.Order],
    scope: Filter.Scope,
    box: Option[Filter.Box]
) derives CanEqual:
  def normalised: Filter =
    val (earliest, latest) = Filter.ordered(from, to)
    val (published, publishedUntil) = Filter.ordered(yearFrom, yearTo)
    Filter(
      words = words,
      title = title,
      chips = chips.distinct,
      yearFrom = published,
      yearTo = publishedUntil,
      from = earliest,
      to = latest,
      order = order,
      scope = scope,
      box = box
    )

  def adding(chip: Filter.Chip): Filter = withChips(chips :+ chip)

  def addingAll(more: Vector[Filter.Chip]): Filter = withChips(chips ++ more)

  def removing(chip: Filter.Chip): Filter = withChips(chips.filterNot(_ == chip))

  def searching(text: Option[Search.Words]): Filter = rebuilt(words = text)

  def during(start: Option[Year], end: Option[Year]): Filter = rebuilt(from = start, to = end).normalised

  def sorted(by: Option[Filter.Order]): Filter = rebuilt(order = by)

  def scoped(reach: Filter.Scope): Filter = rebuilt(scope = reach)

  def framed(by: Option[Filter.Box]): Filter = rebuilt(box = by)

  def span(time: UiConfig.Time): Regions =
    val interval = Interval.of(from = from, to = to, fallback = time, limits = Interval.Limits.configured(time))
    Regions(from = interval.from, to = interval.to)

  def published(start: Option[Year], end: Option[Year]): Filter =
    rebuilt(yearFrom = start, yearTo = end).normalised

  def titled(part: Option[Search.TitlePart]): Filter = rebuilt(title = part)

  def without(field: Filter.Chip.Field): Filter = withChips(chips.filterNot(_.field == field))

  def chipsOf(field: Filter.Chip.Field): Vector[Filter.Chip] = chips.filter(_.field == field)

  def cleared: Filter = Filter.none.during(start = from, end = to)

  def clearedAll: Filter = Filter.none.sorted(order).scoped(scope).framed(box)

  def periodSet(time: UiConfig.Time): Boolean =
    from.exists(_ != time.defaultFrom) || to.exists(_ != time.defaultTo)

  def active(time: UiConfig.Time): Vector[Filter.Active] =
    Vector(
      Option.when(periodSet(time))(
        Filter.Active.Period(from = from.getOrElse(time.defaultFrom), to = to.getOrElse(time.defaultTo))
      ),
      words.map(Filter.Active.Words(_)),
      title.map(Filter.Active.Title(_)),
      Option.when(yearFrom.isDefined || yearTo.isDefined)(Filter.Active.Published(from = yearFrom, to = yearTo))
    ).flatten ++ chips.map(Filter.Active.Chosen(_))

  def dropping(shown: Filter.Active, time: UiConfig.Time): Filter = shown match
    case Filter.Active.Period(_, _)    => during(start = Some(time.defaultFrom), end = Some(time.defaultTo))
    case Filter.Active.Words(_)        => searching(None)
    case Filter.Active.Title(_)        => titled(None)
    case Filter.Active.Published(_, _) => published(start = None, end = None)
    case Filter.Active.Chosen(chip)    => removing(chip)

  def boxed: Option[Filter.Box] = scope match
    case Filter.Scope.InView   => box
    case Filter.Scope.Anywhere => None

  def asking: Filter = rebuilt(box = boxed)

  def asked(limit: Option[Search.Count], offset: Option[Search.Count]): Search.Asked =
    val shown = boxed
    Search.Asked(
      q = words,
      tag = chips.collect { case Filter.Chip.Tag(tag) => tag }.toList,
      author = chips.collect { case Filter.Chip.Author(author) => author }.toList,
      place = chips.flatMap(_.where).toList,
      topic = chips.collect { case Filter.Chip.Topic(topic) => topic }.toList,
      status = chips.collect { case Filter.Chip.Status(status) => status }.toList,
      yearFrom = yearFrom,
      yearTo = yearTo,
      from = from,
      to = to,
      minLon = shown.map(_.west),
      minLat = shown.map(_.south),
      maxLon = shown.map(_.east),
      maxLat = shown.map(_.north),
      sort = order.map(_.wire),
      limit = limit,
      offset = offset,
      title = title,
      goal = goal
    )

  def serving(goal: Search.Goal): Filter =
    withChips(chips.filter(_.field != Filter.Chip.Field.Goals) :+ Filter.Chip.Goal(goal))

  def goal: Option[Search.Goal] = chips.collect { case Filter.Chip.Goal(goal) => goal }.lastOption

  private def withChips(changed: Vector[Filter.Chip]): Filter = rebuilt(chips = changed.distinct)

  private def rebuilt(
      words: Option[Search.Words] = words,
      title: Option[Search.TitlePart] = title,
      chips: Vector[Filter.Chip] = chips,
      yearFrom: Option[Year] = yearFrom,
      yearTo: Option[Year] = yearTo,
      from: Option[Year] = from,
      to: Option[Year] = to,
      order: Option[Filter.Order] = order,
      scope: Filter.Scope = scope,
      box: Option[Filter.Box] = box
  ): Filter =
    Filter(
      words = words,
      title = title,
      chips = chips,
      yearFrom = yearFrom,
      yearTo = yearTo,
      from = from,
      to = to,
      order = order,
      scope = scope,
      box = box
    )

object Filter:
  def none: Filter = Filter(
    words = None,
    title = None,
    chips = Vector.empty,
    yearFrom = None,
    yearTo = None,
    from = None,
    to = None,
    order = None,
    scope = Scope.Anywhere,
    box = None
  )

  private def ordered(one: Option[Year], other: Option[Year]): (Option[Year], Option[Year]) = (one, other) match
    case (Some(first), Some(second)) if summon[Ordering[Year]].gt(first, second) => (Some(second), Some(first))
    case _                                                                       => (one, other)

  enum Chip derives CanEqual:
    case Tag(tag: Search.Tag)
    case Author(author: Search.Author)
    case Place(place: Search.Place)
    case Gazetteer(id: CataloguePlace.Id)
    case Topic(topic: Search.Topic)
    case Status(status: Search.Status)
    case Goal(goal: Search.Goal)

    def field: Chip.Field = this match
      case Tag(_)       => Chip.Field.Tags
      case Author(_)    => Chip.Field.Authors
      case Place(_)     => Chip.Field.Places
      case Gazetteer(_) => Chip.Field.Gazetteers
      case Topic(_)     => Chip.Field.Topics
      case Status(_)    => Chip.Field.Statuses
      case Goal(_)      => Chip.Field.Goals

    def text: String = this match
      case Tag(tag)       => written(tag)
      case Author(author) => written(author)
      case Place(place)   => written(place)
      case Gazetteer(id)  => written(id)
      case Topic(topic)   => written(topic)
      case Status(status) => written(status)
      case Goal(goal)     => written(goal)

    def where: Option[Search.Place] = this match
      case Place(place)                                        => Some(place)
      case Gazetteer(id)                                       => Some(Search.Place.lift.rewrapped(id))
      case Tag(_) | Author(_) | Topic(_) | Status(_) | Goal(_) => None

  object Chip:
    enum Field derives CanEqual:
      case Tags
      case Authors
      case Places
      case Gazetteers
      case Topics
      case Statuses
      case Goals

      def key: String = this match
        case Tags       => "tag"
        case Authors    => "author"
        case Places     => "place"
        case Gazetteers => "placeId"
        case Topics     => "topic"
        case Statuses   => "status"
        case Goals      => "goal"

      def label: String = this match
        case Tags       => "Tag"
        case Authors    => "Author"
        case Places     => "Place"
        case Gazetteers => "Gazetteer place"
        case Topics     => "Topic"
        case Statuses   => "Status"
        case Goals      => "Goal"

      def facet: Facet.Field = this match
        case Tags                => Facet.Field("tags")
        case Authors             => Facet.Field("authors")
        case Places | Gazetteers => Facet.Field("places")
        case Topics              => Facet.Field("topics")
        case Statuses            => Facet.Field("status")
        case Goals               => Facet.Field("goals")

      def chip(text: String): Option[Chip] = this match
        case Tags       => present[Search.Tag](text).map(Chip.Tag(_))
        case Authors    => present[Search.Author](text).map(Chip.Author(_))
        case Places     => present[Search.Place](text).map(Chip.Place(_))
        case Gazetteers => present[CataloguePlace.Id](text).map(Chip.Gazetteer(_))
        case Topics     => present[Search.Topic](text).map(Chip.Topic(_))
        case Statuses   => present[Search.Status](text).map(Chip.Status(_))
        case Goals      => present[Search.Goal](text).map(Chip.Goal(_))

      def suggested(value: Facet.Value): Option[Chip] = chip(written(value))

    object Field:
      def keyed(key: String): Option[Field] = values.find(_.key == key)

      def facetted: Vector[Field] = values.toVector.filter(field => field != Gazetteers && field != Goals)

  enum Active derives CanEqual:
    case Period(from: Year, to: Year)
    case Words(words: Search.Words)
    case Title(title: Search.TitlePart)
    case Published(from: Option[Year], to: Option[Year])
    case Chosen(chip: Filter.Chip)

    def label: String = this match
      case Period(_, _)    => "Period"
      case Words(_)        => "Words"
      case Title(_)        => "Title"
      case Published(_, _) => "Published"
      case Chosen(chip)    => chip.field.label

    def text: String = this match
      case Period(start, end)    => Year.span(start = Some(start), end = Some(end))
      case Words(shown)          => written(shown)
      case Title(shown)          => written(shown)
      case Published(start, end) =>
        s"${start.fold("…")(year => written(year))}–${end.fold("…")(year => written(year))}"
      case Chosen(chip) => chip.text

  def typedYear(text: String): Option[Year] =
    val folded = text.trim.toLowerCase(Locale.ROOT).replace(",", "").replace(".", "")
    val era = "^([+-]?\\d+)\\s*(bce|bc|ce|ad)?$".r
    val eraFirst = "^(bce|bc|ce|ad)\\s*(\\d+)$".r
    def signed(number: String, written: Option[String]): Option[Long] =
      number.toLongOption.flatMap { counted =>
        written match
          case Some("bce") | Some("bc") => Some(-abs(counted))
          case Some(_) if counted < 0   => None
          case _                        => Some(counted)
      }
    val parsed = folded match
      case era(number, written)      => Option(number).flatMap(counted => signed(counted, Option(written)))
      case eraFirst(written, number) => Option(number).flatMap(counted => signed(counted, Option(written)))
      case _                         => None
    parsed.filter(_ != 0L).flatMap(year => present[Year](year.toString))

  enum Order derives CanEqual:
    case Relevance
    case Cited
    case Period
    case Published
    case Oldest
    case Title

    def word: String = this match
      case Relevance => "relevance"
      case Cited     => "cited"
      case Period    => "period"
      case Published => "year"
      case Oldest    => "oldest"
      case Title     => "title"

    def label: String = this match
      case Relevance => "Relevance"
      case Cited     => "Most cited"
      case Period    => "Period"
      case Published => "Newest"
      case Oldest    => "Oldest"
      case Title     => "Title"

    def wire: Search.Sort = this match
      case Relevance => Search.Sort("relevance")
      case Cited     => Search.Sort("cited")
      case Period    => Search.Sort("period")
      case Published => Search.Sort("year")
      case Oldest    => Search.Sort("oldest")
      case Title     => Search.Sort("title")

  object Order:
    def worded(word: String): Option[Order] = values.find(_.word == word)

  enum Scope derives CanEqual:
    case Anywhere
    case InView

  final case class Box(west: Finding.Degrees, south: Finding.Degrees, east: Finding.Degrees, north: Finding.Degrees)
      derives CanEqual:
    def text: String = Vector(west, south, east, north).map(degrees => written(degrees)).mkString(",")

    def area: Option[EventsOperations.Area] = present[EventsOperations.Area](text)

  object Box:
    def of(bounds: Bounds): Box =
      Box(
        west = Finding.Degrees.lift.carried(bounds.west),
        south = Finding.Degrees.lift.carried(bounds.south),
        east = Finding.Degrees.lift.carried(bounds.east),
        north = Finding.Degrees.lift.carried(bounds.north)
      )

    def read(text: String): Option[Box] =
      text.split(',').toVector.map(part => present[Finding.Degrees](part)) match
        case Vector(Some(west), Some(south), Some(east), Some(north)) =>
          Some(Box(west = west, south = south, east = east, north = north))
        case _ => None

  def words(text: String): Option[Search.Words] = present[Search.Words](text)

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def present[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option(text.trim).filter(_.nonEmpty).flatMap(trimmed => dom.read(trimmed).toOption)

  given hashed: Hashed[Filter]:
    def entries(filter: Filter): Vector[Hashed.Entry] =
      val shown = filter.normalised
      Vector(
        shown.words.map(words => Hashed.Entry(key = "q", text = written(words))).toVector,
        shown.title.map(title => Hashed.Entry(key = "title", text = written(title))).toVector,
        shown.chips.map(chip => Hashed.Entry(key = chip.field.key, text = chip.text)),
        shown.yearFrom.map(year => Hashed.Entry(key = "yearFrom", text = written(year))).toVector,
        shown.yearTo.map(year => Hashed.Entry(key = "yearTo", text = written(year))).toVector,
        shown.from.map(year => Hashed.Entry(key = "from", text = written(year))).toVector,
        shown.to.map(year => Hashed.Entry(key = "to", text = written(year))).toVector,
        shown.order.map(order => Hashed.Entry(key = "sort", text = order.word)).toVector,
        shown.box.map(box => Hashed.Entry(key = "bbox", text = box.text)).toVector,
        Option.when(shown.scope == Scope.InView)(Hashed.Entry(key = "inView", text = "true")).toVector
      ).flatten

    def state(entries: Vector[Hashed.Entry]): Filter =
      def last[T](key: String, read: String => Option[T]): Option[T] =
        entries.filter(_.key == key).flatMap(entry => read(entry.text)).lastOption
      Filter(
        words = last("q", text => present[Search.Words](text)),
        title = last("title", text => present[Search.TitlePart](text)),
        chips = entries.flatMap(entry => Chip.Field.keyed(entry.key).flatMap(_.chip(entry.text))).distinct,
        yearFrom = last("yearFrom", text => present[Year](text)),
        yearTo = last("yearTo", text => present[Year](text)),
        from = last("from", text => present[Year](text)),
        to = last("to", text => present[Year](text)),
        order = last("sort", Order.worded),
        scope = if last("inView", text => Option.when(text == "true")(Scope.InView)).isDefined then Scope.InView
        else Scope.Anywhere,
        box = last("bbox", Box.read)
      ).normalised
