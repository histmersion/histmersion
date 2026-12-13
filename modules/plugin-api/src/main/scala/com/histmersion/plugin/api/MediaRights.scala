package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaRights(
    licence: Licence,
    url: Option[MediaRights.Url],
    author: Option[MediaRights.Author],
    credit: MediaRights.Credit
) derives CanEqual

object MediaRights:
  type Url = Url.T
  object Url extends Plugin.Value[String]
  type Author = Author.T
  object Author extends Plugin.Value[String]
  type Credit = Credit.T
  object Credit extends Plugin.Value[String]
