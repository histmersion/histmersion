package com.histmersion.util.http

import com.histmersion.kernel.{Newtype, Secret}
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

final case class Header(name: Header.Name, value: Header.Value) derives CanEqual

object Header:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    extension (name: Name)
      def sameAs(other: Name): Header.Match =
        if unwrap(name).toLowerCase(Locale.ROOT) == unwrap(other).toLowerCase(Locale.ROOT) then Header.Match.Same
        else Header.Match.Different
      private[http] def text: String = unwrap(name)
      def lowered: Name = carry(unwrap(name).toLowerCase(Locale.ROOT))
    private[http] def of(text: String): Name = carry(text)

  type Value = Value.T
  object Value extends Newtype[String, Pure]:
    def bearer(token: Value): Value = carry(s"Bearer ${unwrap(token)}")
    extension (value: Value) private[http] def text: String = unwrap(value)
    private[http] def of(text: String): Value = carry(text)

  final case class Hidden(name: Name, value: Secret[Value])

  enum Match derives CanEqual:
    case Same, Different
