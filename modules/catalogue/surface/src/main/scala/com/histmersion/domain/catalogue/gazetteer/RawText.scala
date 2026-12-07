package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type RawText = RawText.T

object RawText extends Newtype[String, Pure]:
  private[gazetteer] def lifted(raw: String): RawText = carry(raw)
  private[gazetteer] def rawOf(value: RawText): String = unwrap(value)
