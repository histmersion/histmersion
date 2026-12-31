package com.histmersion
package web.automation

import api.automation.agents.{RunInfo, RunOperations}
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.models.ProbeInfo
import api.automation.worklists.QueueItem
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.shell.{ResearchSection, Route}
import web.windows.WindowKey

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import com.raquo.laminar.api.L.{button as buttonTag, *}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec

import java.math.RoundingMode

final class RunPage(
    router: Router[Route],
    transport: Fetcher,
    ticks: EventStream[Unit],
    open: WindowKey -> Unit,
    listed: Option[(QueueItem.Job, Entitlements) -> HtmlElement] = None
):
  def element(id: RunInfo.Id, held: Entitlements, pin: Option[WindowKey]): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(RunOperations, RunOperations.Show, transport)
      val live = request.state.map(_.shown.forall(detail => RunsView.live(detail.run.status))).distinct
      sectionTag(
        Classes.of(Class.ResearchPane, Class.RunPane),
        div(
          Classes.of(Class.ItemHead),
          h1(
            Classes.of(Class.PageTitle),
            child.text <-- request.state.map(_.shown.map(_.run.pipeline)).distinct.map(RunPage.title)
          ),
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
          child.text <-- request.state.map(Sidebar.line[RunInfo.Detail](_ => ""))
        ),
        child <-- request.state.map(_.shown.map(_.run)).distinct.map(_.fold(emptyNode)(head)),
        child <-- request.state
          .map(_.shown.map(detail => (detail.run.status, detail.run.context.budgetUsd)))
          .distinct
          .map(
            _.fold(emptyNode)((status, budget) =>
              div(
                Classes.of(Class.RunControls),
                RunControls(transport, held).element(id, status, () => request.run(id), budget)
              )
            )
          ),
        child <-- request.state.map(_.shown.map(_.run.observed.warnings)).distinct.map(_.fold(emptyNode)(warnings)),
        child <-- request.state.map(_.shown.map(_.steps)).distinct.map(_.fold(emptyNode)(steps)),
        summon[DomValue[QueueItem.Job]]
          .read(RunsView.written(id))
          .toOption
          .fold(emptyNode)(job => listed.fold(emptyNode)(view => view(job, held))),
        child <-- request.state
          .map(_.shown.flatMap(_.run.observed.result))
          .distinct
          .map(
            _.fold(emptyNode)(result =>
              detailsTag(Classes.of(Class.RunTrace), summaryTag("Result"), pre(RunsView.written(result)))
            )
          ),
        child <-- live.map(polling => if polling then div(ticks --> (_ => request.run(id))) else emptyNode),
        onMountCallback(_ => request.run(id))
      )
    }

  private def head(run: RunInfo): HtmlElement =
    div(
      Classes.of(Class.RunDetail),
      div(
        Classes.of(Class.RunHead),
        span(Classes.of(Class.JobState, RunsView.stateClass(run.status)), RunPage.stateLabel(run.status)),
        if RunPage.dry(run) then
          span(
            Classes.of(Class.JobState, Class.StateQueued),
            title := "Dry run: nothing was written to the corpus",
            "Dry run"
          )
        else emptyNode,
        span(
          Classes.of(Class.RunTitle),
          title := RunsView.written(run.pipeline),
          s" ${RunPage.pipelineLabel(run.pipeline)} · "
        ),
        target(run),
        RunPage.options(run).map(options => span(Classes.of(Class.Muted), s" ($options)"))
      ),
      if run.status == RunPage.paused then p(Classes.of(Class.RunPaused), RunPage.pausedLine(run)) else emptyNode,
      if run.status == RunPage.waiting then
        p(
          Classes.of(Class.RunWaiting),
          s"Waiting for a person to decide ${RunPage.waitingFor(run).fold("its approval")(approval => s"approval #$approval")}; " +
            "it goes on by itself once decided. ",
          a(Route.followed(Route.Research(ResearchSection.Decisions), router.go), "open the approvals")
        )
      else emptyNode,
      run.context.goal.map(goal =>
        p(
          Classes.of(Class.Muted),
          "For the goal ",
          a(
            Route.followed(Route.GoalPage(RunsView.goalOf(goal)), router.go),
            title := RunsView.written(goal),
            ModelsView.humanize(RunsView.written(goal))
          )
        )
      ),
      run.observed.error
        .filter(_ => run.status != RunPage.paused)
        .map(error => p(Classes.of(Class.JobError), RunsView.written(error))),
      run.observed.progress.map(progress => p(Classes.of(Class.JobProgress), RunsView.written(progress))),
      dl(
        Classes.of(Class.RunFacts),
        dt("spent"),
        dd(RunPage.spent(run)),
        dt("model"),
        dd(run.context.model.fold("the configured roles")(RunsView.written(_))),
        dt("run"),
        dd(code(RunsView.written(run.id))),
        dt("started"),
        dd(RunPage.moment(RunsView.written(run.createdAt))),
        dt("updated"),
        dd(RunPage.moment(RunsView.written(run.updatedAt))),
        dt("created"),
        dd(run.creator.line(None)),
        run.context.manager.toVector.flatMap(manager =>
          Vector(
            dt("manager"),
            dd(
              a(
                Route.followed(Route.ManagerPage(ManagerInfo.Id.lift.rewrapped(manager)), router.go),
                RunsView.written(manager)
              )
            )
          )
        ),
        run.context.parent.toVector.flatMap(parent =>
          Vector(
            dt("started by"),
            dd(a(Route.followed(Route.RunPage(parent), router.go), RunsView.written(parent)))
          )
        )
      )
    )

  private def target(run: RunInfo): HtmlElement =
    val shown = RunsView.written(run.target)
    run.context.targetKind.map(RunsView.written(_)) match
      case Some("goal") =>
        a(
          Route.followed(Route.GoalPage(RunPage.goalTarget(run)), router.go),
          title := shown,
          s"Goal: ${ModelsView.humanize(shown)}"
        )
      case Some("manager") =>
        a(
          Route.followed(Route.ManagerPage(RunPage.managerTarget(run)), router.go),
          title := shown,
          shown
        )
      case _ => span(Classes.of(Class.RunTarget), shown)

  private def warnings(found: Vector[RunInfo.Warning]): Node =
    if found.isEmpty then emptyNode
    else div(Classes.of(Class.RunWarnings), h4("Warnings"), ul(found.map(warning => li(RunsView.written(warning)))))

  private def steps(found: Vector[RunInfo.Step]): HtmlElement =
    div(
      h4("Steps"),
      if found.isEmpty then p(Classes.of(Class.Muted), "No step has run yet.")
      else
        div(
          Classes.of(Class.RunStepsWrap),
          table(
            Classes.of(Class.RunSteps),
            thead(tr(RunPage.stepColumns.map(column => th(column)))),
            tbody(
              found.map(step =>
                tr(
                  Classes.when(Val(step.status == RunPage.failed), Class.StepFailed),
                  RunPage
                    .stepCells(step)
                    .map((column, value) =>
                      td(
                        dataAttr("label") := column,
                        Classes.when(Val(column == "note"), Class.StepNote),
                        Classes.when(Val(value.isEmpty), Class.IsEmpty),
                        value
                      )
                    )
                )
              )
            )
          )
        )
      ,
      if found.forall(_.trace.isEmpty) then emptyNode
      else
        div(
          Classes.of(Class.RunTrace),
          h4("Trace"),
          found
            .filter(_.trace.nonEmpty)
            .map(step =>
              detailsTag(
                summaryTag(RunPage.traceSummary(step)),
                step.trace.map(message =>
                  div(
                    Classes.of(Class.TraceMsg),
                    div(Classes.of(Class.TraceHead, Class.Muted), RunPage.traceHead(message)),
                    pre(Classes.of(Class.TraceBody), RunPage.traceBody(message))
                  )
                )
              )
            )
        )
    )

