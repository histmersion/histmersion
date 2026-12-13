package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum PictureTarget derives CanEqual:
  case Place(id: PictureTarget.Id)
  case Event(id: PictureTarget.Id)
  case Source(source: Asset.Source)

  private[media] def word: String = this match
    case Place(_)  => "place"
    case Event(_)  => "event"
    case Source(_) => "source"

  def key: PictureTarget.Id = this match
    case Place(id)      => id
    case Event(id)      => id
    case Source(source) => PictureTarget.Id.lift.carried(source)

object PictureTarget:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[media] def asked(key: Id): Option[Id] = Option.when(unwrap(key).trim.nonEmpty)(carry(unwrap(key).trim))

    extension (key: Id)
      private[media] def precedes(other: Id): Boolean =
        val left = unwrap(key)
        val right = unwrap(other)
        var a = 0
        var b = 0
        var compared = 0
        while a < left.length && b < right.length && compared == 0 do
          val x = left.codePointAt(a)
          val y = right.codePointAt(b)
          compared = x - y
          a += Character.charCount(x)
          b += Character.charCount(y)
        compared < 0 || (compared == 0 && left.length < right.length)

  private[media] def from(word: String, key: Id): Option[PictureTarget] = word match
    case "place"  => Some(Place(key))
    case "event"  => Some(Event(key))
    case "source" => Some(Source(Asset.Source.lift.carried(key)))
    case _        => None
