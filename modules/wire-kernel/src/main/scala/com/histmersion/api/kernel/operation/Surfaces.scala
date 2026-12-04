package com.histmersion.api.kernel.operation

import com.histmersion.util.nonempty.NonEmptyVector

enum Surfaces derives CanEqual:
  case All
  case Only(surfaces: NonEmptyVector[Surface], because: Rationale)

  def offered: Vector[Surface] = this match
    case All               => Surface.values.toVector
    case Only(surfaces, _) => surfaces.toVector
