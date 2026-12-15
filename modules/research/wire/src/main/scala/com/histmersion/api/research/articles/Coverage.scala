package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.Citekey
import api.library.citations.Edge as WireEdge
import api.library.sources.Source as WireSource
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Coverage(
    slug: Slug,
    filter: Coverage.Filter,
    filterLine: Coverage.FilterLine,
    total: Coverage.Count,
    checked: Coverage.Count,
    cited: Vector[Coverage.Source],
    notUsed: Vector[Coverage.Entry],
    citedOutside: Vector[Citekey],
    statuses: Vector[Coverage.Tally],
    edges: Vector[Coverage.Edge],
    searches: Vector[Coverage.Search],
    reasons: Vector[Coverage.Reason],
    drift: Vector[Coverage.Drift],
    eventLeads: Vector[Coverage.Lead],
    critiques: Vector[Coverage.Pair]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Coverage:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count)
      private[articles] def size: Int = unwrap(count)
      private[articles] def below(other: Count): Boolean = unwrap(count) < unwrap(other)

  type FilterLine = FilterLine.T
  object FilterLine extends Newtype[String, Pure]:
    private[articles] def written(text: String): FilterLine = carry(text)
    extension (line: FilterLine) private[articles] def escaped: String = escape(unwrap(line))

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    extension (rationale: Rationale)
      private[articles] def sentence: String =
        val text = unwrap(rationale)
        if text.endsWith(".") || text.endsWith("?") || text.endsWith("!") then text else s"$text."

  type Setter = Setter.T
  object Setter extends Newtype[String, Pure]

  final case class Filter(
      query: Option[Filter.Query],
      topics: Vector[Filter.Topic],
      tags: Vector[Filter.Tag],
      status: Vector[Filter.Status],
      places: Vector[Filter.Place],
      authors: Vector[Filter.Author],
      from: Option[Year],
      to: Option[Year],
      extraQueries: Vector[Filter.Query]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema:
    def line: FilterLine =
      def listed(values: Vector[String]): String = values.map(quoted).mkString("[", ", ", "]")
      val parts = query.map(asked => s"query: ${quoted(asked.shown)}").toVector ++
        Option.when(topics.nonEmpty)(s"topics: ${listed(topics.map(_.shown))}") ++
        Option.when(tags.nonEmpty)(s"tags: ${listed(tags.map(_.shown))}") ++
        Option.when(status.nonEmpty)(s"status: ${listed(status.map(_.shown))}") ++
        Option.when(places.nonEmpty)(s"places: ${listed(places.map(_.shown))}") ++
        Option.when(authors.nonEmpty)(s"authors: ${listed(authors.map(_.shown))}") ++
        from.map(year => s"from: ${year.shown}") ++ to.map(year => s"to: ${year.shown}")
      FilterLine.written(s"search {${parts.mkString(", ")}}")

  object Filter:
    type Query = Query.T
    object Query extends Newtype[String, Pure]

    type Topic = Topic.T
    object Topic extends Newtype[String, Pure]

    type Tag = Tag.T
    object Tag extends Newtype[String, Pure]

    type Status = Status.T
    object Status extends Newtype[String, Pure]

    type Place = Place.T
    object Place extends Newtype[String, Pure]

    type Author = Author.T
    object Author extends Newtype[String, Pure]

  final case class Source(
      citekey: Citekey,
      title: WireSource.Title,
      year: Option[Year],
      status: WireSource.Status,
      authors: Vector[WireSource.Author]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Entry(source: Source, reason: Option[Rationale]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Tally(status: WireSource.Status, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Edge(from: Citekey, kind: WireEdge.Kind, to: Citekey)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Search(query: Filter.Query, total: Count, cited: Vector[Citekey])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Reason(citekey: Citekey, reason: Rationale) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Drift(kind: Drift.Kind, citekeys: Vector[Citekey]) derives KindlingsJsonValueCodec, KindlingsSchema

  object Drift:
    enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("unplaced") case Unplaced
      @named("reason-for-cited") case ReasonForCited
      @named("reason-outside-filter") case ReasonOutside

  final case class Lead(
      eventId: Lead.Event,
      label: Lead.Label,
      kind: Lead.Kind,
      years: Lead.Years,
      size: Option[Lead.Size],
      findingsNear: Count,
      provider: Lead.Provider
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Lead:
    type Event = Event.T
    object Event extends Newtype[String, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]

    type Years = Years.T
    object Years extends Newtype[String, Pure]

    type Size = Size.T
    object Size extends Newtype[String, Pure]

    type Provider = Provider.T
    object Provider extends Newtype[String, Pure]

  final case class Pair(
      src: Side,
      kinds: Vector[WireEdge.Kind],
      dst: Side,
      state: Pair.State,
      reason: Option[Rationale],
      reasonBy: Option[Setter]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Pair:
    enum State derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("addressed") case Addressed
      @named("reasoned") case Reasoned
      @named("open") case Open

  final case class Side(
      citekey: Citekey,
      title: Option[WireSource.Title],
      year: Option[Year],
      cited: Side.Cited,
      mentions: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Side:
    type Cited = Cited.T
    object Cited extends Newtype[Boolean, Pure]:
      def cited: Cited = Cited(literal = true)
      def uncited: Cited = Cited(literal = false)
      extension (cited: Cited) private[articles] def holds: Boolean = unwrap(cited)

  def markdown(coverage: Coverage): Markdown =
    val notChecked =
      if coverage.checked.below(coverage.total) then
        s", ${(coverage.total.size - coverage.checked.size).toString} not checked"
      else ""
    val drift =
      if coverage.drift.isEmpty then "No drift: every source the filter returns is cited or has a reason."
      else coverage.drift.map(driftLine).mkString("\n")
    val disagreements = critiques(coverage.critiques)
    val leads = if coverage.eventLeads.isEmpty then "" else s"\n\n${leadLines(coverage.eventLeads)}"
    Markdown.lines(
      Vector(
        s"## Coverage of [[${coverage.slug.shown}]]\n\n`${coverage.filterLine.shown}` → ${coverage.total.shown} " +
          s"(${coverage.cited.size.toString} cited, ${coverage.notUsed.size.toString} not used$notChecked)\n\n" +
          s"### Drift\n\n$drift" + (if disagreements.isEmpty then "" else s"\n\n$disagreements") +
          s"\n\n### Generated sections\n\n${sections(coverage).shown}$leads"
      )
    )

  def sections(coverage: Coverage): Markdown = Markdown.lines(Vector(notUsed(coverage), "", method(coverage)))

  def exported(coverage: Coverage): Markdown =
    Markdown.lines(
      Vector(
        "<!-- generated from the article's filter: edits here are not kept -->",
        "",
        sections(coverage).shown,
        "",
        "<!-- end of generated sections -->"
      )
    )

  private def capped(coverage: Coverage): Boolean = coverage.checked.below(coverage.total)

  private def driftLine(drift: Drift): String =
    val what = drift.kind match
      case Drift.Kind.Unplaced       => "neither cited nor given a reason"
      case Drift.Kind.ReasonForCited => "given a reason but cited in the body (the reason is stale)"
      case Drift.Kind.ReasonOutside  => "given a reason but no longer returned by the filter"
    s"- ${counted(drift.citekeys.size, one = "source", many = "sources")} $what: ${linked(drift.citekeys)}"

  private def notUsed(coverage: Coverage): String =
    val total = coverage.total.size
    val sources = if total == 1 then "source" else "sources"
    val citedCount = coverage.cited.size
    val left = coverage.notUsed.size
    val scope = if capped(coverage) then s"; the first ${coverage.checked.shown} (by citekey) were checked" else ""
    val lead =
      if total == 0 then "_The filter returns no source._"
      else if left == 0 then
        if capped(coverage) then
          s"_The filter returns ${total.toString} $sources; all ${coverage.checked.shown} checked are cited above._"
        else if total == 1 then "_The one source the filter returns is cited above._"
        else s"_All ${total.toString} sources the filter returns are cited above._"
      else
        val citing =
          if citedCount == 0 then "None of them is" else counted(citedCount, one = "of them is", many = "of them are")
        val others = if left == 1 then "the other one is" else s"the other ${left.toString} are"
        val each = if left == 1 then "it is" else "each is"
        s"The filter returns ${total.toString} $sources$scope. $citing cited above; $others listed here with the " +
          s"reason $each left out:"
    val ordered = coverage.notUsed.sortBy(_.source.citekey)
    val reasons = ordered.map(_.reason).distinct.sortBy(reason => reason.isEmpty)
    val lines = reasons.map { reason =>
      val who = ordered
        .filter(_.reason == reason)
        .map(entry => s"[[${entry.source.citekey.shown}]]${noted(entry.source.status)}")
        .mkString(", ")
      s"- $who — ${reason.fold("not yet assessed")(_.sentence)}"
    }
    s"## Not used\n\n$lead" + (if lines.isEmpty then "" else "\n\n" + lines.mkString("\n"))

  private def noted(status: WireSource.Status): String = status match
    case WireSource.Status.Contested | WireSource.Status.Superseded | WireSource.Status.Debunked |
        WireSource.Status.Retracted | WireSource.Status.Unassessed =>
      s" (${word(status)})"
    case WireSource.Status.Foundational | WireSource.Status.Current => ""

  private def method(coverage: Coverage): String =
    val statuses =
      if coverage.statuses.isEmpty then Vector.empty
      else
        val have = coverage.statuses.map(tally => s"${tally.count.shown} ${word(tally.status)}").mkString(", ")
        val disputed = Vector(
          WireSource.Status.Contested,
          WireSource.Status.Superseded,
          WireSource.Status.Debunked,
          WireSource.Status.Retracted
        )
        val none = disputed.filterNot(status => coverage.statuses.exists(_.status == status)).map(word(_))
        val noneText = if none.isEmpty then "" else s"; none ${either(none)}"
        val of = if capped(coverage) then s" of the ${coverage.checked.shown} checked" else ""
        Vector(s"statuses$of: $have$noneText")
    val searches = coverage.searches.map { search =>
      val cites =
        if search.cited.isEmpty then "none of them cited" else s"cited: ${linked(search.cited)}"
      s"further search ${escape(quoted(search.query.shown))} → ${search.total.shown} ($cites)"
    }
    val outside =
      Option.when(coverage.citedOutside.nonEmpty)(s"cited from outside the filter: ${linked(coverage.citedOutside)}")
    val edges =
      if coverage.edges.isEmpty then
        "no challenges, refutes, updates or superseded_by edge touches a cited source (not evidence of agreement)"
      else
        val listed = coverage.edges
          .map(edge => s"[[${edge.from.shown}]] ${word(edge.kind)} [[${edge.to.shown}]]")
          .mkString("; ")
        s"disagreement edges touching the cited sources: $listed"
    val checklist = Option.when(coverage.critiques.nonEmpty)(s"disagreements checked: ${summary(coverage.critiques)}")
    val parts = Vector(s"${coverage.filterLine.escaped} → ${coverage.total.shown}") ++ statuses ++ searches ++
      outside.toVector ++ Vector(edges) ++ checklist.toVector
    s"_Method: ${parts.mkString("; ")}._"

  private def critiques(pairs: Vector[Pair]): String =
    if pairs.isEmpty then ""
    else
      val open = ranked(pairs)
      val reasoned = pairs.filter(_.state == Pair.State.Reasoned)
      val openPart =
        if open.isEmpty then ""
        else
          "\n\nOpen (neither discussed in one paragraph nor given a reason):\n\n" +
            open.map(pair => s"- ${pairText(pair)}").mkString("\n")
      val reasonPart =
        if reasoned.isEmpty then ""
        else
          "\n\nSet aside with a reason:\n\n" + reasoned
            .map(pair =>
              s"- ${pairLine(pair)} — ${pair.reason.fold("")(_.shown)}${pair.reasonBy
                  .fold("")(by => s" _(by ${by.shown})_")}"
            )
            .mkString("\n")
      s"### Disagreements checked\n\n${summary(pairs)} (a pair is addressed when both sources are cited in one " +
        s"paragraph).$openPart$reasonPart"

  private def summary(pairs: Vector[Pair]): String =
    def count(state: Pair.State): String = pairs.count(_.state == state).toString
    s"${counted(pairs.size, one = "pair", many = "pairs")} — ${count(Pair.State.Addressed)} addressed, " +
      s"${count(Pair.State.Reasoned)} reasoned, ${count(Pair.State.Open)} open"

  private def olderFirst(pair: Pair): Boolean =
    pair.kinds.nonEmpty && pair.kinds.forall(_ == WireEdge.Kind.SupersededBy)

  private def ranked(pairs: Vector[Pair]): Vector[Pair] =
    def tier(pair: Pair): Int =
      val (critic, criticised) = if olderFirst(pair) then (pair.dst, pair.src) else (pair.src, pair.dst)
      if !critic.cited.holds && criticised.cited.holds then 0
      else if critic.cited.holds && criticised.cited.holds then 1
      else 2
    def weight(pair: Pair): Int =
      pair.kinds
        .map {
          case WireEdge.Kind.Refutes | WireEdge.Kind.SupersededBy => 0
          case WireEdge.Kind.Challenges                           => 1
          case WireEdge.Kind.References | WireEdge.Kind.Updates | WireEdge.Kind.Supersedes | WireEdge.Kind.Confirms |
              WireEdge.Kind.Cites | WireEdge.Kind.FoundationalFor | WireEdge.Kind.CompilationOf |
              WireEdge.Kind.ReviewOf | WireEdge.Kind.Verifies =>
            2
        }
        .minOption
        .getOrElse(3)
    pairs
      .filter(_.state == Pair.State.Open)
      .sortBy(pair =>
        (
          tier(pair),
          weight(pair),
          -(pair.src.mentions.size + pair.dst.mentions.size),
          pair.src.citekey.shown,
          pair.dst.citekey.shown
        )
      )

  private def sideText(side: Side): String =
    val title =
      side.title.map(_.shown).map(text => "\"" + (if text.length > 90 then text.take(89).trim + "…" else text) + "\"")
    val meta = side.year.map(_.shown).toVector ++ title.toVector
    val citing = if side.cited.holds then "cited" else "not cited"
    s"[[${side.citekey.shown}]] (${(meta :+ citing).mkString(", ")})"

  private def pairText(pair: Pair): String =
    s"${pair.src.citekey.shown}>${pair.dst.citekey.shown}: ${sideText(pair.src)} ${kinds(pair)} ${sideText(pair.dst)}"

  private def pairLine(pair: Pair): String =
    s"[[${pair.src.citekey.shown}]] ${kinds(pair)} [[${pair.dst.citekey.shown}]]"

  private def kinds(pair: Pair): String = pair.kinds.map(word(_)).mkString("/")

  private def leadLines(leads: Vector[Lead]): String =
    ("### Catalogue events in this article's period and region that it never names" +: "" +: leads.map { lead =>
      s"- ${lead.label.shown} (`${lead.eventId.shown}`, ${lead.kind.shown}${lead.size.fold("")(size =>
          s", ${size.shown}"
        )}, " +
        s"${lead.years.shown}) — ${counted(lead.findingsNear.size, one = "finding", many = "findings")} of the filter's sources " +
        s"near it; from ${lead.provider.shown} (a lead, not evidence)"
    }).mkString("\n")

  private def linked(citekeys: Vector[Citekey]): String =
    citekeys.map(citekey => s"[[${citekey.shown}]]").mkString(", ")

  private def counted(count: Int, one: String, many: String): String =
    s"${count.toString} ${if count == 1 then one else many}"

  private def either(words: Vector[String]): String = words match
    case Vector()    => ""
    case Vector(one) => one
    case _           => s"${words.init.mkString(", ")} or ${words.last}"

  private def quoted(text: String): String = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  private def escape(text: String): String = text.replace("*", "\\*").replace("_", "\\_")

  private def word[E](value: E)(using codec: JsonValueCodec[E]): String =
    writeToString(value).stripPrefix("\"").stripSuffix("\"")
