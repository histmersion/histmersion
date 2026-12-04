package com.histmersion.domain.kernel.entity

import com.histmersion.kernel.EntityNewtype
import io.github.iltotore.iron.constraint.any.Pure

type Revision[E] = Revision.T[E]

object Revision extends EntityNewtype[Long, Pure]:
  def first[E]: Revision[E] = carry(1L)

  extension [E](revision: Revision[E])
    def next: Revision[E] = carry(unwrap(revision) + 1L)
    def isAfter(other: Revision[E]): Boolean = unwrap(revision) > unwrap(other)
