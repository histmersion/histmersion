package com.histmersion
package domain.automation.agents

import scala.annotation.tailrec

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

enum Audience(val wire: Audience.Wire):
  case Interactive extends Audience(Audience.Wire("interactive"))
  case Headless extends Audience(Audience.Wire("headless"))
  case Writer extends Audience(Audience.Wire("writer"))

object Audience:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
