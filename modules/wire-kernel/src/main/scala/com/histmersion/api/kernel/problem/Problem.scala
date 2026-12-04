package com.histmersion.api.kernel.problem

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Problem(group: Problem.Group, `case`: Problem.Case, text: Problem.Text)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Problem:
  type Group = Group.T
  object Group extends Newtype[String, Pure]

  type Case = Case.T
  object Case extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]
