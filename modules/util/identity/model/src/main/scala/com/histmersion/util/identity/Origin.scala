package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Origin(id: Id[Origin], label: Option[Origin.Label], created: Record.Time) derives CanEqual

object Origin:
  type Label = Label.T
  object Label extends Newtype[String, Pure]
