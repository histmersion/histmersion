package com.histmersion
package web.library

import api.kernel.style.Class
import web.kernel.markup.Classes
import web.shell.{LibrarySection, Route}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.Node

final class AddSources(go: Route => Unit):
  def menu: HtmlElement =
    val open: Var[Boolean] = Var(false)
    div(
      Classes.of(Class.AddSources),
      inContext(element =>
        documentEvents(_.onClick) --> { event =>
          event.target match
            case node: Node if open.now() && !element.ref.contains(node) => open.set(false)
            case _                                                       => ()
        }
      ),
      documentEvents(_.onKeyDown) --> (event => if event.key == "Escape" && open.now() then open.set(false)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        idAttr := "add-sources-btn",
        aria.expanded <-- open.signal,
        aria.controls := "add-sources-menu",
        "Add sources ▾",
        onClick --> (_ => open.update(!_))
      ),
      div(
        Classes.of(Class.AddSourcesMenu),
        Classes.when(open.signal.map(!_), Class.IsHidden),
        idAttr := "add-sources-menu",
        ul(
          AddSources.ways.map(way =>
            li(
              a(
                Classes.of(Class.AddWay),
                href := AddSources.path(way),
                AddSources.label(way),
                onClick --> { event =>
                  event.preventDefault()
                  open.set(false)
                  go(Route.Library(way))
                }
              )
            )
          )
        ),
        AddSources.calibreHint
      )
    )

  def page(on: LibrarySection, content: HtmlElement): HtmlElement =
    div(
      Classes.of(Class.AddSourcesPage),
      a(
        Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm, Class.AddBack),
        href := AddSources.path(LibrarySection.Sources),
        "← Back to the library",
        onClick --> { event =>
          event.preventDefault()
          go(Route.Library(LibrarySection.Sources))
        }
      ),
      h1(Classes.of(Class.AddSourcesTitle), "Add sources"),
      navTag(
        Classes.of(Class.AddSourcesTabs),
        aria.label := "Ways to add sources",
        AddSources.ways.map(way =>
          a(
            Classes.of(Class.AddSourcesTab),
            Classes.when(Val(way == on), Class.IsCurrent),
            aria.current := (if way == on then "page" else "false"),
            href := AddSources.path(way),
            AddSources.label(way),
            onClick --> { event =>
              event.preventDefault()
              go(Route.Library(way))
            }
          )
        )
      ),
      content,
      AddSources.calibreHint
    )

object AddSources:
  def ways: Vector[LibrarySection] = Vector(LibrarySection.Upload, LibrarySection.Doi, LibrarySection.Merge)

  def label(section: LibrarySection): String = section match
    case LibrarySection.Upload   => "Upload a file"
    case LibrarySection.Doi      => "Add by DOI"
    case LibrarySection.Merge    => "Merge another collection"
    case LibrarySection.Sources  => "Sources"
    case LibrarySection.Articles => "Articles"

  def path(section: LibrarySection): String = s"/library/${section.slug}"

  private def calibreHint: HtmlElement =
    p(
      Classes.of(Class.AddCalibre, Class.Muted),
      "A book in your Calibre library: run ",
      code("histmersion library import calibre --id <id>"),
      " on the computer that holds it."
    )
