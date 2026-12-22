package com.histmersion
package api.research.workflows

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

@encodedName("FilterAnswer")
final case class FilterAnswer(
    @description("Why these sources are the article's, in one or two sentences") rationale: FilterAnswer.Text,
    @description("Free text every source must match (search syntax: words AND-ed, \"a phrase\"); null for none")
    query: Option[FilterAnswer.Text],
    @description("Topics every source must have, from the corpus vocabulary (facets)") topics: Vector[
      FilterAnswer.Text
    ],
    @description("Tags every source must have, from the corpus vocabulary (facets)") tags: Vector[FilterAnswer.Text],
    @description("Further free-text searches worth reporting in the Method note; not part of the set")
    extraQueries: Vector[FilterAnswer.Text]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object FilterAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]
