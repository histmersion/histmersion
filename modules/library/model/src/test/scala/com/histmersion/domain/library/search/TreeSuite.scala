package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source

import munit.FunSuite

final class TreeSuite extends FunSuite:
  private inline def span(inline start: Long, inline end: Long): Place.Bounds =
    Place.Bounds(start = Some(Place.Moment(start)), end = Some(Place.Moment(end)))

  private inline def node(
      inline id: String,
      inline label: String,
      kind: Place.Kind,
      period: Place.Bounds,
      standing: Place.Standing,
      withdrawal: Place.Withdrawal
  ): Place.Node =
    Place.Node(
      id = Place.Id(id),
      label = Place.Label(label),
      kind = kind,
      bounds = period,
      standing = standing,
      withdrawal = withdrawal
    )

  private val site = Place.Kind("site")

  private val asia = node(
    id = "asia",
    label = "Asia",
    kind = Place.Kind.region,
    period = Place.Bounds.open,
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )
  private val anatolia = node(
    id = "anatolia",
    label = "Anatolia",
    kind = Place.Kind.region,
    period = Place.Bounds.open,
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )
  private val nearEast = node(
    id = "near_east",
    label = "Near East",
    kind = Place.Kind.region,
    period = Place.Bounds.open,
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )
  private val hatti = node(
    id = "hatti",
    label = "Hittite Empire",
    kind = Place.Kind.polity,
    period = span(start = -1650L, end = -1180L),
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )
  private val phrygia = node(
    id = "phrygia",
    label = "Phrygia",
    kind = Place.Kind.polity,
    period = span(start = -1200L, end = -700L),
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )
  private val mitanni =
    node(
      id = "mitanni",
      label = "Mitanni",
      kind = Place.Kind.polity,
      period = span(start = -1500L, end = -1300L),
      standing = Place.Standing.Contested,
      withdrawal = Place.Withdrawal.Current
    )
  private val hattusa = node(
    id = "hattusa",
    label = "Hattusa",
    kind = site,
    period = Place.Bounds.open,
    standing = Place.Standing.Settled,
    withdrawal = Place.Withdrawal.Current
  )

  private inline def part(
      inline child: String,
      inline parent: String,
      period: Place.Bounds
  ): Place.Gazetteer.Link =
    Place.Gazetteer.Link(child = Place.Id(child), parent = Place.Id(parent), bounds = period)

  private val relations: Vector[Place.Gazetteer.Link] = Vector(
    part(child = "anatolia", parent = "asia", period = Place.Bounds.open),
    part(child = "near_east", parent = "asia", period = Place.Bounds.open),
    part(child = "hatti", parent = "anatolia", period = span(start = -1650L, end = -1180L)),
    part(child = "phrygia", parent = "anatolia", period = span(start = -1200L, end = -700L)),
    part(child = "mitanni", parent = "near_east", period = span(start = -1500L, end = -1300L)),
    part(child = "hattusa", parent = "hatti", period = span(start = -1650L, end = -1180L)),
    part(child = "hattusa", parent = "phrygia", period = span(start = -1200L, end = -700L))
  )

  val gazetteer: Place.Gazetteer =
    Place.Gazetteer(nodes = Vector(asia, anatolia, nearEast, hatti, phrygia, mitanni, hattusa), links = relations)

  val title: Source.Title = Source.Title("A title")

  private inline def row(key: Citekey, inline start: Long, inline end: Long, places: Place.Id*): Tree.Row =
    Tree.Row(
      key = Tree.Key.OfSource(key),
      citekey = key,
      title = title,
      span = Histogram.Span(start = Some(Year(start)), end = Some(Year(end))),
      places = places.toVector
    )

  private val dig = row(key = Citekey("dig"), start = -1400L, end = -1400L, Place.Id("hattusa"), Place.Id("hatti"))
  private val frontier =
    row(key = Citekey("frontier"), start = -1400L, end = -1350L, Place.Id("hatti"), Place.Id("mitanni"))
  private val floating = row(key = Citekey("floating"), start = -1400L, end = -1300L)

  private inline def shape(inline depth: Int, inline samples: Int): Tree.Shape =
    Tree.Shape(depth = Histogram.Depth(depth), samples = Histogram.Samples(samples))

  private def key(bucket: Tree.Bucket): String = bucket.heading match
    case Tree.Heading.Years(start, end) => s"time:$start:$end"
    case Tree.Heading.Region(place)     => place.id.toString
    case Tree.Heading.Unlocated         => "unlocated"

  private def path(buckets: Vector[Tree.Bucket], keys: String*): Option[Tree.Bucket] = keys.toList match
    case Nil          => None
    case one :: Nil   => buckets.find(key(_) == one)
    case one :: below => buckets.find(key(_) == one).flatMap(found => path(found.children, below*))

  private def levels(bucket: Tree.Bucket): Int = 1 + bucket.children.map(levels).maxOption.getOrElse(0)

  private inline def regions(
      rows: Vector[Tree.Row],
      asOf: Option[Long],
      inline depth: Int,
      inline samples: Int
  ): Vector[Tree.Bucket] =
    Tree.regionTree(rows, gazetteer, asOf.map(BigInt(_)), shape(depth = depth, samples = samples), root = None)

  test("time buckets at the window's width and nests at the next finer one"):
    val tree = Tree.timeTree(
      Vector(
        row(key = Citekey("aa"), start = -1550L, end = -1450L),
        row(key = Citekey("bb"), start = -1520L, end = -1511L)
      ),
      from = BigInt(-3500),
      to = BigInt(-500),
      shape = shape(depth = 2, samples = 0)
    )
    assertEquals(tree.map(key), Vector("time:-1600:-1501", "time:-1500:-1401"))
    assertEquals(tree.head.children.map(key).take(2), Vector("time:-1550:-1541", "time:-1540:-1531"))

  test("a unit counts in every bucket it overlaps; empty buckets and undated units are left out"):
    val counted = Tree.timeTree(
      Vector(
        row(key = Citekey("long"), start = -1600L, end = -1200L),
        row(key = Citekey("short"), start = -1250L, end = -1240L)
      ),
      from = BigInt(-3500),
      to = BigInt(-500),
      shape = shape(depth = 1, samples = 0)
    )
    val one = Histogram.Count(1)
    assertEquals(counted.map(_.count), Vector(one, one, one, Histogram.Count(2), one))
    val undated = Tree.Row(
      key = Tree.Key.OfSource(Citekey("uu")),
      citekey = Citekey("uu"),
      title = Source.Title("U"),
      span = Histogram.Span(start = None, end = None),
      places = Vector.empty
    )
    assertEquals(
      Tree.timeTree(Vector(undated), from = BigInt(-3500), to = BigInt(-500), shape = shape(depth = 2, samples = 0)),
      Vector.empty
    )

  test("a finer level is drawn only when it separates its units; a 400-year window has none finer"):
    val rows = Vector(
      row(key = Citekey("aa"), start = -1550L, end = -1541L),
      row(key = Citekey("bb"), start = -1520L, end = -1511L),
      row(key = Citekey("cc"), start = -1050L, end = -1041L)
    )
    assertEquals(
      levels(Tree.timeTree(rows, from = BigInt(-12000), to = BigInt(-500), shape = shape(depth = 1, samples = 0)).head),
      1
    )
    assertEquals(
      levels(Tree.timeTree(rows, from = BigInt(-12000), to = BigInt(-500), shape = shape(depth = 9, samples = 0)).head),
      3
    )
    assertEquals(
      levels(
        Tree
          .timeTree(
            Vector(row(key = Citekey("aa"), start = -1550L, end = -1540L)),
            from = BigInt(-1600),
            to = BigInt(-1200),
            shape(depth = 9, samples = 0)
          )
          .head
      ),
      1
    )
    val whole = Vector(
      row(key = Citekey("s1"), start = -3000L, end = -1000L),
      row(key = Citekey("s2"), start = -3000L, end = -1000L),
      row(key = Citekey("s3"), start = -3000L, end = -1000L)
    )
    val flat = Tree.timeTree(whole, from = BigInt(-3000), to = BigInt(-1000), shape = shape(depth = 3, samples = 2))
    assert(flat.forall(_.children.isEmpty))
    assert(flat.forall(_.samples.nonEmpty))

  test("samples sit on the leaves only, one per citekey, in row order, as many as asked"):
    val tree = Tree.timeTree(
      Vector(
        row(key = Citekey("aa"), start = -1550L, end = -1541L),
        row(key = Citekey("bb"), start = -1530L, end = -1521L)
      ),
      from = BigInt(-3500),
      to = BigInt(-500),
      shape = shape(depth = 2, samples = 5)
    )
    assertEquals(tree.head.samples, Vector.empty)
    assertEquals(
      tree.head.children.head.samples,
      Vector(Tree.Sample(citekey = Citekey("aa"), title = title))
    )
    val none =
      Tree.timeTree(Vector(dig), from = BigInt(-3500), to = BigInt(-500), shape = shape(depth = 1, samples = 0))
    assertEquals(none.head.samples, Vector.empty)

  test("Hattusa at -1400 sits under the Hittite Empire, Anatolia and Asia; Phrygia is not there yet"):
    val tree = regions(rows = Vector(dig), asOf = Some(-1400L), depth = 3, samples = 0)
    assertEquals(tree.map(key), Vector("asia"))
    assertEquals(path(tree, "asia", "anatolia", "hatti").map(_.count), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia", "anatolia", "phrygia"), None)
    val later = regions(rows = Vector(dig), asOf = Some(-700L), depth = 3, samples = 0)
    assert(path(later, "asia", "anatolia", "phrygia").isDefined)
    assertEquals(path(later, "asia", "anatolia", "hatti"), None)

  test("a frontier find counts once at the top and once under each polity; the top says how many overlap"):
    val tree = regions(rows = Vector(frontier), asOf = Some(-1400L), depth = 3, samples = 0)
    assertEquals(path(tree, "asia").map(_.count), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia", "anatolia", "hatti").map(_.count), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia", "near_east", "mitanni").map(_.count), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia").map(_.overlap), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia", "anatolia").map(_.overlap), Some(Histogram.Count(0)))
    assertEquals(
      regions(rows = Vector(frontier), asOf = Some(-1400L), depth = 1, samples = 0).head.overlap,
      Histogram.Count(1)
    )

  test("children sort by count, then label; a place no unit reaches is left out"):
    val tree = regions(rows = Vector(dig, frontier), asOf = Some(-1400L), depth = 2, samples = 0)
    assertEquals(path(tree, "asia").map(_.children.map(key)), Some(Vector("anatolia", "near_east")))
    assertEquals(path(tree, "asia").map(_.count), Some(Histogram.Count(2)))

  test("units with no place valid as of the year end in a trailing unlocated leaf"):
    val tree = regions(rows = Vector(dig, floating), asOf = Some(-1400L), depth = 3, samples = 2)
    assertEquals(tree.map(key), Vector("asia", "unlocated"))
    assertEquals(tree.last.count, Histogram.Count(1))
    assertEquals(tree.last.samples.map(_.citekey), Vector(Citekey("floating")))
    assertEquals(
      regions(rows = Vector(frontier, floating), asOf = Some(-700L), depth = 3, samples = 0).map(key),
      Vector("unlocated")
    )
    assertEquals(
      Tree
        .regionTree(Vector(dig), Place.Gazetteer.empty, Some(BigInt(-1400)), shape(depth = 2, samples = 0), root = None)
        .map(key),
      Vector("unlocated")
    )

  test("a cycle is cut, not walked; a gazetteer with no root still reports its units"):
    val cyclic = Place.Gazetteer(
      nodes = gazetteer.nodes,
      links = relations :+ part(child = "anatolia", parent = "hatti", period = span(start = -1650L, end = -1180L))
    )
    val tree = Tree.regionTree(Vector(dig), cyclic, Some(BigInt(-1400)), shape(depth = 3, samples = 0), root = None)
    assertEquals(path(tree, "asia", "anatolia", "hatti").map(_.count), Some(Histogram.Count(1)))
    assertEquals(path(tree, "asia", "anatolia", "hatti", "anatolia"), None)
    val rootless = Place.Gazetteer(
      nodes = gazetteer.nodes,
      links = relations :+ part(child = "asia", parent = "hatti", period = span(start = -1650L, end = -1180L))
    )
    assertEquals(
      Tree.regionTree(Vector(dig), rootless, Some(BigInt(-1400)), shape(depth = 3, samples = 0), root = None).map(key),
      Vector("unlocated")
    )

  test("an explicit root answers that place's subtree, unless it is not valid as of the year"):
    val rooted =
      Tree.regionTree(
        Vector(dig, frontier),
        gazetteer,
        Some(BigInt(-1400)),
        shape(depth = 2, samples = 0),
        root = Some(Place.Id("anatolia"))
      )
    assertEquals(rooted.map(key), Vector("anatolia"))
    assertEquals(rooted.head.children.map(key), Vector("hatti"))
    assertEquals(
      Tree
        .regionTree(
          Vector(dig),
          gazetteer,
          Some(BigInt(-700)),
          shape(depth = 2, samples = 0),
          root = Some(Place.Id("hatti"))
        )
        .map(key),
      Vector("asia")
    )

  test("a place's period and standing are its bucket's; no year reads every relation"):
    val tree = regions(rows = Vector(frontier), asOf = Some(-1400L), depth = 3, samples = 0)
    assertEquals(path(tree, "asia", "near_east", "mitanni").map(_.heading), Some(Tree.Heading.Region(mitanni)))
    val always = regions(rows = Vector(dig), asOf = None, depth = 3, samples = 0)
    assert(path(always, "asia", "anatolia", "hatti").isDefined)
    assert(path(always, "asia", "anatolia", "phrygia").isDefined)

  test("a parentless site never heads the tree; a parentless region does"):
    assertEquals(regions(rows = Vector(dig), asOf = Some(-1700L), depth = 3, samples = 0).map(key), Vector("unlocated"))
    val loose = node(
      id = "loose",
      label = "Loose Region",
      kind = Place.Kind.region,
      period = Place.Bounds.open,
      standing = Place.Standing.Settled,
      withdrawal = Place.Withdrawal.Current
    )
    assertEquals(
      Tree
        .regionTree(
          Vector(row(key = Citekey("xx"), start = -1400L, end = -1400L, Place.Id("loose"))),
          Place.Gazetteer(nodes = Vector(loose), links = Vector.empty),
          Some(BigInt(-1400)),
          shape(depth = 2, samples = 0),
          root = None
        )
        .map(bucket => (key(bucket), bucket.count)),
      Vector(("loose", Histogram.Count(1)))
    )

  test("an ineligible place is no root but stays in the tree below one"):
    val river = node(
      id = "river",
      label = "Asopos (river)",
      kind = Place.Kind("feature"),
      period = Place.Bounds.open,
      standing = Place.Standing.Settled,
      withdrawal = Place.Withdrawal.Current
    )
    val tree = Tree.regionTree(
      Vector(row(key = Citekey("s1"), start = -1500L, end = -1400L, Place.Id("river"))),
      Place.Gazetteer(
        nodes = Vector(asia, river),
        links = Vector(part(child = "river", parent = "asia", period = Place.Bounds.open))
      ),
      None,
      shape(depth = 2, samples = 0),
      root = None
    )
    assertEquals(tree.map(key), Vector("asia"))
    assertEquals(tree.head.children.map(key), Vector("river"))

  test("a place with two parents is drawn once, under the bigger, and names where else it sits"):
    val europe = node(
      id = "europe",
      label = "Europe",
      kind = Place.Kind.region,
      period = Place.Bounds.open,
      standing = Place.Standing.Settled,
      withdrawal = Place.Withdrawal.Current
    )
    val tree = Tree.regionTree(
      Vector(
        row(key = Citekey("s1"), start = -1500L, end = -1400L, Place.Id("anatolia")),
        row(key = Citekey("s2"), start = -1500L, end = -1400L, Place.Id("asia"))
      ),
      Place.Gazetteer(
        nodes = Vector(asia, europe, anatolia),
        links = Vector(
          part(child = "anatolia", parent = "asia", period = Place.Bounds.open),
          part(child = "anatolia", parent = "europe", period = Place.Bounds.open)
        )
      ),
      None,
      shape(depth = 2, samples = 0),
      root = None
    )
    val under = tree.flatMap(bucket => bucket.children.map(child => (key(bucket), key(child), child.alsoUnder)))
    assertEquals(under, Vector(("asia", "anatolia", Vector(Place.Label("Europe")))))

  test("time then region reads the gazetteer at each bucket's middle, one level of time"):
    val bronze = row(key = Citekey("lba"), start = -1400L, end = -1400L, Place.Id("hattusa"))
    val iron = row(key = Citekey("iron"), start = -800L, end = -800L, Place.Id("hattusa"))
    val tree =
      Tree.timeRegionTree(
        Vector(bronze, iron),
        from = BigInt(-1600),
        to = BigInt(-600),
        gazetteer,
        shape(depth = 3, samples = 0)
      )
    val early = tree.find(key(_) == "time:-1400:-1301").getOrElse(fail("the bronze age bucket"))
    val late = tree.find(key(_) == "time:-800:-701").getOrElse(fail("the iron age bucket"))
    assert(path(early.children, "asia", "anatolia", "hatti").isDefined)
    assert(path(early.children, "asia", "anatolia", "phrygia").isEmpty)
    assert(path(late.children, "asia", "anatolia", "phrygia").isDefined)
    val single = Tree.timeRegionTree(
      Vector(floating),
      from = BigInt(-1600),
      to = BigInt(-1200),
      gazetteer,
      shape(depth = 2, samples = 0)
    )
    assertEquals(single.head.children.map(key), Vector("unlocated"))

  test("region then time hangs time buckets under each region leaf"):
    val tree = Tree.regionTimeTree(
      Vector(dig),
      from = BigInt(-1600),
      to = BigInt(-1200),
      gazetteer = gazetteer,
      asOf = Some(BigInt(-1400)),
      shape = shape(depth = 2, samples = 2),
      root = None
    )
    val leaf = path(tree, "asia", "anatolia").getOrElse(fail("Anatolia"))
    assertEquals(leaf.children.map(key), Vector("time:-1400:-1391"))
    assertEquals(leaf.children.head.samples.map(_.citekey), Vector(Citekey("dig")))

  test("the middle of a window rounds down"):
    assertEquals(Tree.midpoint(start = BigInt(-1400), end = BigInt(-1301)), BigInt(-1351))
    assertEquals(Tree.midpoint(start = BigInt(-1301), end = BigInt(-1400)), BigInt(-1351))

  test("a grown tree counts its distinct units and reads one year only by region"):
    val window = Tree.Window(from = Year(-1700L), to = Year(-1100L))
    val byRegion = Tree.grown(
      grouping = Histogram.Grouping.Region,
      asOf = None,
      window = window,
      shape = shape(depth = 2, samples = 0),
      rows = Vector(dig, frontier, floating),
      gazetteer = gazetteer,
      root = None
    )
    assertEquals(byRegion.total, Histogram.Count(3))
    assertEquals(byRegion.asOf, Some(Histogram.Edge(-1400L)))
    val byTime = Tree.grown(
      grouping = Histogram.Grouping.TimeRegion,
      asOf = Some(Histogram.Edge(-1300L)),
      window = window,
      shape = shape(depth = 2, samples = 0),
      rows = Vector(dig),
      gazetteer = gazetteer,
      root = None
    )
    assertEquals(byTime.asOf, None)
