package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.gazetteer.Gazetteer.{Rank, YearLong}
import domain.catalogue.places.Place
import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object Geocode:
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    def ofLabel(label: Place.Label): Key = Geocode.key(Place.Label.rawOf(label))
    def present(key: Key): Option[Key] = Option.when(unwrap(key).nonEmpty)(key)

    private[gazetteer] def lifted(raw: String): Key = carry(raw)
    private[gazetteer] def rawOf(value: Key.T): String = unwrap(value)

  type Description = Description.T
  object Description extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): Description = carry(raw)
    private[gazetteer] def rawOf(value: Description.T): String = unwrap(value)

  private def Separators: Set[Char] =
    (" \u00a0\t\n\r!\"#$%&()*+,-./:;<=>?@[\\]^_{|}~" +
      "\u2010\u2011\u2012\u2013\u2014\u2015\u201c\u201d\u201e\u00ab\u00bb\u00b7\u2026").toSet

  private def Apostrophes: Set[Char] = "'`\u00b4\u2018\u2019\u02bc\u02b9".toSet

  private def Aside = "\\([^)]*\\)".r

  private[gazetteer] def key(text: String): Key =
    val b = StringBuilder(text.length)
    Aside.replaceAllIn(text, " ").foreach { c =>
      if Apostrophes.contains(c) then ()
      else if Separators.contains(c) then b.append(' ')
      else LatinFold.foldChar(c).foreach(f => f.foreach(folded => b.append(asciiLower(folded))))
      ()
    }
    val spaced = b.result().replaceAll(" {2,}", " ").dropWhile(_ == ' ').reverse.dropWhile(_ == ' ').reverse
    if spaced.startsWith("the ") then Key.lifted(spaced.drop(4)) else Key.lifted(spaced)

  private def asciiLower(c: Char): Char = if c >= 'A' && c <= 'Z' then (c + 32).toChar else c

  enum KindHint derives CanEqual:
    case Unknown, Site, Region, Water

  object KindHint:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Wire = carry(raw)
      private[gazetteer] def rawOf(value: Wire.T): String = unwrap(value)

    def wireOf(hint: KindHint): Wire = hint match
      case KindHint.Unknown => Wire.lifted("unknown")
      case KindHint.Site    => Wire.lifted("site")
      case KindHint.Region  => Wire.lifted("region")
      case KindHint.Water   => Wire.lifted("water")

    def parse(raw: Wire): Option[KindHint] =
      KindHint.values.find(hint => Wire.rawOf(wireOf(hint)) == Wire.rawOf(raw).trim.toLowerCase(Locale.ROOT))

  enum Approximation derives CanEqual:
    case Qualifier(dropped: Approximation.Qualifier.Dropped)
    case OnlyWithin(missing: Approximation.OnlyWithin.Missing)
    case Rough(places: Approximation.Rough.Places)
    case GridSquare

    private[gazetteer] def isOnlyWithin: Boolean = this match
      case OnlyWithin(_)                        => true
      case Qualifier(_) | Rough(_) | GridSquare => false

    def describe: Description = this match
      case Qualifier(d)  => Description.lifted(s"'${Approximation.Qualifier.Dropped.rawOf(d)}' dropped")
      case OnlyWithin(m) =>
        Description.lifted(
          s"'${Approximation.OnlyWithin.Missing.rawOf(m)}' not found there; the enclosing place's point"
        )
      case Rough(n) =>
        Description.lifted(s"a placeholder point shared by ${Approximation.Rough.Places.rawOf(n)} places")
      case GridSquare => Description.lifted("the centre of an atlas grid square")

  object Approximation:
    object Qualifier:
      type Dropped = Dropped.T
      object Dropped extends Newtype[String, Pure]:
        private[gazetteer] def lifted(raw: String): Dropped = carry(raw)
        private[gazetteer] def rawOf(value: Dropped.T): String = unwrap(value)
    object OnlyWithin:
      type Missing = Missing.T
      object Missing extends Newtype[String, Pure]:
        private[gazetteer] def lifted(raw: String): Missing = carry(raw)
        private[gazetteer] def rawOf(value: Missing.T): String = unwrap(value)
    object Rough:
      type Places = Places.T
      object Places extends Newtype[Int, Pure]:
        private[gazetteer] def lifted(raw: Int): Places = carry(raw)
        private[gazetteer] def rawOf(value: Places.T): Int = unwrap(value)

  final case class Attempt(
      name: Attempt.Name,
      within: Option[Attempt.Within] = None,
      approx: Option[Approximation] = None
  ):
    def key: Key = Geocode.key(Attempt.Name.rawOf(name))

  object Attempt:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Name = carry(raw)
      private[gazetteer] def rawOf(value: Name.T): String = unwrap(value)
    type Within = Within.T
    object Within extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Within = carry(raw)
      private[gazetteer] def rawOf(value: Within.T): String = unwrap(value)

  private def QualifierWords: Set[String] = Set(
    "north",
    "south",
    "east",
    "west",
    "northern",
    "southern",
    "eastern",
    "western",
    "northeast",
    "northwest",
    "southeast",
    "southwest",
    "northeastern",
    "northwestern",
    "southeastern",
    "southwestern",
    "central",
    "upper",
    "lower",
    "inner",
    "outer",
    "greater",
    "coastal",
    "interior",
    "middle",
    "mid",
    "highland",
    "lowland"
  )

  private def Joiners: Set[String] = Set("and", "or")

  def stripQualifier(name: Attempt.Name): Option[(Approximation.Qualifier.Dropped, Attempt.Name)] =
    val words = Attempt.Name.rawOf(name).trim.split("[\\s\\-]+").toList.filter(_.nonEmpty)
    def isQ(w: String) = QualifierWords.contains(Key.rawOf(key(w)))
    def go(rest: List[String], dropped: List[String]): (List[String], List[String]) = rest match
      case w :: tail if isQ(w) => go(rest = tail, dropped = dropped :+ w)
      case j :: w :: tail if dropped.nonEmpty && Joiners.contains(Key.rawOf(key(j))) && isQ(w) =>
        go(rest = tail, dropped = dropped :+ j :+ w)
      case _ => (dropped, rest)
    val (dropped, rest) = go(rest = words, dropped = Nil)
    Option.when(dropped.nonEmpty && rest.nonEmpty && Key.rawOf(key(rest.mkString(" "))).nonEmpty)(
      (Approximation.Qualifier.Dropped.lifted(dropped.mkString(" ")), Attempt.Name.lifted(rest.mkString(" ")))
    )

  type CompassFraction = CompassFraction.T
  object CompassFraction extends Newtype[Double, Pure]:
    private[gazetteer] def lifted(raw: Double): CompassFraction = carry(raw)
    private[gazetteer] def rawOf(value: CompassFraction.T): Double = unwrap(value)

  def compassBox(
      dropped: Approximation.Qualifier.Dropped
  ): Option[(CompassFraction, CompassFraction, CompassFraction, CompassFraction)] =
    val words = Approximation.Qualifier.Dropped
      .rawOf(dropped)
      .split("[\\s\\-]+")
      .map(w => Key.rawOf(key(w)))
      .filter(_.nonEmpty)
      .toList
    val dirs = words.flatMap(w => Boxes.get(w.stripSuffix("ern")).orElse(Boxes.get(w)))
    dirs match
      case List(box) => Some(box)
      case _         => None

  private def box(x0: Double, y0: Double, x1: Double, y1: Double) =
    (CompassFraction.lifted(x0), CompassFraction.lifted(y0), CompassFraction.lifted(x1), CompassFraction.lifted(y1))

  private def Boxes: Map[String, (CompassFraction, CompassFraction, CompassFraction, CompassFraction)] = Map(
    "north" -> box(x0 = 0.0, y0 = 0.5, x1 = 1.0, y1 = 1.0),
    "south" -> box(x0 = 0.0, y0 = 0.0, x1 = 1.0, y1 = 0.5),
    "east" -> box(x0 = 0.5, y0 = 0.0, x1 = 1.0, y1 = 1.0),
    "west" -> box(x0 = 0.0, y0 = 0.0, x1 = 0.5, y1 = 1.0),
    "northeast" -> box(x0 = 0.5, y0 = 0.5, x1 = 1.0, y1 = 1.0),
    "northwest" -> box(x0 = 0.0, y0 = 0.5, x1 = 0.5, y1 = 1.0),
    "southeast" -> box(x0 = 0.5, y0 = 0.0, x1 = 1.0, y1 = 0.5),
    "southwest" -> box(x0 = 0.0, y0 = 0.0, x1 = 0.5, y1 = 0.5),
    "central" -> box(x0 = 0.25, y0 = 0.25, x1 = 0.75, y1 = 0.75),
    "mid" -> box(x0 = 0.25, y0 = 0.25, x1 = 0.75, y1 = 0.75),
    "middle" -> box(x0 = 0.25, y0 = 0.25, x1 = 0.75, y1 = 0.75)
  )

  private def Asides = "\\(([^)]*)\\)".r

  def attempts(name: Attempt.Name): List[Attempt] =
    val n = Attempt.Name.rawOf(name).trim
    if Key.rawOf(key(n)).isEmpty then Nil
    else
      val asides = Asides
        .findAllMatchIn(n)
        .flatMap(found => Option(found.group(1)))
        .map(_.trim)
        .filter(a => Key.rawOf(key(a)).nonEmpty)
        .map(a => Attempt(Attempt.Name.lifted(a)))
        .toList
      val comma = n.lastIndexOf(',') match
        case i if i > 0 && Key.rawOf(key(n.take(i))).nonEmpty && Key.rawOf(key(n.drop(i + 1))).nonEmpty =>
          Some((n.take(i).trim, n.drop(i + 1).trim))
        case _ => None
      val head = comma.fold(n)(_._1)
      val qualified = stripQualifier(Attempt.Name.lifted(head)).map((q, base) =>
        Attempt(base, comma.map(c => Attempt.Within.lifted(c._2)), Some(Approximation.Qualifier(q)))
      )
      val all = List(Attempt(Attempt.Name.lifted(n))) ++ asides ++
        comma.map((a, in) => Attempt(Attempt.Name.lifted(a), Some(Attempt.Within.lifted(in)))).toList ++
        qualified.toList ++
        comma
          .map((a, in) =>
            Attempt(
              Attempt.Name.lifted(in),
              None,
              Some(Approximation.OnlyWithin(Approximation.OnlyWithin.Missing.lifted(a)))
            )
          )
          .toList
      all.distinctBy(a => (a.key, a.within.map(w => Key.rawOf(key(Attempt.Within.rawOf(w))))))

  final case class Candidate(
      id: Place.Id,
      label: Place.Label,
      kind: Candidate.Kind,
      byLabel: Candidate.ByLabel,
      from: Option[Year],
      to: Option[Year],
      dimension: Candidate.Dimension,
      area: Candidate.Area,
      shared: Approximation.Rough.Places,
      lon: Place.Lon,
      lat: Place.Lat,
      tier: Rank = Rank.lifted(0),
      gridCell: Candidate.GridCell = Candidate.GridCell.Exact
  ):
    private[gazetteer] def undated: Boolean = from.isEmpty && to.isEmpty

    private[gazetteer] def span: Candidate.Span =
      Candidate.Span.lifted((for a <- from; b <- to
      yield YearLong.rawOf(b) - YearLong.rawOf(a)).getOrElse(Long.MaxValue / 4))

    private[gazetteer] def overlaps(p: Place.Period): Boolean =
      from.forall(f => !(YearLong.rawOf(f) > YearLong.rawOf(p.end.getOrElse(f)))) &&
        to.forall(t => !(YearLong.rawOf(t) < YearLong.rawOf(p.start.getOrElse(t))))

    private[gazetteer] def gap(p: Place.Period): Candidate.Gap =
      if overlaps(p) then Candidate.Gap.lifted(0L)
      else
        to.filter(t => YearLong.rawOf(t) < YearLong.rawOf(p.start.getOrElse(t)))
          .map(t => Candidate.Gap.lifted(YearLong.rawOf(p.start.getOrElse(t)) - YearLong.rawOf(t)))
          .orElse(
            from
              .filter(f => YearLong.rawOf(f) > YearLong.rawOf(p.end.getOrElse(f)))
              .map(f => Candidate.Gap.lifted(YearLong.rawOf(f) - YearLong.rawOf(p.end.getOrElse(f))))
          )
          .getOrElse(Candidate.Gap.lifted(0L))

  object Candidate:
    type Gap = Gap.T
    object Gap extends Newtype[Long, Pure]:
      private[gazetteer] def lifted(raw: Long): Gap = carry(raw)
      private[gazetteer] def rawOf(value: Gap.T): Long = unwrap(value)
    type Span = Span.T
    object Span extends Newtype[Long, Pure]:
      private[gazetteer] def lifted(raw: Long): Span = carry(raw)
      private[gazetteer] def rawOf(value: Span.T): Long = unwrap(value)
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Kind = carry(raw)
      private[gazetteer] def rawOf(value: Kind.T): String = unwrap(value)
    enum ByLabel derives CanEqual:
      case ByLabel, ByPosition
    object ByLabel:
      private[gazetteer] def isByLabel(byLabel: ByLabel): Boolean = byLabel == Geocode.Candidate.ByLabel.ByLabel
    type Dimension = Dimension.T
    object Dimension extends Newtype[Int, Pure]:
      private[gazetteer] def lifted(raw: Int): Dimension = carry(raw)
      private[gazetteer] def rawOf(value: Dimension.T): Int = unwrap(value)
    type Area = Area.T
    object Area extends Newtype[Double, Pure]:
      private[gazetteer] def lifted(raw: Double): Area = carry(raw)
      private[gazetteer] def rawOf(value: Area.T): Double = unwrap(value)
    enum GridCell derives CanEqual:
      case GridCell, Exact
    object GridCell:
      private[gazetteer] def isGridCell(gridCell: GridCell): Boolean = gridCell == Geocode.Candidate.GridCell.GridCell

  private def broad(kind: Candidate.Kind): Boolean =
    Candidate.Kind.rawOf(kind) == "region" || Candidate.Kind.rawOf(kind) == "polity"

  def tierOf(importSource: Option[Place.ImportSource]): Rank =
    Gazetteer.rank(Gazetteer.Match(Place.Id.lifted(""), importSource.map(Place.ImportSource.rawOf)))

  type PlaceholderMin = PlaceholderMin.T
  object PlaceholderMin extends Newtype[Int, Pure]:
    private[gazetteer] def lifted(raw: Int): PlaceholderMin = carry(raw)
    private[gazetteer] def rawOf(value: PlaceholderMin.T): Int = unwrap(value)

  private[gazetteer] def isPlaceholder(c: Candidate, placeholderMin: PlaceholderMin): Boolean =
    Candidate.Dimension.rawOf(c.dimension) == 0 && Approximation.Rough.Places.rawOf(c.shared) >= PlaceholderMin.rawOf(
      placeholderMin
    )

  private def kindRank(kind: Candidate.Kind, hint: KindHint): Int = hint match
    case KindHint.Site =>
      if Candidate.Kind.rawOf(kind) == "site" then 0
      else if Candidate.Kind.rawOf(kind) == "feature" then 1
      else 2
    case KindHint.Water =>
      if Candidate.Kind.rawOf(kind) == "feature" then 0
      else if Candidate.Kind.rawOf(kind) == "site" then 1
      else 2
    case KindHint.Unknown | KindHint.Site | KindHint.Region =>
      if broad(kind) then 0 else if Candidate.Kind.rawOf(kind) == "feature" then 1 else 2

  private def timeRank(c: Candidate, at: Option[Place.Period]): (Int, Candidate.Gap) = at match
    case None =>
      if c.undated then (0, Candidate.Gap.lifted(0L))
      else (1, Candidate.Gap.lifted(-Candidate.Span.rawOf(c.span)))
    case Some(p) =>
      if c.undated then (1, Candidate.Gap.lifted(0L))
      else if c.overlaps(p) then (0, Candidate.Gap.lifted(0L))
      else (2, c.gap(p))

  def rank(
      cs: List[Candidate],
      hint: KindHint,
      at: Option[Place.Period],
      placeholderMin: PlaceholderMin
  ): List[Candidate] =
    cs.sortBy { c =>
      val (t, gap) = timeRank(c, at)
      (
        if isPlaceholder(c, placeholderMin) || Candidate.GridCell.isGridCell(c.gridCell) then 1 else 0,
        if Candidate.ByLabel.isByLabel(c.byLabel) then 0 else 1,
        Rank.rawOf(c.tier),
        kindRank(c.kind, hint),
        if broad(c.kind) && Candidate.Dimension.rawOf(c.dimension) == 0 then 1 else 0,
        t,
        Candidate.Gap.rawOf(gap),
        Candidate.Area.rawOf(c.area),
        Place.Id.rawOf(c.id)
      )
    }

  final case class Resolution(
      asked: Resolution.Asked,
      placeId: Place.Id,
      label: Place.Label,
      lon: Place.Lon,
      lat: Place.Lat,
      approximate: List[Approximation] = Nil
  ):
    private[gazetteer] def isApproximate: Boolean = approximate.nonEmpty

    def describe: Description =
      val approx = if approximate.isEmpty then ""
      else s" (approximate: ${approximate.map(a => Description.rawOf(a.describe)).mkString("; ")})"
      Description.lifted(
        s"'${Resolution.Asked.rawOf(asked)}' → ${Place.Label.rawOf(label)} [${Place.Id.rawOf(placeId)}]$approx"
      )

  object Resolution:
    type Asked = Asked.T
    object Asked extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Asked = carry(raw)
      private[gazetteer] def rawOf(value: Asked.T): String = unwrap(value)

  def choose(
      asked: Resolution.Asked,
      attempt: Attempt,
      ranked: List[Candidate],
      placeholderMin: PlaceholderMin
  ): Option[Resolution] =
    ranked.headOption.map { c =>
      val rough = Option.when(isPlaceholder(c, placeholderMin))(Approximation.Rough(c.shared))
      val grid = Option.when(Candidate.GridCell.isGridCell(c.gridCell) && rough.isEmpty)(Approximation.GridSquare)
      Resolution(asked, c.id, c.label, c.lon, c.lat, attempt.approx.toList ++ rough.toList ++ grid.toList)
    }

  def periodOf(from: Option[Year], to: Option[Year]): Option[Place.Period] = (from, to) match
    case (Some(a), Some(b)) =>
      for
        lo <- YearLong.year(if YearLong.rawOf(a) <= YearLong.rawOf(b) then YearLong.rawOf(a) else YearLong.rawOf(b))
        hi <- YearLong.year(if YearLong.rawOf(a) >= YearLong.rawOf(b) then YearLong.rawOf(a) else YearLong.rawOf(b))
      yield Place.Period(start = Some(lo), end = Some(hi))
    case (Some(a), None) => Some(Place.Period(start = Some(a), end = Some(a)))
    case (None, Some(b)) => Some(Place.Period(start = Some(b), end = Some(b)))
    case _               => None
