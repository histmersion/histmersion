package com.histmersion
package web.library

import com.histmersion.api.library.Sort
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum LibrarySort(val wire: LibrarySort.Wire, val label: LibrarySort.Label, val sort: Sort):
  case Relevance extends LibrarySort(LibrarySort.Wire("relevance"), LibrarySort.Label("Relevance"), Sort.Relevance)
  case Newest extends LibrarySort(LibrarySort.Wire("newest"), LibrarySort.Label("Newest publication"), Sort.Year)
  case Oldest extends LibrarySort(LibrarySort.Wire("oldest"), LibrarySort.Label("Oldest publication"), Sort.Oldest)
  case Title extends LibrarySort(LibrarySort.Wire("title"), LibrarySort.Label("Title"), Sort.Title)
  case PeriodStart extends LibrarySort(LibrarySort.Wire("period"), LibrarySort.Label("Period start"), Sort.PeriodStart)

object LibrarySort:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(wire: Option[Wire]): LibrarySort =
    wire.flatMap(w => values.find(_.wire.value == w.value.trim.toLowerCase(java.util.Locale.ROOT))).getOrElse(Relevance)
