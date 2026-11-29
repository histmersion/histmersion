package com.histmersion
package domain.research

import com.histmersion.domain.{AuthorName, Plural, Title}
import com.histmersion.domain.catalogue.Event
import com.histmersion.domain.library
import com.histmersion.domain.library.Citekey
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem
import com.histmersion.util.text.SearchSyntax
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.RefinedType
import com.histmersion.lint.{tolerated, LintRule}

final case class Coverage(
    slug: Slug,
    filter: Coverage.Filter,
    filterLine: Coverage.Line,
    total: RowCount,
    checked: RowCount,
    cited: List[Coverage.Source],
    notUsed: List[Coverage.Entry],
    citedOutside: List[Citekey],
    statuses: List[Coverage.Tally],
    edges: List[Coverage.Edge],
    searches: List[Coverage.Search],
    reasons: Map[Citekey, Coverage.Rationale],
    drift: List[Coverage.Drift],
    eventLeads: List[Coverage.EventLead] = Nil,
    critiques: List[CritiquePair] = Nil,
    disagreements: Coverage.Disagreements = Coverage.Disagreements.Unchecked
):
  import Coverage.*

  def capped: Boolean = checked < total

  def unplaced: List[Citekey] = drift.filter(_.kind == Drift.Kind.Unplaced).flatMap(_.citekeys)

  def unplacedAfter(citedNow: Set[Citekey], reasonsNow: Map[Citekey, Rationale]): List[Citekey] =
    notUsed.map(_.source.citekey).filterNot(ck => citedNow(ck) || reasonsNow.contains(ck))

  def sections: Sections = Sections.of(notUsedSection, method)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def notUsedSection: NotUsed =
    val src = Plural.Noun("source").form(total.value.toLong)
    val citedN = cited.size
    val n = notUsed.size
    val scope = if capped then s"; the first $checked (by citekey) were checked" else ""
    val lead =
      if total == RowCount(0) then "_The filter returns no source._"
      else if n == 0 then
        if capped then s"_The filter returns $total $src; all $checked checked are cited above._"
        else
          s"_${
              if total == RowCount(1) then "The one source"
              else s"All $total sources"
            } the filter returns ${if total == RowCount(1) then "is" else "are"} cited above._"
      else
        val citedText =
          if citedN == 0 then "None of them is"
          else Plural.Noun("of them is").counted(citedN.toLong, Plural.Noun("of them are"))
        s"The filter returns $total $src$scope. $citedText cited above; " +
          s"${if n == 1 then "the other one is" else s"the other $n are"} listed here with the reason ${
              if n == 1 then "it is" else "each is"
            } left out:"
    def statusNote(s: library.Source.Status): String = if Stated(s) then s" (${s.wire})" else ""
    def endSentence(s: Rationale): String =
      val t = s"$s"
      if t.endsWith(".") || t.endsWith("?") || t.endsWith("!") then t else s"$t."
    val groups = notUsed.groupBy(_.reason).toList.sortBy((r, es) => (r.isEmpty, es.map(_.source.citekey.value).min))
    val lines = groups.map { (reason, es) =>
      val who =
        es.sortBy(_.source.citekey.value)
          .map(e => s"[[${e.source.citekey}]]${statusNote(e.source.status)}")
          .mkString(", ")
      s"- $who — ${reason.fold("not yet assessed")(endSentence)}"
    }
    NotUsed(s"## $NotUsedHeading\n\n$lead" + (if lines.isEmpty then "" else "\n\n" + lines.mkString("\n")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def method: Method =
    val statusPart =
      if statuses.isEmpty then Nil
      else
        val have = statuses.map(s => s"${s.count} ${s.status.wire}").mkString(", ")
        val none = Disputed.filterNot(d => statuses.exists(_.status == d)).map(_.wire.value)
        val noneText = if none.isEmpty then "" else s"; none ${orList(none)}"
        List(s"statuses${if capped then s" of the $checked checked" else ""}: $have$noneText")
    val searchPart = searches.map { s =>
      val cites =
        if s.cited.isEmpty then "none of them cited" else s"cited: ${s.cited.map(ck => s"[[$ck]]").mkString(", ")}"
      s"further search ${escape(SearchSyntax.quoted(s"${s.query}"))} → ${s.total} ($cites)"
    }
    val outside = Option
      .when(citedOutside.nonEmpty)(
        s"cited from outside the filter: ${citedOutside.map(ck => s"[[$ck]]").mkString(", ")}"
      )
      .toList
    val edgePart =
      if edges.isEmpty then
        "no challenges, refutes, updates or superseded_by edge touches a cited source (not evidence of agreement)"
      else
        s"disagreement edges touching the cited sources: ${edges.map(e => s"[[${e.from}]] ${e.kind} [[${e.to}]]").mkString("; ")}"
    val parts =
      s"${escape(filterLine.value)} → $total" :: statusPart ++ searchPart ++ outside ++ List(edgePart) ++
        disagreements.method.map(m => s"$m").toList
    Method(s"_Method: ${parts.mkString("; ")}._")

object Coverage:

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Line = Line(s"$wire")
  type Sections = Sections.T
  object Sections extends Newtype[String, Pure]:
    def of(notUsed: NotUsed, method: Method): Sections = Sections(s"$notUsed\n\n$method")
  type NotUsed = NotUsed.T
  object NotUsed extends Newtype[String, Pure]
  type Method = Method.T
  object Method extends Newtype[String, Pure]

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    def tidy(r: Rationale): Rationale = Rationale(r.value.trim.replaceAll("\\s+", " "))

    extension (r: Rationale)
      def chars: Int = r.value.length
      def isBlank: Boolean = r.value.isEmpty

  final case class Reason(citekey: Citekey, reason: Rationale)

  object Reason:
    val MaxChars = 500

    def merge(current: Map[Citekey, Rationale], stated: List[Reason]): Either[Problem, Map[Citekey, Rationale]] =
      stated.foldLeft[Either[Problem, Map[Citekey, Rationale]]](Right(current)) { (acc, r) =>
        acc.flatMap { m =>
          val text = Rationale.tidy(r.reason)
          val at = Vector(Problem.Field("reasons"))
          Citekey.written(r.citekey) match
            case None =>
              Left(
                Problem.Invalid.Unreadable(
                  Problem.TypeName.of(Citekey),
                  Problem.Raw.of(r.citekey),
                  Vector(Problem.Raw("anthony2007")),
                  at
                )
              )
            case Some(ck) if text.chars > MaxChars =>
              Left(
                Problem.Invalid.OutOfRange(
                  Problem.TypeName.of(Rationale),
                  Problem.Raw.of(text.chars.toLong),
                  Problem.Invalid.Bounds(None, Some(Problem.Raw.of(MaxChars.toLong))),
                  at :+ Problem.Field.of(ck)
                )
              )
            case Some(ck) => Right(if text.isBlank then m - ck else m.updated(ck, text))
        }
      }

    def list(m: Map[Citekey, Rationale]): List[Reason] = m.toList.sortBy(_._1).map(Reason(_, _))

  final case class Edge(from: Citekey, kind: Edge.Kind, to: Citekey)

  object Edge:
    export domain.library.Edge.Kind.Wire as Kind

  final case class Source(
      citekey: Citekey,
      title: Title,
      year: Option[Year],
      status: library.Source.Status,
      authors: List[AuthorName] = Nil
  )

  final case class Entry(source: Source, reason: Option[Rationale])

  final case class Tally(status: library.Source.Status, count: Tally.Count)

  object Tally:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]

  final case class Search(query: Search.Text, total: Search.Total, cited: List[Citekey])

  object Search:
    type Text = Text.T
    object Text extends Newtype[String, Pure]
    type Total = Total.T
    object Total extends Newtype[Int, Pure]

  final case class Drift(kind: Drift.Kind, citekeys: List[Citekey])

  object Drift:
    enum Kind derives CanEqual:
      case Unplaced, ReasonForCited, ReasonOutside

  final case class EventLead(
      eventId: Event.Id,
      label: EventLead.Label,
      kind: EventLead.Kind,
      years: EventLead.Years,
      size: Option[EventLead.Size],
      findingsNear: EventLead.Near,
      provider: EventLead.Provider
  )

  object EventLead:
    type Label = Label.T
    object Label extends Newtype[String, Pure]
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]
    type Years = Years.T
    object Years extends Newtype[String, Pure]
    type Size = Size.T
    object Size extends Newtype[String, Pure]
    type Near = Near.T
    object Near extends Newtype[Int, Pure]:
      def stored[W](wire: W)(using RefinedType.Mirror[W]): Near = Near(s"$wire".toInt)
    type Provider = Provider.T
    object Provider extends Newtype[String, Pure]

  final case class Disagreements(markdown: Disagreements.Markdown, method: Option[Disagreements.Method])

  object Disagreements:
    type Markdown = Markdown.T
    object Markdown extends Newtype[String, Pure]
    type Method = Method.T
    object Method extends Newtype[String, Pure]
    val Unchecked: Disagreements = Disagreements(Markdown(""), None)

  final case class Filter(
      query: Option[Filter.Q] = None,
      topics: List[Filter.Topics] = Nil,
      tags: List[Filter.Tags] = Nil,
      status: List[Filter.Status] = Nil,
      places: List[Filter.Places] = Nil,
      authors: List[Filter.Authors] = Nil,
      from: Option[Year] = None,
      to: Option[Year] = None,
      extraQueries: List[Filter.ExtraQueries] = Nil
  )

  object Filter:
    type Q = Q.T
    object Q extends Newtype[String, Pure]:
      def tidy(q: Option[Q]): Option[Q] = q.map(x => Q(x.value.trim)).filter(_.value.nonEmpty)
    type Topics = Topics.T
    object Topics extends Newtype[String, Pure]:
      def tidy(xs: List[Topics]): List[Topics] = words(xs.map(_.value)).map(Topics(_))
    type Tags = Tags.T
    object Tags extends Newtype[String, Pure]:
      def tidy(xs: List[Tags]): List[Tags] = words(xs.map(_.value)).map(Tags(_))
    type Status = Status.T
    object Status extends Newtype[String, Pure]:
      def stored[W](wire: W)(using RefinedType.Mirror[W]): Status = Status(s"$wire")

      def tidy(xs: List[Status]): List[Status] =
        words(xs.map(_.value)).map(s => Status(s.toLowerCase(java.util.Locale.ROOT)))

      def joined(xs: List[Status]): Status = Status(xs.map(_.value).mkString(", "))
    type Places = Places.T
    object Places extends Newtype[String, Pure]:
      def tidy(xs: List[Places]): List[Places] = words(xs.map(_.value)).map(Places(_))
    type Authors = Authors.T
    object Authors extends Newtype[String, Pure]:
      def tidy(xs: List[Authors]): List[Authors] = words(xs.map(_.value)).map(Authors(_))
    type ExtraQueries = ExtraQueries.T
    object ExtraQueries extends Newtype[String, Pure]:
      def tidy(xs: List[ExtraQueries]): List[ExtraQueries] =
        xs.map(_.value.trim).filter(_.nonEmpty).distinct.map(ExtraQueries(_))

    private def words(xs: List[String]): List[String] =
      xs.flatMap(_.split(",")).map(_.trim).filter(_.nonEmpty).distinct

    def normalise(f: Filter, statuses: List[library.Source.Status]): Either[Problem, Option[Filter]] =
      val tidy = Filter(
        Q.tidy(f.query),
        Topics.tidy(f.topics),
        Tags.tidy(f.tags),
        Status.tidy(f.status),
        Places.tidy(f.places),
        Authors.tidy(f.authors),
        f.from,
        f.to,
        ExtraQueries.tidy(f.extraQueries)
      )
      val known = statuses.map(s => Status.stored(s.wire))
      val unknown = tidy.status.filterNot(known.contains)
      val selectsNothing = tidy.query.isEmpty && tidy.topics.isEmpty && tidy.tags.isEmpty && tidy.status.isEmpty &&
        tidy.places.isEmpty && tidy.authors.isEmpty && tidy.from.isEmpty && tidy.to.isEmpty
      if unknown.nonEmpty then
        Left(
          Problem.Invalid.Unknown(
            Problem.TypeName.named[library.Source.Status],
            Problem.Raw.of(Status.joined(unknown)),
            statuses.toVector.map(s => Problem.Raw.of(s.wire)),
            Vector(Problem.Field("filter"), Problem.Field("status"))
          )
        )
      else if tidy.from.zip(tidy.to).exists((a, b) => a > b) then
        Left(
          Problem.Invalid.Inconsistent(
            NonEmptyVector.of(Problem.Field("from"), Problem.Field("to")),
            Problem.Invalid.Exclusion.Ordered,
            Vector(Problem.Field("filter"))
          )
        )
      else if selectsNothing && tidy.extraQueries.nonEmpty then
        Left(
          Problem.Invalid.Inconsistent(
            NonEmptyVector.of(Problem.Field("query"), Problem.Field("topics"), Problem.Field("tags")),
            Problem.Invalid.Exclusion.AtLeastOne,
            Vector(Problem.Field("filter"))
          )
        )
      else Right(Option.when(!selectsNothing)(tidy))

  val NotUsedHeading = "Not used"

  private val Stated: Set[library.Source.Status] = Set(
    library.Source.Status.Contested,
    library.Source.Status.Superseded,
    library.Source.Status.Debunked,
    library.Source.Status.Retracted,
    library.Source.Status.Unassessed
  )

  private val Disputed: List[library.Source.Status] = List(
    library.Source.Status.Contested,
    library.Source.Status.Superseded,
    library.Source.Status.Debunked,
    library.Source.Status.Retracted
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def compute(
      slug: Slug,
      filter: Filter,
      filterLine: Line,
      total: RowCount,
      hits: List[Source],
      citedInFilter: Set[Citekey],
      cited: List[Citekey],
      reasons: Map[Citekey, Rationale],
      edges: List[Edge],
      searches: List[Search]
  ): Coverage =
    val citedSet = cited.toSet
    val read = hits.distinctBy(_.citekey).sortBy(_.citekey.value)
    val readSet = read.map(_.citekey).toSet
    val notUsed = read.filterNot(s => citedSet(s.citekey)).map(s => Entry(s, reasons.get(s.citekey)))
    val checked = RowCount(read.size)
    val capped = checked < total
    val outside = cited.distinct.filterNot(ck => citedInFilter(ck) || readSet(ck))
    val statuses =
      library.Source.Status.values.toList.flatMap(st =>
        Option(read.count(_.status == st)).filter(_ > 0).map(n => Tally(st, Tally.Count(n)))
      )
    val keptEdges = edges
      .filter(e => CritiquePair.DisagreementKinds.contains(e.kind) && (citedSet(e.from) || citedSet(e.to)))
      .distinct
      .sortBy(e => (e.from.value, e.kind.value, e.to.value))
    val drift = List(
      Drift(Drift.Kind.Unplaced, notUsed.filter(_.reason.isEmpty).map(_.source.citekey)),
      Drift(Drift.Kind.ReasonForCited, reasons.keys.toList.filter(citedSet).sorted),
      Drift(
        Drift.Kind.ReasonOutside,
        if capped then Nil else reasons.keys.toList.filterNot(ck => readSet(ck) || citedSet(ck)).sorted
      )
    ).filter(_.citekeys.nonEmpty)
    Coverage(
      slug,
      filter,
      filterLine,
      total,
      checked,
      read.filter(s => citedSet(s.citekey)),
      notUsed,
      outside,
      statuses,
      keptEdges,
      searches,
      reasons,
      drift
    )

  private def isHeading(l: String) = l.trim.startsWith("#")
  private def level(l: String) = l.trim.takeWhile(_ == '#').length

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def withoutNotUsed(text: Article.Body): Article.Body =
    val lines = text.value.split("\n", -1).toList
    lines.indexWhere(l =>
      isHeading(l) && l.trim.replaceAll("^#+\\s*", "").trim.toLowerCase.startsWith("not used")
    ) match
      case -1 => text
      case i  =>
        val lv = level(lines(i))
        val rest = lines.drop(i + 1)
        val end = rest.indexWhere(l => isHeading(l) && level(l) <= lv)
        Article.Body((lines.take(i) ++ (if end < 0 then Nil else rest.drop(end))).mkString("\n"))

  def hasMethodLine(text: String): Boolean = text.linesIterator.exists(_.trim.startsWith("_Method"))

  private def orList(xs: List[String]): String = xs match
    case Nil        => ""
    case one :: Nil => one
    case _          => s"${xs.init.mkString(", ")} or ${xs.last}"

  private def escape(s: String): String = s.replace("*", "\\*").replace("_", "\\_")
