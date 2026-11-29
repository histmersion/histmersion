package com.histmersion
package web
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.{sentence, sentences}

import com.raquo.laminar.api.L.*
import com.histmersion.api.Html
import com.histmersion.api.Html.html
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object ErrorLine:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def text(message: Problem): HtmlElement = p(cls := "form-error", role := "alert", message.sentence)

  def apply(message: Signal[Option[Problem]]): Modifier[HtmlElement] = child.maybe <-- message.map(_.map(text))

  def of(loaded: Signal[Loaded[?]]): Modifier[HtmlElement] = children <-- loaded.map(lines)

  def ofAll(loaded: Seq[Signal[Loaded[?]]]): Modifier[HtmlElement] =
    children <-- Signal
      .combineSeq(loaded)
      .map(_.toList.flatMap(said).distinct.map(s => p(cls := "form-error", role := "alert", s)))

  def markup(said: List[String]): Html =
    Html.concat(said.map(s => html"""<p class="form-error" role="alert">$s</p>"""))

  def lines(loaded: Loaded[?]): List[HtmlElement] = said(loaded).map(s => p(cls := "form-error", role := "alert", s))

  def said(loaded: Loaded[?]): List[String] = loaded match
    case Loaded.Failed(_, error)  => error.problems.sentences.toList
    case Loaded.Unreachable(last) =>
      List(
        if last.isDefined then "The server could not be reached: showing what was loaded before."
        else "The server could not be reached."
      )
    case _ => Nil
