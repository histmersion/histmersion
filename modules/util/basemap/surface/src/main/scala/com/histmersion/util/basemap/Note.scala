package com.histmersion.util.basemap

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Note = Note.T

object Note extends Newtype[String, Pure]:
  private[basemap] def lifted(raw: String): Note = carry(raw)
  private[basemap] def rawOf(value: Note): String = unwrap(value)
