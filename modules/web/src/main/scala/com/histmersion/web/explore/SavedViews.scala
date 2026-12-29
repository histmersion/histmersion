package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.personal.{Bookmark, PersonalOperations, Target}
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{Hashed, HashState}
import web.library.MyLibrary
import web.windows.UiState

import com.raquo.laminar.api.L.*

final class SavedViews(hash: HashState[UiState], transport: Fetcher):
  private val changed: EventBus[Unit] = EventBus()

  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(div()) { reading =>
      given Allowed[Permission.PersonalRead] = reading
      val listed = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
      val asked = (Some(Target.Kind.View), None, None)
      div(
        Classes.of(Class.F, Class.SavedViews),
        span(Classes.of(Class.SavedViewsTitle), "Saved views"),
        p(Classes.of(Class.Muted), "Keep this set of filters and map position to come back to."),
        held.allowed[Permission.PersonalWrite].fold(emptyNode)(writing => naming(using writing)),
        ul(
          Classes.of(Class.SavedViewList),
          children <-- listed.state
            .map(_.shown.toVector.flatten.filter(_.target.kind == Target.Kind.View))
            .map(
              _.map(saved => row(saved, held.allowed[Permission.PersonalWrite]))
            )
        ),
        changed.events --> (_ => listed.run(asked)),
        onMountCallback(_ => listed.run(asked))
      )
    }

  private def naming(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
    val naming: Var[Option[String]] = Var(None)
    div(
      add.state --> {
        case Loaded.Ready(_) => changed.emit(())
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      child <-- naming.signal.map(_.isDefined).distinct.map { open =>
        if !open then
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnBlock),
            "Save this view…",
            onClick --> { _ =>
              val shown = hash.now().filter
              naming.set(Some(SavedViews.suggestedName(SavedViews.words(shown), from = shown.from, to = shown.to)))
            }
          )
        else
          form(
            Classes.of(Class.SaveViewForm),
            onSubmit.preventDefault --> { _ =>
              naming.now().flatMap(SavedViews.label).foreach { label =>
                add.run(
                  Bookmark.New(MyLibrary.view(hash.now()), Some(label), Some(Target.Title.lift.rewrapped(label)))
                )
              }
              naming.set(None)
            },
            input(
              typ := "text",
              Classes.of(Class.Field),
              aria.label := "Name of the view",
              maxLength := 200,
              value := naming.now().getOrElse(SavedViews.unnamed),
              onInput.mapToValue --> (text => naming.set(Some(text))),
              onMountCallback { context =>
                context.thisNode.ref.focus()
                context.thisNode.ref.select()
              },
              onKeyDown.filter(_.key == "Escape") --> { event =>
                event.preventDefault()
                event.stopPropagation()
                naming.set(None)
              }
            ),
            div(
              Classes.of(Class.Toolbar),
              button(typ := "submit", Classes.of(Class.Btn, Class.BtnPrimary, Class.BtnSm), "Save"),
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
                "Cancel",
                onClick --> (_ => naming.set(None))
              )
            )
          )
      }
    )

  private def row(saved: Bookmark, writing: Option[Allowed[Permission.PersonalWrite]]): HtmlElement =
    val name = SavedViews.written(saved.title)
    li(
      Classes.of(Class.SavedView),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare),
        title := s"Open the view “$name”",
        name,
        onClick --> (_ => open(saved.target))
      ),
      writing.fold(emptyNode)(allowed => removal(saved, name)(using allowed))
    )

  private def removal(saved: Bookmark, name: String)(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val remove = Request.of(PersonalOperations, PersonalOperations.RemoveBookmark, transport)
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon, Class.BtnSm),
      aria.label := s"Remove the view $name",
      title := "Remove this saved view",
      "×",
      remove.state --> {
        case Loaded.Ready(_) => changed.emit(())
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      onClick --> (_ => remove.run(saved.id))
    )

  private def open(target: Target): Unit =
    target.view.foreach(state =>
      hash.update(_ => summon[Hashed[UiState]].state(Hashed.entries(SavedViews.written(state))))
    )

object SavedViews:
  def unnamed: String = "My view"

  def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def words(shown: Filter): Option[String] = shown.words.map(written)

  def suggestedName(words: Option[String], from: Option[Year], to: Option[Year]): String =
    Vector(
      words.map(_.trim).filter(_.nonEmpty).map(text => s"“$text”"),
      Some(Year.span(start = from, end = to)).filter(_.nonEmpty)
    ).flatten
      .mkString(", ") match
      case ""    => unnamed
      case named => named

  def label(text: String): Option[Bookmark.Label] =
    Option.when(text.trim.nonEmpty)(summon[DomValue[Bookmark.Label]].read(text.trim).toOption).flatten
