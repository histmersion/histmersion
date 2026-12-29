package com.histmersion
package web.library

import api.kernel.Html
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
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
import web.widgets.Icon
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Node}

import java.time.Clock

import scala.scalajs.js.JavaScriptException

final class MyLibrary(
    hash: HashState[UiState],
    open: WindowKey => Unit,
    explore: () => Unit,
    transport: Fetcher,
    clock: Clock
):
  def pin(key: WindowKey): Unit = open(key)
  def showMap(): Unit = explore()
  def unchoose(): Unit = hash.update(_.catalogued(_.choosing(None)))

  private val drafts: Var[Map[MyLibrary.Draft, Note.Text]] = Var(Map.empty)
  private val changed: EventBus[Unit] = new EventBus[Unit]
  private val saved: Var[Option[Vector[Bookmark]]] = Var(None)
  private val marks: Var[Option[Vector[ReadMark]]] = Var(None)
  private val noted: Var[Option[Int]] = Var(None)
  private val unreadTotal: Var[Option[ListRange.Position]] = Var(None)

  def unread(target: Target): Signal[Boolean] =
    marks.signal.map(rows =>
      rows.exists(listed => !listed.exists(mark => MyLibrary.matches(mark, target) && MyLibrary.read(mark)))
    )

  def count(shelf: LibraryPage.Shelf, everything: Signal[Option[ListRange.Position]]): Signal[Option[String]] =
    shelf match
      case LibraryPage.Shelf.Everything => everything.map(_.map(ListRange.groupedCount))
      case LibraryPage.Shelf.Bookmarks  => saved.signal.map(_.map(rows => ListRange.grouped(rows.size)))
      case LibraryPage.Shelf.Notes      => noted.signal.map(_.map(ListRange.grouped))
      case LibraryPage.Shelf.Unread     => unreadTotal.signal.map(_.map(ListRange.groupedCount))
      case LibraryPage.Shelf.Recent     =>
        marks.signal.map(_.map(rows => ListRange.grouped(rows.count(_.openedAt.isDefined))))

  def binders(held: Entitlements): HtmlElement = held.allowed[Permission.PersonalRead].fold(div()) { allowed =>
    given Allowed[Permission.PersonalRead] = allowed
    val request = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
    val reading = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
    val notes = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
    val left = Request.of(PersonalOperations, PersonalOperations.Unread, transport)
    val leftArticles = Request.of(PersonalOperations, PersonalOperations.Unread, transport)
    val unreadSources: Var[Option[ListRange.Position]] = Var(None)
    val unreadArticles: Var[Option[ListRange.Position]] = Var(None)
    def refresh(): Unit =
      val one = Some(ReadMark.Limit.lift.rewrapped(ListRange.Position.of(1)))
      request.run((None, None, None))
      reading.run((None, Some(ReadMark.Show.All), None))
      notes.run((None, None, None, None))
      left.run((Some(Target.Kind.Source), one, None))
      leftArticles.run((Some(Target.Kind.Article), one, None))
    div(
      status(request),
      request.state --> {
        case Loaded.Ready(rows) => saved.set(Some(rows))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      notes.state --> {
        case Loaded.Ready(rows) => noted.set(Some(rows.size))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      left.state --> {
        case Loaded.Ready(page) => unreadSources.set(Some(ListRange.Position.lift.rewrapped(page.total)))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      leftArticles.state --> {
        case Loaded.Ready(page) => unreadArticles.set(Some(ListRange.Position.lift.rewrapped(page.total)))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      unreadSources.signal.combineWith(unreadArticles.signal) --> { (sources, articles) =>
        unreadTotal.set(sources.zip(articles).map(ListRange.Position.sum))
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
        aria.label := s"More actions for ${LibraryPage.written(title)}",
        Icon.More.element,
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
                    if read then "Mark as unread" else "Mark as read",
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
    div(Classes.of(Class.PersonalItem), marking(target, title, held), notes(target, held))

  def notes(target: Target, held: Entitlements): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(div()) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      val notes = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
      def refresh(): Unit = notes.run((Some(target.kind), target.id, None, None))
      div(
        changed.events --> (_ => refresh()),
        status(notes),
        children <-- notes.state.map(_.shown.toVector.flatten).split(_.id)((_, note, _) => noteRow(note, held)),
        onMountCallback(_ => refresh())
      )
    }

  def marking(target: Target, title: Target.Title, held: Entitlements): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(div()) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      val bookmarks = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
      val reading = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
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
      div(
        Classes.of(Class.ItemActions),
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
            Classes.of(Class.BtnGroup),
            role := "group",
            aria.label := "Your marks",
            target.id.map(id => onMountCallback(_ => opened.run(ReadOpened(target.kind, id, Some(title))))),
            opened.state --> (_ => ()),
            mutation(add),
            mutation(remove),
            mutation(mark),
            child <-- marked.combineWith(read).map { (bookmark, isRead) =>
              div(
                Classes.of(Class.BtnGroup),
                button(
                  Classes.of(Class.Btn, Class.BtnSm),
                  Classes.when(Val(bookmark.isDefined), Class.IsOn),
                  aria.pressed := bookmark.isDefined.toString,
                  Icon.Bookmark.element,
                  if bookmark.isDefined then "Bookmarked" else "Bookmark",
                  onClick --> (_ =>
                    bookmark.fold(add.run(Bookmark.New(target, None, Some(title))))(saved => remove.run(saved.id))
                  )
                ),
                target.id.map(id =>
                  button(
                    Classes.of(Class.Btn, Class.BtnSm),
                    Classes.when(Val(isRead), Class.IsOn),
                    aria.pressed := isRead.toString,
                    Icon.Read.element,
                    if isRead then "Mark as unread" else "Mark as read",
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
        onMountCallback(_ => refresh())
      )
    }

  def shelves(held: Entitlements, shelf: LibraryPage.Shelf, kind: Target.Kind): HtmlElement =
    held.allowed[Permission.PersonalRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.PersonalRead] = allowed
      shelf match
        case LibraryPage.Shelf.Everything => div()
        case LibraryPage.Shelf.Bookmarks  =>
          val request = Request.of(PersonalOperations, PersonalOperations.Bookmarks, transport)
          val rows = request.state.map(_.shown.toVector.flatten)
          shelfList(
            shelf,
            request,
            rows.map(listed => s"${ListRange.grouped(listed.size)} bookmarks"),
            children <-- rows.combineWith(marks.signal).map { (listed, _) =>
              listed.map(bookmark =>
                shelfRow(
                  ShelfRow.of(bookmark, unread = isUnread(bookmark.target), now = clock.instant()),
                  held.allowed[Permission.PersonalWrite].fold(emptyNode)(allowed => bookmarkControls(bookmark, allowed))
                )
              )
            },
            rows.map(_.isEmpty),
            pager = emptyNode,
            run = () => request.run((None, None, None))
          )
        case LibraryPage.Shelf.Notes =>
          val request = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
          val rows = request.state.map(_.shown.toVector.flatten)
          shelfList(
            shelf,
            request,
            rows.map(listed => s"${ListRange.grouped(listed.size)} notes"),
            children <-- rows.combineWith(marks.signal).map { (listed, _) =>
              listed.map(note =>
                shelfRow(
                  ShelfRow.of(note, unread = isUnread(note.target), now = clock.instant()),
                  held.allowed[Permission.PersonalWrite].fold(emptyNode)(allowed => noteControls(note, allowed))
                )
              )
            },
            rows.map(_.isEmpty),
            pager = emptyNode,
            run = () => request.run((None, None, None, None))
          )
        case LibraryPage.Shelf.Recent =>
          val request = Request.of(PersonalOperations, PersonalOperations.Reading, transport)
          val rows = request.state.map(answer => ShelfRow.recent(answer.shown.toVector.flatten))
          shelfList(
            shelf,
            request,
            rows.map(listed => s"${ListRange.grouped(listed.size)} recently opened"),
            children <-- rows.map(_.map(mark => shelfRow(ShelfRow.of(mark, clock.instant()), emptyNode))),
            rows.map(_.isEmpty),
            pager = emptyNode,
            run = () => request.run((None, Some(ReadMark.Show.Opened), None))
          )
        case LibraryPage.Shelf.Unread =>
          val request = Request.of(PersonalOperations, PersonalOperations.Unread, transport)
          val cursor: Var[LibraryLists.Cursor[UnreadPage.Offset]] = Var(LibraryLists.Cursor.first)
          val current: Var[Option[UnreadPage]] = Var(None)
          val page = request.state.map(_.shown)
          shelfList(
            shelf,
            request,
            page.map(_.fold("Loading…")(MyLibrary.unreadLine)),
            children <-- page.combineWith(marks.signal).map { (shown, _) =>
              shown.toVector
                .flatMap(_.rows)
                .map(ShelfRow.of)
                .filter(row => isUnread(row.target))
                .map(row => shelfRow(row, emptyNode))
            },
            page.map(_.exists(_.rows.isEmpty)),
            pager = div(
              Classes.of(Class.BtnGroup, Class.LibraryPager),
              role := "group",
              aria.label := "Pages",
              page --> current.set,
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnSm),
                "‹ Previous",
                disabled <-- cursor.signal.map(_.previous.isEmpty),
                onClick --> { _ =>
                  val before = cursor.now().back
                  cursor.set(before)
                  request.run((Some(kind), MyLibrary.pageLimit, before.offset))
                }
              ),
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnSm),
                "Next ›",
                disabled <-- page.map(_.flatMap(MyLibrary.next).isEmpty),
                onClick --> { _ =>
                  current
                    .now()
                    .flatMap(MyLibrary.next)
                    .foreach { offset =>
                      val after = cursor.now().forward(offset)
                      cursor.set(after)
                      request.run((Some(kind), MyLibrary.pageLimit, after.offset))
                    }
                }
              )
            ),
            run = () => request.run((Some(kind), MyLibrary.pageLimit, cursor.now().offset))
          )
    }

  private def isUnread(target: Target): Boolean =
    ShelfRow.readable(target.kind) &&
      marks.now().exists(listed => !listed.exists(mark => MyLibrary.matches(mark, target) && MyLibrary.read(mark)))

  private def shelfList[I, O](
      shelf: LibraryPage.Shelf,
      request: Request[I, O],
      range: Signal[String],
      rows: Modifier[HtmlElement],
      empty: Signal[Boolean],
      pager: Modifier[HtmlElement],
      run: () => Unit
  ): HtmlElement =
    div(
      Classes.of(Class.ShelfList),
      onMouseOver.stopPropagation --> (_ => ()),
      dataAttr("shelf") := shelf.key,
      div(
        Classes.of(Class.LibraryToolbar, Class.Toolbar),
        span(Classes.of(Class.LibraryRange), role := "status", child.text <-- range),
        pager
      ),
      status(request),
      ul(Classes.of(Class.ShelfRows), aria.label := shelf.label, rows),
      child.maybe <-- empty.map(nothing =>
        Option.when(nothing)(p(Classes.of(Class.LibraryEmpty, Class.Muted), MyLibrary.emptyShelf(shelf)))
      ),
      changed.events --> (_ => run()),
      onMountCallback(_ => run())
    )

  private def shelfRow(row: ShelfRow, controls: Modifier[HtmlElement]): HtmlElement =
    val key = MyLibrary.window(row.target)
    val chosen = hash.current.map(state => key.isDefined && state.library.item == key)
    li(
      Classes.of(Class.ShelfRow),
      Classes.when(chosen, Class.IsChosen),
      div(
        Classes.of(Class.ShelfMain),
        span(Classes.of(Class.ShelfKind, Class.Muted), row.kind),
        a(
          Classes.of(Class.ShelfTitle),
          href := key.fold("/explore")(shown => s"#item=${shown.wire}"),
          Option.when(row.unread)(
            span(Classes.of(Class.UnreadDot), title := "Not read yet", aria.label := "Not read yet")
          ),
          row.name,
          onClick --> { event =>
            if LibraryLists.plain(event) then
              event.preventDefault()
              back(row.target)
          }
        ),
        Option.when(row.line.nonEmpty)(div(Classes.of(Class.ShelfLine), row.line)),
        Option.when(row.when.nonEmpty)(div(Classes.of(Class.ShelfWhen, Class.Muted), row.when))
      ),
      div(Classes.of(Class.ShelfActs, Class.BtnGroup), controls)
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

  private def noteControls(note: Note, allowed: Allowed[Permission.PersonalWrite]): HtmlElement =
    given Allowed[Permission.PersonalWrite] = allowed
    val remove = Request.of(PersonalOperations, PersonalOperations.RemoveNote, transport)
    div(
      mutation(remove),
      editor(note.target, note.title, Some(note), allowed),
      Confirmation(
        action = "Delete",
        question = "Delete this note? It cannot be brought back here.",
        act = () => remove.run(note.id)
      ).element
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
        Classes.of(Class.Btn, Class.BtnSm),
        Option.when(note.isEmpty)(Icon.Note.element),
        if note.isDefined then "Change" else "Add note",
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

  def pageLimit: Option[ReadMark.Limit] =
    ReadingPane.limit[ListRange.Position](Token.LibraryPage).map(ReadMark.Limit.lift.rewrapped(_))

  def unreadLine(page: UnreadPage): String =
    val first = ListRange.Position.lift.rewrapped(page.offset)
    val total = ListRange.Position.lift.rewrapped(page.total)
    if ListRange.Position.number(total) == 0 then "Nothing left to read"
    else s"${ListRange(offset = first, shown = page.rows.size, total = total).line("sources")} not read yet"

  def emptyShelf(shelf: LibraryPage.Shelf): String = shelf match
    case LibraryPage.Shelf.Bookmarks =>
      "No bookmarks yet. Bookmark a source, an article, a place or a view of the map with the ribbon button."
    case LibraryPage.Shelf.Notes =>
      "No notes yet. “Add note” on anything you read, or right-click the map to leave one at a place."
    case LibraryPage.Shelf.Recent =>
      "Nothing opened yet. What you open in the reading pane or in Explore is listed here."
    case LibraryPage.Shelf.Unread | LibraryPage.Shelf.Everything => "Everything here is marked read."

  private type Position = Position.T
  private object Position extends Newtype[Int, Pure]:
    def next(page: UnreadPage): Option[UnreadPage.Offset] =
      val start: Position = lift.carried(page.offset)
      val total: Position = lift.carried(page.total)
      val after = unwrap(start) + page.rows.size
      Option.when(page.rows.nonEmpty && after < unwrap(total))(UnreadPage.Offset.lift.carried(carry(after)))
