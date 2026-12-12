package com.histmersion.domain.library.acquisition

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Wikirefs(
    article: Wikirefs.Page,
    url: Work.Written,
    dois: Vector[Work.Doi],
    arxiv: Vector[Work.ArxivId],
    known: Vector[Work.Doi]
)

object Wikirefs:
  type Page = Page.T
  object Page extends Newtype[String, Pure]:
    def of(url: Work.Written): Option[Page] =
      val text = url.text.trim.stripSuffix("/")
      Option(if text.contains("/wiki/") then text.split("/wiki/").last else text)
        .map(_.split("[?#]").headOption.getOrElse(""))
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(carry)

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class Article(title: Option[Page], text: Text)

  def cited(article: Article, asked: Page, url: Work.Written, held: Set[Work.Doi]): Wikirefs =
    val written: Work.Written = Work.Written.lift.carried(article.text)
    val dois = Work.Doi.within(written).distinct.sorted
    Wikirefs(
      article = article.title.getOrElse(asked),
      url = url,
      dois = dois,
      arxiv = Work.ArxivId.within(written).distinct.sorted,
      known = dois.filter(held.contains)
    )
