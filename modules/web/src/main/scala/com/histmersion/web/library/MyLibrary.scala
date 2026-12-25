package com.histmersion
package web.library

import api.kernel.Html
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.personal.{Bookmark, Note, PersonalOperations, ReadMark, ReadOpened, Target, UnreadPage}
import api.research.articles.Slug
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation, HtmlSink}
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{Hashed, HashState}
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Node}

import scala.scalajs.js.JavaScriptException

final class MyLibrary(hash: HashState[UiState], open: WindowKey => Unit, explore: () => Unit, transport: Fetcher):
  def pin(key: WindowKey): Unit = open(key)

  private val drafts: Var[Map[MyLibrary.Draft, Note.Text]] = Var(Map.empty)
  private val changed: EventBus[Unit] = new EventBus[Unit]
  private val saved: Var[Option[Vector[Bookmark]]] = Var(None)
  private val marks: Var[Option[Vector[ReadMark]]] = Var(None)

  def binders(held: Entitlements): HtmlElement = held.allowed[Permission.PersonalRead].fold(div()) { allowed =>
    given Allowed[Permission.PersonalRead] = allowed
    val request = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
    val reading = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
    def refresh(): Unit =
      request.run((None, None, None))
      reading.run((None, Some(ReadMark.Show.All), None))
    div(
      status(request),
      request.state --> {
        case Loaded.Ready(rows) => saved.set(Some(rows))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      reading.state --> {
        case Loaded.Ready(rows) => marks.set(Some(rows))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      changed.events --> (_ => refresh()),
      onMountCallback(_ => refresh())
    )
  }

  def actions(
      key: WindowKey,
      title: Target.Title,
      held: Entitlements,
      byline: Option[MyLibrary.Byline] = None
  ): HtmlElement =
    val reference = key match
      case WindowKey.Source(citekey) => Some(MyLibrary.source(citekey))
      case WindowKey.Article(slug)   => Some(MyLibrary.article(slug))
      case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.Acquire |
          WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs | WindowKey.Models |
          WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
          WindowKey.Run(_) | WindowKey.Manager(_) =>
        None
    val opened: Var[Boolean] = Var(false)
    detailsTag(
      Classes.of(Class.ItemMenu),
      onClick.stopPropagation --> (_ => ()),
      inContext(element =>
        Seq(
          onToggle --> (_ => opened.set(element.ref.hasAttribute("open"))),
          onKeyDown --> { event =>
            if event.key == "Escape" then
              event.preventDefault()
              event.stopPropagation()
              element.ref.removeAttribute("open")
          },
          child <-- opened.signal.map(open =>
            if !open then emptyNode
            else
              span(documentEvents(_.onPointerDown) --> { event =>
                event.target match
                  case node: Node if !element.ref.contains(node) => element.ref.removeAttribute("open")
                  case _: Node                                   => ()
                  case _                                         => ()
              })
          )
        )
      ),
      summaryTag(
        Classes.of(Class.Btn),
        "Item actions",
        child <-- marks.signal.map { rows =>
          val read = reference.exists(target =>
            rows.toVector.flatten.exists(mark => MyLibrary.matches(mark, target) && MyLibrary.read(mark))
          )
          if rows.isDefined && !read then span(Classes.of(Class.UnreadDot), aria.label := "Not read yet") else emptyNode
        }
      ),
      button(Classes.of(Class.Btn), "Pin as window", onClick --> (_ => open(key))),
      copying(
        text = () => (Vector(LibraryPage.written(title)) ++ byline.map(LibraryPage.written(_))).mkString(" — "),
        caption = "Copy the text"
      ),
      (key match
        case WindowKey.Source(citekey) => Some(ReadingPane.path(citekey))
        case WindowKey.Article(slug)   => Some(ReadingPane.articlePath(slug))
        case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.Acquire |
            WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs | WindowKey.Models |
            WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
            WindowKey.Run(_) | WindowKey.Manager(_) =>
          None
      ).map(path =>
        div(
          a(Classes.of(Class.Btn), href := path, target := "_blank", rel := "noopener", "Open in a new tab"),
          copying(text = () => window.location.origin + path, caption = "Copy the link"),
          copying(
            text = () =>
              val label = LibraryPage.written(title).replace("[", "\\[").replace("]", "\\]")
              val citation = reference
                .filter(_.kind == Target.Kind.Source)
                .flatMap(_.id)
                .fold("")(id => s" [[${LibraryPage.written(id)}]]")
              s"[$label](${window.location.origin + path})" + byline.fold("")(line =>
                s" — ${LibraryPage.written(line)}"
              ) + citation
            ,
            caption = "Copy as Markdown"
          )
        )
      ),
      reference.map { target =>
        div(
          held.allowed[Permission.PersonalWrite].fold(emptyNode) { allowed =>
            given Allowed[Permission.PersonalWrite] = allowed
            val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
            val remove = Request.of(PersonalOperations, PersonalOperations.RemoveBookmark, transport)
            val mark = Request.of(PersonalOperations, PersonalOperations.MarkRead, transport)
            val bookmark =
              saved.signal
                .map(_.toVector.flatten.find(bookmark => MyLibrary.same(left = bookmark.target, right = target)))
            div(
              mutation(add),
              mutation(remove),
              mutation(mark),
              target.id.map(id =>
                child <-- marks.signal.map { rows =>
                  val read = rows.toVector.flatten.exists(row => MyLibrary.matches(row, target) && MyLibrary.read(row))
                  button(
                    Classes.of(Class.Btn),
                    if read then "Mark unread" else "Mark read",
                    disabled := rows.isEmpty,
                    onClick --> (_ =>
                      mark.run(
                        ReadMark.Set(
                          target.kind,
                          id,
                          if read then ReadMark.Read(literal = false) else ReadMark.Read(literal = true),
                          Some(title)
                        )
                      )
                    )
                  )
                }
              ),
              child <-- bookmark.map { marked =>
                button(
                  Classes.of(Class.Btn),
                  aria.pressed := marked.isDefined.toString,
                  disabled <-- saved.signal.map(_.isEmpty),
                  if marked.isDefined then "Remove bookmark" else "Bookmark",
                  onClick --> { _ =>
                    marked match
                      case Some(bookmark) => remove.run(bookmark.id)
                      case None           => add.run(Bookmark.New(target, None, Some(title)))
                  }
                )
              },
              editor(target, title, None, allowed)
            )
          }
        )
      }
    )

  private def copying(text: () => String, caption: String): HtmlElement =
    val state: Var[MyLibrary.Copied] = Var(MyLibrary.Copied.Idle)
    div(
      button(
        Classes.of(Class.Btn),
        caption,
        onClick --> { _ =>
          try
            val _ = window.navigator.clipboard
              .writeText(text())
              .`then`[Unit](_ => state.set(MyLibrary.Copied.Done))
              .`catch`[Unit](_ => state.set(MyLibrary.Copied.Failed))
          catch case _: JavaScriptException => state.set(MyLibrary.Copied.Failed)
        }
      ),
      span(
        Classes.of(Class.Status),
        child.text <-- state.signal.map {
          case MyLibrary.Copied.Idle   => ""
          case MyLibrary.Copied.Done   => "Copied"
          case MyLibrary.Copied.Failed => "The browser could not copy this text."
        }
      )
    )

  def item(target: Target, title: Target.Title, held: Entitlements): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(div()) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      val bookmarks = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
      val reading = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
      val notes = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
      val marked =
        bookmarks.state.map(
          _.shown.toVector.flatten.find(bookmark => MyLibrary.same(left = bookmark.target, right = target))
        )
      val read = reading.state.map(
        _.shown.toVector.flatten.exists(mark => MyLibrary.matches(mark, target) && MyLibrary.read(mark))
      )
      def refresh(): Unit =
        bookmarks.run((Some(target.kind), None, None))
        reading.run((Some(target.kind), Some(ReadMark.Show.All), None))
        notes.run((Some(target.kind), target.id, None, None))
      div(
        Classes.of(Class.PersonalItem),
        bookmarks.state --> {
          case Loaded.Ready(rows) =>
            saved.update(previous => Some(previous.toVector.flatten.filterNot(_.target.kind == target.kind) ++ rows))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        reading.state --> {
          case Loaded.Ready(rows) =>
            marks.update(previous => Some(previous.toVector.flatten.filterNot(_.kind == target.kind) ++ rows))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        changed.events --> (_ => refresh()),
        held.allowed[Permission.PersonalWrite].fold(emptyNode) { writable =>
          given Allowed[Permission.PersonalWrite] = writable
          val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
          val remove = Request.of(PersonalOperations, PersonalOperations.RemoveBookmark, transport)
          val mark = Request.of(PersonalOperations, PersonalOperations.MarkRead, transport)
          val opened = Request.of(PersonalOperations, PersonalOperations.MarkOpened, transport)
          div(
            Classes.of(Class.Toolbar),
            target.id.map(id => onMountCallback(_ => opened.run(ReadOpened(target.kind, id, Some(title))))),
            opened.state --> (_ => ()),
            mutation(add),
            mutation(remove),
            mutation(mark),
            child <-- marked.combineWith(read).map { (bookmark, isRead) =>
              div(
                Classes.of(Class.BtnGroup),
                button(
                  Classes.of(Class.Btn),
                  aria.pressed := bookmark.isDefined.toString,
                  if bookmark.isDefined then "Bookmarked" else "Bookmark",
                  onClick --> (_ =>
                    bookmark.fold(add.run(Bookmark.New(target, None, Some(title))))(saved => remove.run(saved.id))
                  )
                ),
                target.id.map(id =>
                  button(
                    Classes.of(Class.Btn),
                    aria.pressed := isRead.toString,
                    if isRead then "Mark unread" else "Mark read",
                    onClick --> (_ =>
                      mark.run(
                        ReadMark.Set(
                          target.kind,
                          id,
                          if isRead then ReadMark.Read(literal = false) else ReadMark.Read(literal = true),
                          Some(title)
                        )
                      )
                    )
                  )
                )
              )
            },
            editor(target, title, None, writable)
          )
        },
        status(notes),
        children <-- notes.state.map(_.shown.toVector.flatten).split(_.id)((_, note, _) => noteRow(note, held)),
        onMountCallback(_ => refresh())
      )
    }

  def shelves(held: Entitlements, shelf: LibraryPage.Shelf): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      shelf match
        case LibraryPage.Shelf.Everything => div()
        case LibraryPage.Shelf.Bookmarks  =>
          val request = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
          div(
            status(request),
            onMountCallback(_ => request.run((None, None, None))),
            changed.events --> (_ => request.run((None, None, None))),
            children <-- request.state.map(_.shown.toVector.flatten.map { bookmark =>
              articleTag(
                Classes.of(Class.ShelfRow),
                button(
                  Classes.of(Class.Btn),
                  LibraryPage.written(bookmark.label.getOrElse(Bookmark.Label.lift.rewrapped(bookmark.title))),
                  onClick --> (_ => back(bookmark.target))
                ),
                held.allowed[Permission.PersonalWrite].fold(emptyNode)(allowed => bookmarkControls(bookmark, allowed))
              )
            })
          )
        case LibraryPage.Shelf.Notes =>
          val request = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
          div(
            status(request),
            onMountCallback(_ => request.run((None, None, None, None))),
            changed.events --> (_ => request.run((None, None, None, None))),
            children <-- request.state.map(_.shown.toVector.flatten.map(note => noteRow(note, held)))
          )
        case LibraryPage.Shelf.Recent =>
          val request = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
          div(
            status(request),
            onMountCallback(_ => request.run((None, Some(ReadMark.Show.Opened), None))),
            changed.events --> (_ => request.run((None, Some(ReadMark.Show.Opened), None))),
            children <-- request.state.map(
              _.shown.toVector.flatten.map(mark =>
                div(
                  Classes.of(Class.ShelfRow),
                  button(
                    Classes.of(Class.Btn),
                    LibraryPage.written(mark.title),
                    onClick --> (_ => back(MyLibrary.target(mark.kind, mark.id)))
                  )
                )
              )
            )
          )
        case LibraryPage.Shelf.Unread => unread
    }

  private def unread(using Allowed[Permission.PersonalRead]): HtmlElement =
    val request = Request.of(PersonalOperations, PersonalOperations.Unread, transport)
    val offset: Var[Option[UnreadPage.Offset]] = Var(None)
    div(
      status(request),
      offset.signal --> (shown => request.run((None, None, shown))),
      changed.events --> (_ => request.run((None, None, offset.now()))),
      children <-- request.state.map(
        _.shown.toVector
          .flatMap(_.rows)
          .map(row =>
            div(
              Classes.of(Class.ShelfRow),
              button(
                Classes.of(Class.Btn),
                LibraryPage.written(row.title),
                onClick --> (_ => back(MyLibrary.target(row.kind, row.id)))
              )
            )
          )
      ),
      button(Classes.of(Class.Btn), "First page", onClick --> (_ => offset.set(None))),
      child <-- request.state.map(
        _.shown
          .map(page =>
            button(
              Classes.of(Class.Btn),
              "Next page",
              disabled := MyLibrary.next(page).isEmpty,
              onClick --> (_ => offset.set(MyLibrary.next(page)))
            )
          )
          .getOrElse(div())
      )
    )

  def savedView(held: Entitlements): HtmlElement = held.allowed[Permission.PersonalWrite].fold(div()) { allowed =>
    given Allowed[Permission.PersonalWrite] = allowed
    val name: Var[Option[Bookmark.Label]] = Var(None)
    val request = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
    form(
      Classes.of(Class.Toolbar),
      mutation(request),
      input(
        Classes.of(Class.Field),
        aria.label := "Name of saved view",
        onInput.mapToValue --> (text => name.set(MyLibrary.present[Bookmark.Label](text)))
      ),
      button(Classes.of(Class.Btn), typ := "submit", "Save this view", disabled <-- name.signal.map(_.isEmpty)),
      onSubmit.preventDefault --> (_ =>
        name
          .now()
          .foreach(label =>
            request.run(Bookmark.New(MyLibrary.view(hash.now()), Some(label), Some(Target.Title.lift.rewrapped(label))))
          )
      )
    )
  }

  private def back(target: Target): Unit =
    MyLibrary.window(target) match
      case Some(key) => hash.update(_.catalogued(_.choosing(Some(key))))
      case None      =>
        target.view.foreach { state =>
          hash.update(_ => summon[Hashed[UiState]].state(Hashed.entries(LibraryPage.written(state))))
          explore()
        }

  private def bookmarkControls(bookmark: Bookmark, allowed: Allowed[Permission.PersonalWrite]): HtmlElement =
    given Allowed[Permission.PersonalWrite] = allowed
    val remove = Request.of(PersonalOperations, PersonalOperations.RemoveBookmark, transport)
    val edit = Request.of(PersonalOperations, PersonalOperations.EditBookmark, transport)
    val label: Var[Option[Bookmark.Label]] = Var(bookmark.label)
    form(
      Classes.of(Class.Toolbar),
      mutation(remove),
      mutation(edit),
      input(
        Classes.of(Class.Field),
        aria.label := "Bookmark label",
        value := bookmark.label.fold("")(LibraryPage.written(_)),
        onInput.mapToValue --> (text => label.set(MyLibrary.present[Bookmark.Label](text)))
      ),
      button(Classes.of(Class.Btn), typ := "submit", "Rename"),
      button(Classes.of(Class.Btn), typ := "button", "Remove bookmark", onClick --> (_ => remove.run(bookmark.id))),
      onSubmit.preventDefault --> (_ => edit.run((bookmark.id, Bookmark.Edit(label.now()))))
    )

  private def noteRow(note: Note, held: Entitlements): HtmlElement = articleTag(
    Classes.of(Class.ShelfRow),
    button(Classes.of(Class.Btn), LibraryPage.written(note.title), onClick --> (_ => back(note.target))),
    div(Classes.of(Class.ReadingText), HtmlSink(Val(NoteMarkup.of(note.text))).bound),
    held.allowed[Permission.PersonalWrite].fold(emptyNode) { allowed =>
      given Allowed[Permission.PersonalWrite] = allowed
      val remove = Request.of(PersonalOperations, PersonalOperations.RemoveNote, transport)
      div(
        mutation(remove),
        editor(note.target, note.title, Some(note), allowed),
        Confirmation(
          action = "Delete note",
          question = "Delete this note? It cannot be brought back here.",
          act = () => remove.run(note.id)
        ).element
      )
    }
  )

  private def editor(
      target: Target,
      title: Target.Title,
      note: Option[Note],
      allowed: Allowed[Permission.PersonalWrite]
  ): HtmlElement =
    given Allowed[Permission.PersonalWrite] = allowed
    val key = MyLibrary.Draft(target, note.map(_.id))
    val text: Var[Option[Note.Text]] = Var(drafts.now().get(key).orElse(note.map(_.text)))
    val editing: Var[MyLibrary.Editor] = Var(MyLibrary.Editor.Closed)
    val preview: Var[MyLibrary.Preview] = Var(MyLibrary.Preview.Write)
    val add = Request.of(PersonalOperations, PersonalOperations.AddNote, transport)
    val edit = Request.of(PersonalOperations, PersonalOperations.EditNote, transport)
    def saved(loaded: Loaded[Note]): Unit = loaded match
      case Loaded.Ready(_) =>
        drafts.update(_ - key)
        editing.set(MyLibrary.Editor.Closed)
        changed.emit(())
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    div(
      status(add),
      status(edit),
      add.state --> saved,
      edit.state --> saved,
      button(
        Classes.of(Class.Btn),
        if note.isDefined then "Edit note" else "Add a note",
        onClick --> { _ =>
          text.set(drafts.now().get(key).orElse(note.map(_.text)))
          preview.set(MyLibrary.Preview.Write)
          editing.set(MyLibrary.Editor.Open)
        }
      ),
      child <-- editing.signal.map {
        case MyLibrary.Editor.Closed => div()
        case MyLibrary.Editor.Open   =>
          form(
            Classes.of(Class.NoteEditor),
            p(Classes.of(Class.Muted), "Drafts are kept while this page stays open."),
            onKeyDown --> { event =>
              if event.key == "Escape" then event.preventDefault()
              event.stopPropagation()
              editing.set(MyLibrary.Editor.Closed)
            },
            div(
              Classes.of(Class.BtnGroup),
              button(
                Classes.of(Class.Btn),
                typ := "button",
                "Write",
                onClick --> (_ => preview.set(MyLibrary.Preview.Write))
              ),
              button(
                Classes.of(Class.Btn),
                typ := "button",
                "Preview",
                onClick --> (_ => preview.set(MyLibrary.Preview.Preview))
              )
            ),
            textArea(
              Classes.of(Class.Field),
              Classes.when(preview.signal.map(_ == MyLibrary.Preview.Preview), Class.IsHidden),
              aria.label := "Your note",
              controlled(
                value <-- text.signal.map(_.fold("")(LibraryPage.written(_))),
                onInput.mapToValue --> { raw =>
                  val parsed = MyLibrary.noteText(raw)
                  text.set(parsed)
                  drafts.update(held => parsed.fold(held - key)(value => held.updated(key, value)))
                }
              )
            ),
            div(
              Classes.of(Class.ReadingText),
              Classes.when(preview.signal.map(_ == MyLibrary.Preview.Write), Class.IsHidden),
              HtmlSink(
                text.signal
                  .combineWith(preview.signal)
                  .map((text, mode) =>
                    if mode == MyLibrary.Preview.Write then Html.empty else text.fold(Html.empty)(NoteMarkup.of(_))
                  )
              ).bound
            ),
            button(Classes.of(Class.Btn), typ := "submit", "Save note", disabled <-- text.signal.map(_.isEmpty)),
            button(
              Classes.of(Class.Btn),
              typ := "button",
              "Close draft",
              onClick --> (_ => editing.set(MyLibrary.Editor.Closed))
            ),
            button(
              Classes.of(Class.Btn),
              typ := "button",
              "Discard draft",
              onClick --> { _ =>
                drafts.update(_ - key); text.set(note.map(_.text)); editing.set(MyLibrary.Editor.Closed)
              }
            ),
            onSubmit.preventDefault --> (_ =>
              text
                .now()
                .foreach(value =>
                  note.fold(add.run(Note.New(target, value, Some(title))))(existing =>
                    edit.run((existing.id, Note.Edit(value, Some(existing.updatedAt))))
                  )
                )
            )
          )
      }
    )

  private def status[I, O](request: Request[I, O]): HtmlElement = p(
    Classes.bound(request.state.map(Sidebar.statusClasses)),
    child.text <-- request.state.map(Sidebar.line[O](_ => ""))
  )

  private def mutation[I, O](request: Request[I, O]): HtmlElement = div(
    status(request),
    request.state --> {
      case Loaded.Ready(_) => changed.emit(())
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    }
  )

object MyLibrary:
  type Byline = Byline.T
  object Byline extends Newtype[String, Pure]

  final case class Draft(target: Target, note: Option[Note.Id])
  enum Editor derives CanEqual:
    case Open, Closed
  enum Preview derives CanEqual:
    case Write, Preview
  enum Copied derives CanEqual:
    case Idle, Done, Failed

  def present[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option(text.trim).filter(_.nonEmpty).flatMap(dom.read(_).toOption)

  def noteText(text: String): Option[Note.Text] =
    Option.when(text.trim.nonEmpty)(text).flatMap(summon[DomValue[Note.Text]].read(_).toOption)

  def target(kind: Target.Kind, key: Target.Key): Target =
    Target(kind, Some(key), None, None, None, from = None, to = None, None)

  def view(state: UiState): Target = Target(
    Target.Kind.View,
    None,
    None,
    None,
    None,
    from = state.filter.from,
    to = state.filter.to,
    summon[DomValue[Target.State]].read(Hashed.fragment(summon[Hashed[UiState]].entries(state))).toOption
  )

  def source(key: Citekey): Target = target(Target.Kind.Source, Target.Key.lift.rewrapped(key))
  def article(key: Slug): Target = target(Target.Kind.Article, Target.Key.lift.rewrapped(key))

  def window(target: Target): Option[WindowKey] = target.kind match
    case Target.Kind.Source  => target.id.map(id => WindowKey.Source(Citekey.lift.rewrapped(id)))
    case Target.Kind.Article => target.id.map(id => WindowKey.Article(Slug.lift.rewrapped(id)))
    case Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture | Target.Kind.Goal | Target.Kind.View |
        Target.Kind.Point | Target.Kind.Period =>
      None

  def same(left: Target, right: Target): Boolean = left.kind == right.kind && left.id == right.id &&
    left.lat == right.lat && left.lon == right.lon && left.zoom == right.zoom && left.from == right.from && left.to == right.to && left.view == right.view
  def matches(mark: ReadMark, target: Target): Boolean = mark.kind == target.kind && target.id.contains(mark.id)
  def read(mark: ReadMark): Boolean = mark.read == ReadMark.Read(literal = true)

  def next(page: UnreadPage): Option[UnreadPage.Offset] =
    Position.next(page)

  private type Position = Position.T
  private object Position extends Newtype[Int, Pure]:
    def next(page: UnreadPage): Option[UnreadPage.Offset] =
      val start: Position = lift.carried(page.offset)
      val total: Position = lift.carried(page.total)
      val after = unwrap(start) + page.rows.size
      Option.when(page.rows.nonEmpty && after < unwrap(total))(UnreadPage.Offset.lift.carried(carry(after)))
