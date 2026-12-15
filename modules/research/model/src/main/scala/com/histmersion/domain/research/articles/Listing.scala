package com.histmersion
package domain.research.articles

import domain.automation.subjects.Goal
import domain.kernel.paging.Paging
import domain.kernel.time.Period
import domain.library.Citekey
import domain.library.search.Filter
import kernel.{Newtype, Words}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Listing(rows: Vector[Listing.Row], total: Paging.Total, kinds: Vector[Listing.Tally])

object Listing:
  final case class Row(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind,
      summary: Option[Article.Summary],
      tags: Vector[Article.Tag],
      regions: Vector[Article.Region],
      period: Option[Period],
      updated: Article.Time
  )

  object Row:
    def of(article: Article): Row =
      Row(
        slug = article.slug,
        title = article.title,
        kind = article.kind,
        summary = article.summary,
        tags = article.tags,
        regions = article.regions,
        period = article.period,
        updated = article.updated
      )

  type Token = Token.T
  object Token extends Newtype[String, Pure]:
    private[articles] def split(raw: String): Vector[Token] =
      raw.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+").toVector.filter(_.nonEmpty).map(carry)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def stated(text: Text): Option[Text] = Option(unwrap(text).trim).filter(_.nonEmpty).map(carry)

    private def joiners: Set[String] = Set("or", "and")

    extension (text: Text)
      def terms: Vector[Token] =
        unwrap(text)
          .split("\\s+")
          .toVector
          .map(_.replace("\"", "").trim)
          .filterNot(term => term.isEmpty || term.startsWith("-") || joiners.contains(term.toLowerCase(Locale.ROOT)))
          .flatMap(Token.split)

      private[articles] def matches(article: Article): Boolean =
        val words = terms
        val tokens = (Article.Title.tokens(article.title) ++ article.summary.toVector.flatMap(Article.Summary.tokens) ++
          Article.Body.tokens(article.body)).toSet
        (words.nonEmpty && words.forall(tokens.contains)) ||
        Words.whole(text).found(Vector(article.title))(title => Vector(Words.text(title))).nonEmpty

      private[articles] def rank(article: Article): Rank =
        val words = terms.toSet
        def counted(tokens: Vector[Token]): Int = tokens.count(words.contains)
        Rank.weighted(
          title = counted(Article.Title.tokens(article.title)),
          summary = article.summary.fold(0)(summary => counted(Article.Summary.tokens(summary))),
          body = counted(Article.Body.tokens(article.body))
        )

  type Rank = Rank.T
  object Rank extends Newtype[Double, Pure]:
    private[articles] def weighted(title: Int, summary: Int, body: Int): Rank =
      carry((10 * title + 4 * summary + 2 * body) / 10.0)

    private[articles] def none: Rank = carry(0.0)

  type TitlePart = TitlePart.T
  object TitlePart extends Newtype[String, Pure]:
    def stated(part: TitlePart): Option[TitlePart] = Option(unwrap(part).trim).filter(_.nonEmpty).map(carry)

    extension (part: TitlePart)
      private[articles] def matches(title: Article.Title): Boolean =
        Words.whole(part).found(Vector(title))(found => Vector(Words.text(found))).nonEmpty

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[articles] def counted(rows: Int): Count = carry(rows)

  final case class Tally(kind: Article.Kind, count: Count)

  object Tally:
    def ordered(tallies: Vector[Tally]): Vector[Tally] =
      tallies.sortBy(tally => Article.Kind.word(tally.kind)).sortBy(_.count)(using Ordering[Count].reverse)

    def of(kinds: Vector[Article.Kind]): Vector[Tally] =
      ordered(kinds.distinct.map(kind => Tally(kind, Count.counted(kinds.count(_ == kind)))))

  def kind(word: Article.Kind.Word): Option[Article.Kind] = Article.Kind.Word.asked(word).flatMap(Article.Kind.of)

  final case class Asked(
      kind: Option[Article.Kind],
      text: Option[Text],
      title: Option[TitlePart],
      sources: Filter,
      goal: Option[Goal.Slug],
      page: Paging
  ):
    def query(citing: Option[Set[Citekey]]): Query =
      Query(kind = kind, text = text, title = title, citing = citing, page = page)

  final case class Query(
      kind: Option[Article.Kind],
      text: Option[Text],
      title: Option[TitlePart],
      citing: Option[Set[Citekey]],
      page: Paging
  ):
    private[articles] def selects(article: Article, cited: Vector[Citekey]): Boolean =
      kind.forall(wanted =>
        Article.Kind.Word.asked(Article.Kind.word(wanted)) == Article.Kind.Word.asked(Article.Kind.word(article.kind))
      ) &&
        title.forall(_.matches(article.title)) &&
        text.forall(_.matches(article)) &&
        citing.forall(members => cited.exists(members.contains))

    def ranked(article: Article): Ranked = Ranked(article, text.fold(Rank.none)(_.rank(article)))

    def ordering: Ordering[Ranked] =
      val titled = Ordering.by[Ranked, Article.Title](_.article.title)(using Article.Title.listed)
      val slugged = Ordering.by[Ranked, Slug](_.article.slug)
      text match
        case Some(_) => Ordering.by[Ranked, Rank](_.rank)(using Ordering[Rank].reverse).orElse(titled).orElse(slugged)
        case None    =>
          Ordering
            .by[Ranked, Article.Kind.Word](ranked => Article.Kind.word(ranked.article.kind))
            .orElse(titled)
            .orElse(slugged)

  final case class Ranked(article: Article, rank: Rank)
