package com.histmersion
package api.media

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
object MediaRole:
  type Role = Role.T
  object Role extends Newtype[String, Pure]

  val Image = "image"
  val LocatorMap = "locator-map"
  val Plan = "plan"
  val AerialView = "aerial-view"
  val RouteMap = "route-map"

  val Cover = "cover"

  val Illustration = "illustration"

  val Depiction = "depiction"

  val Object = "object"

  val Map = "map"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val placeRoles: List[Role] = List(Role(Image), Role(AerialView), Role(Plan), Role(LocatorMap), Role(RouteMap))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val all: List[Role] = placeRoles ++ List(Depiction, Object, Map, Cover, Illustration).map(Role(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def order(role: Role): Int = all.indexOf(role) match
    case -1 => (all.size)
    case i  => (i)
