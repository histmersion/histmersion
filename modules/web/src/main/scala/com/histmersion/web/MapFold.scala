package com.histmersion
package web

import com.histmersion.web.map.{MapEventKind, MapSurface}
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Html
import com.histmersion.api.Html.html
import com.histmersion.lint.{tolerated, LintRule}

object MapFold:
  enum Changed derives CanEqual:
    case Changed, Unchanged
  object Changed:
    extension (changed: Changed) def changed: Boolean = changed == Changed
  type ClassName = ClassName.T
  object ClassName extends Newtype[String, Pure]
  type ControlsId = ControlsId.T
  object ControlsId extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]
  enum Open derives CanEqual:
    case Open, Folded
  object Open:
    extension (open: Open) def open: Boolean = open == Open

  val OpenClass = "is-open"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def toggleHtml(cls: ClassName, controls: ControlsId, label: Label, inner: Html, open: Open): Html =
    html"""<button type="button" class="btn btn--sm $cls" aria-controls="$controls" """ ++
      html"""aria-expanded="${
          if open.open then "true" else "false"
        }" aria-label="$label" title="$label">$inner</button>"""

  def set(box: dom.Element, open: Open): Unit =
    box.classList.toggle(OpenClass, open.open)
    Option(box.querySelector("button[aria-expanded]")).foreach(_.setAttribute("aria-expanded", open.open.toString))

  def wire(box: dom.Element, changed: Changed => Unit = _ => ()): Unit =
    Option(box.querySelector("button[aria-expanded]")).foreach { b =>
      b.addEventListener(
        "click",
        { (e: dom.MouseEvent) =>
          e.stopPropagation()
          val open = !box.classList.contains(OpenClass)
          set(box, (if open then Open.Open else Open.Folded))
          changed((if open then Changed.Changed else Changed.Unchanged))
        }
      )
    }
    box.addEventListener(
      "keydown",
      (e: dom.KeyboardEvent) =>
        if e.key == "Escape" && box.classList.contains(OpenClass) then
          set(box, Open.Folded)
          changed(Changed.Unchanged)
          Option(box.querySelector("button[aria-expanded]")).foreach(_.asInstanceOf[dom.HTMLElement].focus())
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def followSize(surface: MapSurface): Unit =
    def write(): Unit =
      val (w, h) = surface.size
      surface.container.style.setProperty("--map-w", s"${w}px")
      surface.container.style.setProperty("--map-h", s"${h}px")
    write()
    val _ = surface.on(MapEventKind.Resize)(_ => write())
