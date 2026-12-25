package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.models.ProbeInfo
import api.kernel.ApiKey
import api.kernel.creator.Creation
import kernel.boundary.dom.DomValue
import web.kernel.request.{Call, Fetcher}

import com.raquo.laminar.api.L.*
import hearth.kindlings.jsoniterjson.Json
import org.scalajs.dom.{document, Element, HTMLElement}

object AutomationFixtures:
  def read[T](text: String)(using dom: DomValue[T]): T = dom.read(text).toOption.get

  def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  def buttons(container: Element): Vector[HTMLElement] =
    val found = container.querySelectorAll("button")
    Vector.tabulate(found.length)(found(_)).collect { case button: HTMLElement => button }

  def button(container: Element, label: String): Option[HTMLElement] = buttons(container).find(_.textContent == label)

  final class Recording(answer: Call => (Int, String)) extends Fetcher:
    val calls: Var[Vector[Call]] = Var(Vector.empty)
    def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
    def send(call: Call): EventStream[Fetcher.Answer] =
      calls.update(_ :+ call)
      val (status, body) = answer(call)
      EventStream.fromValue(Fetcher.Answer.Answered(status, body))

  def creation: Creation =
    Creation(kind = Creation.Kind.Manual, surface = None, plugin = None, workflow = None, agent = None, job = None)

  def usage: ProbeInfo.Usage =
    ProbeInfo.Usage(
      input = ProbeInfo.Tokens(10L),
      output = ProbeInfo.Tokens(5L),
      cacheRead = ProbeInfo.Tokens(0L),
      cacheWrite = ProbeInfo.Tokens(0L)
    )

  def runId: RunInfo.Id = read[RunInfo.Id]("6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c")

  def run(status: String, goal: Option[String] = Some("bronze age")): RunInfo =
    RunInfo(
      id = runId,
      pipeline = RunInfo.Pipeline("enrich-source"),
      target = RunInfo.Target("smith2020"),
      status = read[RunInfo.Status](status),
      params = RunInfo.Document("{}"),
      dryRun = RunInfo.Dry(literal = false),
      context = RunInfo.Context(
        version = None,
        targetKind = None,
        citekey = None,
        model = Some(RunInfo.Model("model-a")),
        budgetUsd = None,
        budgetTokens = None,
        acquireItem = None,
        goal = goal.map(read[RunInfo.Goal]),
        parent = None,
        origin = None,
        manager = Some(RunInfo.Manager("enrich")),
        managerItem = None
      ),
      observed = RunInfo.Observed(
        progress = Some(RunInfo.Progress("reading the source")),
        error = None,
        warnings = Vector.empty,
        result = None,
        resumeAt = None,
        heartbeat = None
      ),
      usage = usage,
      costUsd = read[ProbeInfo.Usd]("0.25"),
      creator = creation,
      createdAt = read[RunInfo.At]("2026-12-20T12:00:00Z"),
      updatedAt = read[RunInfo.At]("2026-12-20T12:05:00Z")
    )

  def listed(runs: Vector[RunInfo]): RunInfo.Listed =
    RunInfo.Listed(
      runs = runs,
      page = RunInfo.Paging(
        total = read[RunInfo.Count](runs.size.toString),
        next = None,
        states = Vector(RunInfo.StateCount(status = RunInfo.Status("running"), count = RunInfo.Count(1))),
        facets = Vector(
          RunInfo.Facet(
            dimension = RunInfo.Dimension.Pipeline,
            values = Vector(RunInfo.ValueCount(value = RunInfo.Value("enrich-source"), count = RunInfo.Count(1)))
          )
        )
      )
    )

  def step(status: String): RunInfo.Step =
    RunInfo.Step(
      seq = RunInfo.Seq(1),
      name = RunInfo.Name("read"),
      status = read[RunInfo.Status](status),
      output = RunInfo.Document("{}"),
      attempt = RunInfo.Attempt(1),
      kind = RunInfo.Kind("agent"),
      model = Some(RunInfo.Model("model-a")),
      actualModel = None,
      usage = usage,
      costUsd = read[ProbeInfo.Usd]("0.1"),
      error = None,
      started = read[RunInfo.At]("2026-12-20T12:00:00Z"),
      finished = read[RunInfo.At]("2026-12-20T12:01:00Z"),
      wouldWrite = None,
      firstCallTokens = None,
      turns = None,
      trace = Vector(
        RunInfo.Message(
          n = RunInfo.Number(1),
          role = RunInfo.Role("assistant"),
          content = Some(RunInfo.Text("<b>not markup</b>")),
          tool = None,
          input = None,
          result = None,
          latency = None
        )
      ),
      promptHash = None,
      errorEntries = None
    )

  def approval(id: Long, kind: String, created: String, state: String = "open"): Approval =
    Approval(
      id = read[Approval.Id](id.toString),
      runId = Some(read[Approval.Run](summon[DomValue[RunInfo.Id]].write(runId))),
      seq = None,
      kind = read[Approval.Word](kind),
      subject = Some(Approval.Word("smith2020")),
      state = read[Approval.Word](state),
      citekey = Some(Approval.Word("smith2020")),
      status = Some(Approval.Word("superseded")),
      current = Some(Approval.Word("current")),
      edgeKind = None,
      target = Some(Approval.Word("jones2021")),
      evidence = Some(Approval.Word("A newer survey replaces it.")),
      quote = None,
      proposal = Json.obj(),
      note = None,
      result = None,
      createdAt = read[Approval.At](created),
      decidedAt = None,
      creator = creation,
      decidedBy = None,
      actor = Approval.Word("person"),
      decideBy = None
    )

  def manager(id: String, state: String, goal: Option[String] = None, done: Int = 1, total: Int = 4): ManagerInfo =
    ManagerInfo(
      id = read[ManagerInfo.Id](id),
      kind = ManagerInfo.Kind("seed"),
      goal = goal.map(read[Goal.Slug]),
      state = read[ManagerInfo.State](state),
      pauseRuns = ManagerInfo.Flag(literal = false),
      settings = Vector.empty,
      effective = Vector(ManagerInfo.Spec("max-runs=2")),
      status = None,
      cron = None,
      nextTick = None,
      createdAt = read[ManagerInfo.At]("2026-12-20T12:00:00Z"),
      updatedAt = read[ManagerInfo.At]("2026-12-20T12:00:00Z"),
      creator = creation,
      counts = ManagerInfo.Counts(
        byStatus = Vector(
          ManagerInfo.Tally(status = ManagerInfo.Status("done"), count = read[ManagerInfo.Count](done.toString))
        ),
        byKind = Vector.empty,
        total = read[ManagerInfo.Count](total.toString),
        inFlight = ManagerInfo.Count(0)
      ),
      lastEvent = None
    )
