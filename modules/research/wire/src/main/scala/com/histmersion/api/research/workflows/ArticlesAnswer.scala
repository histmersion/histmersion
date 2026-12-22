package com.histmersion
package api.research.workflows

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

object ArticlesAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  @encodedName("ArticleAnswer")
  final case class Article(
      @description("A new lower-case slug for the article (letters, digits, '-', '_'), not one that exists") slug: Text,
      @description("The article's title") title: Text,
      @description("concept | myth | culture | region | timeline (null: concept)") kind: Option[Text],
      @description("Free text the article's sources must match; null for none") query: Option[Text],
      @description("Topics every source must have, from the corpus vocabulary (facets)") topics: Vector[Text],
      @description("Tags every source must have, from the corpus vocabulary (facets)") tags: Vector[Text],
      @description("What the article would establish that the area's articles do not, in one sentence") why: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ArticlesAnswer")
  final case class Plan(
      @description("How the articles cover the research area and what they leave open, in two or three sentences")
      rationale: Text,
      @description("The new articles, the most needed first") articles: Vector[Article]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
