package com.histmersion
package web.shell

import api.automation.worklists.QueueItem
import api.kernel.operation.Permission
import api.kernel.problem.Error
import api.kernel.style.Class
import api.settings.instance.{Health, Info, InstanceOperations, Session, UiConfig}
import kernel.boundary.dom.DomValue
import web.activity.{Activity, JobList}
import web.activity.Activity.Tab as ActivityTab
import web.automation.{Automation, RunControls}
import web.explore.{Delay, Explore, ExplorePage, SearchDraft}
import web.graph.GraphPanel
import web.items.ItemPage
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.SystemMotion
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, PageBuild, Reachability, Request}
import web.kernel.route.{HashState, Router}
import web.layout.{Drawer, MobileChrome, PageWidth}
import web.library.LibraryPage
import web.research.{ListState, Research}
import web.settings.Preferences
import web.windows.{Desk, UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.window

import java.time.Clock

final class Shell(
    router: Router[Route],
    hash: HashState[UiState],
    direct: Fetcher,
    build: PageBuild,
    motion: Signal[SystemMotion],
    clock: Clock
):
  private val reach: Reachability.Watched = Reachability.watched(direct)

  private val transport: Fetcher = reach.fetcher

  private val session: Request[Unit, Session] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Session, transport)
  private val version: Request[Unit, Info] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Version, transport)

  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  private val screen: Var[PageWidth.Screen] = Var(PageWidth.Screen.measured())

  private val width: Signal[PageWidth] =
    config.state
      .map(_.shown.map(PageWidth.Limits.of))
      .combineWith(screen.signal)
      .map((limits, measured) => PageWidth.of(measured, limits))
      .distinct

  private val notices: Notices =
    Notices(transport, hash.current.map(_.open).combineWith(router.current).map(Notices.Watched.apply).distinct)

  private val chrome: MobileChrome = MobileChrome(width, notices.anyFresh)

  private val sessionSeen: Var[Loaded[Session]] = Var(Loaded.Idle)

  private val gate: KeyGate = KeyGate(transport)

  private val desk: Desk = Desk(hash, key => gated(windowContent(key)))

  private val exploreMap: ExplorePage = ExplorePage(hash, transport, motion, desk.open, chrome, router.go)
  private val explore: Explore = Explore(hash, desk.open, transport, exploreMap, chrome, clock)

  private val library: LibraryPage =
    LibraryPage(hash, desk.open, route => router.go(route), transport, desk.retitle, clock, chrome)

  private val automation: Automation =
    Automation(hash, router, desk.open, transport, clock, listed = Some((job, held) => research.jobItems(job, held)))

  private val research: Research =
    Research(hash, router, desk.open, transport, clock, Some((slug, held) => automation.schedules(slug, held)))

  private val activity: Activity = Activity(
    hash,
    router,
    transport,
    clock,
    worklog = Some((held, ticks) => research.lists(ListState.Kind.Log, held, ticks)),
    agentWork = Some((tab, held) => automation.page(Route.Activity(tab), held)),
    runControls = Some((id, status, held, changed) => RunControls(transport, held).element(id, status, changed)),
    jobControls = Some((id, status, held, changed) => ItemPage(held, transport).controlsFor(id, status, changed))
  )

  private val entitlements: Signal[Entitlements] =
    sessionSeen.signal.map(_.shown.fold(Entitlements.none)(Shell.entitlements)).distinct

  private val locked: Signal[Boolean] = sessionSeen.signal.map(Shell.locked).distinct

  private val opened: Signal[Shell.Gate] = sessionSeen.signal.map(Shell.gate).distinct

  private val topBar: TopBar = TopBar(transport, router.current, router.go, entitlements, config.state)

  private val settings: Preferences =
    Preferences(transport, desk.open, router.go, topBar.theme, hash, exploreMap.baseCredits)

  private val exploreVisited: Var[Boolean] = Var(false)

  private val exploreShown: Signal[Boolean] =
    router.current.combineWith(locked).map((route, held) => !held && route == Route.Explore).distinct

  def element: HtmlElement =
    div(
      Classes.of(Class.Shell),
      Classes.bound(width.map(_.classes)),
      Classes.when(router.current.map(route => !Shell.navigated(route)).distinct, Class.IsNavless),
      Classes.when(router.current.map(_ == Route.Explore).distinct, Class.IsExploring),
      Classes.when(router.current.map(_ == Route.Setup).distinct, Class.IsSetup),
      windowEvents(_.onResize) --> (_ => screen.set(PageWidth.Screen.measured())),
      session.state --> sessionSeen.writer,
      config.state
        .map(_.shown.map(_.setupDue))
        .changes
        .collect { case Some(due) => due }
        .take(1)
        .withCurrentValueOf(router.current) --> ((due, current) =>
        if Shell.toSetup(due, current) then router.go(Route.Setup)
      ),
      version.state --> Observer.empty,
      topBar.theme.signal --> Theme.shown,
      updated,
      unreachable,
      bar,
      navigation,
      mainTag(
        Classes.of(Class.ShellMain),
        Classes.when(router.current.map(Shell.flush).distinct, Class.IsFlush),
        exploreShown --> (shown => if shown then exploreVisited.set(true)),
        child <-- exploreVisited.signal.distinct.map(visited => if visited then exploreKept else emptyNode),
        child <-- router.current.combineWith(locked).map { (route, locked) =>
          if locked then gate.element else if route == Route.Explore then emptyNode else gated(page(route))
        }
      ),
      desk.taskBar,
      child <-- config.state.map(Explore.ready).distinct.combineWith(entitlements).map { (ready, held) =>
        ready.fold(emptyNode)(settings => notices.tracking(held, Activity.ticks(settings)))
      },
      child <-- locked.map(locked => if locked then emptyNode else desk.element),
      child <-- config.state.map(Explore.ready).distinct.map(_.fold(emptyNode)(previews)),
      onMountCallback(_ =>
        session.run(())
        version.run(())
        config.run(())
      )
    )

  private def updated: HtmlElement =
    div(
      Classes.of(Class.BuildUpdated),
      Classes.when(build.updated, Class.IsOn),
      role := "alert",
      span("Histmersion was updated — reload to use the new version."),
      button(Classes.of(Class.Btn), "Reload", onClick --> (_ => window.location.reload()))
    )

  private def unreachable: HtmlElement =
    div(
      Classes.of(Class.ServerUnreachable),
      Classes.when(reach.state.map(_ == Reachability.Unreachable), Class.IsOn),
      role := "alert",
      span(Shell.unreachableNotice),
      button(
        Classes.of(Class.Btn),
        typ := "button",
        "Try again",
        onClick --> { _ =>
          version.run(())
          if sessionSeen.now().shown.isEmpty then session.run(())
        }
      )
    )

  private def exploreKept: HtmlElement =
    div(
      Classes.of(Class.Explore),
      Classes.when(exploreShown.map(!_), Class.IsAway),
      child <-- opened.map(shown =>
        Shell.closed(shown).getOrElse(div(Classes.of(Class.Explore), child <-- entitlements.map(explore.element)))
      )
    )

  private def gated(content: => HtmlElement): HtmlElement =
    div(child <-- opened.map(shown => Shell.closed(shown).getOrElse(content)))

  private def bar: HtmlElement =
    topBar.element(
      search,
      opened
        .combineWith(entitlements)
        .distinct
        .map((shown, held) => Shell.closed(shown).fold[Node](automation.pills(held))(_ => emptyNode))
    )

  private def previews(settings: UiConfig): HtmlElement =
    val preview = Preview(transport, settings, Preview.Pause.Configured)
    div(preview.closing(router.current.changes), child <-- entitlements.map(preview.element))

  private def search(settings: UiConfig): HtmlElement =
    val draft = SearchDraft(
      hash.current.map(_.filter).distinct,
      change => hash.update(_.filtered(change)),
      Delay.configured(settings.debounce.searchMs)
    )
    TopSearch(draft, router.current, router.go).element

  private def navigation: HtmlElement =
    navTag(
      Classes.of(Class.ShellNav),
      children <-- router.current.combineWith(config.state.map(_.shown.map(_.agentsEnabled)).distinct).map {
        (current, agents) =>
          if Shell.navigated(current) then
            current.tab.toVector
              .flatMap(_.sections)
              .filter(route => Shell.offered(route, agents))
              .flatMap(route =>
                Shell
                  .groupBefore(route)
                  .toVector
                  .map(group => div(Classes.of(Class.SideGroup), group)) :+ sectionButton(
                  route
                )
              ) ++ Option.when(current.tab.contains(Route.Tab.Settings))(setupAgain).toVector ++
              Option.when(current.tab.contains(Route.Tab.Research))(researchNote).toVector
          else Vector.empty
      }
    )

  private def researchNote: HtmlElement =
    p(
      Classes.of(Class.SideNote, Class.Muted),
      "The backlog holds the agents' next steps. “To acquire” holds books and papers only you can get."
    )

  private def setupAgain: HtmlElement =
    a(
      Classes.of(Class.SideLink, Class.SetupAgain),
      Route.followed(Route.Setup, router.go),
      span(Classes.of(Class.SideLabel), "Run the setup again")
    )

  private def sectionButton(route: Route): HtmlElement =
    a(
      Classes.of(Class.SideLink),
      Classes.when(router.current.map(_ == route), Class.IsCurrent),
      aria.current <-- router.current.map(current => if current == route then "page" else "false"),
      Route.followed(route, router.go),
      span(Classes.of(Class.SideLabel), route.label),
      notices.badge(route)
    )

  private def page(route: Route): HtmlElement = route match
    case Route.Settings(SettingsSection.About) =>
      div(child <-- entitlements.map(settings.element(SettingsSection.About, _)), aboutFacts)
    case Route.Explore                                                               => div()
    case Route.Library(section @ (LibrarySection.Sources | LibrarySection.Articles)) =>
      div(
        Classes.of(Class.LibraryFiltered),
        chrome.binders,
        chrome.scrim,
        chrome.holding(
          Drawer.Filters,
          child <-- config.state.map(Explore.ready).distinct.combineWith(entitlements).map { (ready, held) =>
            ready.fold(emptyNode)(settings =>
              explore.filters(held, settings, top = library.top(held, settings), foot = library.foot(held))
            )
          }
        ),
        div(Classes.of(Class.LibraryFilteredBody), child <-- entitlements.map(held => library.element(section, held)))
      )
    case Route.Library(section)  => div(child <-- entitlements.map(held => library.element(section, held)))
    case Route.Settings(section) => div(child <-- entitlements.map(settings.element(section, _)))
    case Route.Setup             => div(child <-- entitlements.map(settings.setup))
    case Route.Research(ResearchSection.Goals | ResearchSection.Backlog | ResearchSection.Acquire) |
        Route.GoalPage(_) =>
      div(child <-- entitlements.map(held => research.page(route, held)))
    case Route.Activity(tab)                      => div(child <-- entitlements.map(activity.element(tab, _)))
    case Route.Research(ResearchSection.Activity) =>
      div(child <-- entitlements.map(activity.element(ActivityTab.Everything, _)))
    case Route.PlacePage(id) => div(child <-- entitlements.map(held => ItemPage(held, transport).place(id)))
    case Route.EventPage(id) => div(child <-- entitlements.map(held => ItemPage(held, transport).event(id)))
    case Route.JobPage(id)   =>
      div(
        child <-- entitlements.map(held =>
          ItemPage(held, transport).job(
            id,
            research.jobItems(QueueItem.Job.lift.rewrapped(id), held),
            Some(job => JobList(hash, router, transport, clock, EventStream.empty).card(job))
          )
        )
      )
    case Route.RunPage(_) | Route.ManagerPage(_) =>
      div(child <-- entitlements.map(held => automation.page(route, held)))
    case Route.Research(
          ResearchSection.Overview | ResearchSection.State | ResearchSection.Decisions | ResearchSection.Models
        ) =>
      div(child <-- entitlements.map(held => automation.page(route, held)))

  private def aboutFacts: HtmlElement =
    div(
      child <-- entitlements.map(held =>
        held.allowed[Permission.InstanceRead].fold(Shell.refused)(allowed => Shell.health(allowed, transport))
      ),
      dl(
        Classes.of(Class.Facts),
        dt("Acting as"),
        dd(child.text <-- sessionSeen.signal.map(_.shown.fold("…")(Shell.principal))),
        dt("Permissions"),
        dd(child.text <-- entitlements.map(Shell.permissions))
      )
    )

  private def windowContent(key: WindowKey): HtmlElement = key match
    case WindowKey.About          => div(aboutFacts, child <-- entitlements.map(settings.about))
    case WindowKey.ApiKey         => gate.element
    case WindowKey.Graph(citekey) =>
      div(child <-- entitlements.map(_.allowed[Permission.LibraryRead]).distinctBy(_.isDefined).map {
        case Some(allowed) =>
          GraphPanel.element(
            citekey,
            transport,
            key => desk.open(WindowKey.Source(key)),
            title => desk.retitle(WindowKey.Graph(citekey), WindowKey.Caption.graph(title))
          )(using allowed)
        case None => p(Classes.of(Class.Status, Class.StatusFailed), "Reading the graph is not permitted.")
      })
    case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.EditSource(_) | WindowKey.Upload |
        WindowKey.UploadFor(_) | WindowKey.Merge =>
      div(child <-- entitlements.map(held => library.window(key, held)))
    case WindowKey.Goals          => div(child <-- entitlements.map(research.goals))
    case WindowKey.GoalBoard      => div(child <-- entitlements.map(research.board))
    case WindowKey.GoalPage(slug) => div(child <-- entitlements.map(held => research.goal(slug, held)))
    case WindowKey.Tasks          =>
      div(child <-- entitlements.map(held => research.lists(ListState.Kind.Tasks, held)))
    case WindowKey.Acquire =>
      div(child <-- entitlements.map(held => research.lists(ListState.Kind.Acquire, held)))
    case WindowKey.Log  => div(child <-- entitlements.map(activity.element(ActivityTab.Worklog, _)))
    case WindowKey.Jobs => div(child <-- entitlements.map(activity.element(ActivityTab.JobList, _)))
    case WindowKey.Runs | WindowKey.Models | WindowKey.Approvals | WindowKey.Managers | WindowKey.Run(_) |
        WindowKey.Manager(_) =>
      div(child <-- entitlements.map(held => automation.window(key, held)))

