package com.histmersion
package api.data.credits

import com.histmersion.api.kernel.{Markdown, WireConfig}
import WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Credit(
    name: Credit.Name,
    usedFor: Credit.UsedFor,
    licence: Credit.Licence,
    licenceUrl: Option[Credit.Url],
    credit: Credit.Text,
    url: Credit.Url,
    onMap: Credit.OnMap
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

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

  def markdown(credits: Vector[Credit]): Markdown =
    if credits.isEmpty then Markdown.lines(Vector("No dataset credits."))
    else
      Markdown.lines(
        Vector("| Dataset | Used for | Licence | Credit |", "| --- | --- | --- | --- |") ++
          credits.map { entry =>
            val licence = entry.licenceUrl.fold(entry.licence.shown)(url => s"[${entry.licence.shown}](${url.shown})")
            s"| [${entry.name.shown}](${entry.url.shown}) | ${entry.usedFor.shown} | $licence | ${entry.credit.shown} |"
          }
      )
