package com.histmersion
package api.exchange
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import sttp.tapir.Schema

import com.histmersion.api.WireEnumValues
import com.histmersion.api.WireEnum
import com.histmersion.api.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum MergeJobState derives CanEqual:
  case Running, Done, Failed, Interrupted

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
object MergeJobState:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  given WireEnumValues[MergeJobState]:
    def all: Array[MergeJobState] = values
    def wire(e: MergeJobState): WireEnumValues.Wire =
      WireEnumValues.Wire.ofName(e)
    def fromWire(s: WireEnumValues.Wire): Option[MergeJobState] =
      values.find(s.trimmed.spells(_))
  given JsonValueCodec[MergeJobState] = WireEnum.codec
  given Schema[MergeJobState] = WireEnum.schema
