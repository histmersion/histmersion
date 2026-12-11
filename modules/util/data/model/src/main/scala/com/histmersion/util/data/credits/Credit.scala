package com.histmersion
package util.data.credits

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Credit(
    name: Credit.Name,
    usedFor: Credit.UsedFor,
    licence: Credit.Licence,
    licenceUrl: Option[Credit.Url],
    credit: Credit.Text,
    url: Credit.Url,
    onMap: Credit.OnMap
) derives CanEqual

object Credit:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type UsedFor = UsedFor.T
  object UsedFor extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type OnMap = OnMap.T
  object OnMap extends Newtype[Boolean, Pure]
