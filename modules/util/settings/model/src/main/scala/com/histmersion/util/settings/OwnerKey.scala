package com.histmersion
package util.settings

import kernel.{Newtype, Secret}
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

import java.security.SecureRandom

enum OwnerKey:
  case Configured(key: Secret[Access.Written])
  case Stored(key: Secret[Access.Written])
  case Drawn(key: Secret[Access.Written], line: OwnerKey.Text)

  def secret: Secret[Access.Written] = this match
    case Configured(key) => key
    case Stored(key)     => key
    case Drawn(key, _)   => key

object OwnerKey:
  def file: Key = Key("owner.key")

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[settings] def of(written: Access.Written): Text = carry(written.line)

    extension (text: Text)
      private[settings] def firstLine: Option[Access.Written] = Access.Written.firstLine(unwrap(text))

  def assistantFile: Key = Key("mcp.key")

  def chosen(access: Access, stored: Option[Text], source: SecureRandom): OwnerKey =
    access.ownKey match
      case Some(key) => Configured(key)
      case None      => kept(stored, source)

  def kept(stored: Option[Text], source: SecureRandom): OwnerKey =
    stored.flatMap(_.firstLine) match
      case Some(key) => Stored(Secret(key))
      case None      =>
        val drawn = Access.Written.drawn(source)
        Drawn(Secret(drawn), Text.of(drawn))
