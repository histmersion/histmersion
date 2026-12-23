package com.histmersion
package web.explore

import api.library.search.{Facet, Search}
import kernel.boundary.dom.DomValue

import java.util.Locale

final case class Suggestions(scope: Option[Suggestions.Scope], answers: Map[Facet.Prefix, Vector[Facet]]):
  def within(asked: Suggestions.Scope): Suggestions =
    if scope.contains(asked) then this else Suggestions(Some(asked), Map.empty)

  def answered(asked: Suggestions.Scope, prefix: Facet.Prefix, facets: Vector[Facet]): Suggestions =
    val held = within(asked)
    Suggestions(held.scope, held.answers.updated(prefix, facets))

  def known(asked: Suggestions.Scope, prefix: Facet.Prefix): Boolean =
    scope.contains(asked) && answers.contains(prefix)

  def offered(asked: Suggestions.Scope, typed: Facet.Prefix): Vector[Facet] =
    if !scope.contains(asked) then Vector.empty
    else
      answers.get(typed).getOrElse {
        val wanted = Suggestions.folded(typed)
        val nearest = answers.keys.toVector
          .filter(prefix => wanted.startsWith(Suggestions.folded(prefix)))
          .maxByOption(prefix => Suggestions.folded(prefix).length)
        nearest
          .flatMap(answers.get)
          .getOrElse(Vector.empty[Facet])
          .filter(facet => Suggestions.folded(facet.value).startsWith(wanted))
      }

object Suggestions:
  final case class Scope(field: Filter.Chip.Field, filter: Search.Asked) derives CanEqual

  def none: Suggestions = Suggestions(None, Map.empty)

  private def folded[T](value: T)(using dom: DomValue[T]): String = dom.write(value).toLowerCase(Locale.ROOT)
