package com.histmersion
package web.automation

import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.research.articles.Slug
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.Route
import web.windows.WindowKey

import com.raquo.laminar.api.L.{button as buttonTag, *}
import io.github.iltotore.iron.constraint.any.Pure

final class ManagerPage(
    router: Router[Route],
    transport: Fetcher,
    settings: UiConfig,
    ticks: EventStream[Unit],
    open: WindowKey -> Unit
):
  def element(id: ManagerInfo.Id, held: Entitlements, pin: Option[WindowKey]): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ManagerOperations, ManagerOperations.ShowManager, transport)
      val busy = request.state.map(_.shown.exists(ManagerPage.busy)).distinct
      def load(): Unit = request.run(id)
      sectionTag(
        Classes.of(Class.ResearchPane, Class.RunPane),
        div(
          Classes.of(Class.ItemHead),
          h1(Classes.of(Class.PageTitle), ManagerPage.title(id)),
          pin.fold(emptyNode)(key =>
            buttonTag(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnGhost),
              "Pin as window",
              onClick --> (_ => open(key))
            )
          )
        ),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- request.state.map(Sidebar.line[ManagerInfo.Detail](_ => ""))
        ),
        child <-- request.state.map(_.shown.map(_.manager)).distinct.map(_.fold(emptyNode)(summary)),
        held
          .allowed[Permission.ResearchWrite]
          .fold[Modifier[HtmlElement]](emptyMod)(write =>
            child <-- request.state
              .map(_.shown.map(_.manager))
              .distinctBy(
                _.map(manager => (manager.id, manager.kind, manager.settings, manager.effective, manager.cron))
              )
              .map(_.fold(emptyNode)(manager => settingsForm(manager, write, () => load())))
          ),
        child <-- request.state
          .map(_.shown.map(_.manager.state))
          .distinct
          .map(
            _.fold(emptyNode)(state =>
              div(Classes.of(Class.RunControls), ManagerControls(transport, held).element(id, state, () => load()))
            )
          ),
        child <-- request.state
          .map(_.shown.map(_.current))
          .distinct
          .map(_.fold(emptyNode)(found => current(id, found, held, () => load()))),
        items(id, held, () => load()),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => hintForm(id, write, () => load())),
        child <-- request.state
          .map(_.shown.map(_.hints))
          .distinct
          .map(_.fold(emptyNode)(found => hints(id, found, held, () => load()))),
        child <-- request.state.map(_.shown).distinct.map(_.fold(emptyNode)(sweeps)),
        child <-- request.state.map(_.shown.map(_.events)).distinct.map(_.fold(emptyNode)(events)),
        child <-- busy.map(polling => if polling then div(ticks --> (_ => load())) else emptyNode),
        onMountCallback(_ => load())
      )
    }

  private def summary(manager: ManagerInfo): HtmlElement =
    div(
      Classes.of(Class.RunDetail),
      div(
        Classes.of(Class.RunHead),
        span(
          Classes.of(Class.JobState, ManagersView.stateClass(manager.state)),
          ModelsView.humanize(ManagersView.badge(manager))
        ),
        span(
          Classes.of(Class.RunTitle),
          title := ManagersView.written(manager.id),
          s" ${ManagerPage.title(manager.id)}"
        )
      ),
      manager.status.map(status => p(Classes.of(Class.JobProgress), ManagersView.written(status))),
      if ManagersView.written(manager.state) == "paused" && ManagersView.written(manager.counts.inFlight) == "0" then
        p(Classes.of(Class.Muted), "Paused: it starts nothing (nothing is spent) until you resume it.")
      else emptyNode,
      dl(
        Classes.of(Class.RunFacts),
        dt("items"),
        dd(ManagerPage.counts(manager.counts)),
        manager.goal.toVector.flatMap(goal =>
          Vector(
            dt("goal"),
            dd(
              a(
                Route.followed(Route.GoalPage(goal), router.go),
                title := ManagersView.written(goal),
                ModelsView.humanize(ManagersView.written(goal))
              )
            )
          )
        ),
        manager.cron.toVector.flatMap(cron =>
          Vector(
            dt("cron"),
            dd(
              s"${ManagersView.written(cron)} (UTC)" +
                manager.nextTick.fold("")(at => s", next ${RunPage.moment(ManagersView.written(at))}")
            )
          )
        ),
        dt("in flight"),
        dd(ManagerPage.runs(ManagersView.written(manager.counts.inFlight))),
        dt("today"),
        dd(ManagersView.written(manager.today).stripPrefix("today ")),
        manager.backlogLine.toVector.flatMap(line => Vector(dt("ingest backlog"), dd(ManagersView.written(line)))),
        dt("settings"),
        dd(ManagerPage.describe(manager.effective)),
        dt("created"),
        dd(manager.creator.line(Some(RunPage.moment(ManagersView.written(manager.createdAt)))))
      )
    )

  private def settingsForm(
      manager: ManagerInfo,
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.UpdateManager, transport)
    val form = Var(ManagerPage.values(manager.settings))
    val defaults = ManagerPage.values(manager.effective)
    val cron = Var(manager.cron.fold("")(ManagersView.written(_)))
    htmlTag("details")(
      Classes.of(Class.GoalSection, Class.ManagerSettings),
      htmlTag("summary")("Settings"),
      p(Classes.of(Class.Muted), "Blank = the server's default (shown as the placeholder)."),
      if ManagerPage.cronOffered(manager) then
        label(
          Classes.of(Class.ManagerSetting),
          span("cron (UTC: five fields, or @daily/@weekly/@monthly; blank = none)"),
          input(
            typ := "text",
            Classes.of(Class.Field),
            aria.label := "cron",
            placeholder := (if ManagerPage.watcher(manager) then "@weekly" else "none"),
            controlled(value <-- cron.signal, onInput.mapToValue --> cron.writer)
          )
        )
      else emptyNode,
      div(
        Classes.of(Class.ManagerSettingsGrid),
        ManagerPage.offered(manager).map { (key, wording) =>
          label(
            Classes.of(Class.ManagerSetting),
            span(wording),
            input(
              typ := "text",
              Classes.of(Class.Field),
              aria.label := wording,
              defaults.get(key).map(shown => placeholder := shown),
              controlled(
                value <-- form.signal.map(_.get(key).fold("")(identity)),
                onInput.mapToValue --> (typed => form.update(_.updated(key, typed)))
              )
            )
          )
        }
      ),
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        "Save settings",
        onClick --> (_ => request.run((manager.id, ManagerPage.update(manager, form.now(), cron.now()))))
      ),
      Research.after(request, (_: ManagerInfo) => changed()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def itemRow(
      id: ManagerInfo.Id,
      item: ManagerInfo.Item,
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    li(
      Classes.of(Class.JobRow, Class.ManagerItem),
      span(
        Classes.of(Class.JobState, ManagerPage.itemClass(item.status)),
        ModelsView.humanize(ManagersView.written(item.status))
      ),
      div(
        Classes.of(Class.JobMain),
        div(
          Classes.of(Class.JobSubject),
          target(item),
          span(Classes.of(Class.Muted), ManagerPage.itemLine(item))
        ),
        item.run.map(run =>
          div(
            Classes.of(Class.JobProgress),
            a(Route.followed(Route.RunPage(run), router.go), s"run ${RunsView.written(run).take(8)}")
          )
        ),
        item.hold.map(hold => div(Classes.of(Class.Muted), ManagerPage.holdLine(hold))),
        item.notBefore.map(at =>
          div(Classes.of(Class.Muted), s"not before ${RunPage.moment(ManagersView.written(at))}")
        ),
        item.outcome.map(outcome => div(Classes.of(Class.Muted), ManagersView.written(outcome))),
        held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => itemActions(id, item, write, changed))
      )
    )

  private def target(item: ManagerInfo.Item): HtmlElement =
    val shown = ManagersView.written(item.target)
    if ManagersView.written(item.kind).contains("article") then
      a(
        href := "#",
        title := shown,
        shown,
        onClick.preventDefault --> (_ => open(WindowKey.Article(Slug.lift.rewrapped(item.target))))
      )
    else span(title := ManagersView.written(item.kind), shown)

  private def itemActions(
      id: ManagerInfo.Id,
      item: ManagerInfo.Item,
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.PatchItem, transport)
    val priority = Var(ManagersView.written(item.priority))
    val until = Var("")
    def patch(action: ManagerInfo.Action, priority: Option[ManagerInfo.Priority], until: String): Unit =
      request.run((id, item.id, ManagerPage.patch(action, priority, until)))
    val actions = ManagerPage.itemActions(item)
    if actions.isEmpty then div()
    else
      div(
        Classes.of(Class.Toolbar, Class.ManagerItemActions),
        actions.map {
          case action if action == ManagerPage.hold =>
            span(
              Classes.of(Class.BtnGroup),
              input(
                Classes.of(Class.Field),
                aria.label := "hold until",
                placeholder := "until 2026-11-01 or a DOI",
                controlled(value <-- until.signal, onInput.mapToValue --> until.writer)
              ),
              buttonTag(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnSm),
                "hold",
                onClick --> (_ => patch(ManagerPage.hold, None, until.now()))
              )
            )
          case action if action == ManagerPage.prioritise =>
            span(
              Classes.of(Class.BtnGroup),
              input(
                typ := "number",
                Classes.of(Class.Field, Class.ManagerPrio),
                aria.label := "priority",
                controlled(value <-- priority.signal, onInput.mapToValue --> priority.writer)
              ),
              buttonTag(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnSm),
                "set priority",
                onClick --> (_ =>
                  RunSelection
                    .entry[ManagerInfo.Priority](priority.now().trim)
                    .foreach(chosen => patch(ManagerPage.prioritise, Some(chosen), ""))
                )
              )
            )
          case action =>
            buttonTag(
              typ := "button",
              if action == ManagerPage.skip then Classes.of(Class.Btn, Class.BtnSm, Class.BtnDanger)
              else Classes.of(Class.Btn, Class.BtnSm),
              ManagersView.written(action),
              onClick --> (_ => patch(action, None, ""))
            )
        },
        Research.after(request, (_: ManagerInfo.Item) => changed()),
        child <-- request.state
          .map(RunControls.refused)
          .distinct
          .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
      )

  private def current(
      id: ManagerInfo.Id,
      found: Vector[ManagerInfo.Item],
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    div(
      Classes.of(Class.GoalSection),
      h4("In flight"),
      if found.isEmpty then p(Classes.of(Class.Muted), "Nothing in flight.")
      else ul(Classes.of(Class.JobList), found.map(item => itemRow(id, item, held, changed)))
    )

  private def items(id: ManagerInfo.Id, held: Entitlements, changed: () => Unit)(using
      Allowed[Permission.ResearchRead]
  ): HtmlElement =
    val request = Request.of(ManagerOperations, ManagerOperations.ListItems, transport)
    val status = Var(Option.empty[ManagerInfo.Status])
    val shown = Var(Vector.empty[ManagerInfo.Item])
    def ask(offset: ManagerInfo.Count): Unit =
      request.run((id, status.now(), Some(offset), Some(ManagerInfo.Count.lift.rewrapped(settings.pageSize))))
    def pick(chosen: Option[ManagerInfo.Status]): Unit =
      status.set(chosen)
      shown.set(Vector.empty)
      ask(ManagerInfo.Count(0))
    div(
      Classes.of(Class.GoalSection),
      h4("Items"),
      div(
        Classes.of(Class.Toolbar),
        div(
          Classes.of(Class.BtnGroup),
          ManagerPage.itemStates.map(state =>
            buttonTag(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnToggle, Class.BtnSm),
              Classes.when(status.signal.map(_ == state), Class.IsCurrent),
              aria.pressed <-- status.signal.map(chosen => (chosen == state).toString),
              title := ManagerPage.statusMeaning(state),
              state.fold("all")(ManagersView.written(_)),
              onClick --> (_ => pick(state))
            )
          )
        )
      ),
      request.state --> {
        case Loaded.Ready(page) => shown.update(rows => (rows ++ page.items).distinctBy(_.id))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      p(
        Classes.bound(request.state.map(Sidebar.statusClasses)),
        child.text <-- request.state.map(
          Sidebar.line[ManagerInfo.ItemPage](page =>
            if ManagersView.written(page.total) == "0" then "No items."
            else s"${ManagersView.written(page.total)} items"
          )
        )
      ),
      ul(
        Classes.of(Class.JobList, Class.ManagerItems),
        children <-- shown.signal.split(_.id)((_, item, _) => itemRow(id, item, held, changed))
      ),
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnSm),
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
      Classes.of(Class.GoalSection),
      h4("Hints"),
      if found.isEmpty then p(Classes.of(Class.Muted), "No live hints.")
      else
        ul(
          Classes.of(Class.ManagerHints),
          found.map(hint =>
            li(
              span(ManagersView.written(hint.text)),
              span(
                Classes.of(Class.Muted),
                s" · by ${ManagersView.written(hint.author)} · ${RunPage.moment(ManagersView.written(hint.createdAt))}"
              ),
              held.allowed[Permission.ResearchWrite].fold(emptyNode)(write => retire(id, hint.id, write, changed))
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
      " ",
      buttonTag(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
        "retire",
        onClick --> (_ => request.run((id, hint)))
      ),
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

  private def sweeps(detail: ManagerInfo.Detail): HtmlElement =
    if !ManagerPage.watcher(detail.manager) then div()
    else
      val swept = ManagerPage.sweepEvents(detail.events)
      div(
        Classes.of(Class.GoalSection),
        h4("Sweeps"),
        p(Classes.of(Class.Muted), ManagerPage.sweepsLine(detail.manager)),
        if swept.isEmpty then p(Classes.of(Class.Muted), "No sweep has settled yet.")
        else
          ul(
            Classes.of(Class.ManagerEvents),
            swept.map(event =>
              li(
                span(Classes.of(Class.Muted), s"${RunPage.moment(ManagersView.written(event.at))} · "),
                strong(ManagersView.written(event.kind)),
                s" ${ManagersView.written(event.text)}"
              )
            )
          )
      )

  private def events(found: Vector[ManagerInfo.Event]): HtmlElement =
    div(
      Classes.of(Class.GoalSection),
      h4("Events"),
      if found.isEmpty then p(Classes.of(Class.Muted), "No events yet.")
      else
        ul(
          Classes.of(Class.ManagerEvents),
          found.map(event =>
            li(
              span(Classes.of(Class.Muted), s"${RunPage.moment(ManagersView.written(event.at))} · "),
              strong(ManagersView.written(event.kind)),
              s" ${ManagersView.written(event.text)}",
              event.run.map(run =>
                span(" ", a(Route.followed(Route.RunPage(run), router.go), s"run ${RunsView.written(run).take(8)}"))
              )
            )
          )
        )
    )

object ManagerPage:
  def busy(detail: ManagerInfo.Detail): Boolean = detail.current.nonEmpty

  def settingWords: Vector[(String, String)] = Vector(
    "maxRuns" -> "runs at once",
    "maxOpen" -> "open runs (incl. paused)",
    "rounds" -> "rounds per run",
    "maxRunsPerArticle" -> "runs per article",
    "noProgressRuns" -> "no-progress window (runs)",
    "reopenLimit" -> "reopen limit",
    "cooldownMinutes" -> "cooldown (minutes)",
    "lowWater" -> "refill below",
    "refillBatch" -> "refill batch",
    "maxFailures" -> "failures before stop",
    "budgetUsd" -> "budget per run (USD)",
    "dailyUsd" -> "daily cap (USD of metered spend; plan-billed runs count 0; 0 = none)",
    "includeTags" -> "only articles tagged (comma-separated)",
    "includeGoal" -> "only a goal's articles",
    "models" -> "models (role=provider:model; …)",
    "staleAfterDays" -> "review again after (days; 0 never)",
    "inferFilter" -> "infer a missing filter first (on/off)",
    "minSources" -> "seed: sources per article at least",
    "maxArticles" -> "seed: articles per plan at most",
    "sweeps" -> "watch: sweeps (acquisition, currency)",
    "autoIngest" -> "watch: ingest legal open-access finds (on/off; legal open access only)",
    "autoIngestPerDay" -> "watch: ingests a day at most",
    "autoApprove" -> "decide its runs' plans and drafts by code checks (on/off; blank = agents.approvals)",
    "extendMinNew" -> "extend an article at this many new sources (0 never)"
  )

  private def watchOnly: Set[String] = Set("sweeps", "autoIngest", "autoIngestPerDay")

  private def reviewOnly: Set[String] = Set(
    "rounds",
    "maxRunsPerArticle",
    "noProgressRuns",
    "reopenLimit",
    "lowWater",
    "refillBatch",
    "includeTags",
    "includeGoal",
    "staleAfterDays",
    "inferFilter",
    "extendMinNew"
  )

  def watcher(manager: ManagerInfo): Boolean = ManagersView.written(manager.kind) == "watch"

  def sweepEvents(found: Vector[ManagerInfo.Event]): Vector[ManagerInfo.Event] =
    found.filter(event => ManagersView.written(event.kind) == "swept" || ManagersView.written(event.kind) == "ingested")

  def sweepsLine(manager: ManagerInfo): String =
    val effective = values(manager.effective)
    val ingest =
      if effective.get("autoIngest").exists(on => on == "true" || on == "on" || on == "yes") then
        s"Legal open-access picks are ingested, at most ${effective.get("autoIngestPerDay").fold("0")(identity)} a " +
          "day (legal open access only)."
      else "Its picks go to the acquisition list (auto-ingest off)."
    manager.cron.fold("No cron: its sweeps run only when re-opened by hand.")(cron =>
      s"Cron `${ManagersView.written(cron)}` (UTC)" +
        manager.nextTick.fold("")(at => s", next ${RunPage.moment(ManagersView.written(at))}") +
        (if ManagersView.written(manager.state) == "active" then "" else " — fires once it is resumed") +
        s". $ingest"
    )

  def cronOffered(manager: ManagerInfo): Boolean = ManagersView.written(manager.kind) != "enrich"

  def offered(manager: ManagerInfo): Vector[(String, String)] =
    if watcher(manager) then settingWords.filterNot((key, _) => reviewOnly(key))
    else settingWords.filterNot((key, _) => watchOnly(key))

  def values(specs: Vector[ManagerInfo.Spec]): Map[String, String] =
    specs
      .map(spec => ManagersView.written(spec))
      .flatMap(text =>
        text.indexOf('=') match
          case -1 => None
          case at => Some(camel(text.take(at).trim) -> text.drop(at + 1).trim)
      )
      .toMap

  private def camel(key: String): String =
    val parts = key.split("-").toVector.filter(_.nonEmpty)
    (parts.take(1) ++ parts.drop(1).map(_.capitalize)).mkString

  def update(manager: ManagerInfo, form: Map[String, String], cron: String): ManagerInfo.Update =
    val specs = settingWords
      .flatMap((key, _) => form.get(key).map(_.trim).filter(_.nonEmpty).map(typed => s"$key=$typed"))
      .flatMap(text => summon[DomValue[ManagerInfo.Spec]].read(text).toOption)
    val typedCron = cron.trim
    val changedCron =
      Option
        .when(cronOffered(manager) && typedCron != manager.cron.fold("")(ManagersView.written(_)))(typedCron)
        .flatMap(text => summon[DomValue[ManagerInfo.Cron]].read(text).toOption)
    ManagerInfo.Update(settings = Some(specs), cron = changedCron)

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

  def title(id: ManagerInfo.Id): String =
    val written = ManagersView.written(id)
    val (kind, rest) = written.span(_ != ':')
    val goal = rest.drop(1)
    val named = kind match
      case "review" => Some("Review manager")
      case "seed"   => Some("Seeding manager")
      case "watch"  => Some("Watch manager")
      case "enrich" => Some("Enrich manager")
      case _        => None
    named.fold(ModelsView.humanize(written))(name =>
      if goal.isEmpty then name else s"$name · ${ModelsView.humanize(goal)}"
    )

  def counts(found: ManagerInfo.Counts): String =
    val order = Vector("pending", "held", "active", "done", "stopped", "failed")
    val text = order
      .flatMap(status =>
        found.byStatus
          .find(tally => ManagersView.written(tally.status) == status)
          .map(tally => ManagersView.written(tally.count))
          .filter(_ != "0")
          .map(count => s"$count $status")
      )
      .mkString(", ")
    if text.isEmpty then "no items" else text

  def runs(count: String): String = s"$count run${if count == "1" then "" else "s"}"

  def describe(effective: Vector[ManagerInfo.Spec]): String =
    val settings = effective
      .map(ManagersView.written(_))
      .flatMap(spec =>
        spec.split("=", 2).toList match
          case key :: value :: Nil => Some(s"$key" -> s"$value".trim)
          case _                   => None
      )
      .toMap
    Vector(
      settings.get("maxRuns").map(n => s"$n at once"),
      settings.get("rounds").map(n => s"$n rounds"),
      settings.get("maxRunsPerArticle").map(n => s"≤ $n runs per article"),
      settings.get("noProgressRuns").map(n => s"no-progress window $n"),
      settings.get("reopenLimit").map(n => s"reopen limit $n"),
      settings.get("cooldownMinutes").map(n => s"cooldown $n min"),
      settings.get("includeTags").filter(_.nonEmpty).map(tags => s"tags $tags"),
      settings.get("includeGoal").filter(_.nonEmpty).map(goal => s"goal $goal"),
      settings.get("budgetUsd").map(usd => s"$usd USD per run"),
      settings.get("dailyUsd").filter(usd => usd.toDoubleOption.exists(_ > 0)).map(usd => s"$usd USD a day")
    ).flatten.mkString(" · ")

  def itemClass(status: ManagerInfo.Status): Class = ManagersView.written(status) match
    case "active"                         => Class.StateInReview
    case "done"                           => Class.StateDone
    case "failed"                         => Class.StateMajorsOpen
    case "held" | "stopped" | "cancelled" => Class.StateStopped
    case _                                => Class.StateQueued

  def itemLine(item: ManagerInfo.Item): String =
    val failures = ManagersView.written(item.failures)
    s" · priority ${ManagersView.written(item.priority)} · ${runs(ManagersView.written(item.attempts))}" +
      (if failures == "0" then "" else s", $failures failed")

  def holdLine(hold: ManagerInfo.Hold): String =
    "held" + hold.until.fold("")(until => s" until ${ManagersView.written(until)}") +
      hold.untilSource.fold("")(source => s" until ${ManagersView.written(source)} exists") +
      hold.focus.fold("")(goal => s" for the focus (goal ${ManagersView.written(goal)})") +
      Option(ManagersView.written(hold.reason)).filter(_.nonEmpty).fold("")(reason => s" — $reason")

  def hold: ManagerInfo.Action = ManagerInfo.Action("hold")
  def release: ManagerInfo.Action = ManagerInfo.Action("release")
  def prioritise: ManagerInfo.Action = ManagerInfo.Action("priority")
  def skip: ManagerInfo.Action = ManagerInfo.Action("skip")
  def reopen: ManagerInfo.Action = ManagerInfo.Action("reopen")

  def itemActions(item: ManagerInfo.Item): Vector[ManagerInfo.Action] =
    val actions = ManagersView.written(item.status) match
      case "pending"                                   => Vector(hold, prioritise, skip)
      case "held"                                      => Vector(release, prioritise, skip)
      case "active"                                    => Vector(prioritise, skip)
      case "done" | "stopped" | "failed" | "cancelled" => Vector(reopen)
      case _                                           => Vector.empty
    if item.hold.exists(_.focus.isDefined) then actions.filterNot(_ == release) else actions

  def patch(action: ManagerInfo.Action, priority: Option[ManagerInfo.Priority], until: String): ManagerInfo.Patch =
    val typed = until.trim
    val date = typed.length == 10 && typed.charAt(4) == '-' && typed.charAt(7) == '-' &&
      typed.filterNot(_ == '-').forall(_.isDigit)
    val text = RunSelection.entry[ManagerInfo.Text](typed)
    ManagerInfo.Patch(
      action = action,
      priority = priority,
      until = text.filter(_ => date),
      untilSource = text.filterNot(_ => date),
      reason = None
    )

  def statusMeaning(status: Option[ManagerInfo.Status]): String = status.map(ManagersView.written(_)) match
    case None              => "Every item, whatever its status."
    case Some("pending")   => "Waiting for its turn; the manager starts it when a place frees."
    case Some("held")      => "Held back until a date, a source or a decision; it is not started."
    case Some("active")    => "A run is working on it now."
    case Some("done")      => "Finished: the manager's goal for it was met."
    case Some("stopped")   => "Stopped without reaching the goal (no progress, or a limit)."
    case Some("failed")    => "Its runs failed."
    case Some("cancelled") => "Cancelled by a person or with its manager."
    case Some(other)       => ModelsView.humanize(other)
