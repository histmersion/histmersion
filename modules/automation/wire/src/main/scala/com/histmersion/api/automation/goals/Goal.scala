package com.histmersion
package api.automation.goals

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

final case class Goal(
    slug: Goal.Slug,
    title: Goal.Title,
    status: Goal.Status,
    notes: Option[Goal.Notes],
    tags: Vector[Goal.Tag],
    regions: Vector[Goal.Region],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    parentSlug: Option[Goal.Slug],
    updatedAt: Goal.At,
    creator: Creation,
    createdAt: Goal.At
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Goal:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]:
    def known: Vector[Status] = Vector("planned", "seeding", "compiled", "reviewed", "done").map(carry)

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Budget = Budget.T
  object Budget extends Newtype[BigDecimal, Pure]:
    private[goals] def usd(budget: Budget): String =
      val value = unwrap(budget)
      val scale = if value != 0 && value.abs < BigDecimal("0.0001") then 6 else 4
      value.setScale(scale, BigDecimal.RoundingMode.HALF_UP).toString

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[goals] def number(count: Count): Int = unwrap(count)

  type Done = Done.T
  object Done extends Newtype[Boolean, Pure]:
    private[goals] def holds(done: Done): Boolean = unwrap(done)

  extension (goal: Goal)
    private[goals] def period: String = (goal.periodStart, goal.periodEnd) match
      case (Some(_), Some(_))  => Year.span(start = goal.periodStart, end = goal.periodEnd)
      case (Some(start), None) => s"from ${start.reckoned}"
      case (None, Some(end))   => s"until ${end.reckoned}"
      case (None, None)        => ""

    private[goals] def line: String =
      val period = if goal.period.isEmpty then "" else s" (${goal.period})"
      val parent = goal.parentSlug.fold("")(slug => s" ⊂ ${slug.shown}")
      s"- **${goal.title.shown}** `${goal.slug.shown}` _(${goal.status.shown})_$period$parent"

    def markdown: Markdown = Markdown.lines(Vector(goal.text))

    private[goals] def text: String =
      val header = s"# ${goal.title.shown}\n\n_`${goal.slug.shown}` · ${goal.status.shown}_"
      val period = if goal.period.isEmpty then "" else s"  \n**Period:** ${goal.period}"
      val parent = goal.parentSlug.fold("")(slug => s"  \n**Parent:** `${slug.shown}`")
      val tags = if goal.tags.isEmpty then "" else s"  \n**Tags:** ${goal.tags.map(_.shown).mkString(", ")}"
      val regions =
        if goal.regions.isEmpty then "" else s"  \n**Regions:** ${goal.regions.map(_.shown).mkString(", ")}"
      val notes = goal.notes.fold("")(text => s"\n\n${text.shown}")
      val updated = s"  \n_Updated: ${goal.updatedAt.shown}_"
      val created = s"  \n_${goal.creator.line(Some(goal.createdAt.shown))}_"
      header + period + parent + tags + regions + notes + updated + created

  @encodedName("GoalList")
  final case class List(total: Count, goals: Vector[Goal], offset: Count, next: Option[Count])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object List:
    def markdown(page: List): Markdown =
      val total = Count.number(page.total)
      val offset = Count.number(page.offset)
      val shown = page.goals.size
      val whole = offset == 0 && shown >= total
      if page.goals.isEmpty then
        Markdown.lines(
          Vector("_No matching goals._") ++
            Option.when(offset != 0)(s"\n_offset=$offset is past the end: there are ${total.toString}_").toVector
        )
      else
        val header =
          if whole then s"### ${total.max(shown).toString} goal(s)"
          else s"### ${shown.toString} of ${total.toString} goal(s)"
        val footer =
          if whole then Vector.empty
          else
            val following = page.next.fold("")(next => s" — next: offset=${next.shown}")
            val full = if total <= 500 then s" — full set: limit=${total.toString}" else ""
            Vector(
              "",
              s"_showing ${(offset + 1).toString}–${(offset + shown).toString} of ${total.toString}$following${full}_"
            )
        Markdown.lines(Vector(header, "") ++ page.goals.map(_.line) ++ footer)

  @encodedName("GoalDeleted")
  final case class Deleted(slug: Slug, deleted: Done) derives KindlingsJsonValueCodec, KindlingsSchema

  object Deleted:
    def markdown(deleted: Deleted): Markdown = Markdown.lines(Vector(s"deleted goal `${deleted.slug.shown}`"))

  @encodedName("GoalRenamed")
  final case class Renamed(entity: Renamed.Entity, from: Slug, to: Slug, rewritten: Vector[Slug])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Renamed:
    @encodedName("GoalRenamedEntity")
    enum Entity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("goal") case Goal

    def markdown(renamed: Renamed): Markdown =
      Markdown.lines(
        Vector(
          s"renamed goal `${renamed.from.shown}` to `${renamed.to.shown}`; the old slug stays an alias of the new one."
        )
      )

  @encodedName("GoalLink")
  final case class Link(
      kind: Link.Kind,
      ref: Link.Ref,
      note: Option[Link.Note],
      title: Option[Link.Title],
      createdAt: At,
      queue: Option[Link.Queue]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Link:
    @encodedName("GoalLinkKind")
    enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("source") case Source
      @named("article") case Article
      @named("query") case Query
      @named("queue-item") case QueueItem

    object Kind:
      private[goals] def word(kind: Kind): String = kind match
        case Source    => "source"
        case Article   => "article"
        case Query     => "query"
        case QueueItem => "queue-item"

    type Ref = Ref.T
    object Ref extends Newtype[String, Pure]

    type Note = Note.T
    object Note extends Newtype[String, Pure]

    type Title = Title.T
    object Title extends Newtype[String, Pure]

    type Queue = Queue.T
    object Queue extends Newtype[String, Pure]

    private[goals] def line(link: Link): String =
      val ref = link.kind match
        case Kind.Source | Kind.Article => s"[[${link.ref.shown}]]"
        case Kind.QueueItem             => s"queue item ${link.ref.shown}"
        case Kind.Query                 => s"\"${link.ref.shown}\""
      val title = link.title.fold(if link.kind == Kind.Query then "" else " (missing)")(found => s" — ${found.shown}")
      val note = link.note.map(_.shown).filter(_.nonEmpty).fold("")(text => s" · $text")
      s"${Kind.word(link.kind)}: $ref$title$note"

    def markdown(link: Link): Markdown = Markdown.lines(Vector(s"linked ${line(link)}"))

    @encodedName("GoalLinkRemoved")
    final case class Removed(removed: Done) derives KindlingsJsonValueCodec, KindlingsSchema

    object Removed:
      def markdown(removed: Removed): Markdown =
        Markdown.lines(Vector(if Done.holds(removed.removed) then "removed the link" else "no such link"))

  @encodedName("GoalPlan")
  final case class Plan(
      goal: Slug,
      rationale: Plan.Text,
      subGoals: Vector[Plan.SubGoal],
      queries: Vector[Plan.Text],
      works: Vector[Plan.Work],
      dropped: Vector[Plan.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Plan:
    type Text = Text.T
    object Text extends Newtype[String, Pure]

    type Flag = Flag.T
    object Flag extends Newtype[Boolean, Pure]:
      private[goals] def holds(flag: Flag): Boolean = unwrap(flag)

    type Number = Number.T
    object Number extends Newtype[Int, Pure]

    @encodedName("GoalPlanSubGoal")
    final case class SubGoal(slug: Slug, title: Text, notes: Option[Text], tags: Vector[Text])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("GoalPlanWork")
    final case class Work(
        doi: Text,
        title: Option[Text],
        year: Option[Number],
        authors: Vector[Text],
        citekey: Option[Text],
        inCorpus: Flag,
        isOa: Flag,
        why: Text
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    private[goals] def text(plan: Plan): String =
      val goals = plan.subGoals.map(sub =>
        s"- sub-goal `${sub.slug.shown}` — ${sub.title.shown}${sub.notes.fold("")(note => s": ${note.shown}")}"
      )
      val queries = plan.queries.map(query => s"- query: ${query.shown}")
      val works = plan.works.map { work =>
        val where =
          if Flag.holds(work.inCorpus) then s"in the corpus as [[${work.citekey.fold("?")(_.shown)}]]"
          else if Flag.holds(work.isOa) then "to acquire (open access)"
          else "to acquire"
        val why = if work.why.shown.isEmpty then "" else s": ${work.why.shown}"
        s"- ${work.title.getOrElse(work.doi).shown} (${work.year.fold("n.d.")(_.shown)}) doi:${work.doi.shown} — $where$why"
      }
      val dropped = plan.dropped.map(text => s"- dropped: ${text.shown}")
      (Option(plan.rationale.shown).filter(_.nonEmpty).toVector ++
        Vector((goals ++ queries ++ works ++ dropped).mkString("\n")))
        .filter(_.nonEmpty)
        .mkString("\n\n")

  @encodedName("GoalView")
  final case class View(
      goal: Goal,
      children: Vector[Goal],
      links: Vector[Link],
      plan: Option[Plan],
      budgetUsd: Option[Budget]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object View:
    def markdown(view: View): Markdown =
      val children =
        if view.children.isEmpty then ""
        else
          "\n\n## Sub-goals\n\n" + view.children
            .map(child => s"- `${child.slug.shown}` — ${child.title.shown} _(${child.status.shown})_")
            .mkString("\n")
      val links =
        if view.links.isEmpty then "\n\n## Links\n\n_None._"
        else "\n\n## Links\n\n" + view.links.map(link => s"- ${Link.line(link)}").mkString("\n")
      val budget = view.budgetUsd.fold("")(cap => s"\n\nRun cap: ${Budget.usd(cap)} USD")
      val plan = view.plan.fold("")(found => s"\n\n## Approved plan\n\n${Plan.text(found)}")
      Markdown.lines(Vector(view.goal.text + budget + children + links + plan))

  export Asked.{LinkAdd, Patch, Put, Rename}

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("GoalPut")
    final case class Put(
        title: Title,
        status: Option[Status],
        notes: Option[Notes],
        tags: Option[Vector[Tag]],
        regions: Option[Vector[Region]],
        periodStart: Option[Year],
        periodEnd: Option[Year],
        parentSlug: Option[Slug],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("GoalPatch")
    final case class Patch(
        title: Option[Title],
        status: Option[Status],
        notes: Option[Notes],
        tags: Option[Vector[Tag]],
        regions: Option[Vector[Region]],
        periodStart: Option[Year],
        periodEnd: Option[Year],
        parentSlug: Option[Slug],
        budgetUsd: Option[Budget]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("GoalRename")
    final case class Rename(to: Slug) derives KindlingsJsonValueCodec, KindlingsSchema

    @encodedName("GoalLinkAdd")
    final case class LinkAdd(
        kind: Link.Kind,
        ref: Link.Ref,
        note: Option[Link.Note],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
