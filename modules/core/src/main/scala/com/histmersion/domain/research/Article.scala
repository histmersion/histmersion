package com.histmersion
package domain.research

import com.histmersion.domain.Title
import com.histmersion.domain.library
import com.histmersion.domain.library.Citekey
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem
import com.histmersion.util.text.ArticleText
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

final case class Article(
    slug: domain.research.Slug,
    title: Title,
    kind: Article.Kind,
    body: Article.Body,
    summary: Option[Article.SummaryText] = None,
    tags: List[Article.Tags] = Nil,
    regions: List[Article.Regions] = Nil,
    period: Option[Period] = None,
    updatedAt: Option[Article.UpdatedAt] = None,
    filter: Option[Coverage.Filter] = None,
    reasons: Map[Citekey, Coverage.Rationale] = Map.empty
):

  def precondition(patch: Article.Patch): Either[Problem, Unit] =
    patch.ifUpdatedAt match
      case None       => Right(())
      case Some(want) =>
        val actual = updatedAt.getOrElse(Article.UpdatedAt(""))
        if want == actual then Right(())
        else
          Left(
            Problem.Conflict.Stale(
              Problem.TypeName.of(Article.Slug),
              Problem.Raw.of(slug),
              Problem.Conflict.Stamp.of(want),
              Problem.Conflict.Stamp.of(actual)
            )
          )

  def applyPatch(patch: Article.Patch): Either[Problem, Article] =
    for
      _ <- precondition(patch)
      kind <- patch.kind.fold[Either[Problem, Article.Kind]](Right(kind))(Article.Kind.read)
      period <- patch.period.fold[Either[Problem, Option[Period]]](Right(period))(p =>
        Article.periodOf(Some(p.start), Some(p.end))
      )
      body <- Article.Body.patched(body, patch.body, patch.append.map(Article.Body.stored(_)), patch.section)
      summary <- Article.SummaryText.read(patch.summary)
      filter <- patch.filter.fold[Either[Problem, Option[Coverage.Filter]]](Right(filter))(
        Coverage.Filter.normalise(_, library.Source.Status.values.toList)
      )
      reasons <- Coverage.Reason.merge(reasons, patch.reasons)
    yield this
      .modify(_.title)
      .setTo(patch.title.flatMap(_.trimmed).getOrElse(title))
      .modify(_.kind)
      .setTo(kind)
      .modify(_.body)
      .setTo(body)
      .modify(_.summary)
      .setTo(summary.orElse(this.summary))
      .modify(_.tags)
      .setTo(patch.tags.fold(tags)(_.applyTo(tags)))
      .modify(_.regions)
      .setTo(Article.Regions.tidy(patch.regions.getOrElse(regions)))
      .modify(_.period)
      .setTo(period)
      .modify(_.filter)
      .setTo(filter)
      .modify(_.reasons)
      .setTo(reasons)

