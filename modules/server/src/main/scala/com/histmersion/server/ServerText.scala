package com.histmersion.server

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type ServerText = ServerText.T

object ServerText extends Newtype[String, Pure]:
  private[server] def lifted(raw: String): ServerText = carry(raw)
  private[server] def rawOf(value: ServerText): String = unwrap(value)
