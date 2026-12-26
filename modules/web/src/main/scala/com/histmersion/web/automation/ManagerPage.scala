package com.histmersion
package web.automation

import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.Newtype
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure

final class ManagerPage(router: Router[Route], transport: Fetcher, settings: UiConfig, ticks: EventStream[Unit]):
  def element(id: ManagerInfo.Id, held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ManagerOperations, ManagerOperations.ShowManager, transport)
      val busy = request.state.map(_.shown.exists(ManagerPage.busy)).distinct
      def load(): Unit = request.run(id)
      div(
        Classes.of(Class.ItemPage),
        a(Route.followed(Route.Research(ResearchSection.Overview), router.go), "Research overview"),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- request.state.map(Sidebar.line[ManagerInfo.Detail](_ => ""))
        ),
        child <-- request.state.map(_.shown.map(_.manager)).distinct.map(_.fold(emptyNode)(summary)),
        child <-- request.state
          .map(_.shown.map(_.manager.state))
          .distinct
          .map(_.fold(emptyNode)(state => ManagerControls(transport, held).element(id, state, () => load()))),
        child <-- request.state.map(_.shown.map(_.current)).distinct.map(_.fold(emptyNode)(current)),
        items(id),
        child <-- request.state
          .map(_.shown.map(_.hints))
          .distinct
          .map(_.fold(emptyNode)(found => hints(id, found, held, () => load()))),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => hintForm(id, write, () => load())),
        child <-- request.state.map(_.shown.map(_.events)).distinct.map(_.fold(emptyNode)(events)),
        child <-- busy.map(polling => if polling then div(ticks --> (_ => load())) else emptyNode),
        onMountCallback(_ => load())
      )
    }

  private def summary(manager: ManagerInfo): HtmlElement =
    div(
      h1(ManagersView.written(manager.id)),
      span(Classes.of(Class.JobState, ManagersView.stateClass(manager.state)), ManagersView.badge(manager)),
      dl(
        Classes.of(Class.Facts),
        dt("Kind"),
        dd(ManagersView.written(manager.kind)),
        manager.goal.toVector.flatMap(goal =>
          Vector(dt("Goal"), dd(a(Route.followed(Route.GoalPage(goal), router.go), ManagersView.written(goal))))
        ),
        dt("Items"),
        dd(ManagersView.factsLine(manager)),
        manager.cron.toVector.flatMap(cron => Vector(dt("Cron (UTC)"), dd(ManagersView.written(cron)))),
        manager.nextTick.toVector.flatMap(at => Vector(dt("Next"), dd(ManagersView.written(at)))),
        dt("Created"),
        dd(manager.creator.line(Some(ManagersView.written(manager.createdAt)))),
        dt("Settings"),
        dd(manager.effective.map(ManagersView.written(_)).mkString(", "))
      )
    )

  private def itemRow(item: ManagerInfo.Item): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      span(Classes.of(Class.JobState), ManagersView.written(item.status)),
      div(
        p(
          s"#${ManagersView.written(item.id)} ${ManagersView.written(item.kind)} · ${ManagersView.written(item.target)}",
          item.run.map(run => span(" · ", a(Route.followed(Route.RunPage(run), router.go), "its run")))
        ),
        p(
          Classes.of(Class.Muted),
          Vector(
            Some(s"priority ${ManagersView.written(item.priority)}"),
            Some(s"${ManagersView.written(item.attempts)} attempts"),
            item.hold.map(hold => s"held: ${ManagersView.written(hold.reason)}"),
            item.outcome.map(ManagersView.written(_))
          ).flatten.mkString(" · ")
        )
      )
    )

  private def current(found: Vector[ManagerInfo.Item]): HtmlElement =
    div(
      h2("In flight"),
      if found.isEmpty then p(Classes.of(Class.Muted), "Nothing in flight.")
      else ul(Classes.of(Class.ActivityList), found.map(itemRow))
    )

  private def items(id: ManagerInfo.Id)(using Allowed[Permission.ResearchRead]): HtmlElement =
    val request = Request.of(ManagerOperations, ManagerOperations.ListItems, transport)
    val status = Var(Option.empty[ManagerInfo.Status])
    val shown = Var(Vector.empty[ManagerInfo.Item])
    def ask(offset: ManagerInfo.Count): Unit =
      request.run((id, status.now(), Some(offset), Some(ManagerInfo.Count.lift.rewrapped(settings.pageSize))))
    div(
      h2("Items"),
      div(
        Classes.of(Class.Toolbar),
        select(
          Classes.of(Class.Field),
          aria.label := "Item state",
          ManagerPage.itemStates.map(state =>
            option(value := state.fold("")(ManagersView.written(_)), state.fold("Every item")(ManagersView.written(_)))
          ),
          onChange.mapToValue --> { text =>
            status.set(RunSelection.entry[ManagerInfo.Status](text))
            shown.set(Vector.empty)
            ask(ManagerInfo.Count(0))
          }
        )
      ),
      request.state --> {
        case Loaded.Ready(page) => shown.update(rows => (rows ++ page.items).distinctBy(_.id))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      p(
        Classes.bound(request.state.map(Sidebar.statusClasses)),
        child.text <-- request.state.map(
          Sidebar.line[ManagerInfo.ItemPage](page => s"${ManagersView.written(page.total)} items")
        )
      ),
      ul(Classes.of(Class.ActivityList), children <-- shown.signal.split(_.id)((_, item, _) => itemRow(item))),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "More",
        disabled <-- request.state
          .combineWith(shown.signal)
          .map((state, rows) => state.shown.forall(page => !ManagerPage.more(page, rows.size))),
        onClick --> (_ => ask(ManagerPage.offset(shown.now().size)))
      ),
      onMountCallback(_ => ask(ManagerInfo.Count(0)))
    )

  private def hints(
      id: ManagerInfo.Id,
      found: Vector[ManagerInfo.Hint],
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    div(
      h2("Hints"),
      if found.isEmpty then p(Classes.of(Class.Muted), "No live hints.")
      else
        ul(
          Classes.of(Class.ActivityList),
          found.map(hint =>
            li(
              Classes.of(Class.ActivityRow),
              timeTag(ManagersView.written(hint.createdAt)),
              div(
                p(ManagersView.written(hint.text)),
                p(Classes.of(Class.Muted), s"by ${ManagersView.written(hint.author)}"),
                held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => retire(id, hint.id, write, changed))
              )
            )
          )
        )
    )

  private def retire(
      id: ManagerInfo.Id,
      hint: ManagerInfo.HintId,
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.RetireHint, transport)
    span(
      Research.button("Retire", () => request.run((id, hint))),
      Research.after(request, (_: ManagerInfo.HintRetired) => changed()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def hintForm(
      id: ManagerInfo.Id,
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.AddHint, transport)
    val text = Var(ManagerInfo.Text(""))
    detailsTag(
      Classes.of(Class.ResearchForm),
      summaryTag("Give the manager a hint"),
      Research.field(text, "Hint"),
      Research.button(
        "Add hint",
        () =>
          request.run(
            (
              id,
              ManagerInfo.HintAdd(
                text = text.now(),
                item = None,
                once = None,
                effect = None,
                author = None,
                propose = None,
                suggest = None,
                createdBy = None,
                via = Some(Creation.Via.Web)
              )
            )
          )
      ),
      Research.status(request, (added: ManagerInfo.HintAdded) => ManagersView.written(added.outcome)),
      Research.after(request, (_: ManagerInfo.HintAdded) => { text.set(ManagerInfo.Text("")); changed() })
    )

  private def events(found: Vector[ManagerInfo.Event]): HtmlElement =
    div(
      h2("Events"),
      if found.isEmpty then p(Classes.of(Class.Muted), "No events yet.")
      else
        ul(
          Classes.of(Class.ActivityList),
          found.map(event =>
            li(
              Classes.of(Class.ActivityRow),
              timeTag(ManagersView.written(event.at)),
              div(
                p(ManagersView.written(event.text)),
                event.run.map(run => a(Route.followed(Route.RunPage(run), router.go), "its run"))
              )
            )
          )
        )
    )

object ManagerPage:
  def busy(detail: ManagerInfo.Detail): Boolean = detail.current.nonEmpty

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]:
    def of(loaded: Int): Rows = carry(loaded)
    def below(loaded: Rows, total: ManagerInfo.Count): Boolean =
      unwrap(loaded) < unwrap(lift.carried[ManagerInfo.Count, Pure](total))

  def itemStates: Vector[Option[ManagerInfo.Status]] =
    None +: Vector(
      ManagerInfo.Status("pending"),
      ManagerInfo.Status("held"),
      ManagerInfo.Status("active"),
      ManagerInfo.Status("done"),
      ManagerInfo.Status("stopped"),
      ManagerInfo.Status("failed"),
      ManagerInfo.Status("cancelled")
    ).map(Some(_))

  def offset(loaded: Int): ManagerInfo.Count = ManagerInfo.Count.lift.carried(Rows.of(loaded))

  def more(page: ManagerInfo.ItemPage, loaded: Int): Boolean = Rows.below(Rows.of(loaded), page.total)
