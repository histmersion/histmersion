package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.personal.Target
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import web.explore.{Delay, Explore, Filter}
import web.explore.results.Sidebar
import web.kernel.entitlement.Entitlements
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.HashState
import web.kernel.route.Hashed
import web.layout.{Drawer, MobileChrome}
import web.shell.{LibrarySection, Route}
import web.widgets.Icon
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

import java.time.Clock

final class LibraryPage(
    hash: HashState[UiState],
    open: WindowKey => Unit,
    go: Route => Unit,
    transport: Fetcher,
    named: (WindowKey, WindowKey.Caption) => Unit,
    clock: Clock,
    chrome: MobileChrome
):
  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)
  private val personal = MyLibrary(hash, open, () => go(Route.Explore), transport, clock)
  private val changed: EventBus[Citekey] = new EventBus[Citekey]
  private val reading = ReadingPane(transport, personal, named, changed.events, changed.emit)
  private val adding = AddSources(go)
  private val tally = LibraryLists.Tally()

  def window(key: WindowKey, held: Entitlements): HtmlElement = key match
    case WindowKey.Upload          => configured(LibraryPage.Shown.Bare(LibrarySection.Upload), held)
    case WindowKey.UploadFor(item) =>
      div(
        Classes.of(Class.LibraryPage),
        child <-- config.state.map(_.shown).distinct.map {
          case None =>
            p(
              Classes.bound(config.state.map(Sidebar.statusClasses)),
              child.text <-- config.state.map(Explore.settingsLine)
            )
          case Some(settings) =>
            held
              .allowed[Permission.LibraryWrite]
              .fold(Sidebar.refused)(allowed =>
                UploadForm(
                  allowed,
                  held,
                  transport,
                  open,
                  Delay.configured(settings.debounce.suggestMs),
                  Some(item)
                ).element
              )
        },
        onMountCallback(_ => config.run(()))
      )
    case WindowKey.Merge => configured(LibraryPage.Shown.Bare(LibrarySection.Merge), held)
    case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.Graph(_) | WindowKey.EditSource(_) =>
      reading.element(key, held)
    case WindowKey.Jobs | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About |
        WindowKey.Runs | WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalBoard |
        WindowKey.GoalPage(_) | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      div()

  def element(section: LibrarySection, held: Entitlements): HtmlElement =
    configured(LibraryPage.Shown.Paged(section), held)

  private def configured(shown: LibraryPage.Shown, held: Entitlements): HtmlElement = div(
    Classes.of(Class.LibraryPage),
    personal.menu.element,
    child <-- config.state.map(_.shown).distinct.map {
      case None =>
        p(Classes.bound(config.state.map(Sidebar.statusClasses)), child.text <-- config.state.map(Explore.settingsLine))
      case Some(settings) =>
        shown match
          case LibraryPage.Shown.Bare(section) => form(section, held, settings)
          case LibraryPage.Shown.Paged(section @ (LibrarySection.Sources | LibrarySection.Articles)) =>
            browse(section, held, settings)
          case LibraryPage.Shown.Paged(section @ (LibrarySection.Doi | LibrarySection.Upload | LibrarySection.Merge)) =>
            adding.page(section, form(section, held, settings))
    },
    onMountCallback(_ => config.run(()))
  )

  private def form(section: LibrarySection, held: Entitlements, settings: UiConfig): HtmlElement = section match
    case LibrarySection.Doi =>
      held.allowed[Permission.LibraryWrite].fold(Sidebar.refused)(allowed => DoiForm(allowed, transport, open).element)
    case LibrarySection.Upload =>
      held
        .allowed[Permission.LibraryWrite]
        .fold(Sidebar.refused)(allowed =>
          UploadForm(allowed, held, transport, open, Delay.configured(settings.debounce.suggestMs), None).element
        )
    case LibrarySection.Merge                             => MergeView(hash, held, transport, settings, open).element
    case LibrarySection.Sources | LibrarySection.Articles => div()

  def top(held: Entitlements, settings: UiConfig): HtmlElement =
    val lists = LibraryLists(hash, transport, settings, personal, held, changed.events.map(_ => ()))
    navTag(
      Classes.of(Class.MyLibrary),
      aria.label := "My library",
      lists.counts(tally),
      personal.binders(held),
      h2(Classes.of(Class.MyLibraryTitle), "My library"),
      LibraryPage.Shelf.values.toVector.map { shelf =>
        val on = hash.current.map(_.library.shelf == shelf)
        a(
          Classes.of(Class.ShelfLink),
          Classes.when(on, Class.IsCurrent),
          dataAttr("shelf") := shelf.key,
          aria.current <-- on.map(if _ then "page" else "false"),
          href := AddSources.path(LibrarySection.Sources),
          onClick --> { event =>
            event.preventDefault()
            hash.update(_.catalogued(_.shelved(shelf)))
          },
          span(Classes.of(Class.ShelfLabel), shelf.label),
          child.maybe <-- personal.count(shelf, tally.everything).map(_.map(n => span(Classes.of(Class.ShelfCount), n)))
        )
      }
    )

  def foot(held: Entitlements): HtmlElement =
    div(
      Classes.of(Class.LibraryFoot),
      personal.savedView(held),
      a(
        Classes.of(Class.Btn, Class.BtnBlock, Class.ShowOnMap),
        href := "/explore",
        "Show these on the map",
        onClick --> { event =>
          event.preventDefault()
          go(Route.Explore)
        }
      )
    )

  private def filtersButton(settings: UiConfig): HtmlElement =
    val active = hash.current.map(_.filter.active(settings.time).size).distinct
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.LibraryFilters),
      aria.expanded <-- chrome.drawer.map(_.contains(Drawer.Filters)),
      Icon.Filter.element,
      Drawer.Filters.title,
      child.maybe <-- active.map(count => Option.when(count > 0)(span(Classes.of(Class.RailCount), count.toString))),
      onClick --> (_ => chrome.toggle(Drawer.Filters))
    )

  private def browse(section: LibrarySection, held: Entitlements, settings: UiConfig): HtmlElement =
    val lists = LibraryLists(hash, transport, settings, personal, held, changed.events.map(_ => ()))
    div(
      Classes.of(Class.LibraryGrid),
      Classes.when(hash.current.map(_.library.item.isDefined), Class.HasItem),
      div(
        Classes.of(Class.LibraryList),
        div(
          Classes.of(Class.LibraryHead),
          navTag(
            Classes.of(Class.LibraryTabs),
            aria.label := "What to list",
            tab(shown = LibrarySection.Sources, on = section, total = tally.sources.signal),
            tab(shown = LibrarySection.Articles, on = section, total = tally.articles.signal)
          ),
          div(Classes.of(Class.LibraryHeadEnd), filtersButton(settings), adding.menu)
        ),
        child <-- hash.current.map(_.library.shelf).distinct.map {
          case LibraryPage.Shelf.Everything =>
            section match
              case LibrarySection.Articles =>
                held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(lists.articles)
              case LibrarySection.Sources =>
                held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(lists.sources(_, sort))
              case LibrarySection.Upload | LibrarySection.Doi | LibrarySection.Merge => div()
          case LibraryPage.Shelf.Bookmarks => personal.shelves(held, LibraryPage.Shelf.Bookmarks, kind(section))
          case LibraryPage.Shelf.Notes     => personal.shelves(held, LibraryPage.Shelf.Notes, kind(section))
          case LibraryPage.Shelf.Unread    => personal.shelves(held, LibraryPage.Shelf.Unread, kind(section))
          case LibraryPage.Shelf.Recent    => personal.shelves(held, LibraryPage.Shelf.Recent, kind(section))
        }
      ),
      asideTag(
        Classes.of(Class.ReadingPane),
        aria.label := "Reading pane",
        child <-- hash.current
          .map(_.library.item)
          .distinct
          .map(
            _.fold(
              div(
                Classes.of(Class.ReadingEmpty, Class.Muted),
                p(
                  if section == LibrarySection.Articles then "Choose an article to read it here."
                  else "Choose a source to read it here."
                ),
                p("↑ and ↓ move through the list; Enter opens the whole page.")
              )
            )(key => reading.pane(key, held, lists.row(key)))
          )
      )
    )

  private def tab(
      shown: LibrarySection,
      on: LibrarySection,
      total: Signal[Option[ListRange.Position]]
  ): HtmlElement =
    a(
      Classes.of(Class.LibraryTab),
      Classes.when(Val(shown == on), Class.IsCurrent),
      aria.current := (if shown == on then "page" else "false"),
      href := AddSources.path(shown),
      onClick --> { event =>
        if LibraryLists.plain(event) then
          event.preventDefault()
          hash.update(_.catalogued(_.choosing(None)))
          go(Route.Library(shown))
      },
      AddSources.label(shown),
      span(
        Classes.of(Class.LibraryTabCount),
        child.text <-- total.map(_.fold("")(n => s" · ${ListRange.groupedCount(n)}"))
      )
    )

  private def kind(section: LibrarySection): Target.Kind = section match
    case LibrarySection.Articles => Target.Kind.Article
    case LibrarySection.Sources | LibrarySection.Upload | LibrarySection.Doi | LibrarySection.Merge =>
      Target.Kind.Source

  private def sort: HtmlElement =
    label(
      Classes.of(Class.LibrarySort),
      span(Classes.of(Class.Muted), "Sort "),
      select(
        Classes.of(Class.Field),
        idAttr := "library-sort",
        LibrarySort.values.toVector.map(sort => option(value := sort.word, sort.label)),
        controlled(
          value <-- hash.current.map(state => LibrarySort.of(state.library.order).word),
          onChange.mapToValue --> (word => hash.update(_.catalogued(_.sorted(LibrarySort.chosen(word)))))
        )
      )
    )

object LibraryPage:
  enum Shown derives CanEqual:
    case Bare(section: LibrarySection)
    case Paged(section: LibrarySection)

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
    case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs | WindowKey.Upload | WindowKey.UploadFor(_) |
        WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About | WindowKey.Runs |
        WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalBoard | WindowKey.GoalPage(_) |
        WindowKey.Merge | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      false

  def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
