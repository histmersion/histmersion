package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.library.verified.histogram.Bins

import scala.annotation.tailrec

final case class Tree(buckets: Vector[Tree.Bucket], total: Histogram.Count, asOf: Option[Histogram.Edge])

object Tree:
  def empty: Tree = Tree(buckets = Vector.empty, total = Histogram.Count.of(0), asOf = None)

  enum Key derives CanEqual:
    case OfSource(citekey: Citekey)
    case OfFinding(id: Finding.Id)

  final case class Row(key: Key, citekey: Citekey, title: Source.Title, span: Histogram.Span, places: Vector[Place.Id]):
    def placedAt(listed: Vector[Place.Id]): Row =
      Row(key = key, citekey = citekey, title = title, span = span, places = listed)

  final case class Located(rows: Vector[Row], gazetteer: Place.Gazetteer)

  enum Places derives CanEqual:
    case Listed, Omitted

    def kept(ids: => Vector[Place.Id]): Vector[Place.Id] = this match
      case Listed  => ids
      case Omitted => Vector.empty

  object Places:
    def of(grouping: Histogram.Grouping): Places = if grouping.regional then Listed else Omitted

  final case class Sample(citekey: Citekey, title: Source.Title)

  enum Heading derives CanEqual:
    case Years(start: Histogram.Edge, end: Histogram.Edge)
    case Region(node: Place.Node)
    case Unlocated

  final case class Bucket(
      heading: Heading,
      count: Histogram.Count,
      overlap: Histogram.Count,
      alsoUnder: Vector[Place.Label],
      children: Vector[Bucket],
      samples: Vector[Sample]
  )

  final case class Shape(depth: Histogram.Depth, samples: Histogram.Samples)

  final case class Window(from: Year, to: Year)

  def grown(
      grouping: Histogram.Grouping,
      asOf: Option[Histogram.Edge],
      window: Window,
      shape: Shape,
      rows: Vector[Row],
      gazetteer: Place.Gazetteer,
      root: Option[Place.Id]
  ): Tree =
    val from = window.from.signed
    val to = window.to.signed
    val year = asOf.map(_.signed).getOrElse(midpoint(start = from, end = to))
    val buckets = grouping match
      case Histogram.Grouping.Time       => timeTree(rows, from = from, to = to, shape = shape)
      case Histogram.Grouping.Region     => regionTree(rows, gazetteer, Some(year), shape, root)
      case Histogram.Grouping.TimeRegion =>
        timeRegionTree(rows, from = from, to = to, gazetteer = gazetteer, shape = shape)
      case Histogram.Grouping.RegionTime =>
        regionTimeTree(
          rows,
          from = from,
          to = to,
          gazetteer = gazetteer,
          asOf = Some(year),
          shape = shape,
          root = root
        )
    Tree(
      buckets = buckets,
      total = distinct(rows),
      asOf = Option.when(grouping.readsOneYear)(Histogram.Edge.of(year))
    )

  def rooted(filter: Filter, scope: Search.Scope): Option[Place.Id] =
    filter.places.filter(word =>
      scope.places.get(word) match
        case Some(Search.Reach.Within(_, _))    => true
        case Some(Search.Reach.Named(_)) | None => false
    ) match
      case Vector(one) => Some(Place.Id.lift.carried(one))
      case _           => None

  def timeTree(rows: Vector[Row], from: BigInt, to: BigInt, shape: Shape): Vector[Bucket] =
    val (low, high) = ordered(one = from, other = to)
    timeLevel(
      rows = rows,
      from = low,
      to = high,
      width = Bins.widthFor(high - low),
      depth = shape.depth.levels,
      samples = shape.samples,
      nest = (_, _, _) => Nested.none
    )

  def regionTree(
      rows: Vector[Row],
      gazetteer: Place.Gazetteer,
      asOf: Option[BigInt],
      shape: Shape,
      root: Option[Place.Id]
  ): Vector[Bucket] =
    Regions(gazetteer, asOf).grown(rows, shape.depth.levels, shape.samples, _ => Vector.empty, root).buckets

  def timeRegionTree(
      rows: Vector[Row],
      from: BigInt,
      to: BigInt,
      gazetteer: Place.Gazetteer,
      shape: Shape
  ): Vector[Bucket] =
    val (low, high) = ordered(one = from, other = to)
    timeLevel(
      rows = rows,
      from = low,
      to = high,
      width = Bins.widthFor(high - low),
      depth = 2,
      samples = shape.samples,
      nest = (mine, start, end) =>
        Regions(gazetteer, Some(midpoint(start = start, end = end)))
          .grown(mine, shape.depth.levels, shape.samples, _ => Vector.empty, None)
    )

  def regionTimeTree(
      rows: Vector[Row],
      from: BigInt,
      to: BigInt,
      gazetteer: Place.Gazetteer,
      asOf: Option[BigInt],
      shape: Shape,
      root: Option[Place.Id]
  ): Vector[Bucket] =
    val (low, high) = ordered(one = from, other = to)
    Regions(gazetteer, asOf)
      .grown(
        rows,
        shape.depth.levels,
        shape.samples,
        mine =>
          timeLevel(
            rows = mine,
            from = low,
            to = high,
            width = Bins.widthFor(high - low),
            depth = 1,
            samples = shape.samples,
            nest = (_, _, _) => Nested.none
          ),
        root
      )
      .buckets

  def midpoint(start: BigInt, end: BigInt): BigInt =
    val (low, high) = ordered(one = start, other = end)
    low + (high - low) / 2

  final private[search] case class Nested(buckets: Vector[Bucket], overlap: Histogram.Count)

  private[search] object Nested:
    def none: Nested = Nested(buckets = Vector.empty, overlap = Histogram.Count.of(0))

  private def splitRatio: Double = 0.8

  private def timeLevel(
      rows: Vector[Row],
      from: BigInt,
      to: BigInt,
      width: BigInt,
      depth: Int,
      samples: Histogram.Samples,
      nest: (Vector[Row], BigInt, BigInt) => Nested
  ): Vector[Bucket] =
    val finer = Bins.finer(width)
    val bins = Bins.spanning(from = from, to = to, width = width)
    Histogram.indices(bins).flatMap { index =>
      val start = Bins.start(bins, index)
      val end = Bins.end(bins, index)
      val mine = rows.filter(row => overlaps(row, from = start, to = end))
      Option.when(mine.nonEmpty) {
        val count = distinct(mine)
        val nested =
          if depth <= 1 then Nested.none
          else
            val inside = nest(mine, start, end)
            if inside.buckets.nonEmpty then inside
            else if finer < width then
              Nested(
                buckets = worthShowing(
                  count,
                  timeLevel(
                    rows = mine,
                    from = start,
                    to = end,
                    width = finer,
                    depth = depth - 1,
                    samples = samples,
                    nest = nest
                  )
                ),
                overlap = Histogram.Count.of(0)
              )
            else Nested.none
        Bucket(
          heading = Heading.Years(start = Histogram.Edge.of(start), end = Histogram.Edge.of(end)),
          count = count,
          overlap = nested.overlap,
          alsoUnder = Vector.empty,
          children = nested.buckets,
          samples = if nested.buckets.isEmpty then sampled(mine, samples) else Vector.empty
        )
      }
    }

  private def worthShowing(parent: Histogram.Count, children: Vector[Bucket]): Vector[Bucket] =
    if children.sizeIs > 1 && children.exists(_.count.number.toDouble < parent.number * splitRatio) then children
    else Vector.empty

  private def overlaps(row: Row, from: BigInt, to: BigInt): Boolean =
    Histogram.bounds(row.span).exists((start, end) => start <= to && end >= from)

  private def distinct(rows: Vector[Row]): Histogram.Count = Histogram.Count.of(rows.map(_.key).distinct.size)

  private def overlapOf(rows: Vector[Row], groups: Vector[Vector[Row]]): Histogram.Count =
    val sets = groups.map(_.map(_.key).toSet).filter(_.nonEmpty)
    if sets.sizeIs < 2 then Histogram.Count.of(0)
    else Histogram.Count.of(rows.map(_.key).distinct.count(key => sets.count(_.contains(key)) > 1))

  private def sampled(rows: Vector[Row], samples: Histogram.Samples): Vector[Sample] =
    rows.map(row => Sample(citekey = row.citekey, title = row.title)).distinctBy(_.citekey).take(samples.most)

  private def ordered(one: BigInt, other: BigInt): (BigInt, BigInt) =
    if one <= other then (one, other) else (other, one)

  private def covers(bounds: Place.Bounds, asOf: Option[BigInt]): Boolean = (bounds.closed, asOf) match
    case (Some((start, end)), Some(year)) => start.signed <= year && year <= end.signed
    case (None, _) | (_, None)            => true

  final private case class Drawn(buckets: Vector[Bucket], drawn: Set[Place.Id])

  final private case class Regions(gazetteer: Place.Gazetteer, asOf: Option[BigInt]):
    private val byId: Map[Place.Id, Place.Node] = gazetteer.nodes.map(node => node.id -> node).toMap

    private def live(id: Place.Id): Boolean = byId.get(id).exists(node => covers(node.bounds, asOf))

    private val edges: Vector[Place.Gazetteer.Link] =
      gazetteer.links.filter(link => covers(link.bounds, asOf) && live(link.child) && live(link.parent))

    private val kidsOf: Map[Place.Id, Vector[Place.Id]] =
      edges.groupMap(_.parent)(_.child).view.mapValues(_.distinct).toMap

    private val parents: Map[Place.Id, Vector[Place.Id]] =
      edges.groupMap(_.child)(_.parent).view.mapValues(_.distinct).toMap

    private[search] def grown(
        rows: Vector[Row],
        depth: Int,
        samples: Histogram.Samples,
        leaf: Vector[Row] => Vector[Bucket],
        root: Option[Place.Id]
    ): Nested =
      val reach = rows.map(row => row.key -> ancestors(row.places.filter(live).toSet)).toMap
      val byPlace = rows
        .flatMap(row => reach.getOrElse(row.key, Set.empty[Place.Id]).toVector.map(id => id -> row))
        .groupMap((id, _) => id)((_, row) => row)
      def at(id: Place.Id): Vector[Row] = byPlace.getOrElse(id, Vector.empty)
      val ordering = Ordering
        .by[(Place.Id, Vector[Row]), Int](entry => -distinct(entry._2).number)
        .orElse(
          Ordering.by[(Place.Id, Vector[Row]), Place.Label](entry => byId(entry._1).label)(using Place.Label.caseless)
        )
        .orElse(Ordering.by[(Place.Id, Vector[Row]), Place.Id](_._1))

      def level(ids: Vector[Place.Id], seen: Set[Place.Id], left: Int, drawn: Set[Place.Id]): Drawn =
        val candidates = ids.distinct.filterNot(seen.contains).map(id => (id, at(id))).filter(_._2.nonEmpty)
        @tailrec def loop(rest: List[(Place.Id, Vector[Row])], done: Vector[Bucket], drawn: Set[Place.Id]): Drawn =
          rest match
            case Nil                                   => Drawn(done, drawn)
            case (id, _) :: tail if drawn.contains(id) => loop(tail, done, drawn)
            case (id, mine) :: tail                    =>
              val node = byId(id)
              val allKids = kidsOf.getOrElse(id, Vector.empty).filterNot(seen.contains)
              val below =
                if left <= 1 then Drawn(leaf(mine), drawn + id)
                else
                  val deeper = level(allKids, seen = seen + id, left = left - 1, drawn = drawn + id)
                  if deeper.buckets.isEmpty then Drawn(leaf(mine), deeper.drawn) else deeper
              val elsewhere = parents
                .getOrElse(id, Vector.empty)
                .filterNot(seen.contains)
                .flatMap(byId.get)
                .filter(parent => covers(parent.bounds, asOf))
                .map(_.label)
                .distinct
              val bucket = Bucket(
                heading = Heading.Region(node),
                count = distinct(mine),
                overlap = overlapOf(mine, allKids.map(at)),
                alsoUnder = elsewhere,
                children = below.buckets,
                samples = if below.buckets.isEmpty then sampled(mine, samples) else Vector.empty
              )
              loop(tail, done :+ bucket, below.drawn)
        loop(candidates.sorted(using ordering).toList, Vector.empty, drawn)

      val rootIds = root.filter(id => byId.get(id).exists(node => covers(node.bounds, asOf))) match
        case Some(id) => Vector(id)
        case None     =>
          gazetteer.nodes
            .filter(node =>
              covers(node.bounds, asOf) && parents.getOrElse(node.id, Vector.empty).isEmpty &&
                node.rooting == Place.Rooting.Eligible
            )
            .map(_.id)
      val located = level(rootIds, seen = Set.empty, left = depth, drawn = Set.empty).buckets
      val shown = rendered(located)
      val lost = rows.filter(row => reach.get(row.key).forall(_.intersect(shown).isEmpty))
      val roots =
        if lost.isEmpty then located
        else
          located :+ Bucket(
            heading = Heading.Unlocated,
            count = distinct(lost),
            overlap = Histogram.Count.of(0),
            alsoUnder = Vector.empty,
            children = Vector.empty,
            samples = sampled(lost, samples)
          )
      Nested(buckets = roots, overlap = overlapOf(rows, rootIds.map(at)))

    private def ancestors(start: Set[Place.Id]): Set[Place.Id] =
      @tailrec def loop(frontier: Set[Place.Id], seen: Set[Place.Id]): Set[Place.Id] =
        val next = frontier.flatMap(parents.getOrElse(_, Vector.empty)) -- seen
        if next.isEmpty then seen else loop(frontier = next, seen = seen ++ next)
      loop(frontier = start, seen = start)

    private def rendered(buckets: Vector[Bucket]): Set[Place.Id] =
      buckets.flatMap { bucket =>
        val own = bucket.heading match
          case Heading.Region(node)                    => Set(node.id)
          case Heading.Years(_, _) | Heading.Unlocated => Set.empty[Place.Id]
        own ++ rendered(bucket.children)
      }.toSet
