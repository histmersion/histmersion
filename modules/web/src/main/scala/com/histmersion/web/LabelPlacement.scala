package com.histmersion
package web

import scala.collection.mutable
import com.histmersion.api.Geo
import com.histmersion.lint.{tolerated, LintRule}

object LabelPlacement:

  final case class Pt(x: Double, y: Double) derives CanEqual

  type Poly = Vector[Vector[Pt]]

  final case class Rect(minX: Double, minY: Double, maxX: Double, maxY: Double):
    def w: Double = maxX - minX
    def h: Double = maxY - minY
    def isEmpty: Boolean = minX > maxX || minY > maxY
    def contains(p: Pt): Boolean = p.x >= minX && p.x <= maxX && p.y >= minY && p.y <= maxY
    def intersects(o: Rect): Boolean = minX <= o.maxX && o.minX <= maxX && minY <= o.maxY && o.minY <= maxY
    def within(o: Rect): Boolean = minX >= o.minX && maxX <= o.maxX && minY >= o.minY && maxY <= o.maxY

    def inset(dx: Double, dy: Double): Rect = Rect(minX + dx, minY + dy, maxX - dx, maxY - dy)

    def clamp(p: Pt): Pt = Pt(math.max(minX, math.min(maxX, p.x)), math.max(minY, math.min(maxY, p.y)))

  object Rect:
    def of(pts: Iterable[Pt]): Rect =
      var x0 = Double.PositiveInfinity
      var y0 = Double.PositiveInfinity
      var x1 = Double.NegativeInfinity
      var y1 = Double.NegativeInfinity
      pts.foreach { p =>
        if p.x < x0 then x0 = p.x
        if p.x > x1 then x1 = p.x
        if p.y < y0 then y0 = p.y
        if p.y > y1 then y1 = p.y
      }
      Rect(x0, y0, x1, y1)

  private val World = 256.0
  private val MaxLat = 85.0511287798

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def project(lat: Geo.Latitude, lon: Geo.Longitude): Pt =
    val phi = math.toRadians(math.max(-MaxLat, math.min(MaxLat, lat.value)))
    Pt(
      (lon.value + 180.0) / 360.0 * World,
      (1.0 - math.log(math.tan(phi) + 1.0 / math.cos(phi)) / math.Pi) / 2.0 * World
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unproject(p: Pt): (Geo.Latitude, Geo.Longitude) =
    val lon = p.x / World * 360.0 - 180.0
    val n = math.Pi - 2.0 * math.Pi * p.y / World
    (Geo.Latitude(math.toDegrees(math.atan(math.sinh(n)))), Geo.Longitude(lon))

  def ringArea(r: Vector[Pt]): Double =
    if r.length < 3 then 0.0
    else
      var s = 0.0
      var j = r.length - 1
      var i = 0
      while i < r.length do
        s += (r(j).x - r(i).x) * (r(j).y + r(i).y)
        j = i
        i += 1
      math.abs(s) / 2.0

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def polyArea(p: Poly): Double =
    p.headOption.fold(0.0)(ringArea) - p.drop(1).map(ringArea).sum

  def hull(pts: Seq[Pt]): Vector[Pt] =
    val ps = pts.distinct.sortBy(p => (p.x, p.y)).toVector
    if ps.length < 3 then ps
    else
      def cross(o: Pt, a: Pt, b: Pt): Double = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
      val h = mutable.ArrayBuffer.empty[Pt]
      for p <- ps do
        while h.length >= 2 && cross(h(h.length - 2), h(h.length - 1), p) <= 0 do h.remove(h.length - 1)
        h += p
      val lower = h.length + 1
      for p <- ps.reverseIterator.drop(1) do
        while h.length >= lower && cross(h(h.length - 2), h(h.length - 1), p) <= 0 do h.remove(h.length - 1)
        h += p
      h.remove(h.length - 1)
      h.toVector

  final case class Part(rings: Poly, bbox: Rect)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final case class Shape(
      lat: Geo.Latitude,
      lon: Geo.Longitude,
      home: Pt,
      size0: Double,
      bbox0: Rect,
      parts: Vector[Part],
      archipelago: Boolean
  ):
    def extent0: Double = math.max(bbox0.w, bbox0.h)

  val DominantShare = 0.5

  def shape(polys: Seq[Seq[Seq[(Geo.Latitude, Geo.Longitude)]]]): Option[Shape] =
    val projected = polys
      .map(_.map(_.map((la, lo) => project(la, lo)).toVector).toVector)
      .filter(_.nonEmpty)
      .filter(_.head.length >= 3)
      .toVector
    if projected.isEmpty then None
    else
      val areas = projected.map(polyArea)
      val total = areas.sum
      val largest = areas.indices.maxBy(areas)
      val box = Rect.of(projected.iterator.flatMap(_.head).toSeq)
      val archipelago = projected.length > 1 && areas(largest) < DominantShare * total
      val h = if archipelago then hull(projected.flatMap(p => thin(p.head))) else Vector.empty
      val (home, size0, parts) =
        if h.length >= 3 then (anchor(Vector(h)), math.max(ringArea(h), total), Vector(part(Vector(h))))
        else (anchor(projected(largest)), total, projected.map(part))
      val (lat, lon) = unproject(home)
      Some(Shape(lat, lon, home, size0, box, parts, archipelago = h.length >= 3))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def part(p: Poly): Part =
    val rings = p.map(thin(_, ViewRingPoints))
    Part(rings, Rect.of(rings.head))

  val MaxRingPoints = 400

  def thin(r: Vector[Pt], max: Int = MaxRingPoints): Vector[Pt] =
    if r.length <= max then r
    else
      val step = math.ceil(r.length.toDouble / max).toInt
      r.indices.by(step).map(r).toVector

  val MaxProbes = 1500

  val MaxGridCells = 32.0

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def anchor(poly: Poly, precision: Double = 0.0, maxProbes: Int = MaxProbes): Pt =
    val rings = poly.map(thin(_))
    val outer = rings.head
    val minX = outer.map(_.x).min
    val maxX = outer.map(_.x).max
    val minY = outer.map(_.y).min
    val maxY = outer.map(_.y).max
    val w = maxX - minX
    val h = maxY - minY
    val cellSize = math.max(math.min(w, h), math.max(w, h) / MaxGridCells)
    if cellSize <= 0 then Pt(minX + w / 2, minY + h / 2)
    else
      val tolerance = if precision > 0 then precision else math.max(w, h) / 100.0
      val flat = flatten(rings)
      final case class Cell(x: Double, y: Double, half: Double):
        val d: Double = signedDistanceFlat(x, y, flat)
        val max: Double = d + half * math.sqrt(2)
      val queue = mutable.PriorityQueue.empty[Cell](using Ordering.by[Cell, Double](_.max))
      var cx = minX
      while cx < maxX do
        var cy = minY
        while cy < maxY do
          queue.enqueue(Cell(cx + cellSize / 2, cy + cellSize / 2, cellSize / 2))
          cy += cellSize
        cx += cellSize
      var best = centroidCell(outer).map((x, y) => Cell(x, y, 0)).getOrElse(Cell(minX + w / 2, minY + h / 2, 0))
      val box = Cell(minX + w / 2, minY + h / 2, 0)
      if box.d > best.d then best = box
      var probes = 0
      while queue.nonEmpty && probes < maxProbes do
        val c = queue.dequeue()
        probes += 1
        if c.d > best.d then best = c
        if c.max - best.d > tolerance then
          val q = c.half / 2
          queue.enqueue(Cell(c.x - q, c.y - q, q))
          queue.enqueue(Cell(c.x + q, c.y - q, q))
          queue.enqueue(Cell(c.x - q, c.y + q, q))
          queue.enqueue(Cell(c.x + q, c.y + q, q))
      Pt(best.x, best.y)

  private def centroidCell(r: Vector[Pt]): Option[(Double, Double)] =
    var area = 0.0
    var x = 0.0
    var y = 0.0
    var j = r.length - 1
    var i = 0
    while i < r.length do
      val a = r(i)
      val b = r(j)
      val f = a.x * b.y - b.x * a.y
      x += (a.x + b.x) * f
      y += (a.y + b.y) * f
      area += f * 3
      j = i
      i += 1
    if area == 0 then None else Some((x / area, y / area))

  def signedDistance(x: Double, y: Double, rings: Poly): Double = signedDistanceFlat(x, y, flatten(rings))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def flatten(rings: Poly): Array[Array[Double]] =
    rings.iterator.map { r =>
      val a = new Array[Double](r.length * 2)
      var i = 0
      r.foreach { p => a(i) = p.x; a(i + 1) = p.y; i += 2 }
      a
    }.toArray

  private def signedDistanceFlat(x: Double, y: Double, rings: Array[Array[Double]]): Double =
    var inside = false
    var minSq = Double.PositiveInfinity
    var k = 0
    while k < rings.length do
      val r = rings(k)
      val n = r.length / 2
      var j = n - 1
      var i = 0
      while i < n do
        val ax = r(2 * i)
        val ay = r(2 * i + 1)
        val bx = r(2 * j)
        val by = r(2 * j + 1)
        if (ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax then inside = !inside
        val d = segDistSq(x, y, ax, ay, bx, by)
        if d < minSq then minSq = d
        j = i
        i += 1
      k += 1
    (if inside then 1 else -1) * math.sqrt(minSq)

  private def segDistSq(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double =
    var x = ax
    var y = ay
    val dx = bx - x
    val dy = by - y
    if dx != 0 || dy != 0 then
      val t = ((px - x) * dx + (py - y) * dy) / (dx * dx + dy * dy)
      if t > 1 then { x = bx; y = by }
      else if t > 0 then { x += dx * t; y += dy * t }
    val ex = px - x
    val ey = py - y
    ex * ex + ey * ey

  enum Tier(val css: String) derives CanEqual:
    case S extends Tier("hd-map-label--s")
    case M extends Tier("hd-map-label--m")
    case L extends Tier("hd-map-label--l")

  val MinExtentPx = 6.0
  val MediumSidePx = 150.0
  val LargeSidePx = 340.0

  def tier(size0: Double, extent0: Double, zoom: Double): Option[Tier] =
    val scale = math.pow(2, zoom)
    val side = math.sqrt(size0) * scale
    if extent0 * scale < MinExtentPx then None
    else if side >= LargeSidePx then Some(Tier.L)
    else if side >= MediumSidePx then Some(Tier.M)
    else Some(Tier.S)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def tier(s: Shape, zoom: Double): Option[Tier] = tier(s.size0, s.extent0, zoom)

  val ViewRingPoints = 96

  val ViewProbes = 200

  val ViewPrecisionPx = 2.0

  val EdgePadPx = 4.0

  val NearPx = 24.0

  val KeepShare = 0.5

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def place(s: Shape, view: Rect, scale: Double, halfW: Double, halfH: Double, prev: Option[Pt] = None): Option[Pt] =
    val inner = view.inset((halfW + EdgePadPx) / scale, (halfH + EdgePadPx) / scale)
    if inner.isEmpty || !s.bbox0.intersects(view) then None
    else if inner.contains(s.home) then Some(s.home)
    else
      visiblePiece(s, inner) match
        case Some(piece) =>
          val p = anchor(piece, ViewPrecisionPx / scale, ViewProbes)
          prev.filter(q => inner.contains(q) && q != s.home) match
            case Some(q) if signedDistance(q.x, q.y, piece) >= KeepShare * signedDistance(p.x, p.y, piece) => Some(q)
            case _                                                                                         => Some(p)
        case None => edgePlace(visibleBox(s, view), inner, scale, halfW, halfH)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def visibleBox(s: Shape, r: Rect): Rect =
    var x0 = Double.PositiveInfinity
    var y0 = Double.PositiveInfinity
    var x1 = Double.NegativeInfinity
    var y1 = Double.NegativeInfinity
    s.parts.foreach { p =>
      val b = p.bbox
      if b.intersects(r) then
        x0 = math.min(x0, math.max(b.minX, r.minX))
        y0 = math.min(y0, math.max(b.minY, r.minY))
        x1 = math.max(x1, math.min(b.maxX, r.maxX))
        y1 = math.max(y1, math.min(b.maxY, r.maxY))
    }
    Rect(x0, y0, x1, y1)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def edgePlace(box: Rect, inner: Rect, scale: Double, halfW: Double, halfH: Double): Option[Pt] =
    if box.isEmpty || inner.isEmpty then None
    else
      val q = inner.clamp(Pt((box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2))
      val gx = math.max(0.0, math.max(box.minX - q.x, q.x - box.maxX) * scale - halfW)
      val gy = math.max(0.0, math.max(box.minY - q.y, q.y - box.maxY) * scale - halfH)
      Option.when(math.hypot(gx, gy) <= NearPx)(q)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def glide(s: Shape, view: Rect, scale: Double, halfW: Double, halfH: Double, last: Option[Pt]): Option[Pt] =
    val inner = view.inset((halfW + EdgePadPx) / scale, (halfH + EdgePadPx) / scale)
    if inner.isEmpty || !s.bbox0.intersects(view) then None
    else if inner.contains(s.home) then Some(s.home)
    else
      val box = visibleBox(s, view)
      val room = Rect(
        math.max(inner.minX, box.minX),
        math.max(inner.minY, box.minY),
        math.min(inner.maxX, box.maxX),
        math.min(inner.maxY, box.maxY)
      )
      if room.isEmpty || box.isEmpty then edgePlace(box, inner, scale, halfW, halfH)
      else Some(room.clamp(last.getOrElse(s.home)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def visiblePiece(s: Shape, r: Rect): Option[Poly] =
    var best: Poly = Vector.empty
    var bestArea = 0.0
    s.parts.foreach { part =>
      if part.bbox.intersects(r) then
        val piece = if part.bbox.within(r) then part.rings else clip(part.rings, r)
        if piece.nonEmpty then
          val a = polyArea(piece)
          if a > bestArea then
            best = piece
            bestArea = a
    }
    Option.when(bestArea > 0)(best)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def clip(poly: Poly, r: Rect): Poly =
    val outer = clipRing(poly.head, r)
    if outer.length < 3 then Vector.empty
    else outer +: poly.tail.map(clipRing(_, r)).filter(_.length >= 3)

  def clipRing(ring: Vector[Pt], r: Rect): Vector[Pt] =
    def edge(in: Vector[Pt], inside: Pt => Boolean, cut: (Pt, Pt) => Pt): Vector[Pt] =
      if in.isEmpty then in
      else
        val out = Vector.newBuilder[Pt]
        var prev = in.last
        var prevIn = inside(prev)
        in.foreach { cur =>
          val curIn = inside(cur)
          if curIn then
            if !prevIn then out += cut(prev, cur)
            out += cur
          else if prevIn then out += cut(prev, cur)
          prev = cur
          prevIn = curIn
        }
        out.result()
    def atX(x: Double)(a: Pt, b: Pt): Pt = Pt(x, a.y + (b.y - a.y) * (x - a.x) / (b.x - a.x))
    def atY(y: Double)(a: Pt, b: Pt): Pt = Pt(a.x + (b.x - a.x) * (y - a.y) / (b.y - a.y), y)
    val l = edge(ring, _.x >= r.minX, atX(r.minX))
    val rt = edge(l, _.x <= r.maxX, atX(r.maxX))
    val t = edge(rt, _.y >= r.minY, atY(r.minY))
    edge(t, _.y <= r.maxY, atY(r.maxY))

  final case class Box(key: String, cx: Double, cy: Double, w: Double, h: Double, rank: Double)

  val PadPx = 3.0

  val AppearPadPx = 10.0

  def cull(
      boxes: Seq[Box],
      cell: Double = 128.0,
      shown: String => Boolean = _ => true,
      tested: () => Unit = () => ()
  ): Set[String] =
    val grid = mutable.HashMap.empty[(Int, Int), mutable.ArrayBuffer[Box]]
    val kept = mutable.Set.empty[String]
    def cells(b: Box, pad: Double): Seq[(Int, Int)] =
      val x0 = math.floor((b.cx - b.w / 2 - pad) / cell).toInt
      val x1 = math.floor((b.cx + b.w / 2 + pad) / cell).toInt
      val y0 = math.floor((b.cy - b.h / 2 - pad) / cell).toInt
      val y1 = math.floor((b.cy + b.h / 2 + pad) / cell).toInt
      for gx <- x0 to x1; gy <- y0 to y1 yield (gx, gy)
    def overlaps(a: Box, b: Box, pad: Double): Boolean =
      tested()
      math.abs(a.cx - b.cx) * 2 < a.w + b.w + 2 * pad && math.abs(a.cy - b.cy) * 2 < a.h + b.h + 2 * pad
    for b <- boxes.sortBy(b => (-b.rank, b.key)) do
      val pad = if shown(b.key) then PadPx else PadPx + AppearPadPx
      if !cells(b, pad).exists(c => grid.get(c).exists(_.exists(overlaps(b, _, pad)))) then
        kept += b.key
        cells(b, PadPx).foreach(c => grid.getOrElseUpdate(c, mutable.ArrayBuffer.empty) += b)
    kept.toSet
