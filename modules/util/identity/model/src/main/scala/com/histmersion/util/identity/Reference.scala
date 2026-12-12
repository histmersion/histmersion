package com.histmersion
package util.identity

import domain.kernel.entity.Id
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Reference(kind: Reference.Kind, key: Reference.Key, uid: Option[Id[Record]]) derives CanEqual

object Reference:
  enum Kind derives CanEqual:
    case Source, Article, Event, Place, Picture, Goal

    def wire: Kind.Wire = this match
      case Source  => Kind.Wire("source")
      case Article => Kind.Wire("article")
      case Event   => Kind.Wire("event")
      case Place   => Kind.Wire("place")
      case Picture => Kind.Wire("picture")
      case Goal    => Kind.Wire("goal")

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]
