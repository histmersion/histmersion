package com.histmersion
package api.research.articles

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Audit(rule: Audit.Rule, description: Audit.Description, count: Audit.Count, items: Vector[Audit.Item])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Audit:
  enum Rule derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("dangling-article-links") case DanglingArticleLinks
    @named("article-filler") case ArticleFiller
    @named("article-uncited-paragraph") case ArticleUncitedParagraph
    @named("article-thin-summary") case ArticleThinSummary
    @named("article-critique-pairing") case ArticleCritiquePairing
    @named("article-markdown") case ArticleMarkdown

    def description: Description = this match
      case DanglingArticleLinks =>
        Description(
          "`[[wikilinks]]` in an ARTICLE that resolve to nothing — neither a compiled article slug nor a source citekey (nor a unique short form of one); they render as plain text, so the reader sees a name with no page behind it"
        )
      case ArticleFiller => Description("articles whose body contains banned filler phrases from the writing guide")
      case ArticleUncitedParagraph => Description("article body paragraphs with no [[citekey]] citation")
      case ArticleThinSummary      =>
        Description(
          "article summaries that are missing, a stand-in (\"placeholder\", TODO…) or shorter than 0 characters — the card and the search hit show nothing useful"
        )
      case ArticleCritiquePairing =>
        Description(
          "article paragraphs that cite one side of a disagreement edge (challenges, refutes, updates, superseded_by) and name the other side's author without citing it — the critique is written but the pair stays open; `lint --rule article-critique-pairing --fix` appends the missing citekey where the name points at exactly one work"
        )
      case ArticleMarkdown =>
        Description(
          "article bodies and summaries whose Markdown will not display as written — tables shown as pipes, unpaired ** or `, links that are not links, malformed [[wikilinks]], pasted frontmatter, headings without a space, chatter and placeholders; one line per problem (`histmersion article lint <slug> --fix` repairs the safe ones)"
        )

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  final case class Item(citekey: Slug, detail: Detail) derives KindlingsJsonValueCodec, KindlingsSchema

  type Applied = Applied.T
  object Applied extends Newtype[String, Pure]

  final case class Fixed(applied: Vector[Applied]) derives KindlingsJsonValueCodec, KindlingsSchema
