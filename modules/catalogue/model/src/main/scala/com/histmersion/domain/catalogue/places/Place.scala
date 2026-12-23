package com.histmersion
package domain.catalogue.places

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.{Period as KernelPeriod, Year}
import kernel.Newtype
import util.data.exchange.Bundle
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Place(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind = Place.Kind.lifted("region"),
    geometry: Option[Place.Geometry] = None,
    period: Place.Period = Place.Period(start = None, end = None),
    source: Option[Place.Source] = None,
    properties: Option[Place.Properties] = None,
    importSource: Option[Place.ImportSource] = None,
    importRef: Option[Place.ImportRef] = None,
    importVersion: Option[Place.ImportVersion] = None,
    dataset: Option[Place.Dataset] = None,
    startUnknown: Place.StartUnknown = Place.StartUnknown.lifted(raw = false),
    provenance: Place.Provenance = Place.Provenance.Curated,
    siteType: Option[Place.Entry.SiteType] = None,
    siteTypeAsked: Place.Asked = Place.Asked.Never
) derives CanEqual:
  def matches(other: Place, spatial: PlaceExchange.Match): PlaceExchange.Match =
    if kind == other.kind && Place.Label.matchKey(label) == Place.Label.matchKey(
        other.label
      ) && spatial == PlaceExchange.Match.Same
    then PlaceExchange.Match.Same
    else PlaceExchange.Match.Different

  private[places] def standing: Place.Standing =
    if properties.exists(_.contested) then Place.Standing.Contested else Place.Standing.Settled

  private[places] def withdrawal: Place.Withdrawal =
    if properties.exists(_.withdrawn) then Place.Withdrawal.Withdrawn else Place.Withdrawal.Current

