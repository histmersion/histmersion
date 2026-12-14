package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaItem(
    key: MediaItem.Key,
    title: MediaItem.Title,
    pageUrl: MediaItem.PageUrl,
    imageUrl: Option[MediaItem.ImageUrl],
    rights: Either[Plugin.Failure, MediaRights],
    thumbUrl: Option[MediaItem.ThumbUrl] = None,
    originalUrl: Option[MediaItem.OriginalUrl] = None,
    geography: Vector[(MediaItem.Geography.Field, MediaItem.Geography.Value)] = Vector.empty,
    period: Option[Period] = None,
    ids: Vector[(GazetteerRef.Scheme, GazetteerRef.Id)] = Vector.empty,
    withheld: Option[MediaItem.Withheld] = None,
    role: Option[MediaItem.Role] = None,
    rendition: Option[MediaRendition] = None
) derives CanEqual

object MediaItem:
  type Key = Key.T
  object Key extends Plugin.Value[String]
  type Title = Title.T
  object Title extends Plugin.Value[String]
  type PageUrl = PageUrl.T
  object PageUrl extends Plugin.Value[String]
  type ImageUrl = ImageUrl.T
  object ImageUrl extends Plugin.Value[String]
  type ThumbUrl = ThumbUrl.T
  object ThumbUrl extends Plugin.Value[String]
  type OriginalUrl = OriginalUrl.T
  object OriginalUrl extends Plugin.Value[String]
  type Withheld = Withheld.T
  object Withheld extends Plugin.Value[String]
  type Role = Role.T
  object Role extends Plugin.Value[String]

  object Geography:
    type Field = Field.T
    object Field extends Plugin.Value[String]
    type Value = Value.T
    object Value extends Plugin.Value[String]