object Shell:
  def toSetup(due: UiConfig.SetupDue, current: Route): Boolean =
    due == UiConfig.SetupDue(literal = true) && current != Route.Setup

  def offered(route: Route, agents: Option[UiConfig.AgentsEnabled]): Boolean = route match
    case Route.Research(ResearchSection.Decisions | ResearchSection.Models) =>
      !agents.contains(UiConfig.AgentsEnabled(literal = false))
    case Route.Explore | Route.Library(_) | Route.Research(_) | Route.GoalPage(_) | Route.Activity(_) |
        Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) |
        Route.Settings(_) | Route.Setup =>
      true

  def navigated(route: Route): Boolean =
    route != Route.Setup && route.tab.exists(tab => tab != Route.Tab.Library && tab.sections.nonEmpty)

  def groupBefore(route: Route): Option[String] = route match
    case Route.Settings(section) =>
      Option.when(SettingsSection.values.find(_.rarity == SettingsSection.Rarity.Rare).contains(section))(
        SettingsSection.rarelyNeeded
      )
    case Route.Explore | Route.Library(_) | Route.Research(_) | Route.GoalPage(_) | Route.Activity(_) |
        Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) |
        Route.Setup =>
      None

  def flush(route: Route): Boolean = route match
    case Route.Explore | Route.Library(LibrarySection.Sources | LibrarySection.Articles) => true
    case Route.Library(_) | Route.Settings(_) | Route.Setup | Route.Research(_) | Route.GoalPage(_) |
        Route.Activity(_) | Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) |
        Route.ManagerPage(_) =>
      false

  def unreachableNotice: String =
    "The server does not answer. What the page shows was loaded before; it is brought up to date when the server " +
      "answers again."

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def entitlements(session: Session): Entitlements =
    Entitlements.of(session.permissions.map(name => Permission.Name.lift.rewrapped(name)))

  enum Gate derives CanEqual:
    case Waiting
    case Open
    case Unreachable
    case Garbled
    case Refused(text: String)

  def gate(loaded: Loaded[Session]): Gate = loaded match
    case loaded @ Loaded.Ready(_) if locked(loaded)    => Gate.Waiting
    case Loaded.Ready(_)                               => Gate.Open
    case Loaded.Loading(Some(_))                       => Gate.Open
    case Loaded.Unreachable(Some(_))                   => Gate.Open
    case Loaded.Idle | Loaded.Loading(None)            => Gate.Waiting
    case Loaded.Unreachable(None)                      => Gate.Unreachable
    case Loaded.Garbled                                => Gate.Garbled
    case Loaded.Failed(error) if KeyGate.needed(error) => Gate.Waiting
    case Loaded.Failed(error)                          => Gate.Refused(problem(error))

  def closed(gate: Gate): Option[HtmlElement] = gate match
    case Gate.Open        => None
    case Gate.Waiting     => Some(p(Classes.of(Class.Status, Class.StatusWaiting), "Asking the server…"))
    case Gate.Unreachable =>
      Some(p(Classes.of(Class.Status, Class.StatusFailed), "The server does not answer."))
    case Gate.Garbled =>
      Some(p(Classes.of(Class.Status, Class.StatusFailed), "The server's answer could not be read."))
    case Gate.Refused(text) => Some(p(Classes.of(Class.Status, Class.StatusFailed), text))

  def locked(loaded: Loaded[Session]): Boolean = loaded match
    case Loaded.Failed(error)  => KeyGate.needed(error)
    case Loaded.Ready(session) => session.principal == Session.Principal.Anonymous
    case Loaded.Loading(_) | Loaded.Idle | Loaded.Unreachable(_) | Loaded.Garbled => false

  def principal(session: Session): String = session.principal match
    case Session.Principal.Local     => "this computer's owner"
    case Session.Principal.Person    => "a signed-in person"
    case Session.Principal.Anonymous => "an anonymous visitor"

  def permissions(held: Entitlements): String =
    val names = held.names.map(name => written(name))
    if names.isEmpty then "none" else names.mkString(", ")

  def versionLine(loaded: Loaded[Info]): String = loaded match
    case Loaded.Ready(info)    => s"${written(info.name)} ${written(info.version)}"
    case Loaded.Loading(_)     => "connecting…"
    case Loaded.Idle           => ""
    case Loaded.Unreachable(_) => "the server does not answer"
    case Loaded.Garbled        => "the server's answer could not be read"
    case Loaded.Failed(error)  => problem(error)

  def statusClasses(loaded: Loaded[Info]): Seq[Class] = loaded match
    case Loaded.Ready(_) | Loaded.Idle                             => Seq(Class.Status)
    case Loaded.Loading(_)                                         => Seq(Class.Status, Class.StatusWaiting)
    case Loaded.Unreachable(_) | Loaded.Garbled | Loaded.Failed(_) => Seq(Class.Status, Class.StatusFailed)

  def problem(error: Error): String = written(error.problems.head.text)

  def help(settings: UiConfig): Option[String] = Option(written(settings.docsUrl).trim).filter(_.nonEmpty)

  def refused: HtmlElement =
    p(Classes.of(Class.Status, Class.StatusFailed), "Reading the server's state is not permitted.")

  def health(allowed: Allowed[Permission.InstanceRead], transport: Fetcher): HtmlElement =
    given Allowed[Permission.InstanceRead] = allowed
    val request = Request.of(InstanceOperations, InstanceOperations.Health, transport)
    p(
      Classes.of(Class.Status),
      child.text <-- request.state.map(healthLine),
      onMountCallback(_ => request.run(()))
    )

  def healthLine(loaded: Loaded[Health]): String = loaded match
    case Loaded.Ready(health) =>
      val server = health.status match
        case Health.Status.Ok       => "The server answers"
        case Health.Status.Degraded => "The server answers, degraded"
      val database = health.db match
        case Health.Database.Ok          => "its database answers"
        case Health.Database.Unreachable => "its database does not answer"
      s"$server; $database."
    case Loaded.Loading(_) | Loaded.Idle => "Asking the server…"
    case Loaded.Unreachable(_)           => "The server does not answer."
    case Loaded.Garbled                  => "The server's answer could not be read."
    case Loaded.Failed(error)            => problem(error)
