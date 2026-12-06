package com.histmersion.api.catalogue.places

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

object Place:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Names = Names.T
  object Names extends Newtype[String, Pure]

  type ImportSource = ImportSource.T
  object ImportSource extends Newtype[String, Pure]

  type MatchedName = MatchedName.T
  object MatchedName extends Newtype[String, Pure]

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Lang = Lang.T
  object Lang extends Newtype[String, Pure]

  type Role = Role.T
  object Role extends Newtype[String, Pure]

  type Certainty = Certainty.T
  object Certainty extends Newtype[String, Pure]

  type AccuracyM = AccuracyM.T
  object AccuracyM extends Newtype[Double, Pure]

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type FootprintId = FootprintId.T
  object FootprintId extends Newtype[Int, Pure]

  type Scheme = Scheme.T
  object Scheme extends Newtype[String, Pure]

  type ExternalId = ExternalId.T
  object ExternalId extends Newtype[String, Pure]

  type LinkRelation = LinkRelation.T
  object LinkRelation extends Newtype[String, Pure]

  type TypeLabel = TypeLabel.T
  object TypeLabel extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type SiteType = SiteType.T
  object SiteType extends Newtype[String, Pure]

  type Lat = Lat.T
  object Lat extends Newtype[Double, Pure]

  type Lon = Lon.T
  object Lon extends Newtype[Double, Pure]

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  type Findings = Findings.T
  object Findings extends Newtype[Int, Pure]

  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]

  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  type DateSource = DateSource.T
  object DateSource extends Newtype[String, Pure]

  type DesignationId = DesignationId.T
  object DesignationId extends Newtype[String, Pure]

  type DesignationLabel = DesignationLabel.T
  object DesignationLabel extends Newtype[String, Pure]

  type SpanMark = SpanMark.T
  object SpanMark extends Newtype[String, Pure]

  type RegisterProperty = RegisterProperty.T
  object RegisterProperty extends Newtype[String, Pure]

  type RegisterId = RegisterId.T
  object RegisterId extends Newtype[String, Pure]

  type DescriptionText = DescriptionText.T
  object DescriptionText extends Newtype[String, Pure]

  type CreatorKind = CreatorKind.T
  object CreatorKind extends Newtype[String, Pure]

  type CreatorSurface = CreatorSurface.T
  object CreatorSurface extends Newtype[String, Pure]

  type CreatorPart = CreatorPart.T
  object CreatorPart extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Contested = Contested.T
  object Contested extends Newtype[Boolean, Pure]:
    private[places] def rawOf(value: Contested.T): Boolean = unwrap(value)

  type PeriodSet = PeriodSet.T
  object PeriodSet extends Newtype[Boolean, Pure]:
    private[places] def rawOf(value: PeriodSet.T): Boolean = unwrap(value)

  type HasBoundary = HasBoundary.T
  object HasBoundary extends Newtype[Boolean, Pure]

  final case class Period(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec, KindlingsSchema

  enum Dating derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("stated") case Stated
    @named("end-only") case EndOnly
    @named("unknown") case Unknown

  enum TimeBasis derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("dated") case Dated
    @named("findings") case Findings
    @named("timeless") case Timeless
    @named("modern") case Modern
    @named("grouping") case Grouping

  enum LocationPrecision derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("stated") case Stated
    @named("grid-cell") case GridCell

  final case class Summary(
      id: Id,
      label: Label,
      kind: Kind,
      periodStart: Option[Year],
      periodEnd: Option[Year],
      source: Option[Source],
      names: Names,
      contested: Contested,
      dating: Dating,
      importSource: Option[ImportSource]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Hit(
      id: Id,
      label: Label,
      kind: Kind,
      periodStart: Option[Year],
      periodEnd: Option[Year],
      source: Option[Source],
      names: Names,
      matchedName: Option[MatchedName],
      findings: Findings,
      contested: Contested,
      dating: Dating,
      importSource: Option[ImportSource]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema:
    def toSummary: Summary =
      Summary(
        id = id,
        label = label,
        kind = kind,
        periodStart = periodStart,
        periodEnd = periodEnd,
        source = source,
        names = names,
        contested = contested,
        dating = dating,
        importSource = importSource
      )

  final case class TreeRow(
      id: Id,
      label: Label,
      kind: Kind,
      depth: Depth,
      findings: Findings,
      contested: Contested
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Footprint(
      id: FootprintId,
      placeId: Id,
      role: Role,
      period: Period,
      certainty: Option[Certainty],
      accuracyM: Option[AccuracyM],
      citekey: Option[Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Link(
      placeId: Id,
      scheme: Scheme,
      externalId: ExternalId,
      relation: LinkRelation
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Type(
      placeId: Id,
      typeLabel: TypeLabel,
      period: Option[Period],
      citekey: Option[Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Description(
      text: DescriptionText,
      lang: Lang,
      source: Source
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Designation(
      id: DesignationId,
      label: Option[DesignationLabel],
      start: Option[SpanMark],
      end: Option[SpanMark]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class RecordPeriod(
      label: Option[DesignationLabel],
      start: Option[SpanMark],
      end: Option[SpanMark]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Register(property: RegisterProperty, id: RegisterId) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Record(
      dateSource: Option[DateSource],
      designations: Vector[Designation],
      periods: Vector[RecordPeriod],
      registers: Vector[Register]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Record:
    def empty: Record = Record(None, Vector.empty, Vector.empty, Vector.empty)

  final case class Counts(
      sources: Count,
      findings: Count,
      articles: Count,
      events: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Creator(
      kind: CreatorKind,
      surface: Option[CreatorSurface],
      plugin: Option[CreatorPart],
      workflow: Option[CreatorPart],
      agent: Option[CreatorPart],
      job: Option[CreatorPart]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Media() derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Detail(
      place: Summary,
      geometry: Option[Geometry],
      parents: Vector[Summary],
      children: Vector[Summary],
      findings: Findings,
      asOf: Option[Year],
      contested: Contested,
      footprints: Vector[Footprint],
      links: Vector[Link],
      types: Vector[Type],
      counts: Option[Counts],
      hasBoundary: HasBoundary,
      descriptions: Vector[Description],
      timeBasis: TimeBasis,
      locationPrecision: LocationPrecision,
      media: Vector[Media],
      siteType: Option[SiteType],
      record: Record,
      creator: Option[Creator],
      createdAt: Option[CreatedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class ManualName(
      placeId: Id,
      label: Label,
      name: Name,
      lang: Lang
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Override(
      placeId: Id,
      label: Label,
      kind: Option[Kind],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      periodSet: PeriodSet,
      reason: Option[Reason],
      sourceKind: Kind,
      sourcePeriodStart: Option[Year],
      sourcePeriodEnd: Option[Year],
      updatedAt: UpdatedAt,
      lat: Option[Lat],
      lon: Option[Lon],
      sourceLat: Option[Lat],
      sourceLon: Option[Lon]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  private def yearText(value: Year): String =
    val number = value.shown.toLong
    if number < 0 then s"${-number} BCE"
    else if number == 0 then "1 BCE"
    else s"$number CE"

  private def periodText(start: Option[Year], end: Option[Year]): String =
    (start, end) match
      case (Some(a), Some(b)) => if a == b then yearText(a) else s"${yearText(a)}–${yearText(b)}"
      case _                  => ""

  private def asOfNote(asOf: Option[Year]): String =
    asOf.fold("")(y => s" · as of ${yearText(y)}")

  private def contestedMark(contested: Boolean, label: String): String =
    if contested && !label.toLowerCase(Locale.ROOT).contains("contested") then " (contested)" else ""

  private def kindOf(kind: Kind, start: Option[Year], end: Option[Year]): String =
    val period = periodText(start = start, end = end)
    if period.isEmpty then kind.shown else s"${kind.shown} · $period"

  private def datingText(dating: Dating, start: Option[Year], end: Option[Year]): String =
    dating match
      case Dating.Unknown => "date unknown"
      case Dating.EndOnly => end.fold("date unknown")(e => s"end ${yearText(e)}, start unknown")
      case Dating.Stated  =>
        (start, end) match
          case (Some(_), Some(_)) => periodText(start = start, end = end)
          case (Some(a), None)    => s"from ${yearText(a)}"
          case (None, Some(b))    => s"until ${yearText(b)}"
          case (None, None)       => "undated"

  private def kindWhen(summary: Summary): String =
    if summary.dating == Dating.Stated then kindOf(summary.kind, start = summary.periodStart, end = summary.periodEnd)
    else s"${summary.kind.shown} · ${datingText(summary.dating, start = summary.periodStart, end = summary.periodEnd)}"

  private def surfaceText(surface: CreatorSurface): String =
    surface.shown.toLowerCase(Locale.ROOT) match
      case "rest"     => "the REST API"
      case "cli"      => "the CLI"
      case "mcp"      => "MCP"
      case "web"      => "the web UI"
      case "internal" => "the server itself"
      case other      => other

  private def creatorWho(creator: Creator): String =
    creator.kind.shown.toLowerCase(Locale.ROOT) match
      case "manual"       => "a person"
      case "unattributed" => "an unnamed caller"
      case "automated"    =>
        val agent = creator.agent.fold("an automated caller")(_.shown)
        val workflow = creator.workflow.fold("")(w => s" in workflow ${w.shown}")
        val plugin = creator.plugin.fold("")(p => s" of ${p.shown}")
        agent + workflow + plugin
      case _ => "someone not recorded"

  private def creatorLine(creator: Option[Creator], at: Option[CreatedAt]): Option[String] =
    if creator.isEmpty && at.isEmpty then None
    else
      Some(
        (List("Created") ++ creator.map(c => s"by ${creatorWho(c)}") ++
          creator.flatMap(_.surface).map(s => s"via ${surfaceText(s)}") ++ at.map(a => s"at ${a.shown}")).mkString(" ")
      )

  def markdownHits(rows: Vector[Hit], asOf: Option[Year]): Markdown =
    if rows.isEmpty then Markdown("_No matching places._")
    else
      val items = rows.map { hit =>
        val alt =
          hit.matchedName
            .filter(m => !m.shown.equalsIgnoreCase(hit.label.shown))
            .fold("")(m => s" (matched “${m.shown}”)")
        val src = hit.source.fold("")(s => s" · ${s.shown}")
        val meta = s"${kindWhen(hit.toSummary)} · ${hit.findings.shown} finding(s)$src"
        s"- **${hit.label.shown}**${contestedMark(Contested.rawOf(hit.contested), hit.label.shown)}$alt — `${hit.id.shown}`  \n  _${meta}_"
      }
      Markdown.lines(Vector(s"### ${rows.size} place(s)${asOfNote(asOf)}\n\n${items.mkString("\n")}"))

  def markdownSummaries(rows: Vector[Summary], asOf: Option[Year]): Markdown =
    if rows.isEmpty then Markdown("_No matching places._")
    else
      val items = rows.map { summary =>
        s"- **${summary.label.shown}**${contestedMark(Contested.rawOf(summary.contested), summary.label.shown)} — `${summary.id.shown}`  \n  _${kindWhen(summary)}_"
      }
      Markdown.lines(Vector(s"### ${rows.size} place(s)${asOfNote(asOf)}\n\n${items.mkString("\n")}"))

  def markdownTree(rows: Vector[TreeRow]): Markdown =
    if rows.isEmpty then Markdown("_No hierarchy._")
    else
      Markdown.lines(
        Vector(
          rows
            .map { row =>
              val findings =
                if row.findings.shown.toInt > 0 then s", ${row.findings.shown} finding(s)" else ""
              s"${"  " * row.depth.shown.toInt}- **${row.label.shown}**${contestedMark(Contested.rawOf(row.contested), row.label.shown)} `${row.id.shown}` _(${row.kind.shown}$findings)_"
            }
            .mkString("\n")
        )
      )

  def markdownLinks(rows: Vector[Link]): Markdown =
    if rows.isEmpty then Markdown("_No external links._")
    else
      Markdown.lines(
        Vector(
          rows
            .map(row => s"- ${row.scheme.shown}: `${row.externalId.shown}` (${row.relation.shown})")
            .mkString("\n")
        )
      )

  def markdownNames(rows: Vector[ManualName]): Markdown =
    if rows.isEmpty then Markdown("_No names added by hand._")
    else
      Markdown.lines(
        Vector(
          s"${rows.size} name(s) added by hand:\n\n" +
            rows
              .map { row =>
                val lang = if row.lang.shown.isEmpty then "" else s" (${row.lang.shown})"
                s"- **${row.name.shown}**$lang → ${row.label.shown} `${row.placeId.shown}`"
              }
              .mkString("\n")
        )
      )

  def markdownFootprints(rows: Vector[Footprint]): Markdown =
    if rows.isEmpty then Markdown("_No footprints._")
    else
      Markdown.lines(
        Vector(
          rows
            .map { row =>
              val period = periodText(start = row.period.start, end = row.period.end)
              val per = if period.isEmpty then "" else s" · $period"
              val certainty = row.certainty.fold("")(c => s" · _${c.shown}_")
              val citekey = row.citekey.fold("")(c => s" [[$c]]")
              s"- ${row.role.shown}$per$certainty$citekey"
            }
            .mkString("\n")
        )
      )

  def markdownOverrides(rows: Vector[Override]): Markdown =
    if rows.isEmpty then Markdown("_No place has a kind, period or point set by hand._")
    else
      Markdown.lines(
        Vector(
          s"${rows.size} place(s) with a kind, period or point set by hand:\n\n" +
            rows
              .map { row =>
                val point =
                  (row.lat, row.lon) match
                    case (Some(la), Some(lo)) => s"point ${la.shown}, ${lo.shown}"
                    case _                    => ""
                val set =
                  row.kind.toList.map(_.shown) ++
                    Option
                      .when(PeriodSet.rawOf(row.periodSet))(periodText(start = row.periodStart, end = row.periodEnd))
                      .toList ++
                    List(point).filter(_.nonEmpty)
                val srcPoint =
                  (row.sourceLat, row.sourceLon) match
                    case (Some(la), Some(lo)) => s", point ${la.shown}, ${lo.shown}"
                    case _                    => ", no point"
                val src =
                  s"${row.sourceKind.shown}, ${periodText(start = row.sourcePeriodStart, end = row.sourcePeriodEnd)}$srcPoint"
                s"- **${row.label.shown}** `${row.placeId.shown}`: ${set.mkString(", ")} _(the source says: $src)_" +
                  row.reason.fold("")(r => s" — ${r.shown}")
              }
              .mkString("\n")
        )
      )

  def markdownDetail(detail: Detail): Markdown =
    val place = detail.place
    val header =
      s"# ${place.label.shown}${contestedMark(Contested.rawOf(detail.contested) || Contested.rawOf(place.contested), place.label.shown)}" +
        s"\n\n_`${place.id.shown}` · ${kindWhen(place)}" +
        s" · ${detail.findings.shown} finding(s)${asOfNote(detail.asOf)}_"
    val what = detail.descriptions.headOption.fold("")(d => s"\n\n${d.text.shown}")
    val src =
      place.source.fold("")(s => s"  \n**Source:** ${s.shown}") +
        detail.siteType.fold("")(t => s"  \n**Site type:** ${t.shown}")
    val names =
      (if place.names.shown.isEmpty then "" else s"  \n**Also known as:** ${place.names.shown}") +
        creatorLine(detail.creator, detail.createdAt).fold("")(l => s"  \n_${l}_")
    val geom =
      detail.geometry
        .map(g => s"  \n**Geometry:** ${g.shown.take(40).takeWhile(_ != ',')}… (GeoJSON)")
        .getOrElse("  \n**Geometry:** _none_")
    def list(title: String, rows: Vector[Summary]): String =
      if rows.isEmpty then ""
      else
        s"\n\n**$title**\n" +
          rows
            .map(row =>
              s"- ${row.label.shown}${contestedMark(Contested.rawOf(row.contested), row.label.shown)} `${row.id.shown}` _(${row.kind.shown})_"
            )
            .mkString("\n")
    val footprints = markdownFootprints(detail.footprints).shown match
      case "_No footprints._" => ""
      case rendered           => s"\n\n**Footprints (${detail.footprints.size})**\n$rendered"
    val links =
      if detail.links.isEmpty then ""
      else
        "\n\n**External links**\n" +
          detail.links
            .map(l => s"- ${l.scheme.shown}: `${l.externalId.shown}` (${l.relation.shown})")
            .mkString("\n")
    val types =
      if detail.types.isEmpty then ""
      else
        "\n\n**Types**\n" +
          detail.types
            .map { t =>
              val period = t.period.map(p => periodText(start = p.start, end = p.end)).filter(_.nonEmpty)
              s"- ${t.typeLabel.shown}${period.fold("")(p => s" · $p")}"
            }
            .mkString("\n")
    val record = detail.record
    val recordText =
      record.dateSource.fold("")(s => s"  \n**Dates from:** ${s.shown}") +
        (if record.periods.isEmpty then ""
         else s"  \n**Time periods:** ${record.periods.map(_.label.fold("")(_.shown)).mkString(", ")}") +
        (if record.designations.isEmpty then ""
         else
           "\n\n**Heritage designations**\n" + record.designations
             .map { d =>
               val when =
                 List(d.start.map(x => s"from ${x.shown}"), d.end.map(x => s"until ${x.shown}")).flatten.mkString(" ")
               s"- ${d.label.fold(d.id.shown)(_.shown)} `${d.id.shown}`${if when.isEmpty then "" else s" ($when)"}"
             }
             .mkString("\n")) +
        (if record.registers.isEmpty then ""
         else
           "\n\n**Listed in**\n" + record.registers.map(r => s"- ${r.property.shown}: `${r.id.shown}`").mkString("\n"))
    val hierarchy =
      val root = TreeRow(place.id, place.label, place.kind, Depth(0), detail.findings, detail.contested)
      val kids = detail.children.map(c => TreeRow(c.id, c.label, c.kind, Depth(1), Findings(0), c.contested))
      s"\n\n## Hierarchy\n\n${markdownTree(Vector(root) ++ kids).shown}"
    Markdown.lines(
      Vector(
        header + what + src + names + geom + recordText + footprints + links + types +
          list("Part of", detail.parents) + list("Contains", detail.children) + hierarchy
      )
    )
