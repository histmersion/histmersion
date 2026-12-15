package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.caps.SharedCapability

object Gazetteer:
  trait Contributions extends SharedCapability:
    def sources: Either[Problems, Vector[Contributions.Source]]
    def fetch(source: SourceKey, apply: GazetteerService.LoadApply)(using
        Creator,
        Granted.CatalogueWrite
    ): Either[Problems, ImportResult]

  object Contributions:
    final case class Source(
        key: SourceKey,
        title: SourceInfo.Title,
        licence: SourceInfo.Licence,
        citation: SourceInfo.Citation
    )

    def empty: Contributions = new Contributions:
      def sources: Either[Problems, Vector[Source]] = Right(Vector.empty)
      def fetch(source: SourceKey, apply: GazetteerService.LoadApply)(using
          Creator,
          Granted.CatalogueWrite
      ): Either[Problems, ImportResult] =
        Left(
          NonEmptyVector.one(
            GazetteerService.Problem.UnknownSource(GazetteerService.Problem.Text.lift.carried(source), Vector.empty)
          )
        )

  type YearLong = YearLong.T
  object YearLong extends Newtype[Long, Pure]:
    private[gazetteer] def rawOf(year: Year): Long = Place.Geo.RawYear.rawOf(Place.Geo.RawYear.lift.carried(year))
    private[gazetteer] def year(raw: Long): Option[Year] = Year.lift.parsed(carry(raw)).toOption

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    def sizeOf[A](values: Iterable[A]): Count = carry(values.size.toLong)
    private[gazetteer] def lifted(raw: Long): Count = carry(raw)
    private[gazetteer] def rawOf(value: Count.T): Long = unwrap(value)

  type Message = Message.T
  object Message extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): Message = carry(raw)
    private[gazetteer] def rawOf(value: Message.T): String = unwrap(value)

  type JobRef = JobRef.T
  object JobRef extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): JobRef = carry(raw)
    private[gazetteer] def rawOf(value: JobRef.T): String = unwrap(value)

  type WindowYears = WindowYears.T
  object WindowYears extends Newtype[Int, Pure]:
    private[gazetteer] def lifted(raw: Int): WindowYears = carry(raw)
    private[gazetteer] def rawOf(value: WindowYears.T): Int = unwrap(value)

  type Description = Description.T
  object Description extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): Description = carry(raw)
    private[gazetteer] def rawOf(value: Description.T): String = unwrap(value)

  enum Kind derives CanEqual:
    case Geonames, Wikidata, Lpf, Tgn

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Wire = carry(raw)
      private[gazetteer] def rawOf(value: Wire.T): String = unwrap(value)

    def wireOf(kind: Kind): Wire = kind match
      case Kind.Geonames => Wire.lifted("geonames")
      case Kind.Wikidata => Wire.lifted("wikidata")
      case Kind.Lpf      => Wire.lifted("lpf")
      case Kind.Tgn      => Wire.lifted("tgn")

    def parse(raw: Wire): Option[Kind] =
      all.find(kind => Wire.rawOf(wireOf(kind)) == Wire.rawOf(raw).trim.toLowerCase(Locale.ROOT))

    def all: Vector[Kind] = Vector(Geonames, Wikidata, Lpf, Tgn)

    def ofKey(key: SourceInfo.Key): Option[Kind] =
      val text = SourceInfo.Key.rawOf(key)
      all.find(kind => text == Wire.rawOf(wireOf(kind)) || text.startsWith(Wire.rawOf(wireOf(kind)) + ":"))

  type SourceKey = SourceInfo.Key

  def sourceKey(kind: Kind, dataset: Option[DatasetName] = None): SourceKey = kind match
    case Kind.Lpf => SourceInfo.Key.lifted(s"lpf:${DatasetName.rawOf(dataset.getOrElse(DatasetName.lifted("")))}")
    case Kind.Geonames | Kind.Wikidata | Kind.Tgn => SourceInfo.Key.lifted(Kind.Wire.rawOf(Kind.wireOf(kind)))

  type DatasetName = DatasetName.T
  object DatasetName extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): DatasetName = carry(raw)
    private[gazetteer] def rawOf(value: DatasetName.T): String = unwrap(value)

  private[gazetteer] def slug(text: String): String =
    text.trim
      .toLowerCase(Locale.ROOT)
      .replaceAll("[^a-z0-9]+", "_")
      .replaceAll("^_+|_+$", "")

  def datasetSlug(file: SourceInfo.File): DatasetName =
    DatasetName.lifted(
      slug(
        SourceInfo.File
          .rawOf(file)
          .replaceAll("(?i)(\\.meta)?\\.(jsonld|json|geojson|ndjson|jsonl|tsv)(\\.gz)?$", "")
          .replaceAll("(?i)\\.lpf$", "")
      ).take(48)
    )

  final case class Manifest(extracts: Vector[Extract])

  final case class Extract(
      name: Extract.Name,
      file: Extract.File,
      sha256: Extract.Sha256,
      bytes: Extract.Bytes,
      features: Extract.Features,
      version: Extract.Version,
      title: Extract.Title,
      licence: Extract.Licence,
      attribution: Option[Extract.Attribution],
      url: Option[Extract.Url]
  )

  object Extract:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Name = carry(raw)
      private[gazetteer] def rawOf(value: Name.T): String = unwrap(value)
    type File = File.T
    object File extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): File = carry(raw)
      private[gazetteer] def rawOf(value: File.T): String = unwrap(value)
    type Sha256 = Sha256.T
    object Sha256 extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Sha256 = carry(raw)
      private[gazetteer] def rawOf(value: Sha256.T): String = unwrap(value)
    type Bytes = Bytes.T
    object Bytes extends Newtype[Long, Pure]:
      private[gazetteer] def lifted(raw: Long): Bytes = carry(raw)
      private[gazetteer] def rawOf(value: Bytes.T): Long = unwrap(value)
    type Features = Features.T
    object Features extends Newtype[Long, Pure]:
      private[gazetteer] def lifted(raw: Long): Features = carry(raw)
      private[gazetteer] def rawOf(value: Features.T): Long = unwrap(value)
    type Version = Version.T
    object Version extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Version = carry(raw)
      private[gazetteer] def rawOf(value: Version.T): String = unwrap(value)
    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Title = carry(raw)
      private[gazetteer] def rawOf(value: Title.T): String = unwrap(value)
    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Licence = carry(raw)
      private[gazetteer] def rawOf(value: Licence.T): String = unwrap(value)
    type Attribution = Attribution.T
    object Attribution extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Attribution = carry(raw)
      private[gazetteer] def rawOf(value: Attribution.T): String = unwrap(value)
    type Url = Url.T
    object Url extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Url = carry(raw)
      private[gazetteer] def rawOf(value: Url.T): String = unwrap(value)

  final case class SourceInfo(
      key: SourceInfo.Key,
      kind: Kind,
      title: SourceInfo.Title,
      file: Option[SourceInfo.File],
      present: SourceInfo.Present,
      pinnedVersion: Option[SourceInfo.PinnedVersion],
      importedVersion: Option[SourceInfo.ImportedVersion] = None,
      importedAt: Option[SourceInfo.ImportedAt] = None,
      places: Option[SourceInfo.Places] = None,
      names: Option[SourceInfo.Names] = None,
      links: Option[SourceInfo.Links] = None,
      licence: Option[SourceInfo.Licence] = None,
      citation: Option[SourceInfo.Citation] = None,
      periodStart: Option[Year] = None,
      periodEnd: Option[Year] = None
  )

  object SourceInfo:
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Key = carry(raw)
      private[gazetteer] def rawOf(value: Key.T): String = unwrap(value)
    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Title = carry(raw)
      private[gazetteer] def rawOf(value: Title.T): String = unwrap(value)
    type File = File.T
    object File extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): File = carry(raw)
      private[gazetteer] def rawOf(value: File.T): String = unwrap(value)
    enum Present derives CanEqual:
      case Present, Absent
    object Present:
      private[gazetteer] def isPresent(present: Present): Boolean = present == Gazetteer.SourceInfo.Present.Present
    type PinnedVersion = PinnedVersion.T
    object PinnedVersion extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): PinnedVersion = carry(raw)
      private[gazetteer] def rawOf(value: PinnedVersion.T): String = unwrap(value)
    type ImportedVersion = ImportedVersion.T
    object ImportedVersion extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): ImportedVersion = carry(raw)
      private[gazetteer] def rawOf(value: ImportedVersion.T): String = unwrap(value)
    type ImportedAt = ImportedAt.T
    object ImportedAt extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): ImportedAt = carry(raw)
      private[gazetteer] def rawOf(value: ImportedAt.T): String = unwrap(value)
    type Places = Places.T
    object Places extends Newtype[Int, Pure]:
      private[gazetteer] def lifted(raw: Int): Places = carry(raw)
      private[gazetteer] def rawOf(value: Places.T): Int = unwrap(value)
    type Names = Names.T
    object Names extends Newtype[Int, Pure]:
      private[gazetteer] def lifted(raw: Int): Names = carry(raw)
      private[gazetteer] def rawOf(value: Names.T): Int = unwrap(value)
    type Links = Links.T
    object Links extends Newtype[Int, Pure]:
      private[gazetteer] def lifted(raw: Int): Links = carry(raw)
      private[gazetteer] def rawOf(value: Links.T): Int = unwrap(value)
    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Licence = carry(raw)
      private[gazetteer] def rawOf(value: Licence.T): String = unwrap(value)
    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Citation = carry(raw)
      private[gazetteer] def rawOf(value: Citation.T): String = unwrap(value)

  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]:
    private[gazetteer] def lifted(raw: Int): Rank = carry(raw)
    private[gazetteer] def rawOf(value: Rank.T): Int = unwrap(value)

  def rank(m: Match): Rank = m.importSource match
    case None                                      => Rank.lifted(0)
    case Some(source) if source.startsWith("lpf:") => Rank.lifted(1)
    case Some(source) if source == "wikidata"      => Rank.lifted(2)
    case Some(source) if source == "tgn"           => Rank.lifted(3)
    case Some(source) if source == "geonames"      => Rank.lifted(4)
    case Some(_)                                   => Rank.lifted(5)

  final case class Match(placeId: Place.Id, importSource: Option[String], native: Match.Native = Match.Native.Foreign)

  object Match:
    enum Native derives CanEqual:
      case Native, Foreign
    object Native:
      private[gazetteer] def isNative(native: Native): Boolean = native == Gazetteer.Match.Native.Native

  def canonical(byOwn: Vector[Match], byLinks: Vector[Match] = Vector.empty): Option[Place.Id] =
    (byOwn.map(_ -> 0) ++ byLinks.map(_ -> 1))
      .groupBy(_._1.placeId)
      .values
      .toVector
      .map(_.minBy((m, via) => (if Match.Native.isNative(m.native) then 0 else 1, via)))
      .sortBy((m, via) =>
        (if Match.Native.isNative(m.native) then 0 else 1, via, Rank.rawOf(rank(m)), Place.Id.rawOf(m.placeId))
      )
      .headOption
      .map(_._1.placeId)

  final case class Validity(from: Option[Year], to: Option[Year], startUnknown: Place.StartUnknown)

  def DefaultOpenStartWindowYears: WindowYears = WindowYears.lifted(300)

  private[gazetteer] def unknownWhenSilent(sourceKey: SourceKey): Boolean =
    Kind.ofKey(sourceKey).exists(kind => kind != Kind.Lpf)

  def validity(sourceKey: SourceKey, span: Place.Period, windowYears: WindowYears): Validity =
    (span.start, span.end) match
      case (None, Some(end)) if unknownWhenSilent(sourceKey) =>
        Validity(
          from = YearLong
            .year(YearLong.rawOf(end) - (if WindowYears.rawOf(windowYears) > 0 then
                                           WindowYears.rawOf(windowYears).toLong
                                         else 0L))
            .orElse(Some(end)),
          to = Some(end),
          startUnknown = Place.StartUnknown.lifted(raw = true)
        )
      case _ => Validity(from = span.start, to = span.end, startUnknown = Place.StartUnknown.lifted(raw = false))

  type PointAreaKinds = PointAreaKinds.T
  object PointAreaKinds extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): PointAreaKinds = carry(raw)
    private[gazetteer] def rawOf(value: PointAreaKinds.T): String = unwrap(value)

    def listed(value: PointAreaKinds): Set[PointAreaKinds] =
      unwrap(value).split(",").iterator.map(_.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(carry).toSet

  def DefaultPointAreaKinds: Vector[PointAreaKinds] =
    Vector(PointAreaKinds.lifted("region"), PointAreaKinds.lifted("polity"), PointAreaKinds.lifted("people"))

  def PointAreaSources: Vector[SourceKey] = Vector(
    SourceInfo.Key.lifted("geonames"),
    SourceInfo.Key.lifted("wikidata"),
    SourceInfo.Key.lifted("tgn")
  )

  private[gazetteer] def pointOnly(geometry: Option[GazGeometry]): Boolean = geometry match
    case None                     => true
    case Some(GazGeometry.Wkt(t)) =>
      val upper = GazGeometry.Wkt.Text.rawOf(t).trim.toUpperCase(Locale.ROOT).replaceFirst("^SRID=\\d+;", "")
      upper.startsWith("POINT") || upper.startsWith("MULTIPOINT")
    case Some(GazGeometry.GeoJson(t)) =>
      GazGeometry.GeoJson.Text.rawOf(t).contains("\"type\":\"Point\"") || GazGeometry.GeoJson.Text
        .rawOf(t)
        .contains("\"type\":\"MultiPoint\"")

  private[gazetteer] def dropsPointArea(source: SourceKey, record: GazRecord, kinds: Set[PointAreaKinds]): Boolean =
    PointAreaSources
      .exists(_ == source) && kinds.map(PointAreaKinds.rawOf).contains(GazRecord.Kind.rawOf(record.kind)) && pointOnly(
      record.geometry
    )

  def inDataset(record: GazRecord, dataset: LpfDataset): GazRecord =
    if record.span.start.isEmpty && record.span.end.isEmpty && (dataset.span.start.isDefined || dataset.span.end.isDefined)
    then record.modify(_.span).setTo(dataset.span)
    else record

  def mergeNames(names: Vector[GazName]): Vector[GazName] =
    val trimmed: Vector[GazName] = names
      .map(n =>
        n.modify(_.name)
          .setTo(GazName.Name.lifted(GazName.Name.rawOf(n.name).trim))
          .modify(_.lang)
          .setTo(n.lang.flatMap(lang => GazName.Lang.written(GazName.Lang.rawOf(lang))))
      )
      .filter(n => GazName.Name.rawOf(n.name).nonEmpty)
    val grouped: Map[(String, Option[GazName.Lang]), Vector[GazName]] =
      trimmed.groupBy(n => (GazName.Name.rawOf(n.name), n.lang))
    val merged: Vector[GazName] = grouped
      .map((key: (String, Option[GazName.Lang]), group: Vector[GazName]) =>
        val name: String = key._1
        val lang: Option[GazName.Lang] = key._2
        val dated = group.filterNot(n => n.span.start.isEmpty && n.span.end.isEmpty)
        val span =
          if dated.isEmpty then Place.Period(start = None, end = None)
          else
            Place.Period(
              start =
                if dated.forall(_.span.start.isDefined) then Some(dated.flatMap(_.span.start).minBy(YearLong.rawOf))
                else None,
              end = if dated.forall(_.span.end.isDefined) then Some(dated.flatMap(_.span.end).maxBy(YearLong.rawOf))
              else None
            )
        val cites = group
          .flatMap(_.citation)
          .flatMap(c => GazName.Citation.rawOf(c).split("; ").toVector)
          .map(_.trim)
          .filter(_.nonEmpty)
          .distinct
          .sorted
        GazName(
          GazName.Name.lifted(name),
          lang,
          span,
          Option.when(cites.nonEmpty)(GazName.Citation.lifted(cites.mkString("; ")))
        )
      )
      .toVector
    merged.sortBy(n =>
      (GazName.Name.rawOf(n.name).toLowerCase(Locale.ROOT), GazName.Name.rawOf(n.name), n.lang.map(GazName.Lang.rawOf))
    )

  def placeIdFor(own: Option[ExternalId], ref: GazRecord.Ref, dataset: DatasetName): Place.Id =
    own
      .map(o => ExternalId.placeIdOf(o))
      .getOrElse {
        val raw = Gazetteer.GazRecord.Ref.rawOf(ref)
        val tail = slug(raw.split("[/#=]").filter(_.trim.nonEmpty).lastOption.getOrElse(raw))
        Place.Id.lifted(s"lpf_${DatasetName
            .rawOf(dataset)}_${if tail.nonEmpty then tail.take(64) else "x" + Integer.toHexString(raw.hashCode)}")
      }

  final case class GazRecord(
      ref: GazRecord.Ref,
      own: Option[ExternalId],
      placeId: Place.Id,
      label: GazRecord.Label,
      kind: GazRecord.Kind,
      geometry: Option[GazGeometry],
      span: Place.Period,
      names: Vector[GazName],
      links: Vector[GazLink],
      relations: Vector[GazRecord.Relation],
      source: Option[GazRecord.Source],
      properties: Option[GazRecord.Properties],
      descriptions: Vector[GazDescription],
      itemClass: Option[GazRecord.ItemClass]
  )

  object GazRecord:
    def placeRelations(records: Vector[GazRecord]): Vector[Place.Relation] =
      records.flatMap(record =>
        record.relations.map(relation =>
          Place.Relation(
            childId = record.placeId,
            parentId = relation.parent,
            kind = Place.Relation.Kind.lifted("part_of"),
            period = record.span
          )
        )
      )

    final case class Relation(parent: Place.Id) derives CanEqual

    type Ref = Ref.T
    object Ref extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Ref = carry(raw)
      private[gazetteer] def rawOf(value: Ref.T): String = unwrap(value)
    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Label = carry(raw)
      private[gazetteer] def rawOf(value: Label.T): String = unwrap(value)
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Kind = carry(raw)
      private[gazetteer] def rawOf(value: Kind.T): String = unwrap(value)
    type Source = Source.T
    object Source extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Source = carry(raw)
      private[gazetteer] def rawOf(value: Source.T): String = unwrap(value)
    type Properties = Properties.T
    object Properties extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Properties = carry(raw)
      private[gazetteer] def rawOf(value: Properties.T): String = unwrap(value)
    type ItemClass = ItemClass.T
    object ItemClass extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): ItemClass = carry(raw)
      private[gazetteer] def rawOf(value: ItemClass.T): String = unwrap(value)

    def identifiers(record: GazRecord): Vector[ExternalId] =
      (record.own.toVector ++ record.links.map(_.id))
        .distinctBy(e => (LinkScheme.Wire.rawOf(LinkScheme.wireOf(e.scheme)), ExternalId.Id.rawOf(e.externalId)))

    def placeLinks(record: GazRecord): Vector[GazLink] =
      record.own.toVector.map(id => GazLink(id, LinkMatch.ExactMatch)) ++ record.links

  final case class GazName(
      name: GazName.Name,
      lang: Option[GazName.Lang] = None,
      span: Place.Period = Place.Period(start = None, end = None),
      citation: Option[GazName.Citation] = None
  )

  object GazName:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Name = carry(raw)
      private[gazetteer] def rawOf(value: Name.T): String = unwrap(value)
    type Lang = Lang.T
    object Lang extends Newtype[String, Pure]:
      private[gazetteer] def written(raw: String): Option[Lang] =
        Some(raw.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(text => carry(text))
      private[gazetteer] def rawOf(value: Lang.T): String = unwrap(value)
    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Citation = carry(raw)
      private[gazetteer] def rawOf(value: Citation.T): String = unwrap(value)

  final case class GazLink(id: ExternalId, relation: LinkMatch)

  sealed trait GazGeometry derives CanEqual
  object GazGeometry:
    final case class GeoJson(text: GeoJson.Text) extends GazGeometry
    object GeoJson:
      type Text = Text.T
      object Text extends Newtype[String, Pure]:
        private[gazetteer] def lifted(raw: String): Text = carry(raw)
        private[gazetteer] def rawOf(value: Text.T): String = unwrap(value)
    final case class Wkt(text: Wkt.Text) extends GazGeometry
    object Wkt:
      type Text = Text.T
      object Text extends Newtype[String, Pure]:
        private[gazetteer] def lifted(raw: String): Text = carry(raw)
        private[gazetteer] def rawOf(value: Text.T): String = unwrap(value)

  final case class GazDescription(text: GazDescription.Text, lang: Option[GazDescription.Lang] = None)
  object GazDescription:
    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Text = carry(raw)
      private[gazetteer] def rawOf(value: Text.T): String = unwrap(value)
    type Lang = Lang.T
    object Lang extends Newtype[String, Pure]:
      private[gazetteer] def written(raw: String): Option[Lang] =
        Some(raw.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(text => carry(text))
      private[gazetteer] def rawOf(value: Lang.T): String = unwrap(value)

  final case class LpfDataset(
      title: Option[LpfDataset.Title],
      citation: Option[LpfDataset.Citation],
      licence: Option[LpfDataset.Licence],
      span: Place.Period
  )
  object LpfDataset:
    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Title = carry(raw)
      private[gazetteer] def rawOf(value: Title.T): String = unwrap(value)
    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Citation = carry(raw)
      private[gazetteer] def rawOf(value: Citation.T): String = unwrap(value)
    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Licence = carry(raw)
      private[gazetteer] def rawOf(value: Licence.T): String = unwrap(value)

  enum LinkMatch derives CanEqual:
    case ExactMatch, CloseMatch, SeeAlso, IsPartOf

  object LinkMatch:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Wire = carry(raw)
      private[gazetteer] def rawOf(value: Wire.T): String = unwrap(value)

    def wireOf(match0: LinkMatch): Wire = match0 match
      case ExactMatch => Wire.lifted("exact_match")
      case CloseMatch => Wire.lifted("close_match")
      case SeeAlso    => Wire.lifted("see_also")
      case IsPartOf   => Wire.lifted("is_part_of")

    def ofLpf(wire: Wire): Option[LinkMatch] =
      Wire.rawOf(wire).trim.toLowerCase(Locale.ROOT) match
        case "exact_match" | "exactmatch" | "skos:exactmatch"                         => Some(ExactMatch)
        case "close_match" | "closematch" | "skos:closematch"                         => Some(CloseMatch)
        case "see_also" | "seealso" | "skos:related" | "rdfs:seealso"                 => Some(SeeAlso)
        case "is_part_of" | "ispartof" | "dcterms:isparttof" | "gvp:broaderpartitive" => Some(IsPartOf)
        case _                                                                        => None

  enum LinkScheme derives CanEqual:
    case Pleiades, Wikidata, Geonames, Tgn, Whg

  object LinkScheme:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Wire = carry(raw)
      private[gazetteer] def rawOf(value: Wire.T): String = unwrap(value)

    def wireOf(scheme: LinkScheme): Wire = Wire.lifted(scheme.toString.toLowerCase(Locale.ROOT))

    def parse(wire: Wire): Option[LinkScheme] =
      values.find(scheme => Wire.rawOf(wireOf(scheme)) == Wire.rawOf(wire).trim.toLowerCase(Locale.ROOT))

  final case class ExternalId(scheme: LinkScheme, externalId: ExternalId.Id):
    def key: ExternalId.Key = ExternalId.keyOf(this)
    def placeId: Place.Id = ExternalId.placeIdOf(this)

  object ExternalId:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Id = carry(raw)
      private[gazetteer] def rawOf(value: Id.T): String = unwrap(value)
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Key = carry(raw)
      private[gazetteer] def rawOf(value: Key.T): String = unwrap(value)
    type Reference = Reference.T
    object Reference extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Reference = carry(raw)
      private[gazetteer] def rawOf(value: Reference.T): String = unwrap(value)

    def keyOf(id: ExternalId): Key =
      Key.lifted(s"${LinkScheme.Wire.rawOf(LinkScheme.wireOf(id.scheme))}:${Id.rawOf(id.externalId)}")

    def placeIdOf(id: ExternalId): Place.Id =
      Place.Id.lifted(
        s"${LinkScheme.Wire.rawOf(LinkScheme.wireOf(id.scheme))}_${Id.rawOf(id.externalId).toLowerCase(Locale.ROOT)}"
      )

    private val Prefixed = """^(wd|wikidata|gn|geonames|pl|pleiades|tgn|whg)\s*:\s*(\S+)$""".r
    private val WikidataUri = """^https?://(?:www\.)?wikidata\.org/(?:entity|wiki)/(Q\d+)/?$""".r
    private val GeonamesUri = """^https?://(?:sws\.|www\.)?geonames\.org/(\d+)(?:/.*)?$""".r
    private val PleiadesUri = """^https?://pleiades\.stoa\.org/places/(\d+)(?:/.*)?$""".r
    private val TgnUri = """^https?://vocab\.getty\.edu/(?:page/)?tgn/(\d+)(?:[-/].*)?$""".r
    private val WhgUri = """^https?://(?:www\.)?whgazetteer\.org/(?:api/)?(?:places?|db)/(?:\?id=)?(\d+)/?.*$""".r

    def parse(reference: Reference): Option[ExternalId] =
      val s = Reference.rawOf(reference).trim
      def make(scheme: LinkScheme, id: String): Option[ExternalId] =
        val v = id.trim.stripSuffix("/")
        scheme match
          case LinkScheme.Wikidata =>
            Option.when(v.matches("(?i)q\\d+"))(ExternalId(scheme, ExternalId.Id.lifted(v.toUpperCase(Locale.ROOT))))
          case LinkScheme.Pleiades | LinkScheme.Geonames | LinkScheme.Tgn | LinkScheme.Whg =>
            Option.when(v.matches("\\d+"))(ExternalId(scheme, ExternalId.Id.lifted(v)))
      def schemeOf(prefix: String): LinkScheme = prefix.toLowerCase(Locale.ROOT) match
        case "wd" | "wikidata" => LinkScheme.Wikidata
        case "gn" | "geonames" => LinkScheme.Geonames
        case "pl" | "pleiades" => LinkScheme.Pleiades
        case "tgn"             => LinkScheme.Tgn
        case "whg"             => LinkScheme.Whg
      val candidates: List[(LinkScheme, String)] =
        Prefixed
          .findFirstMatchIn(s)
          .flatMap(m =>
            for
              prefix <- Option(m.group(1))
              id <- Option(m.group(2))
            yield (schemeOf(prefix), id)
          )
          .toList ++
          List(
            (WikidataUri, LinkScheme.Wikidata),
            (GeonamesUri, LinkScheme.Geonames),
            (PleiadesUri, LinkScheme.Pleiades),
            (TgnUri, LinkScheme.Tgn),
            (WhgUri, LinkScheme.Whg)
          ).flatMap((r, scheme) => r.findFirstMatchIn(s).flatMap(m => Option(m.group(1))).map(id => (scheme, id)))
      candidates.collectFirst { case (scheme, id) => make(scheme, id) }.flatten

  final case class LoadCounts(
      source: SourceKey,
      version: LoadCounts.Version,
      records: Count = Count.lifted(0),
      created: Count = Count.lifted(0),
      joined: Count = Count.lifted(0),
      placesChanged: Count = Count.lifted(0),
      namesAdded: Count = Count.lifted(0),
      namesRemoved: Count = Count.lifted(0),
      namesChanged: Count = Count.lifted(0),
      linksAdded: Count = Count.lifted(0),
      linksRemoved: Count = Count.lifted(0),
      linksChanged: Count = Count.lifted(0),
      placesRemoved: Count = Count.lifted(0),
      descriptionsAdded: Count = Count.lifted(0),
      descriptionsRemoved: Count = Count.lifted(0),
      descriptionsChanged: Count = Count.lifted(0),
      pointAreasSkipped: Count = Count.lifted(0),
      skipped: Vector[Message] = Vector.empty
  ) derives CanEqual:
    private def add(a: Count, b: Count): Count = Count.lifted(Count.rawOf(a) + Count.rawOf(b))

    def +(other: LoadCounts): LoadCounts = LoadCounts(
      source = source,
      version = version,
      records = add(a = records, b = other.records),
      created = add(a = created, b = other.created),
      joined = add(a = joined, b = other.joined),
      placesChanged = add(a = placesChanged, b = other.placesChanged),
      namesAdded = add(a = namesAdded, b = other.namesAdded),
      namesRemoved = add(a = namesRemoved, b = other.namesRemoved),
      namesChanged = add(a = namesChanged, b = other.namesChanged),
      linksAdded = add(a = linksAdded, b = other.linksAdded),
      linksRemoved = add(a = linksRemoved, b = other.linksRemoved),
      linksChanged = add(a = linksChanged, b = other.linksChanged),
      placesRemoved = add(a = placesRemoved, b = other.placesRemoved),
      descriptionsAdded = add(a = descriptionsAdded, b = other.descriptionsAdded),
      descriptionsRemoved = add(a = descriptionsRemoved, b = other.descriptionsRemoved),
      descriptionsChanged = add(a = descriptionsChanged, b = other.descriptionsChanged),
      pointAreasSkipped = add(a = pointAreasSkipped, b = other.pointAreasSkipped),
      skipped = (skipped ++ other.skipped).take(20)
    )

    private[gazetteer] def unchanged: Boolean =
      Count.rawOf(created) == 0 && Count.rawOf(joined) == 0 && Count.rawOf(placesChanged) == 0 && Count.rawOf(
        namesAdded
      ) == 0 &&
        Count.rawOf(namesRemoved) == 0 && Count.rawOf(namesChanged) == 0 && Count.rawOf(linksAdded) == 0 && Count.rawOf(
          linksRemoved
        ) == 0 &&
        Count.rawOf(linksChanged) == 0 && Count.rawOf(placesRemoved) == 0 && Count.rawOf(descriptionsAdded) == 0 &&
        Count.rawOf(descriptionsRemoved) == 0 && Count.rawOf(descriptionsChanged) == 0 && Count.rawOf(
          pointAreasSkipped
        ) == 0

    def describe: Description =
      val key = SourceInfo.Key.rawOf(source)
      val recordsN = Count.rawOf(records)
      val head = s"$key ${LoadCounts.Version.rawOf(version)}: $recordsN record${if recordsN == 1 then "" else "s"}"
      val parts = Vector(
        s"${Count.rawOf(created)} new place(s)",
        s"${Count.rawOf(joined)} joined an existing place",
        s"${Count.rawOf(placesChanged)} place(s) changed",
        s"names +${Count.rawOf(namesAdded)} −${Count.rawOf(namesRemoved)} ~${Count.rawOf(namesChanged)}",
        s"links +${Count.rawOf(linksAdded)} −${Count.rawOf(linksRemoved)}"
      ) ++
        Option.when(Count.rawOf(pointAreasSkipped) > 0)(
          s"${Count.rawOf(pointAreasSkipped)} point-only region(s)/polity(ies) not kept as places"
        ) ++
        Option.when(skipped.nonEmpty)(s"${skipped.size} skipped")
      Description.lifted((head +: parts).mkString(", "))

  object LoadCounts:
    type Version = Version.T
    object Version extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Version = carry(raw)
      private[gazetteer] def rawOf(value: Version.T): String = unwrap(value)

  final case class ImportResult(
      places: Count,
      names: Count,
      relations: Count,
      failed: Vector[Message],
      job: Option[JobRef] = None
  )

  object ImportResult:
    def relations(wanted: Vector[Place.Relation], existing: Set[Place.Id]): ImportResult =
      val (kept, dangling) = wanted.partition(relation => existing.contains(relation.parentId))
      ImportResult(
        places = Count(0L),
        names = Count(0L),
        relations = Count.sizeOf(kept),
        failed = dangling
          .map(relation =>
            Message.lifted(
              s"${Place.Id.rawOf(relation.childId)}: no such parent '${Place.Id.rawOf(relation.parentId)}'"
            )
          )
          .distinct
      )

  final case class RebuildResult(
      links: Count,
      byGeometry: Count,
      byName: Count,
      located: Count,
      unlocated: Count,
      places: Count
  )

  final case class HierarchyResult(
      edgesCreated: Count,
      polygonPlaces: Count,
      pointPlaces: Count
  )

  trait Files extends SharedCapability:
    def manifest: Either[Problems, Manifest]
    def manifestAt: Files.Where
    def extractsWhere: Files.Where
    def extractAt(file: Extract.File): Option[Files.Where]
    def extractExpectedWhere(file: Extract.File): Files.Where
    def extractBytes(file: Extract.File): Either[Problems, Option[Files.Blob]]
    def fetchExtract(url: Extract.Url, file: Extract.File): Either[Problems, Unit]
    def dropWhere: Files.Where
    def dropFiles: Either[Problems, Vector[Files.DroppedFile]]
    def seedWhere: Files.Where
    def seedEntries: Either[Problems, Vector[Files.SeedEntry]]
    def seedBytes(relative: Files.Relative): Either[Problems, Files.Blob]

  object Files:
    type Where = Where.T
    object Where extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Where = carry(raw)
      private[gazetteer] def rawOf(value: Where.T): String = unwrap(value)
    type Relative = Relative.T
    object Relative extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Relative = carry(raw)
      private[gazetteer] def rawOf(value: Relative.T): String = unwrap(value)
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Name = carry(raw)
      private[gazetteer] def rawOf(value: Name.T): String = unwrap(value)

    final case class Blob(bytes: Vector[Byte], sha256: Extract.Sha256, size: Count)

    final case class DroppedFile(name: Files.Name, where: Files.Where, blob: Files.Blob)

    final case class SeedEntry(relative: Files.Relative, directory: SeedEntry.Directory)
    object SeedEntry:
      type Directory = Directory.T
      object Directory extends Newtype[Boolean, Pure]:
        private[gazetteer] def lifted(raw: Boolean): Directory = carry(raw)
        private[gazetteer] def rawOf(value: Directory.T): Boolean = unwrap(value)
