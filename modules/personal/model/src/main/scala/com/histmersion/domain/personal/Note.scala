package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Origin
import io.github.iltotore.iron.constraint.any.Pure

final case class Note(
    id: Id[Note],
    owner: Personal.Owner,
    target: Target,
    body: Note.Body,
    shown: Option[Target.Label],
    creator: Creator,
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)

object Note:
  type Body = Body.T
  object Body extends Newtype[String, Pure]
