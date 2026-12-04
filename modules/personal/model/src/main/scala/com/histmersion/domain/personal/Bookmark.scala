package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Origin
import io.github.iltotore.iron.constraint.any.Pure

final case class Bookmark(
    id: Id[Bookmark],
    owner: Personal.Owner,
    target: Target,
    label: Option[Bookmark.Label],
    shown: Option[Target.Label],
    creator: Creator,
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)

object Bookmark:
  type Label = Label.T
  object Label extends Newtype[String, Pure]
