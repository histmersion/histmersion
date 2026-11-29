package com.histmersion
package domain.catalogue.places

import com.histmersion.domain.catalogue.Place
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
object PlaceSeed:

  final case class Entry[K](name: Entry.Name, directory: Entry.Directory, at: K)

  object Entry:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Directory = Directory.T
    object Directory extends Newtype[Boolean, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def files[K](top: List[Entry[K]], list: K => List[Entry[K]]): List[(K, Option[Place.Kind.Wire])] =
    def isSeed(e: Entry[K]) =
      !e.directory.value && (e.name.value.endsWith(".json") || e.name.value.endsWith(".geojson"))

    def dirKind(name: Entry.Name) =
      val n = name.value
      val singular = if n.endsWith("ies") then n.dropRight(3) + "y"
      else if n.endsWith("s") then n.dropRight(1)
      else n
      Place.Kind.parse(Place.Kind.Wire(singular))
    val entries = top.sortBy(_.name)
    entries.filter(isSeed).map(_.at -> None) ++
      entries.filter(_.directory.value).flatMap { sub =>
        list(sub.at).sortBy(_.name).filter(isSeed).map(_.at -> dirKind(sub.name))
      }
