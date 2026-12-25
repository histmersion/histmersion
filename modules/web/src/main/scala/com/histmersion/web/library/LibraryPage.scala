package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import web.explore.{Delay, Explore, Filter, QueryBar, SearchDraft}
import web.explore.results.Sidebar
import web.kernel.entitlement.Entitlements
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.HashState
import web.kernel.route.Hashed
import web.shell.LibrarySection
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

final class LibraryPage(
    hash: HashState[UiState],
    open: WindowKey => Unit,
    explore: () => Unit,
    transport: Fetcher,
    named: (WindowKey, WindowKey.Caption) => Unit
):
  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)
  private val personal = MyLibrary(hash, open, explore, transport)
  private val changed: EventBus[Citekey] = new EventBus[Citekey]
  private val reading = ReadingPane(transport, personal, named, changed.events, changed.emit)

  def window(key: WindowKey, held: Entitlements): HtmlElement = key match
    case WindowKey.Upload => element(LibrarySection.Upload, held)
    case WindowKey.Merge  => element(LibrarySection.Merge, held)
    case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.Graph(_) | WindowKey.EditSource(_) =>
      reading.element(key, held)
    case WindowKey.Jobs | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About |
        WindowKey.Runs | WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalPage(_) |
        WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      div()

  def element(section: LibrarySection, held: Entitlements): HtmlElement = div(
    Classes.of(Class.LibraryPage),
    child <-- config.state.map(_.shown).distinct.map {
      case None =>
        p(Classes.bound(config.state.map(Sidebar.statusClasses)), child.text <-- config.state.map(Explore.settingsLine))
      case Some(settings) =>
        section match
          case LibrarySection.Sources | LibrarySection.Articles => browse(section, held, settings)
          case LibrarySection.Doi                               =>
            held
              .allowed[Permission.LibraryWrite]
              .fold(Sidebar.refused)(allowed => DoiForm(allowed, transport, open).element)
          case LibrarySection.Upload =>
            held
              .allowed[Permission.LibraryWrite]
              .fold(Sidebar.refused)(allowed => UploadForm(allowed, transport).element)
          case LibrarySection.Merge => MergeForm(held, transport, settings.jobPollMs).element
    },
    onMountCallback(_ => config.run(()))
  )

  private def browse(section: LibrarySection, held: Entitlements, settings: UiConfig): HtmlElement =
    val lists = LibraryLists(hash, transport, settings, personal, held, changed.events.map(_ => ()))
    val filter = hash.current.map(_.filter).distinct
    val refine: (Filter => Filter) => Unit = change => hash.update(_.filtered(change))
    val draft = SearchDraft(filter, refine, Delay.configured(settings.debounce.searchMs))
    div(
      Classes.of(Class.LibraryGrid),
      Classes.when(hash.current.map(_.library.item.isDefined), Class.HasItem),
      draft.binders,
      navTag(
        Classes.of(Class.MyLibrary),
        personal.binders(held),
        aria.label := "My library",
        h2("My library"),
        LibraryPage.Shelf.values.toVector.map(shelf =>
          button(
            Classes.of(Class.Btn, Class.BtnBlock, Class.BtnToggle),
            Classes.when(hash.current.map(_.library.shelf == shelf), Class.IsCurrent),
            shelf.label,
            onClick --> (_ => hash.update(_.catalogued(_.shelved(shelf))))
          )
        ),
        personal.savedView(held)
      ),
      div(
        Classes.of(Class.LibraryList),
        QueryBar(held, transport, settings, draft).element,
        select(
          Classes.of(Class.Field),
          aria.label := "Sort the sources",
          option(value := "", "Default order"),
          Filter.Order.values.toVector.map(order => option(value := order.word, order.label)),
          controlled(
            value <-- hash.current.map(_.library.order.fold("")(_.word)),
            onChange.mapToValue --> (word => hash.update(_.catalogued(_.sorted(Filter.Order.worded(word)))))
          )
        ),
        child <-- hash.current.map(_.library.shelf).distinct.map {
          case LibraryPage.Shelf.Everything =>
            section match
              case LibrarySection.Articles =>
                held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(lists.articles)
              case LibrarySection.Sources => held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(lists.sources)
              case LibrarySection.Upload | LibrarySection.Doi | LibrarySection.Merge => div()
          case LibraryPage.Shelf.Bookmarks => personal.shelves(held, LibraryPage.Shelf.Bookmarks)
          case LibraryPage.Shelf.Notes     => personal.shelves(held, LibraryPage.Shelf.Notes)
          case LibraryPage.Shelf.Unread    => personal.shelves(held, LibraryPage.Shelf.Unread)
          case LibraryPage.Shelf.Recent    => personal.shelves(held, LibraryPage.Shelf.Recent)
        }
      ),
      asideTag(
        Classes.of(Class.ReadingPane),
        aria.label := "Reading pane",
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.ReadingBack),
          "← Back to list",
          onClick --> (_ => hash.update(_.catalogued(_.choosing(None))))
        ),
        child <-- hash.current
          .map(_.library.item)
          .distinct
          .map(_.fold(p(Classes.of(Class.Muted), "Choose an item to read."))(reading.element(_, held)))
      )
    )

