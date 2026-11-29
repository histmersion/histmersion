package com.histmersion
package cli

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Helper, "pending G63 (no free-standing helper objects)")
object PluginArtifacts:
  type Coordinates = Coordinates.T
  object Coordinates extends Newtype[String, Pure]
  type Path = Path.T
  object Path extends Newtype[String, Pure]
  type CoordinatesName = CoordinatesName.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object CoordinatesName extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type PathName = PathName.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object PathName extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

  val Api = "histmersion-plugin-api"
  val Platform = "histmersion-plugin-platform"

  val Testkit = "histmersion-plugin-testkit"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def coordinates(name: CoordinatesName): Coordinates =
    Coordinates(shown"${PluginBuildVersions.organization}::$name:${PluginBuildVersions.histmersion}")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def path(name: PathName, suffix: String): Path =
    val artifact = shown"${name}_3"
    val version = PluginBuildVersions.histmersion
    Path(s"${PluginBuildVersions.organization.replace('.', '/')}/$artifact/$version/$artifact-$version$suffix")
