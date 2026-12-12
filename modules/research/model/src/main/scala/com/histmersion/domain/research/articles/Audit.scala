package com.histmersion
package domain.research.articles

import domain.library.Citekey
import domain.library.citations.Cited
import domain.library.formatting.Format
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Audit(rule: Audit.Rule, items: Vector[Audit.Item]) derives CanEqual

object Audit:
  enum Rule derives CanEqual:
    case DanglingArticleLinks, ArticleFiller, ArticleUncitedParagraph, ArticleThinSummary, ArticleCritiquePairing,
      ArticleMarkdown

    def fix: Option[Fix] = this match
      case ArticleCritiquePairing => Some(Fix(when = When.Named, rank = Rank(80), repair = Repair.CritiquePairing))
      case DanglingArticleLinks | ArticleFiller | ArticleUncitedParagraph | ArticleThinSummary | ArticleMarkdown =>
        None

  object Rule:
    def all: Vector[Rule] = values.toVector

  enum When derives CanEqual:
    case Always, Named

  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

  enum Repair derives CanEqual:
    case CritiquePairing

  final case class Fix(when: When, rank: Rank, repair: Repair) derives CanEqual

  object Fix:
    def chosen(named: Vector[Rule]): Vector[Fix] =
      Rule.all
        .flatMap(rule => rule.fix.filter(fix => fix.when == When.Always || named.contains(rule)))
        .sortBy(_.rank)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[articles] def of(count: Int): Count = carry(count)
    extension (count: Count) private[articles] def size: Int = unwrap(count)

  final case class Item(slug: Slug, detail: Detail) derives CanEqual

  enum Detail derives CanEqual:
    case Dangling(target: Article.Target)
    case Filler(matches: Vector[Draft.Prose])
    case Uncited(paragraphs: Count, first: Draft.Prose)
    case Summarised(lack: Article.Summary.Lack)
    case Unpaired(hit: Pairing.Hit)
    case Formatted(issue: Format.Issue)

  enum Fixed derives CanEqual:
    case Paired(citations: Count, articles: Count)

  final case class Corpus(
      articles: Vector[Article],
      linked: Map[Citekey, Citekey],
      stored: Set[Format.Text],
      edges: Vector[Cited.Graph.Link],
      works: Map[Citekey, Pairing.Work],
      parser: Format.Parser,
      least: Article.Summary.Chars
  ):
    def audited(rule: Rule): Audit =
      val slugs = articles.map(article => Article.Target.lift.carried(article.slug)).toSet
      Audit(rule, articles.flatMap(article => found(rule, article, slugs)))

    def pairing(article: Article): Pairing =
      Pairing.of(article.body, target => target.citekey.flatMap(linked.get), edges, works)

    private def found(rule: Rule, article: Article, slugs: Set[Article.Target]): Vector[Item] =
      def item(detail: Detail): Item = Item(article.slug, detail)
      val prose = Draft.Prose.lift.carried(article.body)
      rule match
        case Rule.DanglingArticleLinks =>
          article.body.targets
            .filterNot(target => slugs.contains(target) || target.citekey.exists(linked.contains))
            .sorted
            .map(target => item(Detail.Dangling(target)))
        case Rule.ArticleFiller =>
          val filler = Draft.Prose.filler(prose)
          Option.when(filler.nonEmpty)(item(Detail.Filler(filler))).toVector
        case Rule.ArticleUncitedParagraph =>
          val uncited = Draft.Prose.unlinked(prose)
          uncited.headOption.map(first => item(Detail.Uncited(Count.of(uncited.size), first))).toVector
        case Rule.ArticleThinSummary =>
          Article.Summary.lacking(article.summary, least).map(lack => item(Detail.Summarised(lack))).toVector
        case Rule.ArticleCritiquePairing => pairing(article).hits.map(hit => item(Detail.Unpaired(hit)))
        case Rule.ArticleMarkdown        =>
          val body = formatted(Format.Text.lift.carried(article.body), Format.Field.Body, Format.Purpose.Article)
          val summary = article.summary.toVector.flatMap(text =>
            formatted(Format.Text.lift.carried(text), Format.Field.Summary, Format.Purpose.Source)
          )
          (body ++ summary).map(issue => item(Detail.Formatted(issue)))

    private def formatted(text: Format.Text, field: Format.Field, purpose: Format.Purpose): Vector[Format.Issue] =
      if Draft.Prose.blankText(Draft.Prose.lift.carried(text)) then Vector.empty
      else
        Format.Text.checked(
          text,
          field,
          parser,
          Format.Context(purpose = purpose, resolved = None, citekeys = Some(stored))
        )
