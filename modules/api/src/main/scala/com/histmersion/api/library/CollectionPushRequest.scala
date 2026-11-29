package com.histmersion
package api.library
import com.histmersion.api.given
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema
import com.histmersion.api.json.NewtypeCodecs.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.json.TwoStates

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final case class CollectionPushRequest(
    citekey: Citekey,
    replace: CollectionPushRequest.Replace = CollectionPushRequest.Replace.Keep
) derives JsonCodec,
      KindlingsSchema,
      api.json.Schema

object CollectionPushRequest:
  enum Replace derives CanEqual:
    case Replace, Keep
  object Replace extends TwoStates[Replace]:
    extension (replace: Replace) def replace: Boolean = replace == Replace
