package com.histmersion.domain.catalogue.periods

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

enum Dataset derives CanEqual:
  case Seed, Local

object Dataset:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def wire(dataset: Dataset): Wire = dataset match
    case Dataset.Seed  => Wire("seed")
    case Dataset.Local => Wire("local")

  def fromWire(stored: Wire): Option[Dataset] = values.find(wire(_) == stored)