object LibraryPage:
  enum Shelf derives CanEqual:
    case Everything, Bookmarks, Notes, Unread, Recent

    def key: String = this match
      case Everything => "all"
      case Bookmarks  => "bookmarks"
      case Notes      => "notes"
      case Unread     => "unread"
      case Recent     => "recent"

    def label: String = this match
      case Everything => "Everything"
      case Bookmarks  => "Bookmarks"
      case Notes      => "My notes"
      case Unread     => "Not read yet"
      case Recent     => "Recently opened"

  object Shelf:
    def keyed(key: String): Option[Shelf] = values.find(_.key == key)

  final case class State(shelf: Shelf, item: Option[WindowKey], order: Option[Filter.Order]) derives CanEqual:
    def choosing(chosen: Option[WindowKey]): State = State(shelf, chosen.filter(readable), order)
    def shelved(shown: Shelf): State = State(shown, None, order)
    def sorted(shown: Option[Filter.Order]): State = State(shelf, item, shown)

  object State:
    def empty: State = State(Shelf.Everything, None, None)

    given Hashed[State]:
      def entries(state: State): Vector[Hashed.Entry] =
        Option.when(state.shelf != Shelf.Everything)(Hashed.Entry(key = "shelf", text = state.shelf.key)).toVector ++
          state.item.filter(readable).map(key => Hashed.Entry(key = "item", text = key.wire)).toVector ++
          state.order.map(order => Hashed.Entry(key = "librarySort", text = order.word)).toVector

      def state(entries: Vector[Hashed.Entry]): State = State(
        entries
          .filter(_.key == "shelf")
          .flatMap(entry => Shelf.keyed(entry.text))
          .lastOption
          .getOrElse(Shelf.Everything),
        entries.filter(_.key == "item").flatMap(entry => WindowKey.parse(entry.text)).filter(readable).lastOption,
        entries.filter(_.key == "librarySort").flatMap(entry => Filter.Order.worded(entry.text)).lastOption
      )

  enum Step derives CanEqual:
    case Next, Previous, First, Last

  def moved[A](rows: Vector[A], chosen: Option[A], step: Step)(using CanEqual[A, A]): Option[A] =
    step match
      case Step.First => rows.headOption
      case Step.Last  => rows.lastOption
      case Step.Next  =>
        chosen
          .flatMap(current => rows.dropWhile(_ != current).drop(1).headOption)
          .orElse(chosen.filter(rows.contains))
          .orElse(rows.headOption)
      case Step.Previous => moved(rows.reverse, chosen, Step.Next)

  def keyed(key: String): Option[Step] = key match
    case "ArrowDown" => Some(Step.Next)
    case "ArrowUp"   => Some(Step.Previous)
    case "Home"      => Some(Step.First)
    case "End"       => Some(Step.Last)
    case _           => None

  private def readable(key: WindowKey): Boolean = key match
    case WindowKey.Source(_) | WindowKey.Article(_) => true
    case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.Acquire |
        WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs | WindowKey.Models |
        WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalPage(_) | WindowKey.Merge | WindowKey.Managers |
        WindowKey.Run(_) | WindowKey.Manager(_) =>
      false

  def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
