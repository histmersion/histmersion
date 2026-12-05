package com.histmersion.api.kernel

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type ApiKey = ApiKey.T

object ApiKey extends Newtype[String, Pure]:
  def opening: String = "session"

  def entered(text: String): Option[ApiKey] = Option(text.trim).filter(_.nonEmpty).map(carry)

  def bearer(key: ApiKey): (String, String) = "Authorization" -> s"Bearer ${unwrap(key)}"
