package com.histmersion
package server.views

import api.kernel.Html
import api.kernel.Html.html
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.Citekey
import api.research.articles.{Article as WireArticle, Backlink, Coverage, Review}
import domain.library.page.{Linked, SourcePage}
import domain.library.sources.Source
import domain.research.articles.Article
import kernel.boundary.markdown.MarkdownHtml
import kernel.boundary.text.Show.shown

import scala.util.matching.Regex

final case class ArticlePage(shown: WireArticle.Shown, review: Option[Review]):
  def targets: Vector[Article.Target] =
    (Article.Body.lift.carried(shown.article.body).targets ++
      shown.coverage.toVector.flatMap(covered => Article.Body.lift.carried(Coverage.sections(covered)).targets) ++
      shown.sourcesCited.map(cited => Article.Target.lift.carried(cited.citekey))).distinct

  def drawn(links: ArticleLinks, markdown: MarkdownHtml, resolver: Source.Doi.Resolver): Html =
    val row = shown.article
    val body0 = row.body.shown.trim
    val heading =
      body0.linesIterator.nextOption().map(_.trim).filter(_.startsWith("# ")).map(_.drop(2).trim).filter(_.nonEmpty)
    val body1 = if heading.isDefined then body0.linesIterator.drop(1).mkString("\n") else body0
    val body = if shown.sourcesCited.isEmpty then body1
    else WireArticle.Body.withoutSources(WireArticle.Body.lift.carried(ArticleLinks.Text.of(body1))).shown
    val (argument, unused) = ArticlePage.notUsed.findFirstMatchIn(body) match
      case None        => (body, "")
      case Some(found) => (body.take(found.start), body.drop(found.start))
    val numbers = links.numbering(Article.Body.lift.carried(ArticleLinks.Text.of(argument)))
    val generated = shown.coverage.fold("")(covered => "\n\n" + Coverage.sections(covered).shown)
    val prose = markdown.html(
      Article.Body.joined(
        Vector(
          links.rewritten(Article.Body.lift.carried(ArticleLinks.Text.of(argument)), numbers),
          links.rewritten(Article.Body.lift.carried(ArticleLinks.Text.of(unused + generated)), Map.empty)
        )
      )
    )
    val meta = Vector(
      html"${row.kind.shown.trim.replace('_', ' ')}",
      SourcePage.Chip.Place.all(row.regions),
      html"${Year.span(start = row.periodStart, end = row.periodEnd)}",
      SourcePage.Chip.Tag.all(row.tags)
    ).filter(_.markup.nonEmpty)
    Html.joined(
      Vector(
        html"<h1>${heading.getOrElse(row.title.shown)}</h1>",
        if meta.isEmpty then Html.empty
        else html"""<p${Html.classes(Class.ArticleMetaLine)}>${Html.joined(meta, html" · ")}</p>""",
        review.fold(Html.empty)(found => ArticleReview(found).line),
        ArticleNotice(shown.formatting, row.slug).drawn,
        html"""<div${Html.classes(Class.Reading)}>$prose</div>""",
        backlinks,
        cited(numbers, links, resolver),
        review.fold(Html.empty)(found => ArticleReview(found).history)
      ),
      Html.empty
    )

  private def backlinks: Html =
    if shown.backlinks.isEmpty then Html.empty
    else
      val items = shown.backlinks.map { backlink =>
        val label =
          if backlink.title.shown.trim.nonEmpty then SourcePage.Label.lift.carried(backlink.title)
          else SourcePage.Label.lift.carried(ArticleLinks.Text.of(backlink.id.shown.replace('_', ' ')))
        val link = backlink.kind match
          case Backlink.Referrer.Source =>
            html"""<a${Html.classes(
                Class.SrcRef
              )} data-ck="${backlink.id.shown}" href="/source/${backlink.id.shown}">${label.shown}</a>"""
          case Backlink.Referrer.Article => SourcePage.articleLink(Linked.Slug.lift.carried(backlink.id), label)
        html"<li>$link</li>"
      }
      html"""<h2>Backlinks (${items.size.toString})</h2><ul${Html
          .classes(Class.Backlinks)}>${Html.joined(items, Html.empty)}</ul>"""

  private def cited(
      numbers: Map[Citekey, ArticleLinks.Number],
      links: ArticleLinks,
      resolver: Source.Doi.Resolver
  ): Html =
    val byKey = shown.sourcesCited.map(cited => cited.citekey -> cited).toMap
    val sourced = links.found.values.collect { case ArticleLinks.Target.Source(source) =>
      source.citekey -> source
    }.toMap
    val numbered = numbers.toVector.sortBy(_._2).flatMap { (citekey, number) =>
      byKey
        .get(citekey)
        .orElse(
          sourced
            .get(citekey)
            .map(source =>
              WireArticle.Cited(
                citekey = source.citekey,
                title = Some(source.title),
                year = source.year,
                status = Some(source.status),
                authors = source.authors,
                doi = source.doi
              )
            )
        )
        .map(cited => Some(number) -> cited)
    }
    val rest = shown.sourcesCited.filterNot(cited => numbers.contains(cited.citekey)).sortBy(_.citekey).map(None -> _)
    val items = (numbered ++ rest).map { (number, cited) =>
      val id = number.fold(Html.empty)(number => html""" id="cite-${number.shown}"""")
      val entry = sourced.get(cited.citekey) match
        case Some(source) =>
          val status = cited.status.fold(Html.empty)(status => html" " ++ SourcePage.status(status))
          val byline =
            if source.authors.exists(_.shown.trim.nonEmpty) then
              val readable = SourcePage.readable(source).shown
              if source.year.isEmpty then readable.stripSuffix(" n.d.") else readable
            else source.year.fold(source.title.shown)(_.shown)
          val label = SourcePage.Label.lift.carried(ArticleLinks.Text.of(byline))
          SourcePage.sourceLink(source, label) ++ html" <i>${source.title.shown}</i>" ++ status ++
            html""" <span${Html.classes(Class.Ident)}>${SourcePage.identifier(source, resolver)}</span>"""
        case None =>
          SourcePage.dangling(SourcePage.Label.lift.carried(cited.citekey)) ++
            html""" <span${Html.classes(Class.Muted)}>not in the corpus</span>"""
      html"<li$id>$entry</li>"
    }
    if items.isEmpty then Html.empty
    else
      html"""<h2 id="sources-cited">Sources cited (${items.size.toString})</h2><ol${Html.classes(
          Class.SourcesCited
        )}>${Html.joined(items, Html.empty)}</ol>"""

object ArticlePage:
  private def notUsed: Regex = """(?im)^#{1,6}\s*not used\b.*$""".r
