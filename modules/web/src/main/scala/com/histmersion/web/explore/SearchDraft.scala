package com.histmersion
package web.explore

import api.kernel.style.Class
import api.library.search.Search
import web.explore.Delay.settled
import web.explore.results.Sidebar
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

final class SearchDraft(val filter: Signal[Filter], val refine: (Filter => Filter) => Unit, delay: Delay):
  private val typed: Var[String] = Var("")

  def binders: Modifier[HtmlElement] = Seq(
    filter.map(_.words).distinct --> { shown =>
      if !SearchDraft.agrees(typed.now(), shown) then typed.set(shown.fold("")(words => Sidebar.written(words)))
    },
    typed.signal.changes.distinct.compose(_.settled(delay)) --> { text =>
      refine(_.searching(Filter.words(text)))
    }
  )

  def field(looks: Class*): HtmlElement =
    input(
      typ := "search",
      Classes.of(Class.Field +: looks*),
      placeholder := "Search the corpus",
      aria.label := "Search the corpus",
      typing
    )

  def typing: Modifier[Input] = controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer)

  def commit(): Unit = refine(_.searching(Filter.words(typed.now())))

object SearchDraft:
  def agrees(typed: String, shown: Option[Search.Words]): Boolean = Filter.words(typed) == shown
