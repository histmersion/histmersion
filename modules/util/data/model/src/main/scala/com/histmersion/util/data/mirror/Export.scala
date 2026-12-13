package com.histmersion
package util.data.mirror

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Export(name: Export.Name, placement: Export.Placement) derives CanEqual

object Export:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]

  enum Placement derives CanEqual:
    case InDirectory(directory: Directory)
    case ByType