object Article:
  type Body = Body.T
  object Body extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Body = Body(s"$wire")

    extension (body: Body)
      def withoutGenerated: Body = Body.stored(ArticleText.Body.stored(body).withoutGenerated)

      def lede: Option[SummaryText] = ArticleText.Body.stored(body).lede.map(SummaryText.stored(_))

    def patched(
        current: Body,
        replaced: Option[Body],
        appended: Option[Body],
        section: Option[Section]
    ): Either[Problem, Body] =
      val base = replaced.map(_.withoutGenerated).getOrElse(current)
      appended.map(a => Body(a.withoutGenerated.value.trim)).filter(_.value.nonEmpty) match
        case None    => Right(base)
        case Some(a) =>
          Section.tidy(section) match
            case None => Right(Body(if base.value.trim.isEmpty then a.value else s"${base.value.stripTrailing}\n\n$a"))
            case Some(s) => under(base, s, a)

    def under(body: Body, section: Section, text: Body): Either[Problem, Body] =
      val lines = body.value.split("\n", -1).toList
      val idx = lines.indexWhere(section.heads)
      if idx < 0 then Left(Problem.NotFound.Entity(Problem.TypeName.of(Section), Problem.Raw.of(section)))
      else
        val level = lines(idx).trim.takeWhile(_ == '#').length
        val rest = lines.drop(idx + 1)
        val nextIdx = rest.indexWhere { line =>
          val t = line.trim
          t.startsWith("#") && t.takeWhile(_ == '#').length <= level
        }
        val insertAt = if nextIdx < 0 then lines.length else idx + 1 + nextIdx
        val before = lines.take(insertAt)
        val after = lines.drop(insertAt)
        Right(
          Body(
            before.mkString("\n").stripTrailing + "\n\n" + text.value.trim +
              (if after.isEmpty then "" else "\n\n" + after.mkString("\n"))
          )
        )
  type Lead = Lead.T
  object Lead extends Newtype[String, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
  type Page = Page.T
  object Page extends Newtype[String, Pure]
  type ReachSummary = ReachSummary.T
  object ReachSummary extends Newtype[String, Pure]
  type StrictMode = StrictMode.T
  object StrictMode extends Newtype[Boolean, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Kind = Kind(s"$wire")

    private val Pattern = """^[a-z][a-z0-9_-]*$""".r

    private val Usual: Vector[Kind] = ArticleText.Kinds.toVector.map(Kind(_))

    def read(raw: Kind): Either[Problem, Kind] =
      val k = raw.value.trim.toLowerCase
      if Pattern.matches(k) then Right(Kind(k))
      else
        Left(
          Problem.Invalid.Unreadable(
            Problem.TypeName.of(Kind),
            Problem.Raw.of(raw),
            Usual.map(Problem.Raw.of(_)),
            Vector(Problem.Field("kind"))
          )
        )

  type Uid = Uid.T

  object Uid extends Newtype[java.util.UUID, Pure]

  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Slug = Slug(s"$wire")

    private val Pattern = """^[a-z0-9][a-z0-9_.-]{0,120}$""".r

    def read(raw: domain.research.Slug): Either[Problem, domain.research.Slug] =
      val s = Slug(stored(raw).value.trim.toLowerCase)
      if Pattern.matches(s.value) then Right(domain.research.Slug.stored(s))
      else
        Left(
          Problem.Invalid.Unreadable(
            Problem.TypeName.of(Slug),
            Problem.Raw.of(raw),
            Vector(Problem.Raw("sea_peoples")),
            Vector(Problem.Field("slug"))
          )
        )

  type SummaryText = SummaryText.T
  object SummaryText extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): SummaryText = SummaryText(s"$wire")

    def read(raw: Option[SummaryText]): Either[Problem, Option[SummaryText]] =
      raw.map(s => SummaryText(s.value.trim)).filter(_.value.nonEmpty) match
        case Some(s) if ArticleText.Line.stored(s).isStandIn =>
          Left(Problem.Content.Proposal(Problem.Content.Requirement.StandIn, Problem.Where("summary")))
        case other => Right(other)

  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Tags = Tags(s"$wire")

    def tidy(tags: List[Tags]): List[Tags] = tags.map(t => Tags(t.value.trim)).filter(_.value.nonEmpty).distinct

  type Regions = Regions.T
  object Regions extends Newtype[String, Pure]:
    def tidy(regions: List[Regions]): List[Regions] =
      regions.map(r => Regions(r.value.trim)).filter(_.value.nonEmpty).distinct

  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  export domain.automation.Goal.Plans.ArticleDraft.Section

  final case class Span(start: Year, end: Year)

  final case class Draft(
      slug: domain.research.Slug,
      mode: DraftMode,
      title: Title,
      kind: Kind,
      text: Draft.Text,
      summary: Option[SummaryText],
      section: Option[Section],
      cited: List[Citekey],
      notUsed: List[Draft.NotUsed],
      problems: List[Draft.Problems],
      filter: Draft.Filter,
      reasons: List[Coverage.Reason]
  )

  object Draft:
    type Text = Text.T
    object Text extends Newtype[String, Pure]
    type NotUsed = NotUsed.T
    object NotUsed extends Newtype[String, Pure]:
      def stored[W](wire: W)(using RefinedType.Mirror[W]): NotUsed = NotUsed(s"$wire")
    type Problems = Problems.T
    object Problems extends Newtype[String, Pure]
    type Filter = Filter.T
    object Filter extends Newtype[String, Pure]

  final case class Put(
      title: Title,
      kind: Kind,
      body: Body,
      summary: Option[SummaryText] = None,
      tags: List[Tags] = Nil,
      regions: List[Regions] = Nil,
      periodStart: Option[Year] = None,
      periodEnd: Option[Year] = None,
      filter: Option[Coverage.Filter] = None,
      reasons: List[Coverage.Reason] = Nil
  )

  object Put:
    def of(a: Article): Put = Put(
      a.title,
      a.kind,
      a.body,
      a.summary,
      a.tags,
      a.regions,
      a.period.map(_.start),
      a.period.map(_.end),
      a.filter,
      Coverage.Reason.list(a.reasons)
    )

  final case class Patch(
      title: Option[Title] = None,
      summary: Option[SummaryText] = None,
      body: Option[Body] = None,
      append: Option[Patch.Append] = None,
      section: Option[Section] = None,
      tags: Option[Patch.TagEdit] = None,
      regions: Option[List[Regions]] = None,
      period: Option[Span] = None,
      kind: Option[Kind] = None,
      ifUpdatedAt: Option[UpdatedAt] = None,
      filter: Option[Coverage.Filter] = None,
      reasons: List[Coverage.Reason] = Nil,
      critiqueReasons: List[CritiqueReason] = Nil
  ) derives CanEqual:
    def onlyCritiques: Boolean =
      critiqueReasons.nonEmpty && this
        .modify(_.critiqueReasons)
        .setTo(Nil)
        .modify(_.ifUpdatedAt)
        .setTo(None) == Patch()

  object Patch:
    type Append = Append.T
    object Append extends Newtype[String, Pure]

    final case class TagEdit(add: List[Tags] = Nil, remove: List[Tags] = Nil, replace: Option[List[Tags]] = None):
      def applyTo(current: List[Tags]): List[Tags] =
        val removed = remove.toSet
        (replace.getOrElse(current).filterNot(removed) ++ add.filterNot(removed)).distinct

  def applyPut(slug: domain.research.Slug, p: Put): Either[Problem, Article] =
    for
      s <- Slug.read(slug)
      k <- Kind.read(p.kind)
      title <- p.title.trimmed.toRight(Problem.Invalid.Missing.here(Problem.Field("title")))
      period <- periodOf(p.periodStart, p.periodEnd)
      summary <- SummaryText.read(p.summary)
      filter <- p.filter.fold[Either[Problem, Option[Coverage.Filter]]](Right(None))(
        Coverage.Filter.normalise(_, library.Source.Status.values.toList)
      )
      reasons <- Coverage.Reason.merge(Map.empty, p.reasons)
    yield Article(
      slug = s,
      title = title,
      kind = k,
      body = p.body.withoutGenerated,
      summary = summary.orElse(p.body.lede),
      tags = Tags.tidy(p.tags),
      regions = Regions.tidy(p.regions),
      period = period,
      filter = filter,
      reasons = reasons
    )

  private def periodOf(start: Option[Year], end: Option[Year]): Either[Problem, Option[Period]] =
    (start, end) match
      case (Some(a), Some(b)) =>
        Period
          .from(a, b)
          .map(Some(_))
          .left
          .map(_ =>
            Problem.Invalid.Inconsistent.here(
              NonEmptyVector.of(Problem.Field("periodStart"), Problem.Field("periodEnd")),
              Problem.Invalid.Exclusion.Ordered
            )
          )
      case (None, None) => Right(None)
      case _            =>
        Left(
          Problem.Invalid.Inconsistent.here(
            NonEmptyVector.of(Problem.Field("periodStart"), Problem.Field("periodEnd")),
            Problem.Invalid.Exclusion.Together
          )
        )
