package com.histmersion
package domain.automation.agents

import scala.annotation.tailrec

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

private[agents] enum WebAccess(val wire: WebAccess.Wire):
  case None extends WebAccess(WebAccess.Wire("none"))
  case Discover extends WebAccess(WebAccess.Wire("discover"))
  case WebSearch extends WebAccess(WebAccess.Wire("search"))
  case Fetch extends WebAccess(WebAccess.Wire("fetch"))

private[agents] object WebAccess:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
