package com.histmersion
package api.research.agents

import api.research.articles.{Article, Draft, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Validator
import sttp.tapir.Schema.annotations.{description, validate}

object ResearchToolInput:
  type Op = Op.T
  object Op extends Newtype[String, Pure]

  final case class GetArticle(
      @description("The article's slug (lowercase, e.g. steppe_hypothesis)")
      slug: Slug,
      @description("Comma-separated parts to return: body,summary,coverage,cited,backlinks (default: all)")
      parts: Option[Article.Parts]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @description("One change to the article body")
  final case class EditAnswer(
      @description("replace | insertAfter | insertBefore | delete")
      @validate(Validator.enumeration(List(Op("replace"), Op("insertAfter"), Op("insertBefore"), Op("delete"))))
      op: Op,
      @description(
        "Text copied EXACTLY from the current body (a sentence, or enough words to occur only once); edits apply in order, so an anchor is looked up in the text the earlier edits produced"
      )
      anchor: Draft.Anchor,
      @description(
        "replace: the new text; insertAfter/insertBefore: the text to insert, verbatim (start it with a blank line to add a paragraph); delete: null"
      )
      text: Option[Draft.Passage]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class CheckEdits(
      @description("The article's slug")
      slug: Slug,
      @description("Edits to the current stored body, applied in order")
      edits: Option[Vector[EditAnswer]],
      @description("Instead of edits: a whole draft body")
      body: Option[Article.Body],
      @description(
        "Check the section set of this kind instead of the article's (index = none, for a fragment to be appended)"
      )
      kind: Option[Article.Kind]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class ArticleCoverage(
      @description("The article's slug")
      slug: Slug
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
