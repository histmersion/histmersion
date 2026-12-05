package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Reference(kind: Reference.Kind, key: Reference.Key, uid: Option[Id[Record]]) derives CanEqual

object Reference:
  enum Kind derives CanEqual:
    case Source, Article, Event, Place, Picture, Goal

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]
