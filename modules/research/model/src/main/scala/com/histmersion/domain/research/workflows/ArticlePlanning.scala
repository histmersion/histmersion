package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.automation.subjects.{Goal, OpenWork, Proposal, Subject}
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec

object ArticlePlanning:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[workflows] def number(count: Count): Int = unwrap(count)
    private[workflows] def atLeastOne(count: Count): Count = carry(unwrap(count).max(1))

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    private[workflows] def fraction(share: Share): Double = unwrap(share)
    private[workflows] def bounded(share: Share): Share = carry(unwrap(share).max(0.0).min(1.0))
    private[workflows] def of(value: Double): Share = carry(value)

  final case class ArticleAnswer(
      slug: Text,
      title: Text,
      kind: Option[Text],
      query: Option[Text],
      topics: Vector[Text],
      tags: Vector[Text],
      why: Text
  ) derives CanEqual

  final case class Answer(rationale: Text, articles: Vector[ArticleAnswer]) derives CanEqual

  final case class Limits private (minSources: Count, maxOverlap: Share, maxArticles: Count) derives CanEqual

  object Limits:
    def bounded(minSources: Count, maxOverlap: Share, maxArticles: Count): Limits =
      Limits(
        minSources = Count.atLeastOne(minSources),
        maxOverlap = Share.bounded(maxOverlap),
        maxArticles = Count.atLeastOne(maxArticles)
      )

  final case class Candidate(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind.Word,
      filter: Article.Filter,
      why: OpenWork.Text
  ) derives CanEqual

  final case class Existing(
      slug: Slug,
      title: Article.Title,
      filter: Option[Article.Filter],
      cited: Vector[Citekey]
  ) derives CanEqual

  final case class Reach(hits: Count, sources: Set[Citekey]) derives CanEqual

  def checked(
      answer: Answer,
      maxArticles: Count,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, (Vector[Candidate], Vector[OpenWork.Issue])] =
    @tailrec
    def loop(
        rest: List[ArticleAnswer],
        kept: Vector[Candidate],
        problems: Vector[String],
        dropped: Vector[OpenWork.Issue]
    ): (Vector[Candidate], Vector[String], Vector[OpenWork.Issue]) = rest match
      case Nil           => (kept, problems, dropped)
      case asked :: tail =>
        Words.candidate(asked) match
          case Left(problem)                                     => loop(tail, kept, problems :+ problem, dropped)
          case Right(found) if kept.exists(_.slug == found.slug) =>
            loop(tail, kept, problems, dropped :+ Words.answered(Words.once(found.slug)))
          case Right(found) => loop(tail, kept :+ found, problems, dropped)
    val (kept, found, dropped) = loop(answer.articles.toList, Vector.empty, Vector.empty, Vector.empty)
    val cap = Count.number(maxArticles)
    val problems = found ++
      Option.when(kept.size > cap)(s"${kept.size} articles: propose at most $cap").toVector ++
      Option.when(answer.articles.isEmpty)("propose at least one article").toVector ++
      Option.when(Words.blank(answer.rationale))("give the plan's rationale").toVector
    if problems.nonEmpty && round == RunSteps.Round.More then Left(Words.feedback(problems))
    else Right((kept.take(cap), dropped ++ problems.map(Words.unproposed)))

  def overlap(mine: Set[Citekey], theirs: Set[Citekey]): Share =
    Share.of(if mine.isEmpty then 0.0 else mine.count(theirs).toDouble / mine.size)

  def verified(
      goal: Goal.Slug,
      rationale: Text,
      candidates: Vector[Candidate],
      dropped: Vector[OpenWork.Issue],
      free: Slug -> Boolean,
      reach: Article.Filter -> Reach,
      existing: Vector[(Slug, Set[Citekey])],
      limits: Limits
  ): Proposal.Planned =
    @tailrec
    def loop(
        rest: List[Candidate],
        kept: Vector[(Proposal.Article, Slug, Set[Citekey])],
        refused: Vector[OpenWork.Issue]
    ): Proposal.Planned = rest match
      case Nil =>
        Proposal.Planned(
          goal = Subject.lift.carried(goal),
          rationale = Words.open(Words.trimmed(rationale)),
          articles = kept.map(_._1),
          dropped = dropped ++ refused
        )
      case candidate :: tail =>
        if !free(candidate.slug) then loop(tail, kept, refused :+ Words.refused(Words.taken(candidate.slug)))
        else
          val found = reach(candidate.filter)
          val against = existing ++ kept.map((_, slug, sources) => (slug, sources))
          val worst = against
            .map((slug, theirs) => (slug, overlap(mine = found.sources, theirs = theirs)))
            .maxByOption((_, share) => Share.fraction(share))
          if Count.number(found.hits) < Count.number(limits.minSources) then
            loop(
              tail,
              kept,
              refused :+ Words.refused(Words.few(candidate, hits = found.hits, least = limits.minSources))
            )
          else
            worst match
              case Some((other, share)) if Share.fraction(share) >= Share.fraction(limits.maxOverlap) =>
                loop(
                  tail,
                  kept,
                  refused :+ Words.refused(
                    Words.overlapping(slug = candidate.slug, share = share, other = other, most = limits.maxOverlap)
                  )
                )
              case shared =>
                loop(
                  tail,
                  kept :+ (Words.proposed(candidate, found.hits, shared), candidate.slug, found.sources),
                  refused
                )
    loop(candidates.toList, Vector.empty, Vector.empty)

  def selection(filter: Article.Filter): Proposal.Selection =
    Proposal.Selection(
      query = filter.query.map(OpenWork.Text.lift.carried(_)),
      topics = filter.topics.map(OpenWork.Text.lift.carried(_)),
      tags = filter.tags.map(OpenWork.Text.lift.carried(_)),
      status = filter.status.map(OpenWork.Text.lift.carried(_)),
      places = filter.places.map(OpenWork.Text.lift.carried(_)),
      authors = filter.authors.map(OpenWork.Text.lift.carried(_)),
      from = None,
      to = None,
      extraQueries = filter.extraQueries.map(OpenWork.Text.lift.carried(_))
    )

  def filter(selection: Proposal.Selection): Article.Filter =
    Article.Filter(
      query = selection.query.map(Article.Filter.Query.lift.carried(_)),
      topics = selection.topics.map(Article.Filter.Topic.lift.carried(_)),
      tags = selection.tags.map(Article.Tag.lift.carried(_)),
      status = selection.status.map(Article.Filter.Status.lift.carried(_)),
      places = selection.places.map(Article.Filter.Place.lift.carried(_)),
      authors = selection.authors.map(Article.Filter.Author.lift.carried(_)),
      from = None,
      to = None,
      extraQueries = selection.extraQueries.map(Article.Filter.Query.lift.carried(_))
    )

  final case class Corpus(
      free: Slug -> Boolean,
      reach: Article.Filter -> Reach,
      existing: Vector[(Slug, Set[Citekey])]
  )

  def planned(
      answer: Answer,
      goal: Goal.Slug,
      limits: Limits,
      round: RunSteps.Round,
      corpus: Corpus
  ): Either[RunSteps.Feedback, Proposal.Planned] =
    checked(answer, limits.maxArticles, round) match
      case Left(feedback)               => Left(feedback)
      case Right((candidates, dropped)) =>
        val plan = verified(
          goal,
          answer.rationale,
          candidates,
          dropped,
          corpus.free,
          corpus.reach,
          corpus.existing,
          limits
        )
        if plan.articles.isEmpty && round == RunSteps.Round.More then Left(nothing(plan)) else Right(plan)

  def nothing(plan: Proposal.Planned): RunSteps.Feedback =
    Words.feedback(plan.dropped.take(12).map(Words.text) :+ "no proposed article passed the checks")

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))

    private[ArticlePlanning] def open(value: String): OpenWork.Text = OpenWork.Text.lift.carried(carry(value))
    private[ArticlePlanning] def text(issue: OpenWork.Issue): String = raw(issue.text)
    private[ArticlePlanning] def trimmed(text: Text): String = raw(text).trim
    private[ArticlePlanning] def blank(text: Text): Boolean = Option(text).forall(raw(_).trim.isEmpty)
    private def issue(kind: OpenWork.Text, said: String): OpenWork.Issue =
      OpenWork.Issue(group = open("Content"), kind = kind, text = open(said), actor = OpenWork.Actor.Owner)
    private[ArticlePlanning] def answered(said: String): OpenWork.Issue = issue(open("Answer"), said)
    private[ArticlePlanning] def unproposed(said: String): OpenWork.Issue = issue(open("NotProposed"), said)
    private[ArticlePlanning] def refused(said: String): OpenWork.Issue = issue(open("Proposal"), said)
    private[ArticlePlanning] def feedback(problems: Vector[String]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(problems.mkString("; ")))
    private[ArticlePlanning] def once(slug: Slug): String = s"'${raw(slug)}' is proposed twice; kept once"
    private[ArticlePlanning] def taken(slug: Slug): String =
      s"'${raw(slug)}': the slug is taken by an article or a planned one"
    private[ArticlePlanning] def few(candidate: Candidate, hits: Count, least: Count): String =
      s"'${raw(candidate.slug)}': its filter ${line(candidate.filter)} returns ${Count.number(hits)} sources, " +
        s"fewer than ${Count.number(least)}"
    private[ArticlePlanning] def overlapping(slug: Slug, share: Share, other: Slug, most: Share): String =
      s"'${raw(slug)}': ${percent(share)}% of its sources are [[${raw(other)}]]'s, " +
        s"at least the ${percent(most)}% allowed"
    private def percent(share: Share): String = (Share.fraction(share) * 100).round.toString
    private def line(filter: Article.Filter): String =
      Vector(
        filter.query.map(query => s"\"${raw(query)}\""),
        Option.when(filter.topics.nonEmpty)(s"topics ${filter.topics.map(raw(_)).mkString(", ")}"),
        Option.when(filter.tags.nonEmpty)(s"tags ${filter.tags.map(raw(_)).mkString(", ")}")
      ).flatten.mkString(" · ")

    private[ArticlePlanning] def proposed(
        candidate: Candidate,
        hits: Count,
        shared: Option[(Slug, Share)]
    ): Proposal.Article =
      Proposal.Article(
        slug = Subject.lift.carried(candidate.slug),
        title = OpenWork.Text.lift.carried(candidate.title),
        kind = OpenWork.Text.lift.carried(candidate.kind),
        filter = selection(candidate.filter),
        why = candidate.why,
        hits = OpenWork.Number.lift.carried(hits),
        overlap = Proposal.Ratio.lift.carried(shared.fold(Share.of(0.0))(_._2)),
        overlapWith =
          shared.filter((_, share) => Share.fraction(share) > 0).map((slug, _) => Subject.lift.carried(slug))
      )

    private[ArticlePlanning] def candidate(asked: ArticleAnswer): Either[String, Candidate] =
      val named = Option(asked.slug).fold("")(raw(_).trim)
      for
        slug <- Slug
          .parsed(Slug.Asked.lift.carried(carry(named)))
          .left
          .map(_ => s"article '$named': the slug is not lower-case letters, digits, '-', '_' or '.'")
        title <- Option(asked.title)
          .map(raw(_).trim)
          .filter(_.nonEmpty)
          .toRight(s"article '${raw(slug)}': give its title")
        word = asked.kind.map(raw(_).trim).filter(_.nonEmpty).getOrElse("concept").toLowerCase(Locale.ROOT)
        kind = Article.Kind.Word.lift.carried(carry(word))
        _ <- Article.Kind.written(kind).left.map(_ => s"article '${raw(slug)}': kind '$word' is not one of the kinds")
        filter <- Article.Filter
          .normalised(
            Article.Filter(
              query = asked.query.map(query => Article.Filter.Query.lift.carried(query)),
              topics = asked.topics.map(topic => Article.Filter.Topic.lift.carried(topic)),
              tags = asked.tags.map(tag => Article.Tag.lift.carried(tag)),
              status = Vector.empty,
              places = Vector.empty,
              authors = Vector.empty,
              from = None,
              to = None,
              extraQueries = Vector.empty
            )
          )
          .left
          .map(_ => s"article '${raw(slug)}': its filter does not read")
          .flatMap(_.toRight(s"article '${raw(slug)}': give a query, topics or tags"))
      yield Candidate(
        slug = slug,
        title = Article.Title.lift.carried(carry(title)),
        kind = kind,
        filter = filter,
        why = open(Option(asked.why).fold("")(raw(_).trim))
      )
