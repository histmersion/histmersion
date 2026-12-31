package com.histmersion
package server.views

import api.kernel.Html
import api.kernel.Html.html
import api.kernel.style.Class
import api.library.Citekey as WireCitekey
import api.library.sources.Source as WireSource
import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.problem.Problems
import domain.library.LibraryControllers
import domain.library.page.{Linked, SourcePage}
import domain.library.sources.SourceService
import domain.research.articles.{Article, ArticleService, Slug}
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.regex.Matcher

import scala.util.matching.Regex

final case class ArticleLinks(found: Map[Article.Target, ArticleLinks.Target]):
  def numbering(body: Article.Body): Map[WireCitekey, ArticleLinks.Number] =
    body.targets
      .flatMap(target => found.get(target).collect { case ArticleLinks.Target.Source(source) => source.citekey })
      .distinct
      .zipWithIndex
      .map((citekey, index) => citekey -> ArticleLinks.Number.at(index))
      .toMap

  def rewritten(body: Article.Body, numbers: Map[WireCitekey, ArticleLinks.Number]): Article.Body =
    Article.Body.lift.carried(
      ArticleLinks.Text.of(
        ArticleLinks.link.replaceAllIn(
          body.shown,
          matched =>
            val replaced = for
              raw <- Option(matched.group(2))
              if Option(matched.group(1)).forall(_.isEmpty)
              target <- ArticleLinks.target(raw)
            yield
              val own = raw.indexOf('|') match
                case -1    => None
                case split => Some(raw.drop(split + 1).trim).filter(_.nonEmpty)
              val label = SourcePage.Label.lift.carried(
                ArticleLinks.Text.of(
                  own.getOrElse(raw.takeWhile(char => char != '|' && char != '#').trim.replace('_', ' '))
                )
              )
              found.get(target) match
                case Some(ArticleLinks.Target.Source(source)) =>
                  val shown = own.fold(SourcePage.readable(source))(text =>
                    SourcePage.Label.lift.carried(ArticleLinks.Text.of(text))
                  )
                  SourcePage.sourceLink(source, shown) ++ numbers.get(source.citekey).fold(Html.empty)(_.anchor)
                case Some(ArticleLinks.Target.Article(slug, title)) =>
                  SourcePage.articleLink(
                    Linked.Slug.lift.carried(slug),
                    SourcePage.Label.lift.carried(ArticleLinks.Text.of(own.getOrElse(title.shown)))
                  )
                case None => SourcePage.dangling(label)
            Matcher.quoteReplacement(replaced.fold(matched.matched)(_.markup))
        )
      )
    )

object ArticleLinks:
  enum Target derives CanEqual:
    case Source(source: WireSource.Detail)
    case Article(slug: WireSlug, title: WireArticle.Title)

  type Number = Number.T
  object Number extends Newtype[Int, Pure]:
    private[views] def at(index: Int): Number = carry(index + 1)
    extension (number: Number)
      def anchor: Html =
        html"""<sup${Html.classes(Class.CiteNum)}><a${Html.classes(
            Class.CiteJump
          )} href="#cite-${number.shown}">[${number.shown}]</a></sup>"""

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[views] def of(text: String): Text = carry(text)

  private def link: Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r

  private def target(raw: String): Option[Article.Target] =
    val name = raw.takeWhile(char => char != '|' && char != '#').trim.toLowerCase(Locale.ROOT)
    Option.when("[a-z0-9][a-z0-9_.-]*".r.matches(name))(Article.Target.lift.carried(Text.of(name)))

  def read(
      targets: Vector[Article.Target],
      sources: SourceService,
      articles: ArticleService
  ): Either[Problems, ArticleLinks] =
    val names = targets.flatMap(target => target.citekey.map(target -> _)).toMap
    for
      linked <- sources.linked(names.values.toSet)
      known <- sources.known(linked.values.toSet, Set.empty)
      sourced = known.sources.map(source => source.citekey -> LibraryControllers.wire(source, None)).toMap
      resolved = names.flatMap((target, name) => linked.get(name).flatMap(sourced.get).map(target -> _))
      slugs = targets
        .filterNot(resolved.contains)
        .flatMap(target => Slug.lift.parsed(target).toOption.map(target -> _))
        .toMap
      written <- articles.known(slugs.values.toSet, Set.empty)
    yield
      val titled = written.articles.map(article => article.slug -> article).toMap
      ArticleLinks(
        resolved.map((target, source) => target -> Target.Source(source)) ++
          slugs.flatMap((target, slug) =>
            titled
              .get(written.aliases.getOrElse(slug, slug))
              .map(article =>
                target -> Target
                  .Article(WireSlug.lift.carried(article.slug), WireArticle.Title.lift.carried(article.title))
              )
          )
      )
