package com.histmersion
package web.research

import api.automation.activity.ActivityPage
import api.automation.agents.{RunInfo, RunOperations}
import api.automation.approvals.{Approval, ApprovalOperations}
import api.automation.goals.{Goal, GoalOperations}
import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.automation.worklists.{QueueImported, QueueItem, QueueOperations}
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.Citekey
import api.library.acquisition.{AcquisitionOperations, Worklist}
import api.library.search.Search
import api.personal.{PersonalOperations, ReadOpened, Target}
import api.research.articles.Slug
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.{DomText, DomValue}
import kernel.boundary.dom.DomValue.writeProperty
import web.activity.{Activity, Feed}
import web.explore.{Explore, Filter}
import web.explore.results.{Paged, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{Addressed, Hashed, HashState, Router}
import web.shell.{LibrarySection, ResearchSection, Route}
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.{button as buttonTag, *}
import hearth.kindlings.optics.syntax.*
import org.scalajs.dom.{window, MouseEvent}

import java.time.{Clock, Instant, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.Locale

final class Research(
    hash: HashState[UiState],
    router: Router[Route],
    open: WindowKey -> Unit,
    transport: Fetcher,
    clock: Clock,
    schedules: Option[(Goal.Slug, Entitlements) -> HtmlElement] = None
):
  import Research.given
  def page(route: Route, held: Entitlements): HtmlElement = route match
    case Route.Research(ResearchSection.Goals)   => goals(held)
    case Route.GoalPage(slug)                    => goal(slug, held)
    case Route.Research(ResearchSection.Backlog) => lists(ListState.Kind.Tasks, held)
    case Route.Research(ResearchSection.Acquire) => lists(ListState.Kind.Acquire, held)
    case Route.Activity(Activity.Tab.Worklog)    => lists(ListState.Kind.Log, held)
    case Route.Explore | Route.Library(_) | Route.Settings(_) | Route.Setup | Route.Activity(_) | Route.PlacePage(_) |
        Route.EventPage(_) | Route.JobPage(_) | Route.RunPage(_) | Route.ManagerPage(_) | Route.Research(
          ResearchSection.Overview | ResearchSection.State | ResearchSection.Decisions | ResearchSection.Activity |
          ResearchSection.Models
        ) =>
      p(Classes.of(Class.Status), "This page is not built yet.")

  def goals(held: Entitlements): HtmlElement = configured { settings =>
    held.allowed[Permission.ResearchRead].fold(Research.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(GoalOperations, GoalOperations.ListGoals, transport)
      val found = Var(Paged.empty[Goal, Goal.Count])
      val visible = Var(Option.empty[ListPage[GoalTree.Row]])
      val size = ListPage.Size.configured(settings.pageSize)
      def load(): Unit =
        found.set(Paged.empty)
        visible.set(None)
        request.run((None, Some(Goal.Count.lift.rewrapped(settings.pageSize)), None))
      sectionTag(
        Classes.of(Class.ResearchPane),
        h1(Classes.of(Class.PageTitle), "Goals"),
        div(
          Classes.of(Class.Toolbar),
          Research.button("Refresh", () => load()),
          Research.button("Board", () => open(WindowKey.GoalBoard))
        ),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => createGoal(write, () => load())),
        Research.legend,
        Research.status(request, (_: Goal.List) => ""),
        request.state --> {
          case Loaded.Ready(page) =>
            val appended = found.now().appended(page.goals, page.next)
            found.set(appended)
            page.next match
              case Some(next) => request.run((None, Some(Goal.Count.lift.rewrapped(settings.pageSize)), Some(next)))
              case None       => visible.set(Some(ListPage.first(GoalTree.ordered(appended.rows), size)))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        child <-- visible.signal.map {
          case None                             => emptyNode
          case Some(page) if page.shown.isEmpty => p(Classes.of(Class.Muted), "No research goals yet.")
          case Some(page)                       =>
            div(
              ul(Classes.of(Class.GoalTree), page.shown.map(treeRow)),
              if page.remaining.isEmpty then emptyNode
              else Research.button("More", () => visible.update(_.map(_.more(size))))
            )
        },
        onMountCallback(_ => load())
      )
    }
  }

  def board(held: Entitlements): HtmlElement = BoardView(hash, open, transport).element(held)

  private def opened(slug: Goal.Slug, allowed: Allowed[Permission.PersonalWrite]): HtmlElement =
    given Allowed[Permission.PersonalWrite] = allowed
    val mark = Request.of(PersonalOperations, PersonalOperations.MarkOpened, transport)
    div(
      Classes.of(Class.IsHidden),
      mark.state --> (_ => ()),
      onMountCallback(_ => mark.run(ReadOpened(Target.Kind.Goal, Target.Key.lift.rewrapped(slug), None)))
    )

  def goal(slug: Goal.Slug, held: Entitlements): HtmlElement = configured { settings =>
    held.allowed[Permission.ResearchRead].fold(Research.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(GoalOperations, GoalOperations.ViewGoal, transport)
      val listed = Request.of(ManagerOperations, ManagerOperations.ListManagers, transport)
      val backlog = Request.of(QueueOperations, QueueOperations.ListQueue, transport)
      val steps = Var(Map.empty[ManagerInfo.Id, Vector[ManagerInfo.Item]])
      val commands = new EventBus[Research.GoalCommand]
      val note = Var(Option.empty[String])
      val editing = Var(false)
      val managers = listed.state.map(_.shown.fold(Vector.empty[ManagerInfo])(Research.managersOf(slug, _))).distinct
      def queue(kind: ListState.Kind): (
          QueueImported.List,
          Option[QueueItem.All],
          Option[QueueItem.Goal],
          Option[QueueItem.Job],
          Option[QueueItem.Limit],
          Option[QueueItem.Id]
      ) = (Lists.name(kind), None, Some(QueueItem.Goal.lift.rewrapped(slug)), None, None, None)
      def load(): Unit =
        request.run(slug)
        listed.run(())
        backlog.run(queue(ListState.Kind.Tasks))
      val backlogCount = Var(Option.empty[Int])
      val acquireCount = Var(Option.empty[Int])
      sectionTag(
        Classes.of(Class.ResearchPane),
        backlog.state.map(Research.waiting) --> backlogCount.writer,
        held.allowed[Permission.PersonalWrite].fold(emptyNode)(write => opened(slug, write)),
        held.allowed[Permission.LibraryRead].fold(emptyNode)(library => acquireCounter(slug, acquireCount, library)),
        Research.status(request, (_: Goal.View) => ""),
        child <-- request.state.map(_.shown).distinct.map {
          case None       => emptyNode
          case Some(view) =>
            div(
              Classes.of(Class.GoalPage),
              goalHead(view, held, managers, steps.signal, note, commands, () => editing.update(!_), () => load()),
              child <-- editing.signal.map(on =>
                if on then
                  held
                    .allowed[Permission.ResearchWrite]
                    .fold(emptyNode)(write =>
                      div(Classes.of(Class.Card, Class.GoalEdit), editGoal(view.goal, write, () => load()))
                    )
                else emptyNode
              ),
              div(
                Classes.of(Class.GoalColumns),
                goalPlan(view, steps.signal, held),
                div(
                  Classes.of(Class.GoalSide),
                  goalProduced(
                    view,
                    backlog = backlogCount.signal,
                    acquire = acquireCount.signal
                  ),
                  goalHistory(slug, held)
                )
              ),
              goalContent(view, held, settings, () => load())
            )
        },
        children <-- managers.split(_.id)((_, manager, _) => stepLoader(manager, steps, commands, held, () => load())),
        onMountCallback(_ => load())
      )
    }
  }

  private def acquireCounter(
      slug: Goal.Slug,
      count: Var[Option[Int]],
      allowed: Allowed[Permission.LibraryRead]
  ): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(AcquisitionOperations, AcquisitionOperations.List, transport)
    div(
      Classes.of(Class.IsHidden),
      request.state.map(_.shown.map(Research.acquiringFor(slug, _))) --> count.writer,
      onMountCallback(_ => request.run((None, None, None)))
    )

  private def stepLoader(
      manager: ManagerInfo,
      steps: Var[Map[ManagerInfo.Id, Vector[ManagerInfo.Item]]],
      commands: EventBus[Research.GoalCommand],
      held: Entitlements,
      changed: () => Unit
  )(using Allowed[Permission.ResearchRead]): HtmlElement =
    val items = Request.of(ManagerOperations, ManagerOperations.ListItems, transport)
    div(
      Classes.of(Class.IsHidden),
      items.state --> {
        case Loaded.Ready(page) => steps.update(_.updated(manager.id, page.items))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      held.allowed[Permission.ResearchWrite].fold(emptyNode) { allowed =>
        given Allowed[Permission.ResearchWrite] = allowed
        val pause = Request.of(ManagerOperations, ManagerOperations.PauseManager, transport)
        val resume = Request.of(ManagerOperations, ManagerOperations.ResumeManager, transport)
        div(
          commands.events --> {
            case Research.GoalCommand.Pause  => pause.run((manager.id, None))
            case Research.GoalCommand.Resume => resume.run(manager.id)
          },
          Research.after(pause, (_: ManagerInfo) => changed()),
          Research.after(resume, (_: ManagerInfo) => changed())
        )
      },
      onMountCallback(_ => items.run((manager.id, None, Some(ManagerInfo.Count(0)), Some(Research.stepLimit))))
    )

  private def goalHead(
      view: Goal.View,
      held: Entitlements,
      managers: Signal[Vector[ManagerInfo]],
      steps: Signal[Map[ManagerInfo.Id, Vector[ManagerInfo.Item]]],
      note: Var[Option[String]],
      commands: EventBus[Research.GoalCommand],
      edit: () => Unit,
      changed: () => Unit
  ): HtmlElement =
    val goal = view.goal
    div(
      div(
        Classes.of(Class.ItemHead),
        h1(Classes.of(Class.PageTitle), Research.written(goal.title)),
        buttonTag(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost),
          "Pin as window",
          onClick --> (_ => open(WindowKey.GoalPage(goal.slug)))
        )
      ),
      goalFacts(goal, held, managers, steps, note, commands, edit = edit, changed = changed)
    )

  private def goalFacts(
      goal: Goal,
      held: Entitlements,
      managers: Signal[Vector[ManagerInfo]],
      steps: Signal[Map[ManagerInfo.Id, Vector[ManagerInfo.Item]]],
      note: Var[Option[String]],
      commands: EventBus[Research.GoalCommand],
      edit: () => Unit,
      changed: () => Unit
  ): HtmlElement =
    div(
      Classes.of(Class.GoalHead),
      div(
        Classes.of(Class.GoalHeadText),
        div(
          Classes.of(Class.Muted, Class.GoalCrumbs),
          routeLink(Route.Research(ResearchSection.Goals), "Goals"),
          s" › ${Research.written(goal.title)}",
          goal.parentSlug.map(parent =>
            span(" · part of ", goalLink(parent, Research.humanize(Research.written(parent))))
          )
        ),
        goal.notes
          .filter(notes => Research.written(notes).trim.nonEmpty)
          .map(notes => p(Classes.of(Class.GoalQuestion), Research.written(notes))),
        p(Classes.of(Class.ItemProvenance, Class.Muted), goal.creator.line(Some(Research.written(goal.createdAt)))),
        div(
          Classes.of(Class.Muted, Class.GoalState),
          Research.badge(goal.status),
          child.text <-- managers
            .combineWith(steps)
            .map((found, items) => Research.stateLine(goal.slug, found, items.values.flatten.toVector, clock.instant()))
        ),
        child <-- note.signal.map(
          _.fold(emptyNode)(text => p(Classes.of(Class.Muted, Class.GoalNote), role := "status", text))
        )
      ),
      div(
        Classes.of(Class.BtnGroup, Class.GoalActions),
        held
          .allowed[Permission.ResearchWrite]
          .fold(emptyNode)(write => planNow(goal.slug, note, write, held.allowed[Permission.ResearchRead], changed)),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => checkNow(goal.slug, note, write, changed)),
        held
          .allowed[Permission.ResearchWrite]
          .fold(emptyNode)(_ =>
            buttonTag(
              typ := "button",
              Classes.of(Class.Btn),
              disabled <-- managers.map(_.isEmpty),
              title <-- managers.map(found => if found.isEmpty then "This goal has no agents working for it" else ""),
              child.text <-- managers
                .map(found => if Research.paused(found) then "Resume this goal" else "Pause this goal"),
              onClick(_.sample(managers)) --> { found =>
                if Research.paused(found) then
                  note.set(Some("The goal goes on."))
                  commands.emit(Research.GoalCommand.Resume)
                else
                  note.set(Some("The goal is paused: its agents start nothing new for it."))
                  commands.emit(Research.GoalCommand.Pause)
              }
            )
          ),
        held
          .allowed[Permission.ResearchWrite]
          .fold(emptyNode)(_ =>
            buttonTag(typ := "button", Classes.of(Class.Btn, Class.BtnGhost), "Edit", onClick --> (_ => edit()))
          )
      )
    )

  private def planNow(
      slug: Goal.Slug,
      note: Var[Option[String]],
      allowed: Allowed[Permission.ResearchWrite],
      reading: Option[Allowed[Permission.ResearchRead]],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val start = Request.of(RunOperations, RunOperations.Start, transport)
    val plan = buttonTag(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnPrimary),
      "Plan this goal",
      title := "Sub-goals, search queries and works to read; you approve them before anything is created.",
      onClick --> (_ => start.run(Research.planGoal(slug))),
      start.state --> {
        case Loaded.Ready(run) =>
          note.set(Some("The planner is running; its plan will wait here for your approval."))
          open(WindowKey.Run(run.id))
          changed()
        case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
          note.set(Some(s"Could not start the planner: ${Sidebar.line[RunInfo](_ => "")(failed)}"))
        case Loaded.Idle | Loaded.Loading(_) => ()
      }
    )
    reading.fold(plan) { readable =>
      given Allowed[Permission.ResearchRead] = readable
      val pending = Request.of(ApprovalOperations, ApprovalOperations.ListApprovals, transport)
      span(
        child <-- pending.state
          .map(_.shown.exists(_.approvals.nonEmpty))
          .distinct
          .map(waiting =>
            if waiting then
              span(
                Classes.of(Class.Muted),
                "A plan waits for your decision. Nothing is created before you approve it. ",
                routeLink(Route.Research(ResearchSection.Decisions), "Decide it")
              )
            else plan
          ),
        onMountCallback(_ => pending.run(Research.waitingPlan(slug)))
      )
    }

  private def checkNow(
      slug: Goal.Slug,
      note: Var[Option[String]],
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val start = Request.of(RunOperations, RunOperations.Start, transport)
    buttonTag(
      typ := "button",
      Classes.of(Class.Btn),
      "Check for new publications now",
      onClick --> (_ => start.run(Research.currencyCheck(slug))),
      start.state --> {
        case Loaded.Ready(run) =>
          note.set(
            Some(s"Checking for new publications: agent work ${Research.written(run.id).take(8)} started.")
          )
          changed()
        case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
          note.set(Some(s"Could not start the check: ${Sidebar.line[RunInfo](_ => "")(failed)}"))
        case Loaded.Idle | Loaded.Loading(_) => ()
      }
    )

  private def goalPlan(
      view: Goal.View,
      steps: Signal[Map[ManagerInfo.Id, Vector[ManagerInfo.Item]]],
      held: Entitlements
  ): HtmlElement =
    sectionTag(
      Classes.of(Class.Card, Class.GoalPlan),
      aria.label := "Plan",
      div(
        Classes.of(Class.CardHead),
        h2("Plan"),
        span(Classes.of(Class.Muted), "each step links to the agent work that did it")
      ),
      child <-- steps.map(found => Research.planSteps(found.values.flatten.toVector)).distinct.map { shown =>
        if shown.isEmpty then div(Classes.of(Class.CardRow, Class.Muted), Research.emptyPlan(view.plan))
        else
          ol(
            Classes.of(Class.GoalStepsList),
            shown.zipWithIndex.map((item, index) => goalStep(item, index + 1, held))
          )
      }
    )

  private def goalStep(item: ManagerInfo.Item, position: Int, held: Entitlements): HtmlElement =
    val mark = Research.Mark.of(item)
    li(
      Classes.of(Class.Step, mark.step),
      span(Classes.of(Class.StepMark, mark.badge), aria.hidden := true, mark.symbol(position)),
      div(
        Classes.of(Class.StepMain),
        strong(Research.stepName(item)),
        div(
          Classes.of(Class.Muted),
          Research.stepLine(item, mark),
          item.run.map(run => span(" · ", routeLink(Route.RunPage(run), "see what it did")))
        )
      ),
      (mark, item.run) match
        case (Research.Mark.Going, Some(run)) =>
          held.allowed[Permission.ResearchWrite].fold(span(Classes.of(Class.Muted), mark.word(item))) { allowed =>
            given Allowed[Permission.ResearchWrite] = allowed
            val pause = Request.of(RunOperations, RunOperations.Pause, transport)
            buttonTag(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnSm),
              disabled <-- pause.state.map(Activity.loading),
              "Pause",
              onClick --> (_ => pause.run(run))
            )
          }
        case _ => span(Classes.of(Class.Muted, Class.StepState), mark.word(item))
    )

  private def goalProduced(
      view: Goal.View,
      backlog: Signal[Option[Int]],
      acquire: Signal[Option[Int]]
  ): HtmlElement =
    val articles = view.links.filter(_.kind == Goal.Link.Kind.Article)
    val sources = view.links.count(_.kind == Goal.Link.Kind.Source)
    def counted(found: Signal[Option[Int]], kind: ListState.Kind): HtmlElement =
      span(child <-- found.map(count => listLink(kind, None, count.fold("…")(Research.items), Some(view.goal.slug))))
    sectionTag(
      Classes.of(Class.Card, Class.GoalProduced),
      aria.label := "What this goal produced",
      div(Classes.of(Class.CardHead), h2("What it produced")),
      div(
        Classes.of(Class.ProducedRow),
        span(Classes.of(Class.ProducedWhat), "Articles"),
        if articles.isEmpty then span(Classes.of(Class.Muted), "none yet")
        else
          span(
            articles
              .take(Research.articlesShown)
              .zipWithIndex
              .flatMap((link, index) =>
                Option.when(index > 0)(span(" · ")).toVector :+
                  windowLink(
                    WindowKey.Article(Slug.lift.rewrapped(link.ref)),
                    link.title.fold(Research.written(link.ref))(Research.written(_))
                  )
              ),
            if articles.size > Research.articlesShown then
              span(Classes.of(Class.Muted), s" and ${articles.size - Research.articlesShown} more")
            else emptyNode
          )
      ),
      div(
        Classes.of(Class.ProducedRow),
        span(Classes.of(Class.ProducedWhat), "Sources brought in"),
        span(
          goalFiltered(
            view.goal.slug,
            Route.Library(LibrarySection.Sources),
            s"$sources source${if sources == 1 then "" else "s"}"
          ),
          " · ",
          goalFiltered(view.goal.slug, Route.Explore, "on the map")
        )
      ),
      div(
        Classes.of(Class.ProducedRow),
        span(Classes.of(Class.ProducedWhat), "Open backlog items"),
        counted(backlog, ListState.Kind.Tasks)
      ),
      div(
        Classes.of(Class.ProducedRow),
        span(Classes.of(Class.ProducedWhat), "Waiting for you to acquire"),
        counted(acquire, ListState.Kind.Acquire)
      )
    )

  private def goalHistory(slug: Goal.Slug, held: Entitlements): HtmlElement =
    sectionTag(
      Classes.of(Class.Card, Class.GoalHistory),
      aria.label := "History",
      div(
        Classes.of(Class.CardHead),
        h2("History"),
        span(Classes.of(Class.Muted), "its runs, notes and your decisions"),
        span(Classes.of(Class.CardLink), listLink(ListState.Kind.Log, None, "Full history", Some(slug)))
      ),
      held
        .allowed[Permission.ResearchRead]
        .fold(emptyNode)(allowed =>
          Feed(router, transport, allowed).recent(Some(ActivityPage.Goal.lift.carried(slug)), ActivityPage.Limit(8))
        )
    )

  def lists(
      kind: ListState.Kind,
      held: Entitlements,
      ticks: EventStream[Unit] = EventStream.empty
  ): HtmlElement = configured { settings =>
    Lists(hash, this, transport, settings, held, ticks).element(kind)
  }

  private def configured(build: UiConfig => HtmlElement): HtmlElement =
    val config = Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)
    div(
      child <-- config.state.map(Explore.ready).distinct.map {
        case Some(settings) => build(settings)
        case None           =>
          p(
            Classes.bound(config.state.map(Sidebar.statusClasses)),
            child.text <-- config.state.map(Explore.settingsLine)
          )
      },
      onMountCallback(_ => config.run(()))
    )

  private def treeRow(row: GoalTree.Row): HtmlElement =
    li(
      Classes.of(Class.GoalRow),
      onMountCallback(ctx => ctx.thisNode.ref.writeProperty(s"--${Token.GoalDepth.name}", row.depth)),
      Research.badge(row.goal.status),
      a(
        href := Addressed.pathname(summon[Addressed[Route]].path(Route.GoalPage(row.goal.slug))),
        Research.written(row.goal.title),
        onClick --> { event =>
          if Research.plain(event) then
            event.preventDefault()
            open(WindowKey.GoalPage(row.goal.slug))
        }
      )
    )

  def goalLink(slug: Goal.Slug, label: String): HtmlElement = routeLink(Route.GoalPage(slug), label)

  def opening(key: WindowKey): Unit = open(key)

  private def goalFiltered(slug: Goal.Slug, route: Route, label: String): HtmlElement =
    a(
      href <-- hash.current.map(shown =>
        Addressed.pathname(summon[Addressed[Route]].path(route)) + "#" +
          Hashed.fragment(summon[Hashed[UiState]].entries(shown.filtered(Research.toGoal(slug, _))))
      ),
      label,
      onClick --> { event =>
        if Research.plain(event) then
          event.preventDefault()
          hash.update(_.filtered(Research.toGoal(slug, _)))
          router.go(route)
      }
    )

  def routeLink(route: Route, label: String): HtmlElement =
    a(
      href := Addressed.pathname(summon[Addressed[Route]].path(route)) + window.location.hash,
      label,
      onClick --> { event =>
        if Research.plain(event) then
          event.preventDefault()
          router.go(route)
      }
    )

  def jobItems(job: QueueItem.Job, held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(div()) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val asked = ListState.Kind.values.toVector
        .map(kind => kind -> Request.of(QueueOperations, QueueOperations.ListQueue, transport))
      val found = Signal.combineSeq(asked.map((_, request) => request.state.map(_.shown.toVector.flatMap(_.items))))
      div(
        Classes.of(Class.GoalSection),
        child <-- found.map(_.flatten.distinctBy(_.id)).distinct.map { items =>
          if items.isEmpty then emptyNode
          else
            div(
              h4("In the lists"),
              ul(
                Classes.of(Class.ActivityList),
                items.flatMap(item =>
                  ListState.Kind
                    .read(Research.written(item.list))
                    .map(kind =>
                      li(
                        span(Classes.of(Class.Muted), Research.jobDid(job, item)),
                        listLink(kind, Some(item.id), s"${kind.label}: ${Research.written(item.text).take(120)}")
                      )
                    )
                )
              )
            )
        },
        onMountCallback(_ =>
          asked.foreach((kind, request) =>
            request.run((Lists.name(kind), Some(QueueItem.All(literal = true)), None, Some(job), None, None))
          )
        )
      )
    }

  def listLink(
      kind: ListState.Kind,
      item: Option[QueueItem.Id],
      label: String,
      goal: Option[Goal.Slug] = None
  ): HtmlElement =
    val route = kind match
      case ListState.Kind.Tasks   => Route.Research(ResearchSection.Backlog)
      case ListState.Kind.Acquire => Route.Research(ResearchSection.Acquire)
      case ListState.Kind.Log     => Route.Activity(Activity.Tab.Worklog)
    def pointed(state: UiState): UiState =
      state.listing(_.linked(goal, item))
    val fragment = Hashed.fragment(summon[Hashed[UiState]].entries(pointed(hash.now())))
    a(
      href := s"${Addressed.pathname(summon[Addressed[Route]].path(route))}#$fragment",
      label,
      onClick --> { event =>
        if Research.plain(event) then
          event.preventDefault()
          hash.update(pointed)
          router.go(route)
      }
    )

  def source(citekey: Citekey, label: String): HtmlElement =
    windowLink(WindowKey.Source(citekey), label)

  private def windowLink(key: WindowKey, label: String): HtmlElement =
    val fragment = Hashed.fragment(summon[Hashed[UiState]].entries(hash.now().showing(hash.now().open :+ key)))
    a(
      href := s"#$fragment",
      label,
      onClick --> { event =>
        if Research.plain(event) then
          event.preventDefault()
          open(key)
      }
    )

  private def linkEntry(link: Goal.Link): HtmlElement =
    val ref = Research.written(link.ref)
    val label = link.title.fold(ref)(Research.written(_))
    val target = link.kind match
      case Goal.Link.Kind.Source  => source(Citekey.lift.rewrapped(link.ref), label)
      case Goal.Link.Kind.Article => windowLink(WindowKey.Article(Slug.lift.rewrapped(link.ref)), label)
      case Goal.Link.Kind.Query   =>
        def searched(state: UiState): UiState =
          state.filtered(_.searching(Some(Search.Words.lift.rewrapped(link.ref))))
        val fragment = Hashed.fragment(summon[Hashed[UiState]].entries(searched(hash.now())))
        a(
          href := s"${Addressed.pathname(summon[Addressed[Route]].path(Route.Explore))}#$fragment",
          label,
          onClick --> { event =>
            if Research.plain(event) then
              event.preventDefault()
              hash.update(searched)
              router.go(Route.Explore)
          }
        )
      case Goal.Link.Kind.QueueItem =>
        link.queue
          .flatMap(queue => ListState.Kind.read(Research.written(queue)))
          .zip(summon[DomValue[QueueItem.Id]].read(ref).toOption)
          .fold[HtmlElement](span(label, " (missing)"))((kind, id) => listLink(kind, Some(id), s"#$ref $label"))
    span(target, link.note.map(note => span(Classes.of(Class.Muted), " · ", Research.written(note))))

  private def goalContent(view: Goal.View, held: Entitlements, settings: UiConfig, refresh: () => Unit): HtmlElement =
    val goal = view.goal
    div(
      Classes.of(Class.GoalDetails),
      h3("About this goal"),
      dl(
        Classes.of(Class.Facts),
        dt("Identifier"),
        dd(Research.written(goal.slug)),
        dt("Period"),
        dd(Year.span(start = goal.periodStart, end = goal.periodEnd)),
        dt("Tags"),
        dd(goal.tags.map(Research.written(_)).mkString(", ")),
        dt("Regions"),
        dd(goal.regions.map(Research.written(_)).mkString(", ")),
        goal.parentSlug.toVector.flatMap(parent =>
          Vector(dt("Part of"), dd(goalLink(parent, Research.written(parent))))
        ),
        view.budgetUsd.toVector.flatMap(budget => Vector(dt("Run cap"), dd(Research.written(budget), " USD"))),
        dt("Created"),
        dd(goal.creator.line(Some(Research.written(goal.createdAt)))),
        dt("Updated"),
        dd(Research.written(goal.updatedAt))
      ),
      div(
        Classes.of(Class.Toolbar),
        listLink(ListState.Kind.Tasks, None, "Backlog", Some(goal.slug)),
        listLink(ListState.Kind.Acquire, None, "To acquire", Some(goal.slug)),
        listLink(ListState.Kind.Log, None, "Worklog", Some(goal.slug))
      ),
      h3("Sub-goals"),
      ul(Classes.of(Class.GoalTree), GoalTree.ordered(view.children).map(treeRow)),
      h3("Links"),
      ul(
        Classes.of(Class.ResearchLinks),
        view.links.map(link =>
          li(
            linkEntry(link),
            held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => unlink(goal.slug, link, write, refresh))
          )
        )
      ),
      held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => addLink(goal.slug, write, refresh)),
      schedules.fold(emptyNode)(view => view(goal.slug, held)),
      view.plan.map(plan =>
        div(
          h3("Approved plan"),
          p(Classes.of(Class.QueueText), Research.written(plan.rationale)),
          ul(plan.subGoals.map(sub => li(goalLink(sub.slug, Research.written(sub.title))))),
          ul(plan.queries.map(query => li(Research.written(query)))),
          ul(
            plan.works.map(work =>
              li(
                Research.written(work.title.getOrElse(work.doi)),
                " · ",
                a(
                  href := s"${Research.written(settings.doiResolver)}${Research.written(work.doi)}",
                  Research.written(work.doi)
                ),
                " · ",
                Research.written(work.why),
                work.citekey.map(key => source(Citekey.lift.rewrapped(key), Research.written(key)))
              )
            )
          ),
          ul(plan.dropped.map(text => li(Research.written(text))))
        )
      )
    )

  private def createGoal(allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.CreateArea, transport)
    val form = Var(Research.AreaForm.empty)
    def entry(name: String, hint: String, shown: Research.AreaForm -> String)(
        change: (Research.AreaForm, String) -> Research.AreaForm
    ): HtmlElement =
      input(
        typ := "text",
        Classes.of(Class.Field),
        aria.label := name,
        placeholder := hint,
        controlled(value <-- form.signal.map(shown), onInput.mapToValue --> (typed => form.update(change(_, typed))))
      )
    def box(caption: String, tip: String, shown: Research.AreaForm -> Boolean)(
        change: (Research.AreaForm, Boolean) -> Research.AreaForm
    ): HtmlElement =
      label(
        Classes.of(Class.GoalOn),
        title := tip,
        input(
          typ := "checkbox",
          controlled(checked <-- form.signal.map(shown), onClick.mapToChecked --> (on => form.update(change(_, on))))
        ),
        s" $caption"
      )
    detailsTag(
      Classes.of(Class.GoalNew),
      summaryTag("New research area"),
      div(
        Classes.of(Class.GoalNewForm),
        div(
          Classes.of(Class.FormRow),
          entry(name = "title", hint = "title", _.title)((shown, typed) => shown.titled(typed)),
          entry(name = "slug", hint = "slug (from the title)", _.shownSlug)((shown, typed) => shown.slugged(typed))
        ),
        div(
          Classes.of(Class.FormRow),
          entry(name = "notes", hint = "what it should establish (optional)", _.notes)((shown, typed) =>
            shown.noted(typed)
          ),
          entry(name = "tags", hint = "tags, comma-separated (optional)", _.tags)((shown, typed) => shown.tagged(typed))
        ),
        div(
          Classes.of(Class.FormRow, Class.GoalNewOptions),
          box(caption = "plan (sub-goals, queries, works)", tip = "", _.plan)((shown, on) => shown.planning(on)),
          box(caption = "seed (propose and compile its articles)", tip = "", _.seed)((shown, on) => shown.seeding(on)),
          box(
            caption = "watch",
            tip = "a weekly acquisition sweep (a model picks what to acquire) and a currency check",
            _.watch
          )((shown, on) => shown.watching(on)),
          buttonTag(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnPrimary),
            "create",
            disabled <-- request.state.map(Sidebar.busy),
            onClick --> (_ => Research.AreaForm.area(form.now()).foreach(request.run))
          )
        ),
        child <-- form.signal
          .map(_.watch)
          .distinct
          .map(watching =>
            if !watching then emptyNode
            else
              div(
                Classes.of(Class.FormRow, Class.GoalNewWatch),
                box(
                  caption = "ingest legal open-access finds (off by default)",
                  tip = "ingest the legal open-access works its sweep picks (legal open access only); off: they go " +
                    "to the acquisition list",
                  _.ingest
                )((shown, on) => shown.ingesting(on)),
                input(
                  typ := "number",
                  Classes.of(Class.Field, Class.GoalNewCap),
                  aria.label := "ingests a day at most",
                  placeholder := "a day at most (5)",
                  disabled <-- form.signal.map(!_.ingest),
                  controlled(
                    value <-- form.signal.map(_.perDay),
                    onInput.mapToValue --> (typed => form.update(_.capped(typed)))
                  )
                )
              )
          ),
        child <-- request.state.map {
          case Loaded.Ready(made) => p(Classes.of(Class.FormOk), role := "status", Research.AreaForm.made(made))
          case failed @ (Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_)) =>
            p(
              Classes.of(Class.Status, Class.StatusFailed),
              role := "alert",
              Sidebar.line[ManagerInfo.AreaCreated](_ => "")(failed)
            )
          case Loaded.Idle | Loaded.Loading(_) => emptyNode
        },
        Research.after(
          request,
          (made: ManagerInfo.AreaCreated) =>
            form.set(Research.AreaForm.empty)
            refresh()
            open(WindowKey.GoalPage(made.goal.slug))
        )
      )
    )

  private def editGoal(goal: Goal, allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(GoalOperations, GoalOperations.PatchGoal, transport)
    val title = Var(goal.title)
    val notes = Var(goal.notes.getOrElse(Goal.Notes("")))
    val status = Var(goal.status)
    detailsTag(
      summaryTag("Edit goal"),
      Classes.of(Class.ResearchForm),
      Research.field(title, "Goal title"),
      Research.field(notes, "Goal notes"),
      select(
        Classes.of(Class.Field),
        aria.label := "Goal status",
        Goal.Status.known.map(stage => option(value := Research.written(stage), Research.written(stage))),
        controlled(
          value <-- status.signal.map(Research.written(_)),
          onChange.mapToValue --> (text => summon[DomValue[Goal.Status]].read(text).toOption.foreach(status.set))
        )
      ),
      Research.button(
        "Save goal",
        () =>
          request.run(
            (
              goal.slug,
              Goal.Patch(
                title = Some(title.now()),
                status = Some(status.now()),
                notes = Some(notes.now()),
                tags = None,
                regions = None,
                periodStart = None,
                periodEnd = None,
                parentSlug = None,
                budgetUsd = None
              )
            )
          )
      ),
      Research.status(request, (_: Goal) => "Goal saved."),
      Research.after(request, (_: Goal) => refresh())
    )

  private def addLink(slug: Goal.Slug, allowed: Allowed[Permission.ResearchWrite], refresh: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(GoalOperations, GoalOperations.LinkGoal, transport)
    val kind = Var(Goal.Link.Kind.Source)
    val ref = Var(Goal.Link.Ref(""))
    val note = Var(Goal.Link.Note(""))
    detailsTag(
      summaryTag("Add link"),
      Classes.of(Class.ResearchForm),
      select(
        Classes.of(Class.Field),
        aria.label := "Link kind",
        Goal.Link.Kind.values.toVector.map(each => option(value := Research.kindWord(each), Research.kindWord(each))),
        controlled(
          value <-- kind.signal.map(Research.kindWord),
          onChange.mapToValue --> (text => Goal.Link.Kind.values.find(Research.kindWord(_) == text).foreach(kind.set))
        )
      ),
      Research.field(ref, "Link reference"),
      Research.field(note, "Link note"),
      Research.button(
        "Add link",
        () =>
          request.run(
            (slug, Goal.LinkAdd(kind.now(), ref.now(), Research.present(note.now()), None, Some(Creation.Via.Web)))
          )
      ),
      Research.status(request, (_: Goal.Link) => "Link added."),
      Research.after(request, (_: Goal.Link) => refresh())
    )

  private def unlink(
      slug: Goal.Slug,
      link: Goal.Link,
      allowed: Allowed[Permission.ResearchWrite],
      refresh: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(GoalOperations, GoalOperations.UnlinkGoal, transport)
    span(
      Research.button(
        "Unlink",
        () =>
          request.run(
            (slug, summon[DomValue[GoalOperations.Kind]].read(Research.kindWord(link.kind)).toOption.get, link.ref)
          )
      ),
      Research.status(request, (_: Goal.Link.Removed) => ""),
      Research.after(request, (_: Goal.Link.Removed) => refresh())
    )

object Research:
  given Paged.Keyed[Goal, Goal.Slug] = _.slug

  final case class AreaForm(
      title: String,
      slug: Option[String],
      notes: String,
      tags: String,
      plan: Boolean,
      seed: Boolean,
      watch: Boolean,
      ingest: Boolean,
      perDay: String
  ) derives CanEqual:
    def shownSlug: String = slug.getOrElse(AreaForm.slugOf(title))
    def titled(typed: String): AreaForm = this.modify(_.title).setTo(typed)
    def slugged(typed: String): AreaForm = this.modify(_.slug).setTo(Option.when(typed.nonEmpty)(typed))
    def noted(typed: String): AreaForm = this.modify(_.notes).setTo(typed)
    def tagged(typed: String): AreaForm = this.modify(_.tags).setTo(typed)
    def planning(on: Boolean): AreaForm = this.modify(_.plan).setTo(on)
    def seeding(on: Boolean): AreaForm = this.modify(_.seed).setTo(on)
    def watching(on: Boolean): AreaForm = this.modify(_.watch).setTo(on)
    def ingesting(on: Boolean): AreaForm = this.modify(_.ingest).setTo(on)
    def capped(typed: String): AreaForm = this.modify(_.perDay).setTo(typed)

  object AreaForm:
    def empty: AreaForm =
      AreaForm(
        title = "",
        slug = None,
        notes = "",
        tags = "",
        plan = true,
        seed = true,
        watch = false,
        ingest = false,
        perDay = ""
      )

    def slugOf(title: String): String =
      title.trim.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").stripPrefix("-").stripSuffix("-")

    private def flag(on: Boolean): ManagerInfo.Flag =
      if on then ManagerInfo.Flag(literal = true) else ManagerInfo.Flag(literal = false)

    private def read[A](text: String)(using dom: DomValue[A]): Option[A] =
      Option.when(text.trim.nonEmpty)(text.trim).flatMap(found => dom.read(found).toOption)

    def watched(form: AreaForm): Option[Vector[ManagerInfo.Spec]] =
      Option.when(form.watch)(
        (Vector(s"autoIngest=${form.ingest}") ++
          Option.when(form.ingest && form.perDay.trim.nonEmpty)(s"autoIngestPerDay=${form.perDay.trim}").toVector)
          .flatMap(read[ManagerInfo.Spec])
      )

    def area(form: AreaForm): Option[ManagerInfo.Area] =
      for
        title <- read[Goal.Title](form.title)
        slug <- read[Goal.Slug](form.shownSlug)
      yield ManagerInfo.Area(
        slug = slug,
        goal = Goal.Put(
          title = title,
          status = Some(Goal.Status("planned")),
          notes = read[Goal.Notes](form.notes),
          tags = Some(form.tags.split(",").toVector.flatMap(read[Goal.Tag]).distinct),
          regions = None,
          periodStart = None,
          periodEnd = None,
          parentSlug = None,
          createdBy = None,
          via = Some(Creation.Via.Web)
        ),
        plan = Some(flag(form.plan)),
        seed = Some(flag(form.seed)),
        watch = watched(form),
        createdBy = None,
        via = Some(Creation.Via.Web)
      )

    def made(created: ManagerInfo.AreaCreated): String =
      def manager(found: ManagerInfo, resume: String): String =
        if written(found.state) == "active" then s"${written(found.id)} created active (the autopilot is on)"
        else s"${written(found.id)} created paused — resume it $resume"
      s"research area ${written(created.goal.slug)} created" +
        created.run.fold("")(_ => "; the planner is running (its plan waits for you)") +
        created.seed.fold("")(found => s"; seeding manager ${manager(found, "to propose its articles")}") +
        created.watch.fold("")(found => s"; watcher ${manager(found, "for its weekly sweeps")}")

  def jobDid(job: QueueItem.Job, item: QueueItem): String =
    if item.closedBy.contains(job) then "ticked off · " else "wrote · "

  enum GoalCommand derives CanEqual:
    case Pause, Resume

  enum Mark(val step: Class, val badge: Class) derives CanEqual:
    case Done extends Mark(Class.StepDone, Class.StepMarkDone)
    case Going extends Mark(Class.StepGoing, Class.StepMarkGoing)
    case Todo extends Mark(Class.StepTodo, Class.StepMarkTodo)
    case Stopped extends Mark(Class.StepStopped, Class.StepMarkStopped)

    def symbol(position: Int): String = this match
      case Done    => "✓"
      case Going   => "●"
      case Stopped => "!"
      case Todo    => position.toString

    def word(item: ManagerInfo.Item): String = this match
      case Done    => "done"
      case Going   => "running"
      case Stopped => "stopped"
      case Todo    => if item.hold.isDefined then "blocked" else "to do"

    def rank: Int = this match
      case Going   => 0
      case Todo    => 1
      case Stopped => 2
      case Done    => 3

  object Mark:
    def of(item: ManagerInfo.Item): Mark = written(item.status) match
      case "done"                             => Done
      case "active"                           => Going
      case "failed" | "stopped" | "cancelled" => Stopped
      case _                                  => Todo

  def stepLimit: ManagerInfo.Count = ManagerInfo.Count(12)

  def articlesShown: Int = 4

  def outcomeShown: Int = 160

  def managersOf(slug: Goal.Slug, listed: ManagerInfo.List): Vector[ManagerInfo] =
    listed.managers.filter(_.goal.contains(slug)).sortBy(manager => written(manager.id))

  def waiting(state: Loaded[QueueItem.Listing]): Option[Int] =
    state.shown.map(_.items.count(item => written(item.status) != "note" && written(item.status) != "done"))

  def acquiringFor(slug: Goal.Slug, listed: Worklist.Listed): Int =
    val goal = written(slug)
    listed.items.count(item =>
      written(item.status) != "done" &&
        (item.goal.exists(found => written(found) == goal) ||
          listed.goals.exists(ref => ref.item == item.id && ref.goals.exists(named => written(named.slug) == goal)))
    )

  def items(count: Int): String = if count == 1 then "1 item" else s"$count items"

  def humanize(id: String): String =
    val words = id.trim.replace(':', '\u0000').replaceAll("[_-]+", " ").replace("\u0000", ": ").replaceAll("\\s+", " ")
    words.headOption.fold(words)(first => s"${first.toUpper}${words.drop(1)}")

  def paused(managers: Vector[ManagerInfo]): Boolean =
    managers.nonEmpty && managers.forall(manager => written(manager.state) == "paused")

  def progress(slug: Goal.Slug, managers: Vector[ManagerInfo]): Option[String] =
    val mine = managers.filter(_.goal.contains(slug))
    val total = mine.map(manager => written(manager.counts.total).toIntOption.getOrElse(0)).sum
    val done = mine
      .flatMap(_.counts.byStatus.filter(tally => written(tally.status) == "done"))
      .map(tally => written(tally.count).toIntOption.getOrElse(0))
      .sum
    Option.when(total > 0)(s"$done of $total steps done")

  def days(at: Instant, now: Instant): String =
    val between = ChronoUnit.DAYS.between(at.atZone(ZoneOffset.UTC).toLocalDate, now.atZone(ZoneOffset.UTC).toLocalDate)
    if between == 0 then "today"
    else if between == 1 then "yesterday"
    else if between > 1 then s"$between days ago"
    else if between == -1 then "tomorrow"
    else s"in ${-between} days"

  def instant(text: String): Option[Instant] = summon[DomText[Instant]].read(text).toOption

  def stateLine(slug: Goal.Slug, managers: Vector[ManagerInfo], items: Vector[ManagerInfo.Item], now: Instant): String =
    val lastCheck = items
      .filter(item => written(item.kind) == "currency-check" && written(item.status) == "done")
      .flatMap(item => instant(written(item.updatedAt)))
      .maxOption
    val nextCheck = managers
      .find(manager => written(manager.id) == s"watch:${written(slug)}")
      .flatMap(_.nextTick)
      .flatMap(at => instant(written(at)))
    val parts = Vector(
      Option.when(paused(managers))("Paused"),
      progress(slug, managers),
      lastCheck.map(last => s"checked for new publications ${days(at = last, now = now)}"),
      nextCheck.map(next => s"next check ${days(at = next, now = now)}")
    ).flatten
    if parts.isEmpty then "" else parts.mkString(" · ", " · ", "")

  def currencyCheck(slug: Goal.Slug): RunInfo.Start = started(RunInfo.Pipeline("currency-check"), slug)

  def planGoal(slug: Goal.Slug): RunInfo.Start = started(RunInfo.Pipeline("plan-goal"), slug)

  def waitingPlan(slug: Goal.Slug): Approval.Query =
    Approval.Query(
      state = Some(Approval.Word("open")),
      kind = Some(Approval.Word("goal-plan")),
      subject = Some(Approval.Word.lift.rewrapped(slug)),
      goal = None,
      decidedBy = None,
      limit = Some(Approval.Count(1)),
      before = None,
      upTo = None
    )

  private def started(pipeline: RunInfo.Pipeline, slug: Goal.Slug): RunInfo.Start =
    RunInfo.Start(
      pipeline = pipeline,
      target = RunInfo.Target.lift.rewrapped(slug),
      params = None,
      dryRun = None,
      model = None,
      budgetUsd = None,
      budgetTokens = None,
      acquireItem = None,
      goal = Some(RunInfo.Goal.lift.rewrapped(slug)),
      parent = None,
      createdBy = None,
      via = Some(Creation.Via.Web),
      fix = None,
      rounds = None,
      title = None,
      kind = None,
      query = None,
      topics = None,
      tags = None,
      modelFor = None
    )

  def planSteps(items: Vector[ManagerInfo.Item]): Vector[ManagerInfo.Item] =
    items
      .distinctBy(_.id)
      .sortBy(item => (written(item.updatedAt), written(item.id)))
      .reverse
      .sortBy(item => Mark.of(item).rank)
      .take(written(stepLimit).toIntOption.getOrElse(0))

  def emptyPlan(plan: Option[Goal.Plan]): String =
    plan.fold("No steps yet: the goal's agents have not planned its work.")(found =>
      s"Approved plan: ${counted(found.subGoals.size, one = "sub-goal", many = "sub-goals")}, " +
        s"${counted(found.queries.size, one = "query", many = "queries")}, " +
        s"${counted(found.works.size, one = "work", many = "works")} to read."
    )

  def counted(count: Int, one: String, many: String): String = s"$count ${if count == 1 then one else many}"

  def stepName(item: ManagerInfo.Item): String =
    val kind = written(item.kind) match
      case "currency-check"               => "Check sources are current"
      case "acquisition-sweep" | "sweep"  => "Look for copies to fetch"
      case "propose" | "propose-articles" => "Propose articles"
      case "goal-plan" | "plan-goal"      => "Plan a goal"
      case "article-compile"              => "Article compile"
      case "article-review"               => "Review an article"
      case other                          => humanize(other)
    val target = written(item.target)
    if target.isEmpty || target == written(item.manager) then kind else s"$kind — $target"

  def stepLine(item: ManagerInfo.Item, mark: Mark): String =
    val outcome = item.outcome.map(written(_)).filter(_.nonEmpty).map(text => s" · ${text.take(outcomeShown)}")
    mark match
      case Mark.Done    => outcome.fold("Done")(text => s"Done$text")
      case Mark.Going   => "Running now"
      case Mark.Stopped => outcome.fold("Stopped")(text => s"Stopped$text")
      case Mark.Todo    =>
        item.hold.fold("To do")(hold =>
          s"Waiting: ${Option(written(hold.reason)).filter(_.nonEmpty).getOrElse("held")}"
        )

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def present[A](value: A)(using dom: DomValue[A]): Option[A] = Option.when(dom.write(value).trim.nonEmpty)(value)

  def toGoal(slug: Goal.Slug, shown: Filter): Filter =
    shown.serving(Search.Goal.lift.rewrapped(slug))

  def field[A](state: Var[A], label: String)(using dom: DomValue[A]): HtmlElement =
    input(
      Classes.of(Class.Field),
      aria.label := label,
      placeholder := label,
      controlled(
        value <-- state.signal.map(dom.write),
        onInput.mapToValue --> (text => dom.read(text).toOption.foreach(state.set))
      )
    )

  def button(label: String, run: () => Unit): HtmlElement =
    buttonTag(typ := "button", Classes.of(Class.Btn), label, onClick --> (_ => run()))

  def after[I, O](request: Request[I, O], saved: O => Unit): Modifier[HtmlElement] =
    request.state --> {
      case Loaded.Ready(answer)                                                                        => saved(answer)
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    }

  def status[I, O](request: Request[I, O], ready: O => String): HtmlElement =
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      role := "status",
      child.text <-- request.state.map(Sidebar.line(ready))
    )

  def refused: HtmlElement = p(Classes.of(Class.Status, Class.StatusFailed), "Reading this list is not permitted.")

  def plain(event: MouseEvent): Boolean =
    event.button == 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey

  def kindWord(kind: Goal.Link.Kind): String = kind match
    case Goal.Link.Kind.Source    => "source"
    case Goal.Link.Kind.Article   => "article"
    case Goal.Link.Kind.Query     => "query"
    case Goal.Link.Kind.QueueItem => "queue-item"

  def badge(status: Goal.Status): HtmlElement =
    val word = written(status)
    span(
      Classes.of(Class.JobState, Class.GoalStatus),
      Classes.of(word match
        case "seeding"  => Class.StateSeeding
        case "compiled" => Class.StateCompiled
        case "reviewed" => Class.StateReviewed
        case "done"     => Class.StateDone
        case _          => Class.StatePlanned),
      meaning(word).fold(emptyMod)(text => title := text),
      s"${word.take(1).toUpperCase(Locale.ROOT)}${word.drop(1)}"
    )

  def stages: Vector[Goal.Status] =
    Vector(
      Goal.Status("planned"),
      Goal.Status("seeding"),
      Goal.Status("compiled"),
      Goal.Status("reviewed"),
      Goal.Status("done")
    )

  def meaning(stage: String): Option[String] = stage match
    case "planned"  => Some("created; nothing works on it yet")
    case "seeding"  => Some("finding and reading sources, writing its articles")
    case "compiled" => Some("its articles are written; not all have passed review yet")
    case "reviewed" => Some("every article (and sub-goal) passed the review panel")
    case "done"     => Some("finished: only you set this, the autopilot never does")
    case _          => None

  def legend: HtmlElement =
    ul(
      Classes.of(Class.GoalLegend),
      aria.label := "goal stages",
      stages.map(stage =>
        li(badge(stage), span(Classes.of(Class.Muted), meaning(written(stage)).fold(written(stage))(identity)))
      )
    )
