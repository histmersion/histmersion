package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import com.histmersion.api.library.Citekey
import com.histmersion.api.research.Article
import com.histmersion.lint.{tolerated, LintRule}

object ArticleModal:
  val element: HtmlElement =
    div(
      WindowManager.element,
      documentEvents(_.onKeyDown) --> { (ev: dom.KeyboardEvent) =>
        if !ev.metaKey && !ev.ctrlKey && !ev.altKey then
          val tag =
            Option(ev.target).map(_.asInstanceOf[dom.Element].tagName.toLowerCase(java.util.Locale.ROOT)).getOrElse("")
          val editable = tag == "input" || tag == "textarea" || (ev.target match
            case el: dom.HTMLElement => el.isContentEditable
            case _                   => false)
          if !editable && ev.key == "Escape" && Lightbox.isOpen then
            ev.preventDefault()
            Lightbox.close()
      },
      documentEvents(_.onClick) --> { (ev: dom.MouseEvent) =>
        val _ = Lightbox.onClick(ev)
      }
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def open(id: Citekey, opts: Map[String, String] = Map.empty): Unit =
    WindowManager.open(WindowKey.Source(id))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def openSlug(slug: Article.Slug, opts: Map[String, String] = Map.empty): Unit =
    WindowManager.open(WindowKey.Article(slug))

  def close(): Unit = ()

  def restore(): Unit = WindowManager.followState()