object RunPage:
  private[automation] def paused: RunInfo.Status = RunInfo.Status("paused")
  private[automation] def waiting: RunInfo.Status = RunInfo.Status("waiting")
  private[automation] def failed: RunInfo.Status = RunInfo.Status("failed")

  def stateLabel(status: RunInfo.Status): String = RunsView.written(status) match
    case "queued"    => "Queued"
    case "running"   => "Running"
    case "paused"    => "Paused"
    case "waiting"   => "Waiting for a decision"
    case "done"      => "Done"
    case "failed"    => "Failed"
    case "cancelled" => "Cancelled"
    case other       => ModelsView.humanize(other)

  def pipelineLabel(pipeline: RunInfo.Pipeline): String = RunsView.written(pipeline) match
    case "enrich-source"     => "Enrich a source"
    case "review-article"    => "Review an article"
    case "plan-goal"         => "Plan a goal"
    case "compile-article"   => "Write an article"
    case "currency-check"    => "Check sources are current"
    case "acquisition-sweep" => "Look for copies to fetch"
    case "infer-filter"      => "Work out an article's filter"
    case "hint-effect"       => "Turn a hint into an action"
    case "propose-articles"  => "Propose articles"
    case other               => ModelsView.humanize(other)

  def title(pipeline: Option[RunInfo.Pipeline]): String =
    pipeline.fold("Agent run")(found => s"Agent run · ${pipelineLabel(found)}")

  def dry(run: RunInfo): Boolean = RunsView.written(run.dryRun) == "true"

  def options(run: RunInfo): Option[String] =
    val params = parameters(RunsView.written(run.params))
    def text(name: String): Option[String] = params.get(name).collect { case Json.Str(value) => value }
    def texts(name: String): Option[String] =
      params
        .get(name)
        .collect { case Json.Arr(values) => values.collect { case Json.Str(value) => value } }
        .filter(_.nonEmpty)
        .map(_.mkString(", "))
    val rounds = params.get("rounds").collect { case Json.Num(number) => number.toBigDecimal }.flatten.map(_.toString)
    val parts = Vector(
      Option.when(dry(run))("dry run, writes nothing"),
      params.get("fixes").collect { case Json.Bool(true) => "fix" },
      rounds.map(count => s"$count round${if count == "1" then "" else "s"}"),
      run.context.acquireItem.map(item => s"for acquisition item ${RunsView.written(item)}"),
      text("query").map(query => s"query \"$query\""),
      texts("topics").map(topics => s"topics $topics"),
      texts("tags").map(tags => s"tags $tags"),
      run.context.parent.map(parent => s"started by run ${RunsView.written(parent).take(8)}"),
      run.context.origin.map(RunsView.written(_)).filter(_ == "scheduler").map(_ => "scheduled")
    ).flatten
    Option.when(parts.nonEmpty)(parts.mkString(", "))

  def parameters(document: String): Map[String, Json] =
    try
      readFromString[Json](document)(using JsonCodec.jsonValueCodec) match
        case Json.Obj(fields)                                                   => fields.fields.toMap
        case Json.Arr(_) | Json.Str(_) | Json.Num(_) | Json.Bool(_) | Json.Null => Map.empty
    catch case _: JsonReaderException => Map.empty

  def waitingFor(run: RunInfo): Option[String] =
    run.observed.progress.flatMap(progress =>
      val words = RunsView.written(progress).split("\\s+").toList
      words.zip(words.drop(1)).collectFirst {
        case (word, number) if word == "approval" && number.nonEmpty && number.forall(_.isDigit) => number
      }
    )

  def pausedLine(run: RunInfo): String =
    run.observed.resumeAt.fold("Paused; it resumes when someone resumes it.")(at =>
      s"Paused; it resumes by itself at ${moment(RunsView.written(at))}."
    )

  def usd(written: String): String =
    written.trim.toDoubleOption.fold(written)(value =>
      BigDecimal(value).bigDecimal.setScale(4, RoundingMode.HALF_UP).toPlainString
    )

  def spent(run: RunInfo): String =
    val budget = run.context.budgetUsd.fold("")(found => s" of ${usd(RunsView.written(found))}")
    s"${tokens(run.usage)} · ${usd(RunsView.written(run.costUsd))}$budget USD"

  def tokens(usage: ProbeInfo.Usage): String =
    s"${RunsView.written(usage.input)} in / ${RunsView.written(usage.output)} out"

  def moment(instant: String): String =
    if instant.length >= 16 && instant.charAt(10) == 'T' then s"${instant.take(10)} ${instant.slice(11, 16)}"
    else instant

  def goalTarget(run: RunInfo): Goal.Slug =
    RunsView.goalOf(RunInfo.Goal.lift.rewrapped(run.target))

  def managerTarget(run: RunInfo): ManagerInfo.Id = ManagerInfo.Id.lift.rewrapped(run.target)

  def stepColumns: Vector[String] = Vector("#", "step", "kind", "try", "status", "model", "tokens", "USD", "note")

  def stepCells(step: RunInfo.Step): Vector[(String, String)] =
    stepColumns.zip(
      Vector(
        RunsView.written(step.seq),
        RunsView.written(step.name),
        RunsView.written(step.kind),
        RunsView.written(step.attempt),
        RunsView.written(step.status),
        step.actualModel.orElse(step.model).fold("")(RunsView.written(_)),
        s"${RunsView.written(step.usage.input)}/${RunsView.written(step.usage.output)}",
        usd(RunsView.written(step.costUsd)),
        (step.error.map(RunsView.written(_)).toVector ++
          step.wouldWrite.map(would => s"Dry run, would write: ${RunsView.written(would)}")).mkString("; ")
      )
    )

  def traceSummary(step: RunInfo.Step): String =
    val count = step.trace.size
    s"${RunsView.written(step.name)} — $count message${if count == 1 then "" else "s"}"

  def traceHead(message: RunInfo.Message): String =
    RunsView.written(message.role) + message.tool.fold("")(tool => s" · ${RunsView.written(tool)}") +
      message.latency.fold("")(latency => s" · ${RunsView.written(latency)} ms")

  def traceBody(message: RunInfo.Message): String =
    message.content.orElse(message.input).orElse(message.result).fold("")(RunsView.written(_))
