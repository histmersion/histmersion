package com.histmersion
package web.research

import api.automation.goals.{Goal, GoalOperations}
import api.automation.worklists.QueueItem
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.Citekey
import api.library.search.Search
import api.research.articles.Slug
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.activity.Activity
import web.explore.Explore
import web.explore.results.{Paged, Sidebar}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.{Addressed, Hashed, HashState, Router}
import web.shell.{ResearchSection, Route}
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.{button as buttonTag, *}
import org.scalajs.dom.{window, MouseEvent}

import java.util.Locale

final class Research(
    hash: HashState[UiState],
    router: Router[Route],
    open: WindowKey -> Unit,
    transport: Fetcher,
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
          Research.button("Open window", () => open(WindowKey.Goals))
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

  def goal(slug: Goal.Slug, held: Entitlements): HtmlElement = configured { settings =>
    held.allowed[Permission.ResearchRead].fold(Research.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(GoalOperations, GoalOperations.ViewGoal, transport)
      def load(): Unit = request.run(slug)
      sectionTag(
        Classes.of(Class.ResearchPane),
        div(
          Classes.of(Class.Toolbar),
          goalLink(slug, "Goal page"),
          Research.button("Refresh", () => load()),
          Research.button("Open window", () => open(WindowKey.GoalPage(slug)))
        ),
        Research.status(request, (_: Goal.View) => ""),
        child <-- request.state.map(_.shown).distinct.map {
          case None       => emptyNode
          case Some(view) => goalContent(view, held, settings, () => load())
        },
        onMountCallback(_ => load())
      )
    }
  }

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
      goalLink(row.goal.slug, Research.written(row.goal.title))
    )

  def goalLink(slug: Goal.Slug, label: String): HtmlElement = routeLink(Route.GoalPage(slug), label)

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
      h2(Classes.of(Class.PanelTitle), Research.written(goal.title)),
      Research.badge(goal.status),
      goal.notes.map(notes => p(Classes.of(Class.QueueText), Research.written(notes))),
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
      held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => editGoal(goal, write, refresh)),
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
    val request = Request.of(GoalOperations, GoalOperations.PutGoal, transport)
    val slug = Var(Goal.Slug(""))
    val title = Var(Goal.Title(""))
    val notes = Var(Goal.Notes(""))
    val parent = Var(Goal.Slug(""))
    detailsTag(
      summaryTag("New research area"),
      Classes.of(Class.ResearchForm),
      Research.field(slug, "New goal slug"),
      Research.field(title, "New goal title"),
      Research.field(notes, "New goal notes"),
      Research.field(parent, "Parent goal slug"),
      Research.button(
        "Create goal",
        () =>
          request.run(
            (
              slug.now(),
              Goal.Put(
                title = title.now(),
                status = None,
                notes = Research.present(notes.now()),
                tags = None,
                regions = None,
                periodStart = None,
                periodEnd = None,
                parentSlug = Research.present(parent.now()),
                createdBy = None,
                via = Some(Creation.Via.Web)
              )
            )
          )
      ),
      Research.status(request, (_: Goal) => "Goal saved."),
      Research.after(request, goal => { refresh(); open(WindowKey.GoalPage(goal.slug)) })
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

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def present[A](value: A)(using dom: DomValue[A]): Option[A] = Option.when(dom.write(value).trim.nonEmpty)(value)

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
