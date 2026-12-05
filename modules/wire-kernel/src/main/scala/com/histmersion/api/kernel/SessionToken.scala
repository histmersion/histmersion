package com.histmersion.api.kernel

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type SessionToken = SessionToken.T

object SessionToken extends Newtype[String, Pure]:
  def header: String = "X-Histmersion-Csrf"

  def meta: String = "histmersion-csrf"

  def read(text: String): Option[SessionToken] =
    Option.when(
      text.nonEmpty && text.length <= 128 &&
        text.forall(char => char.isLetterOrDigit && char < 128 || char == '-' || char == '_')
    )(carry(text))

  def of(text: String): SessionToken = carry(text)

  def written(token: SessionToken): String = unwrap(token)
