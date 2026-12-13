package com.histmersion
package domain.catalogue.gazetteer

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type RawText = RawText.T

object RawText extends Newtype[String, Pure]:
  private[catalogue] def lifted(raw: String): RawText = carry(raw)
  private[catalogue] def rawOf(value: RawText): String = unwrap(value)
