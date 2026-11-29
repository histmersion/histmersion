package com.histmersion
package domain.media.imports

import com.histmersion.util.problem.Problem
import com.histmersion.domain.Attribution
import com.histmersion.Period
import com.histmersion.domain.catalogue.places.ExternalIds
import io.github.iltotore.iron.constraint.any.Pure

final case class MediaRecord(
    key: MediaRecord.Key,
    title: MediaRecord.Title,
    pageUrl: MediaRecord.PageUrl,
    imageUrl: Option[MediaRecord.ImageUrl],
    thumbUrl: Option[MediaRecord.ThumbUrl],
    originalUrl: Option[MediaRecord.OriginalUrl],
    rights: Either[Problem, Attribution],
    geography: List[(MediaRecord.Geography.Field, MediaRecord.Geography.Value)],
    period: Option[Period],
    ids: List[(ExternalIds.Scheme, ExternalIds.ExternalId)] = Nil,
    withheld: Option[MediaRecord.Withheld] = None,
    role: Option[MediaRecord.Role] = None
)

object MediaRecord:
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type PageUrl = PageUrl.T
  object PageUrl extends Newtype[String, Pure]
  type ImageUrl = ImageUrl.T
  object ImageUrl extends Newtype[String, Pure]
  type ThumbUrl = ThumbUrl.T
  object ThumbUrl extends Newtype[String, Pure]
  type OriginalUrl = OriginalUrl.T
  object OriginalUrl extends Newtype[String, Pure]
  object Geography:
    type Field = Field.T
    object Field extends Newtype[String, Pure]
    type Value = Value.T
    object Value extends Newtype[String, Pure]

  type Withheld = Withheld.T
  object Withheld extends Newtype[String, Pure]
  type Role = Role.T
  object Role extends Newtype[String, Pure]
