package com.histmersion
package api.catalogue.events

import api.catalogue.pictures.CardPicture
import api.catalogue.places.Place
import api.kernel.Markdown
import api.kernel.contribution.PluginStanding
import api.kernel.creator.Creation
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import scala.math.round

object Event:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Historicity = Historicity.T
  object Historicity extends Newtype[String, Pure]

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Scale = Scale.T
  object Scale extends Newtype[String, Pure]

  type ScaleStated = ScaleStated.T
  object ScaleStated extends Newtype[Boolean, Pure]:
    private[events] def rawOf(value: ScaleStated): Boolean = unwrap(value)

  type Tier = Tier.T
  object Tier extends Newtype[String, Pure]

  type Precision = Precision.T
  object Precision extends Newtype[String, Pure]:
    private[events] def label(value: Precision): Option[String] = unwrap(value) match
      case "imprecise"   => Some("imprecise date")
      case "approximate" => Some("approximate date")
      case _             => None

  type Central = Central.T
  object Central extends Newtype[Long, Pure]

  type PlusMinus = PlusMinus.T
  object PlusMinus extends Newtype[Long, Pure]

  type DatingMethod = DatingMethod.T
  object DatingMethod extends Newtype[String, Pure]

  type Names = Names.T
  object Names extends Newtype[String, Pure]

  type Wikidata = Wikidata.T
  object Wikidata extends Newtype[String, Pure]

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]

  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]

  type Lat = Lat.T
  object Lat extends Newtype[Double, Pure]

  type Lon = Lon.T
  object Lon extends Newtype[Double, Pure]

  type Anchor = Anchor.T
  object Anchor extends Newtype[String, Pure]

  type PlaceLabel = PlaceLabel.T
  object PlaceLabel extends Newtype[String, Pure]

  type Outline = Outline.T
  object Outline extends Newtype[String, Pure]

  type Size = Size.T
  object Size extends Newtype[String, Pure]

  type GeoDating = GeoDating.T
  object GeoDating extends Newtype[String, Pure]

  type Years = Years.T
  object Years extends Newtype[String, Pure]

  type LeadText = LeadText.T
  object LeadText extends Newtype[String, Pure]

  type FindingsNear = FindingsNear.T
  object FindingsNear extends Newtype[Int, Pure]

  type Candidates = Candidates.T
  object Candidates extends Newtype[Int, Pure]

  type Km = Km.T
  object Km extends Newtype[Double, Pure]:
    private[events] def rawOf(value: Km): Double = unwrap(value)

  type YearGap = YearGap.T
  object YearGap extends Newtype[Long, Pure]:
    private[events] def rawOf(value: YearGap): Long = unwrap(value)

  type Claim = Claim.T
  object Claim extends Newtype[String, Pure]

  type Via = Via.T
  object Via extends Newtype[String, Pure]

  type Quote = Quote.T
  object Quote extends Newtype[String, Pure]

  type Method = Method.T
  object Method extends Newtype[String, Pure]

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  type Actor = Actor.T
  object Actor extends Newtype[String, Pure]

  type Role = Role.T
  object Role extends Newtype[String, Pure]

  type EdgeKind = EdgeKind.T
  object EdgeKind extends Newtype[String, Pure]

  type Score = Score.T
  object Score extends Newtype[Double, Pure]

  type CandidateStatus = CandidateStatus.T
  object CandidateStatus extends Newtype[String, Pure]

  type Finding = Finding.T
  object Finding extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  final case class Passage(
      name: Passage.Name,
      quote: Passage.Quote,
      start: Passage.Start,
      end: Passage.End,
      context: Passage.Context
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Passage:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]
    type Start = Start.T
    object Start extends Newtype[Long, Pure]
    type End = End.T
    object End extends Newtype[Long, Pure]
    type Context = Context.T
    object Context extends Newtype[String, Pure]

  type CandidateTitle = CandidateTitle.T
  object CandidateTitle extends Newtype[String, Pure]

  type CorrectionId = CorrectionId.T
  object CorrectionId extends Newtype[Long, Pure]

  type TargetKind = TargetKind.T
  object TargetKind extends Newtype[String, Pure]

  type TargetId = TargetId.T
  object TargetId extends Newtype[String, Pure]

  type Field = Field.T
  object Field extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type UpstreamValue = UpstreamValue.T
  object UpstreamValue extends Newtype[String, Pure]

  type UpstreamNow = UpstreamNow.T
  object UpstreamNow extends Newtype[String, Pure]

  type Upstream = Upstream.T
  object Upstream extends Newtype[String, Pure]

  type CorrectionLabel = CorrectionLabel.T
  object CorrectionLabel extends Newtype[String, Pure]

  type CheckedAt = CheckedAt.T
  object CheckedAt extends Newtype[String, Pure]

  type StatusValue = StatusValue.T
  object StatusValue extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type ProviderId = ProviderId.T
  object ProviderId extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type RefTitle = RefTitle.T
  object RefTitle extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Citation = Citation.T
  object Citation extends Newtype[String, Pure]

  type Vei = Vei.T
  object Vei extends Newtype[Int, Pure]

  type Magnitude = Magnitude.T
  object Magnitude extends Newtype[Double, Pure]

  type Deaths = Deaths.T
  object Deaths extends Newtype[Long, Pure]

  type RetrievedAt = RetrievedAt.T
  object RetrievedAt extends Newtype[String, Pure]

  type CatalogueId = CatalogueId.T
  object CatalogueId extends Newtype[String, Pure]

  type CatalogueTitle = CatalogueTitle.T
  object CatalogueTitle extends Newtype[String, Pure]

  type Home = Home.T
  object Home extends Newtype[String, Pure]

  type ActionKind = ActionKind.T
  object ActionKind extends Newtype[String, Pure]

  type ActionLabel = ActionLabel.T
  object ActionLabel extends Newtype[String, Pure]

  type Command = Command.T
  object Command extends Newtype[String, Pure]

  type ActionQuery = ActionQuery.T
  object ActionQuery extends Newtype[String, Pure]

  type Area = Area.T
  object Area extends Newtype[String, Pure]

  final case class TimeSpan(
      notBefore: Option[Year],
      beginBy: Option[Year],
      endFrom: Option[Year],
      notAfter: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Summary(
      id: Id,
      label: Label,
      kind: Kind,
      timeSpan: TimeSpan,
      historicity: Historicity,
      placeId: Option[Place.Id],
      parentId: Option[Id],
      description: Option[Description],
      citekey: Option[Citekey],
      scale: Scale,
      scaleStated: ScaleStated,
      tier: Tier,
      precision: Precision,
      central: Option[Central],
      plusMinus: Option[PlusMinus],
      datingMethod: Option[DatingMethod]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Summary:
    private[events] def yearText(value: Year): String =
      val number = value.shown.toLong
      if number < 0 then s"${-number} BCE"
      else if number == 0 then "1 BCE"
      else s"$number CE"

    private[events] def spanLong(ts: TimeSpan): String =
      val parts = List(
        ts.notBefore.map(y => s"not before ${yearText(y)}"),
        ts.beginBy.map(y => s"by ${yearText(y)}"),
        ts.endFrom.map(y => s"until ${yearText(y)}"),
        ts.notAfter.map(y => s"not after ${yearText(y)}")
      ).flatten
      if parts.isEmpty then "undated" else parts.mkString(", ")

    private[events] def eventLine(e: Summary): String =
      val ts = spanLong(e.timeSpan)
      val ck = e.citekey.fold("")(c => s" [[${c.shown}]]")
      val precision = Precision.label(e.precision).fold("")(label => s" · $label")
      s"- **${e.label.shown}** `${e.id.shown}` _(${e.kind.shown} · ${e.scale.shown} · ${e.historicity.shown} · $ts$precision)_$ck"

    private[events] def datingNote(e: Summary): Option[String] =
      val method = e.datingMethod
        .map(_.shown.trim)
        .filter(_.nonEmpty)
        .map(
          _.split(" ", -1)
            .map { word =>
              if word.length >= 2 && word.charAt(0).isUpper && word.charAt(1).isLower then
                s"${word.charAt(0).toLower}${word.substring(1)}"
              else word
            }
            .mkString(" ")
        )
      e.central match
        case Some(central) =>
          val number = central.shown.toLong
          val date = if number < 0 then s"${-number} BCE" else if number == 0 then "1 BCE" else s"$number CE"
          Some(
            date + e.plusMinus.filter(_.shown.toLong > 0).fold("")(pm => s" ± ${pm.shown}") + method.fold("")(m =>
              s" ($m)"
            )
          )
        case None => method.map(m => s"dated by $m")

  final case class Page(
      total: Page.Total,
      events: Vector[Summary],
      offset: Page.Offset,
      next: Option[Page.Offset]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Page:
    type FullSetMax = FullSetMax.T
    object FullSetMax extends Newtype[Int, Pure]:
      private[events] def rawOf(value: FullSetMax): Int = unwrap(value)

    type Total = Total.T
    object Total extends Newtype[Int, Pure]:
      private[events] def rawOf(value: Total): Int = unwrap(value)
    type Offset = Offset.T
    object Offset extends Newtype[Int, Pure]:
      private[events] def rawOf(value: Offset): Int = unwrap(value)

    extension (page: Page)
      def markdownList(fullSetMax: Option[FullSetMax] = None): Markdown =
        val offset = Page.Offset.rawOf(page.offset)
        val total = Page.Total.rawOf(page.total)
        if page.events.isEmpty then
          val past = if offset == 0 then "" else s"\n\n_offset=$offset is past the end: there are ${total}_"
          Markdown.lines(Vector(s"_No matching events._$past"))
        else
          val all = offset == 0 && page.events.size >= total
          val header =
            if all then s"### ${page.events.size} event(s)" else s"### ${page.events.size} of $total event(s)"
          val footer = if all then Vector.empty
          else
            val next = page.next.fold("")(value => s" — next: offset=${Page.Offset.rawOf(value)}")
            val full = fullSetMax
              .filter(maximum => total <= FullSetMax.rawOf(maximum))
              .fold("")(_ => s" — full set: limit=$total")
            Vector("", s"_showing ${offset.toLong + 1}–${offset.toLong + page.events.size} of $total$next$full" + "_")
          Markdown.lines(Vector(header, "") ++ page.events.map(Summary.eventLine(_)) ++ footer)

  final case class Dating(
      eventId: Id,
      citekey: Citekey,
      timeSpan: TimeSpan,
      method: Option[Method],
      note: Option[Note]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Edge(
      srcId: Id,
      dstId: Id,
      kind: EdgeKind,
      citekey: Citekey,
      note: Option[Note]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Participant(
      eventId: Id,
      actor: Actor,
      role: Role,
      citekey: Option[Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class SourceRef(
      citekey: Citekey,
      title: Option[SourceRefTitle],
      year: Option[Year],
      via: Via,
      quote: Option[Quote]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type SourceRefTitle = SourceRefTitle.T
  object SourceRefTitle extends Newtype[String, Pure]

  final case class FindingRef(
      id: Id,
      citekey: Citekey,
      claim: Claim,
      km: Km,
      yearGap: YearGap,
      periodStart: Option[Year],
      periodEnd: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Candidate(
      eventId: Id,
      citekey: Citekey,
      score: Score,
      status: CandidateStatus,
      findings: Vector[Finding],
      passages: Vector[Passage],
      reasons: Vector[Reason],
      title: Option[CandidateTitle]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Correction(
      id: CorrectionId,
      targetKind: TargetKind,
      targetId: TargetId,
      field: Field,
      value: Value,
      upstreamValue: UpstreamValue,
      status: StatusValue,
      upstream: Option[Upstream],
      upstreamNow: Option[UpstreamNow],
      label: Option[CorrectionLabel],
      createdAt: CreatedAt,
      checkedAt: Option[CheckedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Correction:
    final case class Page(total: Page.Total, corrections: Vector[Correction])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    object Page:
      type Total = Total.T
      object Total extends Newtype[Int, Pure]:
        private[events] def rawOf(value: Total): Int = unwrap(value)

    private[events] def showJson(json: String): String =
      val trimmed = json.trim
      if trimmed == "null" then "none"
      else if trimmed.startsWith("\"") then trimmed.stripPrefix("\"").stripSuffix("\"")
      else trimmed

    private[events] def clip(s: String): String = if s.length > 80 then s.take(79) + "…" else s

    private[events] def describe(c: Correction): String =
      val base =
        s"${c.field.shown}: “${clip(showJson(c.value.shown))}” (was “${clip(showJson(c.upstreamValue.shown))}”" +
          c.upstream.fold("")(u => s" in ${u.shown}") + ")"
      c.status.shown match
        case "conflict" =>
          s"$base — CONFLICT: the catalogue now says “${clip(c.upstreamNow.fold("?")(u => showJson(u.shown)))}”"
        case "agreed" => s"$base — retired: the catalogue now agrees"
        case _        => base

    extension (page: Page)
      def markdown: Markdown =
        if page.corrections.isEmpty then Markdown("_No corrections by hand._")
        else
          val lines = page.corrections.map(c =>
            s"- **${c.targetId.shown}**${c.label.fold("")(t => s" (${t.shown})")} · ${c.status.shown} · ${describe(c)}"
          )
          Markdown.lines(Vector(s"### ${Correction.Page.Total.rawOf(page.total)} correction(s) by hand", "") ++ lines)

  final case class CatalogueRef(
      provider: Provider,
      providerId: ProviderId,
      url: Option[Url],
      title: RefTitle,
      licence: Licence,
      citation: Citation,
      vei: Option[Vei],
      magnitude: Option[Magnitude],
      deaths: Option[Deaths],
      retrievedAt: Option[RetrievedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class CatalogueInfo(
      id: CatalogueId,
      title: CatalogueTitle,
      licence: Licence,
      citation: Citation,
      home: Option[Home],
      records: CatalogueRecords,
      configured: CatalogueConfigured,
      standing: PluginStanding
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type CatalogueRecords = CatalogueRecords.T
  object CatalogueRecords extends Newtype[Long, Pure]

  type CatalogueConfigured = CatalogueConfigured.T
  object CatalogueConfigured extends Newtype[Boolean, Pure]:
    def yes: CatalogueConfigured = carry(raw = true)
    def no: CatalogueConfigured = carry(raw = false)
    private[events] def rawOf(value: CatalogueConfigured): Boolean = unwrap(value)

  final case class Put(
      label: Label,
      kind: Option[Kind],
      timeSpan: Option[TimeSpan],
      historicity: Option[Historicity],
      geometry: Option[Geometry],
      placeId: Option[Place.Id],
      parentId: Option[Id],
      description: Option[Description],
      citekey: Option[Citekey],
      scale: Option[Scale],
      datings: Option[Vector[Dating]],
      edges: Option[Vector[Edge]],
      participants: Option[Vector[Participant]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Patch(
      label: Option[Label],
      kind: Option[Kind],
      timeSpan: Option[TimeSpan],
      historicity: Option[Historicity],
      geometry: Option[Geometry],
      lat: Option[Lat],
      lon: Option[Lon],
      placeId: Option[Place.Id],
      parentId: Option[Id],
      description: Option[Description],
      citekey: Option[Citekey],
      scale: Option[Scale],
      wikidata: Option[Wikidata],
      datings: Option[Vector[Dating]],
      edges: Option[Vector[Edge]],
      participants: Option[Vector[Participant]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class RenameBody(to: Id) derives KindlingsJsonValueCodec, KindlingsSchema

  type Entity = Entity.T
  object Entity extends Newtype[String, Pure]

  type Rewritten = Rewritten.T
  object Rewritten extends Newtype[String, Pure]

  final case class Renamed(
      entity: Entity,
      from: Id,
      to: Id,
      rewritten: Vector[Rewritten]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Renamed:
    extension (renamed: Renamed)
      def markdown: Markdown =
        val rewritten =
          if renamed.rewritten.isEmpty then ""
          else s"\\n\\nrewritten in: ${renamed.rewritten.map(_.shown).mkString(", ")}"
        Markdown.lines(
          Vector(s"renamed `${renamed.from.shown}` to `${renamed.to.shown}` — the old id stays an alias$rewritten")
        )

  final case class Deleted(id: Id, deleted: Deleted.Flag) derives KindlingsJsonValueCodec, KindlingsSchema

  object Deleted:
    type Flag = Flag.T
    object Flag extends Newtype[Boolean, Pure]:
      private[events] def rawOf(value: Flag): Boolean = unwrap(value)

    extension (answer: Deleted)
      def markdown: Markdown =
        Markdown.lines(Vector(s"deleted `${answer.id.shown}`"))

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]:
    private[events] def rawOf(value: DryRun): Boolean = unwrap(value)

  type Refresh = Refresh.T
  object Refresh extends Newtype[Boolean, Pure]:
    private[events] def rawOf(value: Refresh): Boolean = unwrap(value)

  type All = All.T
  object All extends Newtype[Boolean, Pure]:
    private[events] def rawOf(value: All): Boolean = unwrap(value)

  type ImportLimit = ImportLimit.T
  object ImportLimit extends Newtype[Int, Pure]:
    private[events] def rawOf(value: ImportLimit): Int = unwrap(value)

  type Bbox = Bbox.T
  object Bbox extends Newtype[String, Pure]

  type MinVei = MinVei.T
  object MinVei extends Newtype[Int, Pure]:
    private[events] def rawOf(value: MinVei): Int = unwrap(value)

  type MinMagnitude = MinMagnitude.T
  object MinMagnitude extends Newtype[Double, Pure]:
    private[events] def rawOf(value: MinMagnitude): Double = unwrap(value)

  final case class ImportRequest(
      provider: Provider,
      dryRun: DryRun,
      limit: Option[ImportLimit],
      bbox: Option[Bbox],
      from: Option[Year],
      to: Option[Year],
      minVei: Option[MinVei],
      minMagnitude: Option[MinMagnitude],
      refresh: Refresh
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class RederiveRequest(
      provider: Option[Provider],
      dryRun: DryRun
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class CandidatesRequest(
      all: All,
      event: Option[Id],
      limit: Option[ImportLimit]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Lead(
      eventId: Id,
      label: Label,
      kind: Kind,
      tier: Tier,
      years: Years,
      text: LeadText,
      actions: Vector[Lead.Action],
      findingsNear: FindingsNear,
      candidates: Candidates
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Lead:
    final case class Action(
        kind: ActionKind,
        label: ActionLabel,
        command: Command,
        query: Option[ActionQuery]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Page(total: Page.Total, leads: Vector[Lead]) derives KindlingsJsonValueCodec, KindlingsSchema

    object Page:
      type Total = Total.T
      object Total extends Newtype[Int, Pure]:
        private[events] def rawOf(value: Total): Int = unwrap(value)

    extension (page: Page)
      def markdown: Markdown =
        if page.leads.isEmpty then
          Markdown("_No leads: every event in the selection is attested by a source in the corpus, or none matched._")
        else
          Markdown.lines(
            Vector(s"## Event leads (${page.leads.size} of ${Lead.Page.Total.rawOf(page.total)})", "") ++
              page.leads.map(e =>
                s"- **${e.label.shown}** (`${e.eventId.shown}`, ${e.kind.shown}) — ${e.text.shown}\n" +
                  e.actions.map(a => s"  - ${a.label.shown}: `${a.command.shown}`").mkString("\n")
              )
          )

  final case class Geo(
      id: Id,
      label: Label,
      kind: Kind,
      scale: Scale,
      historicity: Historicity,
      timeSpan: TimeSpan,
      lat: Lat,
      lon: Lon,
      anchor: Anchor,
      placeId: Option[Place.Id],
      placeLabel: Option[PlaceLabel],
      parentId: Option[Id],
      outline: Option[Outline],
      tier: Tier,
      size: Option[Size],
      precision: Precision,
      dating: Option[GeoDating]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Geo:
    final case class List(
        events: Vector[Geo],
        unplaced: List.Unplaced,
        imprecise: List.Imprecise
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object List:
      type Unplaced = Unplaced.T
      object Unplaced extends Newtype[Int, Pure]
      type Imprecise = Imprecise.T
      object Imprecise extends Newtype[Int, Pure]

  final case class Entry(
      event: Summary,
      geometry: Option[Geometry],
      parent: Option[Summary],
      children: Vector[Summary],
      datings: Vector[Dating],
      edges: Vector[Edge],
      participants: Vector[Participant],
      wikidata: Option[Wikidata],
      media: Vector[CardPicture],
      tier: Tier,
      names: Vector[Names],
      catalogue: Vector[CatalogueRef],
      sources: Vector[SourceRef],
      findings: Vector[FindingRef],
      articles: Vector[Article],
      candidates: Vector[Candidate],
      leads: Vector[Lead],
      corrections: Vector[Correction],
      creator: Option[Creation],
      createdAt: Option[CreatedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Article(slug: ArticleSlug, title: ArticleTitle, citekey: Citekey)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  type ArticleSlug = ArticleSlug.T
  object ArticleSlug extends Newtype[String, Pure]

  type ArticleTitle = ArticleTitle.T
  object ArticleTitle extends Newtype[String, Pure]

  object Entry:
    extension (entry: Entry)
      def markdown: Markdown =
        val e = entry.event
        val header =
          s"# ${e.label.shown}\n\n_`${e.id.shown}` · ${e.kind.shown} · ${e.historicity.shown} · ${Summary.spanLong(e.timeSpan)}_"
        val desc = e.description.fold("")(d => s"\n\n${d.shown}")
        val ck = e.citekey.fold("")(c => s"  \n**Primary source:** [[${c.shown}]]")
        val place = e.placeId.fold("")(p => s"  \n**Place:** `${p.shown}`")
        val scale =
          s"  \n**Scale:** ${e.scale.shown} (${if ScaleStated.rawOf(e.scaleStated) then "stated" else "derived"})"
        val datingLine = (Summary.datingNote(e).toList ++ Precision.label(e.precision).map { label =>
          if e.precision.shown == "imprecise" then s"$label — listed, not drawn on the map at a year" else label
        }).mkString(" · ") match
          case ""     => ""
          case dating => s"  \n**Dating:** $dating"
        val creatorLine = entry.creator.toList.flatMap(c => Vector(s"_${c.line(entry.createdAt.map(_.shown))}_"))
        val geom = entry.geometry.fold("")(g => s"  \n**Geometry:** ${g.shown.take(40).takeWhile(_ != ',')}… (GeoJSON)")
        val parent = entry.parent.fold("")(p => s"\n\n**Part of:** ${p.label.shown} `${p.id.shown}`")
        val children =
          if entry.children.isEmpty then ""
          else "\n\n**Sub-events**\n" + entry.children.map(Summary.eventLine(_)).mkString("\n")
        val datings =
          if entry.datings.isEmpty then ""
          else
            "\n\n**Datings**\n" + entry.datings
              .map(dt =>
                val method = dt.method.fold("")(m => s" [${m.shown}]")
                val note = dt.note.fold("")(n => s" — ${n.shown}")
                s"- [[${dt.citekey.shown}]]$method: ${Summary.spanLong(dt.timeSpan)}$note"
              )
              .mkString("\n")
        val edges =
          if entry.edges.isEmpty then ""
          else
            "\n\n**Event edges**\n" + entry.edges
              .map(eg =>
                val note = eg.note.fold("")(n => s" — ${n.shown}")
                s"- `${eg.srcId.shown}` →_${eg.kind.shown}_ `${eg.dstId.shown}` [[${eg.citekey.shown}]]$note"
              )
              .mkString("\n")
        val parts =
          if entry.participants.isEmpty then ""
          else
            "\n\n**Participants**\n" + entry.participants
              .map(p =>
                val ck = p.citekey.fold("")(c => s" [[${c.shown}]]")
                s"- ${p.actor.shown} _(${p.role.shown})_$ck"
              )
              .mkString("\n")
        val wd = entry.wikidata.fold("")(q => s"  \n**Wikidata:** ${q.shown}")
        val corrections =
          if entry.corrections.isEmpty then ""
          else
            "\n\n**Corrected by hand** (kept over the catalogue on a re-import)\n" +
              entry.corrections.map(c => s"- ${Correction.describe(c)}").mkString("\n")
        val tier = s"\n\n**Tier:** ${entry.tier.shown}" +
          (if entry.tier.shown == "catalogue" then " — known from a catalogue only: a research lead, not evidence"
           else "")
        val names = if entry.names.isEmpty then ""
        else s"  \n**Also called:** ${entry.names.take(12).map(_.shown).mkString(", ")}"
        val cat =
          if entry.catalogue.isEmpty then ""
          else
            "\n\n**Catalogues**\n" + entry.catalogue
              .map { c =>
                val size = (c.vei.map(v => s"VEI ${v.shown}") ++ c.magnitude.map(m => s"M ${m.shown}") ++ c.deaths.map(
                  n => s"${n.shown} deaths"
                )).mkString(", ")
                s"- ${c.title.shown} `${c.providerId.shown}`${if size.isEmpty then "" else s" ($size)"} — ${c.url.fold("")(_.shown)} · licence: ${c.licence.shown} · cite: ${c.citation.shown}"
              }
              .mkString("\n")
        val srcs =
          if entry.sources.isEmpty then ""
          else
            "\n\n**Attested by**\n" + entry.sources
              .map(s =>
                s"- [[${s.citekey.shown}]]${s.title.fold("")(t => s" — ${t.shown}")}${s.quote
                    .fold("")(q => s" (\"${q.shown}\")")}"
              )
              .mkString("\n")
        val arts =
          if entry.articles.isEmpty then ""
          else
            "\n\n**Articles citing them**\n" + entry.articles
              .map(a => s"- [[${a.slug.shown}]] — ${a.title.shown} (cites [[${a.citekey.shown}]])")
              .mkString("\n")
        val near =
          if entry.findings.isEmpty then ""
          else
            "\n\n**Findings near it**\n" + entry.findings
              .map(f =>
                s"- [[${f.citekey.shown}]] `${f.id.shown}` — ${round(Km.rawOf(f.km))} km, " +
                  s"${
                      if YearGap.rawOf(f.yearGap) == 0 then "overlapping in time"
                      else s"${YearGap.rawOf(f.yearGap)} years apart"
                    }: ${f.claim.shown.take(140)}"
              )
              .mkString("\n")
        val cands =
          if entry.candidates.isEmpty then ""
          else
            "\n\n**Possibly discussed in (unconfirmed)**\n" + entry.candidates
              .map(c =>
                s"- [[${c.citekey.shown}]]${c.title.fold("")(t => s" — ${t.shown}")} · score ${c.score.shown} · ${c.status.shown}" +
                  (if c.reasons.isEmpty then "" else s" — ${c.reasons.map(_.shown).mkString("; ")}")
              )
              .mkString("\n")
        val leads =
          if entry.leads.isEmpty then ""
          else
            "\n\n**Leads**\n" + entry.leads
              .map(l =>
                s"- ${l.text.shown}\n" + l.actions
                  .map(a => s"  - ${a.label.shown}: `${a.command.shown}`")
                  .mkString("\n")
              )
              .mkString("\n")
        Markdown.lines(
          Vector(
            header + desc + ck + place + scale + datingLine + creatorLine
              .map(l => s"  \n$l")
              .mkString + wd + geom + parent + children + datings + edges + parts + corrections + tier + names + cat + srcs + arts + near + cands + leads
          )
        )