object Place:
  enum Asked derives CanEqual:
    case Never, Asked

  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Id = carry(raw)
    private[catalogue] def rawOf(value: Id.T): String = unwrap(value)
    private[catalogue] def normalized(value: Id): Option[Id] =
      Option(unwrap(value).trim).filter(_.nonEmpty).map(carry)

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Label = carry(raw)
    private[catalogue] def rawOf(value: Label.T): String = unwrap(value)
    def caseless: Ordering[Label] = Ordering.by(label => unwrap(label).toLowerCase(Locale.ROOT))

    private[places] def matchKey(label: Label): Label = carry(
      unwrap(label).toLowerCase(Locale.ROOT).replaceAll("\\b(of|the|and)\\b", "").replaceAll("[^a-z0-9]+", "")
    )

    extension (label: Label)
      private[places] def uncertain: Boolean =
        val trimmed = unwrap(label).trim
        trimmed.startsWith("*") || trimmed.contains("?") || trimmed.toLowerCase(Locale.ROOT).startsWith("withdrawn")

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Kind = carry(raw)
    private[catalogue] def rawOf(value: Kind.T): String = unwrap(value)
    def region: Kind = Kind("region")
    def polity: Kind = Kind("polity")
    def continent: Kind = Kind("continent")

    extension (kind: Kind) private[places] def rooting: Boolean = kind == region || kind == polity || kind == continent

    private[catalogue] def known: Vector[String] = Vector("region", "polity", "site", "feature", "people")

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]:
    trait Equality:
      def same(one: Option[Geometry], other: Option[Geometry]): Either[Problems, Boolean]

    private[catalogue] def lifted(raw: String): Geometry = carry(raw)
    private[catalogue] def rawOf(value: Geometry.T): String = unwrap(value)

  type Source = Source.T
  object Source extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Source = carry(raw)
    private[catalogue] def rawOf(value: Source.T): String = unwrap(value)

  type Properties = Properties.T
  object Properties extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Properties = carry(raw)
    private[catalogue] def rawOf(value: Properties.T): String = unwrap(value)
    extension (properties: Properties)
      private[places] def contested: Boolean = unwrap(properties).contains("\"contested\":true")
      private[places] def withdrawn: Boolean = unwrap(properties).contains("\"withdrawn\":true")

    enum Modern derives CanEqual:
      case Present, Absent

    object Modern:
      trait Decoder:
        def modern(properties: Option[Properties]): Modern

  type ImportSource = ImportSource.T
  object ImportSource extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): ImportSource = carry(raw)
    private[catalogue] def rawOf(value: ImportSource.T): String = unwrap(value)

  type ImportRef = ImportRef.T
  object ImportRef extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): ImportRef = carry(raw)
    private[catalogue] def rawOf(value: ImportRef.T): String = unwrap(value)

  type ImportVersion = ImportVersion.T
  object ImportVersion extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): ImportVersion = carry(raw)
    private[catalogue] def rawOf(value: ImportVersion.T): String = unwrap(value)

  type StartUnknown = StartUnknown.T
  object StartUnknown extends Newtype[Boolean, Pure]:
    private[catalogue] def lifted(raw: Boolean): StartUnknown = carry(raw)
    private[catalogue] def rawOf(value: StartUnknown.T): Boolean = unwrap(value)

  type Dataset = Dataset.T
  object Dataset extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Dataset = carry(raw)
    private[catalogue] def rawOf(value: Dataset.T): String = unwrap(value)

  type Malformed = Malformed.T
  object Malformed extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Malformed = carry(raw)
    private[catalogue] def rawOf(value: Malformed.T): String = unwrap(value)

  type Lat = Lat.T
  object Lat extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): Lat = carry(raw)
    private[catalogue] def rawOf(value: Lat.T): Double = unwrap(value)

  type Lon = Lon.T
  object Lon extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): Lon = carry(raw)
    private[catalogue] def rawOf(value: Lon.T): Double = unwrap(value)

  final case class Period(start: Option[Year], end: Option[Year]) derives CanEqual:
    private[catalogue] def contains(year: Year): Boolean =
      start.forall(s => !s.follows(year)) && end.forall(e => !year.follows(e))

    private[catalogue] def overlaps(other: Period): Boolean =
      start.forall(s => other.end.forall(e => !s.follows(e))) &&
        end.forall(e => other.start.forall(s => !s.follows(e)))

  enum Contested derives CanEqual:
    case Contested, Settled

  enum HasBoundary derives CanEqual:
    case Bounded, Unbounded

  final case class Name(
      placeId: Id,
      name: Name.Value,
      lang: Option[Name.Lang],
      period: Period,
      manual: Name.Manual,
      importSource: Name.ImportSource,
      importRef: Name.ImportRef,
      importVersion: Option[Name.ImportVersion],
      citation: Option[Name.Citation]
  ) derives CanEqual

  object Name:
    type Value = Value.T
    object Value extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Value = carry(raw)
      private[catalogue] def rawOf(value: Value.T): String = unwrap(value)

    type Lang = Lang.T
    object Lang extends Newtype[String, Pure]:
      private[catalogue] def written(raw: String): Option[Lang] =
        Some(raw.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(text => carry(text))
      private[catalogue] def stored(raw: String): Option[Lang] = Option.when(raw.nonEmpty)(carry(raw))
      private[catalogue] def rawOf(value: Lang.T): String = unwrap(value)

    type Manual = Manual.T
    object Manual extends Newtype[Boolean, Pure]:
      private[catalogue] def lifted(raw: Boolean): Manual = carry(raw)
      private[catalogue] def rawOf(value: Manual.T): Boolean = unwrap(value)

    type ImportSource = ImportSource.T
    object ImportSource extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportSource = carry(raw)
      private[catalogue] def rawOf(value: ImportSource.T): String = unwrap(value)

    type ImportRef = ImportRef.T
    object ImportRef extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportRef = carry(raw)
      private[catalogue] def rawOf(value: ImportRef.T): String = unwrap(value)

    type ImportVersion = ImportVersion.T
    object ImportVersion extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportVersion = carry(raw)
      private[catalogue] def rawOf(value: ImportVersion.T): String = unwrap(value)

    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Citation = carry(raw)
      private[catalogue] def rawOf(value: Citation.T): String = unwrap(value)

  final case class Relation(childId: Id, parentId: Id, kind: Relation.Kind, period: Period) derives CanEqual

  object Relation:
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Kind = carry(raw)
      private[catalogue] def rawOf(value: Kind.T): String = unwrap(value)

  final case class Footprint(
      id: Footprint.Id,
      placeId: Id,
      role: Footprint.Role,
      geometry: Option[Geometry],
      period: Period,
      certainty: Option[Footprint.Certainty],
      accuracyM: Option[Footprint.AccuracyM],
      citekey: Option[Footprint.Citekey]
  )

  object Footprint:
    type Id = Id.T
    object Id extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Id = carry(raw)
      private[catalogue] def rawOf(value: Id.T): Int = unwrap(value)

    type Role = Role.T
    object Role extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Role = carry(raw)
      private[catalogue] def rawOf(value: Role.T): String = unwrap(value)

    type Certainty = Certainty.T
    object Certainty extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Certainty = carry(raw)
      private[catalogue] def rawOf(value: Certainty.T): String = unwrap(value)

    type AccuracyM = AccuracyM.T
    object AccuracyM extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): AccuracyM = carry(raw)
      private[catalogue] def rawOf(value: AccuracyM.T): Double = unwrap(value)

    type Citekey = Citekey.T
    object Citekey extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Citekey = carry(raw)
      private[catalogue] def rawOf(value: Citekey.T): String = unwrap(value)

  final case class Link(
      placeId: Id,
      scheme: Link.Scheme,
      externalId: Link.ExternalId,
      relation: Link.Relation,
      importSource: Link.ImportSource,
      importRef: Link.ImportRef,
      importVersion: Option[Link.ImportVersion]
  ) derives CanEqual

  object Link:
    type Scheme = Scheme.T
    object Scheme extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Scheme = carry(raw)
      private[catalogue] def rawOf(value: Scheme.T): String = unwrap(value)

    type ExternalId = ExternalId.T
    object ExternalId extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ExternalId = carry(raw)
      private[catalogue] def rawOf(value: ExternalId.T): String = unwrap(value)

    type Relation = Relation.T
    object Relation extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Relation = carry(raw)
      private[catalogue] def rawOf(value: Relation.T): String = unwrap(value)

    type ImportSource = ImportSource.T
    object ImportSource extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportSource = carry(raw)
      private[catalogue] def rawOf(value: ImportSource.T): String = unwrap(value)

    type ImportRef = ImportRef.T
    object ImportRef extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportRef = carry(raw)
      private[catalogue] def rawOf(value: ImportRef.T): String = unwrap(value)

    type ImportVersion = ImportVersion.T
    object ImportVersion extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ImportVersion = carry(raw)
      private[catalogue] def rawOf(value: ImportVersion.T): String = unwrap(value)

  final case class Override(
      placeId: Id,
      kind: Option[Kind],
      period: Option[Period],
      reason: Option[Override.Reason],
      sourceKind: Kind,
      sourcePeriod: Period,
      sourceStartUnknown: Override.SourceStartUnknown,
      point: Option[Geometry],
      sourceGeom: Option[Geometry]
  ) derives CanEqual

  object Override:
    type Reason = Reason.T
    object Reason extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Reason = carry(raw)
      private[catalogue] def rawOf(value: Reason.T): String = unwrap(value)

    type SourceStartUnknown = SourceStartUnknown.T
    object SourceStartUnknown extends Newtype[Boolean, Pure]:
      private[catalogue] def lifted(raw: Boolean): SourceStartUnknown = carry(raw)
      private[catalogue] def rawOf(value: SourceStartUnknown.T): Boolean = unwrap(value)

  final case class Alias(alias: Alias.Alias, placeId: Id)

  object Alias:
    type Alias = Alias.T
    object Alias extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Alias = carry(raw)
      private[catalogue] def rawOf(value: Alias.T): String = unwrap(value)

  final case class Summary(
      id: Id,
      label: Label,
      kind: Kind,
      periodStart: Option[Year],
      periodEnd: Option[Year],
      source: Option[Source],
      names: Summary.Names,
      contested: Contested,
      dating: Summary.Dating,
      importSource: Option[ImportSource]
  )

  object Summary:
    type Names = Names.T
    object Names extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Names = carry(raw)
      private[catalogue] def rawOf(value: Names.T): String = unwrap(value)

    enum Dating derives CanEqual:
      case Stated, EndOnly, Unknown

  final case class Hit(summary: Summary, matchedName: Option[Hit.MatchedName], findings: Hit.Findings)

  object Hit:
    type MatchedName = MatchedName.T
    object MatchedName extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): MatchedName = carry(raw)
      private[catalogue] def rawOf(value: MatchedName.T): String = unwrap(value)

    type Findings = Findings.T
    object Findings extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Findings = carry(raw)
      private[catalogue] def rawOf(value: Findings.T): Int = unwrap(value)

  final case class TreeRow(
      id: Id,
      label: Label,
      kind: Kind,
      depth: TreeRow.Depth,
      findings: Hit.Findings,
      contested: Contested
  )

  object TreeRow:
    type Depth = Depth.T
    object Depth extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Depth = carry(raw)
      private[catalogue] def rawOf(value: Depth.T): Int = unwrap(value)

  final case class Entry(
      place: Summary,
      geometry: Option[Geometry],
      parents: Vector[Summary],
      children: Vector[Summary],
      findings: Hit.Findings,
      asOf: Option[Year],
      contested: Contested,
      footprints: Vector[Footprint],
      links: Vector[Link],
      types: Vector[Type],
      counts: Option[Entry.Counts],
      hasBoundary: HasBoundary,
      descriptions: Vector[Description],
      timeBasis: Entry.TimeBasis,
      locationPrecision: Entry.LocationPrecision,
      siteType: Option[Entry.SiteType],
      record: Record,
      creator: Option[Creator],
      createdAt: Option[Entry.CreatedAt]
  )

  object Entry:
    final case class Counts(
        findings: Hit.Findings,
        events: Counts.Events,
        articles: Counts.Articles,
        sources: Counts.Sources
    )

    object Counts:
      type Events = Events.T
      object Events extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Events = carry(raw)
        private[catalogue] def rawOf(value: Events.T): Int = unwrap(value)

      type Articles = Articles.T
      object Articles extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Articles = carry(raw)
        private[catalogue] def rawOf(value: Articles.T): Int = unwrap(value)

      type Sources = Sources.T
      object Sources extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Sources = carry(raw)
        private[catalogue] def rawOf(value: Sources.T): Int = unwrap(value)

    enum TimeBasis derives CanEqual:
      case Dated, Findings, Timeless, Modern, Grouping

    object TimeBasis:
      private[catalogue] def wireOf(basis: TimeBasis): String = basis match
        case TimeBasis.Dated    => "dated"
        case TimeBasis.Findings => "findings"
        case TimeBasis.Timeless => "timeless"
        case TimeBasis.Modern   => "modern"
        case TimeBasis.Grouping => "grouping"

      private[catalogue] def parse(raw: String): Option[TimeBasis] =
        values.find(basis => wireOf(basis) == raw)

    enum LocationPrecision derives CanEqual:
      case Stated, GridCell

    type SiteType = SiteType.T
    object SiteType extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): SiteType = carry(raw)
      private[catalogue] def rawOf(value: SiteType.T): String = unwrap(value)

    type CreatedAt = CreatedAt.T
    object CreatedAt extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): CreatedAt = carry(raw)
      private[catalogue] def rawOf(value: CreatedAt.T): String = unwrap(value)

  final case class Type(placeId: Id, typeLabel: Type.TypeLabel, period: Period, citekey: Option[Footprint.Citekey])
      derives CanEqual

  object Type:
    type TypeLabel = TypeLabel.T
    object TypeLabel extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): TypeLabel = carry(raw)
      private[catalogue] def rawOf(value: TypeLabel.T): String = unwrap(value)

  final case class Description(
      placeId: Id,
      lang: Option[Name.Lang],
      text: Description.Text,
      importSource: Name.ImportSource,
      importRef: Name.ImportRef,
      importVersion: Option[Name.ImportVersion]
  )

  object Description:
    private def tier(source: Name.ImportSource): Int = Name.ImportSource.rawOf(source) match
      case lpf if lpf.startsWith("lpf:") => 1
      case "wikidata"                    => 2
      case "tgn"                         => 3
      case _                             => 4

    private[catalogue] def ordering: Ordering[Description] =
      Ordering
        .by[Description, Boolean](!_.lang.exists(lang => Name.Lang.rawOf(lang) == "en"))
        .orElse(
          Ordering.by[Description, Option[Bundle.Cursor]](_.lang.map(lang => Bundle.Cursor.lift.carried(lang)))(using
            Ordering.Option(using Bundle.Cursor.codepoint.reverse).reverse
          )
        )
        .orElse(Ordering.by[Description, Int](description => tier(description.importSource)))
        .orElse(
          Ordering.by[Description, Bundle.Cursor](description => Bundle.Cursor.lift.carried(description.importRef))(
            using Bundle.Cursor.codepoint
          )
        )
        .orElse(
          Ordering.by[Description, Bundle.Cursor](description => Bundle.Cursor.lift.carried(description.importSource))(
            using Bundle.Cursor.codepoint
          )
        )

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Text = carry(raw)
      private[catalogue] def rawOf(value: Text.T): String = unwrap(value)

  final case class Record(
      dateSource: Option[Record.DateSource],
      designations: Vector[Record.Designation],
      periods: Vector[Record.Period],
      registers: Vector[Record.Register]
  )

  object Record:
    type DateSource = DateSource.T
    object DateSource extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): DateSource = carry(raw)
      private[catalogue] def rawOf(value: DateSource.T): String = unwrap(value)

    final case class Designation(
        id: Designation.Id,
        label: Option[Designation.Label],
        start: Option[Designation.Start],
        end: Option[Designation.End]
    )

    object Designation:
      type Id = Id.T
      object Id extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Id = carry(raw)
        private[catalogue] def rawOf(value: Id.T): String = unwrap(value)

      type Label = Label.T
      object Label extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Label = carry(raw)
        private[catalogue] def rawOf(value: Label.T): String = unwrap(value)

      type Start = Start.T
      object Start extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Start = carry(raw)
        private[catalogue] def rawOf(value: Start.T): String = unwrap(value)

      type End = End.T
      object End extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): End = carry(raw)
        private[catalogue] def rawOf(value: End.T): String = unwrap(value)

    final case class Period(label: Option[Period.Label], start: Option[Period.Start], end: Option[Period.End])

    object Period:
      type Label = Label.T
      object Label extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Label = carry(raw)
        private[catalogue] def rawOf(value: Label.T): String = unwrap(value)

      type Start = Start.T
      object Start extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Start = carry(raw)
        private[catalogue] def rawOf(value: Start.T): String = unwrap(value)

      type End = End.T
      object End extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): End = carry(raw)
        private[catalogue] def rawOf(value: End.T): String = unwrap(value)

    final case class Register(key: Register.Key, value: Register.Value)

    object Register:
      type Key = Key.T
      object Key extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Key = carry(raw)
        private[catalogue] def rawOf(value: Key.T): String = unwrap(value)

      type Value = Value.T
      object Value extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Value = carry(raw)
        private[catalogue] def rawOf(value: Value.T): String = unwrap(value)

    def empty: Record = Record(None, Vector.empty, Vector.empty, Vector.empty)

  final case class Search(text: Option[Search.Text], asOf: Option[Year], limit: Option[Search.Limit])

  object Search:
    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Text = carry(raw)
      private[catalogue] def rawOf(value: Text.T): String = unwrap(value)

    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Limit = carry(raw)
      private[catalogue] def rawOf(value: Limit.T): Int = unwrap(value)

    type Candidates = Candidates.T
    object Candidates extends Newtype[Int, Pure]:
      private[catalogue] def rawOf(value: Candidates.T): Int = unwrap(value).max(1)

    private[catalogue] def folded(raw: String): String =
      raw.map(character => if character >= 'A' && character <= 'Z' then (character + 32).toChar else character)

    private def cursor(raw: String): Bundle.Cursor = Bundle.Cursor.lift.carried(Text.lifted(raw))

    final private[catalogue] case class Staged(
        exact: Vector[Id],
        keyed: Vector[Id],
        curated: Vector[Id],
        prefixed: Vector[(Name.Value, Id)],
        contained: Vector[Id]
    ):
      def chosen(limit: Option[Limit], stage: Candidates): Set[Id] =
        val wanted = limit.map(Limit.rawOf).getOrElse(Int.MaxValue).max(1)
        val most = Candidates.rawOf(stage)
        val early = exact.toSet ++ keyed ++ curated ++ prefixed
          .sortBy((name, id) => (cursor(folded(Name.Value.rawOf(name))), cursor(Id.rawOf(id))))(using
            Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
          )
          .take(most)
          .map(_._2)
        if early.size < wanted then
          early ++ contained.distinct.sortBy(id => cursor(Id.rawOf(id)))(using Bundle.Cursor.codepoint).take(most)
        else early

  final case class Geo(kind: Option[Kind], time: Geo.Time, limit: Option[Geo.Limit])

  final case class Point(lat: Lat, lon: Lon)

  final case class Add(
      id: Id,
      label: Label,
      kind: Kind,
      point: Point,
      source: Source,
      names: Vector[Name.Value],
      lang: Option[Name.Lang],
      period: Option[Period]
  )

  final case class NameChanged(
      placeId: Id,
      label: Label,
      name: Name.Value,
      lang: Option[Name.Lang],
      added: NameChanged.Added,
      changed: NameChanged.Changed,
      wasImported: NameChanged.WasImported
  )

  object NameChanged:
    enum Added derives CanEqual:
      case Added, Kept

    enum Changed derives CanEqual:
      case Changed, Unchanged

    enum WasImported derives CanEqual:
      case Imported, Local

  sealed trait OverrideEdit derives CanEqual

  object OverrideEdit:
    final case class Put(
        kind: Option[Kind],
        period: Option[(Option[Year], Option[Year])],
        reason: Option[Override.Reason],
        point: Option[Point]
    ) extends OverrideEdit

    case object Reset extends OverrideEdit

    def refusal(edit: OverrideEdit): Option[Problem] = edit match
      case Put(_, _, reason, point) if point.isDefined && reason.isEmpty =>
        Some(Problem.MissingField(Malformed.lifted("reason")))
      case Put(_, _, _, _) => None
      case Reset           => None

  final case class OverrideChanged(
      placeId: Id,
      label: Label,
      reset: OverrideChanged.Reset,
      kindBefore: Kind,
      kindAfter: Kind,
      periodBefore: Option[Period],
      periodAfter: Option[Period],
      findingsBefore: OverrideChanged.Count,
      findingsAfter: OverrideChanged.Count,
      unlocated: OverrideChanged.Count,
      latBefore: Option[Lat],
      lonBefore: Option[Lon],
      latAfter: Option[Lat],
      lonAfter: Option[Lon]
  )

  object OverrideChanged:
    enum Reset derives CanEqual:
      case Reset, Set

    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Count = carry(raw)
      private[catalogue] def rawOf(value: Count.T): Int = unwrap(value)

  final case class Gone(
      placeId: Id,
      label: Label,
      into: Option[Id],
      intoLabel: Option[Label],
      findingsBefore: Gone.Count,
      findingsAfter: Gone.Count,
      unlocated: Gone.Count
  )

  object Gone:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Count = carry(raw)
      private[catalogue] def rawOf(value: Count.T): Int = unwrap(value)

  final case class Renamed(entity: Renamed.Entity, from: Id, to: Id, rewritten: Vector[Renamed.Rewritten])

  object Renamed:
    type Entity = Entity.T
    object Entity extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Entity = carry(raw)
      private[catalogue] def rawOf(value: Entity.T): String = unwrap(value)

    type Rewritten = Rewritten.T
    object Rewritten extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Rewritten = carry(raw)
      private[catalogue] def rawOf(value: Rewritten.T): String = unwrap(value)

  object Geo:
    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Limit = carry(raw)
      private[catalogue] def rawOf(value: Limit.T): Int = unwrap(value)

    enum Time derives CanEqual:
      case Always
      case At(year: Year)
      case Within(from: Year, to: Year, latest: Time.Latest)

    object Time:
      type Latest = Latest.T
      object Latest extends Newtype[Boolean, Pure]:
        private[catalogue] def lifted(raw: Boolean): Latest = carry(raw)
        private[catalogue] def rawOf(value: Latest.T): Boolean = unwrap(value)

    type RawYear = RawYear.T
    object RawYear extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): RawYear = carry(raw)
      private[catalogue] def rawOf(value: RawYear.T): Long = unwrap(value)

    enum Pick derives CanEqual:
      case Mid, Start, End, Earliest, Latest

    object Pick:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Wire = carry(raw)
        private[catalogue] def rawOf(value: Wire.T): String = unwrap(value)

      private[catalogue] def wireOf(pick: Pick): Wire = pick match
        case Pick.Mid      => Wire.lifted("mid")
        case Pick.Start    => Wire.lifted("start")
        case Pick.End      => Wire.lifted("end")
        case Pick.Earliest => Wire.lifted("earliest")
        case Pick.Latest   => Wire.lifted("latest")

      private[catalogue] def parse(raw: String): Option[Pick] =
        val asked = raw.trim.toLowerCase(Locale.ROOT)
        values.find(pick => Wire.rawOf(wireOf(pick)) == asked)

      private[catalogue] def known: Vector[Wire] = values.toVector.map(wireOf)

      private def snapshot(pick: Pick): Boolean = pick match
        case Pick.Mid | Pick.Start | Pick.End => true
        case Pick.Earliest | Pick.Latest      => false

      private def yearOf(pick: Pick, lo: Year, hi: Year): Year =
        pick match
          case Pick.Start    => lo
          case Pick.End      => hi
          case Pick.Mid      => midOf(lo = lo, hi = hi)
          case Pick.Earliest => midOf(lo = lo, hi = hi)
          case Pick.Latest   => midOf(lo = lo, hi = hi)

      private def midOf(lo: Year, hi: Year): Year =
        val mid = (RawYear.rawOf(RawYear.lift.carried(lo)) + RawYear.rawOf(RawYear.lift.carried(hi))) / 2L
        Year.lift.parsed(RawYear.lifted(mid)).getOrElse(lo)

      private[catalogue] def resolve(asOf: Option[Year], from: Option[Year], to: Option[Year], pick: Pick): Time =
        val span = (from, to) match
          case (Some(a), Some(b)) =>
            Some(if Ordering[Year].gt(a, b) then (b, a) else (a, b))
          case (Some(a), None) => Some((a, a))
          case (None, Some(b)) => Some((b, b))
          case (None, None)    => None
        span match
          case None           => asOf.fold[Time](Time.Always)(Time.At(_))
          case Some((lo, hi)) =>
            if snapshot(pick) || lo == hi then Time.At(yearOf(pick, lo = lo, hi = hi))
            else Time.Within(from = lo, to = hi, latest = Time.Latest.lifted(pick == Pick.Latest))

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(id: Id)
    case UnknownPick(raw: Malformed, known: Vector[Malformed])
    case NotAYear(bound: Malformed, reason: Malformed)
    case MissingField(field: Malformed)
    case UnknownKind(raw: Malformed, known: Vector[Malformed])
    case MalformedId(raw: Malformed)
    case PointOutOfRange(lat: Lat, lon: Lon)
    case InvertedPeriod(start: Year, end: Year)
    case Claimed(id: Id, clash: Problem.Clash)
    case AlreadyExists(id: Id)
    case Aliased(id: Id, aliasOf: Id)
    case MissingName(
        id: Id,
        label: Label,
        name: Name.Value,
        lang: Option[Name.Lang],
        langs: Vector[Option[Name.Lang]]
    )
    case NameByHand(name: Name.Value, id: Id, label: Label)
    case PointOnly(id: Id, label: Label)
    case Referred(id: Id, label: Label, refs: Vector[Problem.Reference])
    case NoOverride(id: Id, label: Label)
    case Inconsistent(fields: Vector[Malformed])
    case TooLong(field: Malformed, length: Malformed, max: Malformed)
    case BadLang(raw: Malformed)

    def outcome: Outcome = this match
      case Missing(_)                 => Outcome.NotFound
      case MissingName(_, _, _, _, _) => Outcome.NotFound
      case NoOverride(_, _)           => Outcome.NotFound
      case Claimed(_, _)              => Outcome.Conflict
      case AlreadyExists(_)           => Outcome.Conflict
      case Aliased(_, _)              => Outcome.Conflict
      case Referred(_, _, _)          => Outcome.Conflict
      case UnknownPick(_, _)          => Outcome.Usage
      case NotAYear(_, _)             => Outcome.Usage
      case MissingField(_)            => Outcome.Usage
      case UnknownKind(_, _)          => Outcome.Usage
      case MalformedId(_)             => Outcome.Usage
      case PointOutOfRange(_, _)      => Outcome.Usage
      case InvertedPeriod(_, _)       => Outcome.Usage
      case NameByHand(_, _, _)        => Outcome.Usage
      case PointOnly(_, _)            => Outcome.Usage
      case Inconsistent(_)            => Outcome.Usage
      case TooLong(_, _, _)           => Outcome.Usage
      case BadLang(_)                 => Outcome.Usage

  object Problem:
    enum Clash derives CanEqual:
      case Taken, Removed
      case OldKeyOf(owner: Malformed)

    final case class Reference(what: Reference.What, count: Reference.Count)

    object Reference:
      type What = What.T
      object What extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): What = carry(raw)
        private[catalogue] def rawOf(value: What.T): String = unwrap(value)

      type Count = Count.T
      object Count extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Count = carry(raw)
        private[catalogue] def rawOf(value: Count.T): Int = unwrap(value)

  trait SourceReferrer extends Referrer:
    def label: Referrer.Label = Referrer.Label.lifted("sources")

  object SourceReferrer:
    def inMemory(state: SharedState[CatalogueState]): SourceReferrer = InMemory(state)

    final class InMemory(state: SharedState[CatalogueState]) extends SourceReferrer:
      def references(id: Place.Id)(using ReadTx): Either[Problems, Int] =
        Right(state.get().placements.count((_, place) => place == id))

      def renamed(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Int] =
        state.joined {
          val moved = state.get().placements.count((_, place) => place == from)
          val _ = CatalogueState.updated(state) { (st: CatalogueState) =>
            st.modify(_.placements).using(_.map((finding, place) => finding -> (if place == from then to else place)))
          }
          Right(moved)
        }

      def merged(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Int] =
        state.joined {
          val moved = state.get().placements.count((_, place) => place == from)
          val _ = CatalogueState.updated(state) { (st: CatalogueState) =>
            st.modify(_.placements).using(_.map((finding, place) => finding -> (if place == from then into else place)))
          }
          Right(moved)
        }

  enum Provenance derives CanEqual:
    case Curated, Imported

  final case class Span(start: Option[Year], end: Option[Year]):
    private[places] def meets(period: KernelPeriod): Boolean =
      start.forall(first => !first.follows(period.end)) && end.forall(last => !period.start.follows(last))

  final case class ScopeRelation(child: Id, parent: Id, span: Span)

  final case class Scope(reaches: Map[Id, Scope.Reach]):
    def within(asked: Id): Option[Vector[Id]] = reaches.get(asked).map(_.within)

    def labelOf(asked: Id): Option[Label] = reaches.get(asked).map(_.label)

  object Scope:
    def empty: Scope = Scope(Map.empty)

    final case class Reach(place: Id, label: Label, within: Vector[Id])

    trait Repository:
      def scopeOf(asked: Vector[Id], period: Option[KernelPeriod])(using ReadTx): Either[Problems, Scope]
      def named(parts: Vector[Name.Value])(using ReadTx): Either[Problems, Map[Name.Value, Vector[Id]]]
      def labelled(ids: Vector[Id])(using ReadTx): Either[Problems, Vector[Place]]
      def called(names: Vector[Name.Value])(using ReadTx): Either[Problems, Map[Name.Value, Called]]
      def gazetteer(ids: Vector[Id])(using ReadTx): Either[Problems, Gazetteer]

  enum Standing derives CanEqual:
    case Settled, Contested

  enum Withdrawal derives CanEqual:
    case Current, Withdrawn

  enum Rooting derives CanEqual:
    case Eligible, Ineligible

  final case class Called(id: Id, standing: Standing)

  type Moment = Moment.T
  object Moment extends Newtype[Long, Pure]:
    extension (moment: Moment) def signed: BigInt = BigInt(unwrap(moment))

  final case class Bounds(start: Option[Moment], end: Option[Moment]):
    def closed: Option[(Moment, Moment)] = for
      first <- start
      last <- end
    yield if Ordering[Moment].lteq(first, last) then (first, last) else (last, first)

  object Bounds:
    def open: Bounds = Bounds(start = None, end = None)

    def of(span: Span): Bounds = Bounds(
      start = span.start.map(Moment.lift.carried(_)),
      end = span.end.map(Moment.lift.carried(_))
    )

  final case class Node(id: Id, label: Label, kind: Kind, bounds: Bounds, standing: Standing, withdrawal: Withdrawal):
    def rooting: Rooting =
      if kind.rooting && withdrawal == Withdrawal.Current && !label.uncertain then Rooting.Eligible
      else Rooting.Ineligible

  final case class Gazetteer(nodes: Vector[Node], links: Vector[Gazetteer.Link])

  object Gazetteer:
    def empty: Gazetteer = Gazetteer(nodes = Vector.empty, links = Vector.empty)

    final case class Link(child: Id, parent: Id, bounds: Bounds)
