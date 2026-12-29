package com.histmersion
package api.automation.agents

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait RunOperations[I, O]

object RunOperations extends Catalogue[RunOperations], Rendered[RunOperations]:
  case object Start extends RunOperations[RunInfo.Start, RunInfo] with Requires[Permission.ResearchWrite]
  case object ListRuns extends RunOperations[RunInfo.ListQuery, RunInfo.Listed] with Requires[Permission.ResearchRead]
  case object Show extends RunOperations[RunInfo.Id, RunInfo.Detail] with Requires[Permission.ResearchRead]
  case object State extends RunOperations[RunInfo.Id, RunInfo] with Requires[Permission.ResearchRead]
  case object Compare
      extends RunOperations[List[RunInfo.Id], RunInfo.StatusReply]
      with Requires[Permission.ResearchRead]
  case object Pause extends RunOperations[RunInfo.Id, RunInfo] with Requires[Permission.ResearchWrite]
  case object Resume
      extends RunOperations[(RunInfo.Id, RunInfo.Resume), RunInfo]
      with Requires[Permission.ResearchWrite]
  case object Cancel extends RunOperations[RunInfo.Id, RunInfo] with Requires[Permission.ResearchWrite]
  case object Status
      extends RunOperations[RunInfo.StatusQuery, RunInfo.StatusReply]
      with Requires[Permission.ResearchRead]
  case object Counts extends RunOperations[List[RunInfo.Status], RunInfo.Counts] with Requires[Permission.ResearchRead]

  def operations: Vector[Catalogue.Declared[RunOperations, ?, ?]] =
    val started: Catalogue.Declared[RunOperations, ?, ?] = declare(Start)
    val listed: Catalogue.Declared[RunOperations, ?, ?] = declare(ListRuns)
    val shown: Catalogue.Declared[RunOperations, ?, ?] = declare(Show)
    val compared: Catalogue.Declared[RunOperations, ?, ?] = declare(Compare)
    val paused: Catalogue.Declared[RunOperations, ?, ?] = declare(Pause)
    val resumed: Catalogue.Declared[RunOperations, ?, ?] = declare(Resume)
    val cancelled: Catalogue.Declared[RunOperations, ?, ?] = declare(Cancel)
    val status: Catalogue.Declared[RunOperations, ?, ?] = declare(Status)
    val state: Catalogue.Declared[RunOperations, ?, ?] = declare(State)
    val counts: Catalogue.Declared[RunOperations, ?, ?] = declare(Counts)
    Vector(started, listed, shown, compared, paused, resumed, cancelled, status, state, counts)

  override def words[I, O](declared: RunOperations[I, O]): Vector[Command.Word] = declared match
    case Start    => Vector(Command.Word("agent"), Command.Word("run"))
    case ListRuns => Vector(Command.Word("agent"), Command.Word("runs"))
    case Show     => Vector(Command.Word("agent"), Command.Word("show"))
    case State    => Vector(Command.Word("agent"), Command.Word("status"))
    case Compare  => Vector(Command.Word("agent"), Command.Word("compare"))
    case Pause    => Vector(Command.Word("agent"), Command.Word("pause"))
    case Resume   => Vector(Command.Word("agent"), Command.Word("resume"))
    case Cancel   => Vector(Command.Word("agent"), Command.Word("cancel"))
    case Status   => Vector(Command.Word("agent"), Command.Word("status-query"))
    case Counts   => Vector(Command.Word("agent"), Command.Word("run-counts"))

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[RunOperations] def of(text: String): Text = carry(text)
  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(Text.of(text))
  private def field(option: String, path: String): Projection.Field =
    Projection.Field(name(option), Vector(name(path)), Projection.Encoding.Text)
  private def number(option: String, path: String): Projection.Field =
    Projection.Field(name(option), Vector(name(path)), Projection.Encoding.Json)

  override def projection[I, O](declared: RunOperations[I, O]): Option[Projection] = declared match
    case Start =>
      Some(
        Projection(
          argument = Some(name("pipeline")),
          fields = Vector(
            field("target", "target"),
            field("params", "params"),
            field("model", "model"),
            number("budget-usd", "budgetUsd"),
            number("budget-tokens", "budgetTokens"),
            field("goal", "goal"),
            field("parent", "parent"),
            number("acquire-item", "acquireItem"),
            number("fix", "fix"),
            number("rounds", "rounds"),
            field("title", "title"),
            field("kind", "kind"),
            field("query", "query"),
            Projection.Field(name("topics"), Vector(name("topics")), Projection.Encoding.Csv),
            Projection.Field(name("tags"), Vector(name("tags")), Projection.Encoding.Csv),
            number("dry-run", "dryRun")
          ),
          switches = Vector(name("dry-run"), name("fix")),
          assignments = Vector(
            Projection.Assignment(
              option = name("model-for"),
              path = Vector(name("modelFor")),
              key = name("role"),
              value = name("model")
            )
          ),
          confirmation = None,
          job = Some(
            Projection.Job(
              command = Vector(Command.Word("agent"), Command.Word("status")),
              id = Vector(name("id")),
              state = Vector(name("status")),
              pending = Vector(Command.Segment.Text("queued"), Command.Segment.Text("running")),
              done = Command.Segment.Text("done"),
              problems = Vector(name("observed"), name("error")),
              noWait = name("no-wait")
            )
          )
        )
      )
    case Resume =>
      Some(
        Projection(
          fields = Vector(number("budget-usd", "budgetUsd"), number("budget-tokens", "budgetTokens")),
          confirmation = None,
          job = None
        )
      )
    case ListRuns | Show | State | Compare | Pause | Cancel | Status | Counts => None

  def markdown[I, O](declared: RunOperations[I, O], asked: I, answer: O): Markdown = displayed(declared, answer)

  override def received[I, O](declared: RunOperations[I, O], answer: O): Option[Markdown] = Some(
    displayed(declared, answer)
  )

  private def displayed[I, O](declared: RunOperations[I, O], answer: O): Markdown = declared match
    case Start    => RunInfo.markdown(answer)
    case Pause    => RunInfo.markdown(answer)
    case Resume   => RunInfo.markdown(answer)
    case Cancel   => RunInfo.markdown(answer)
    case ListRuns => RunInfo.listed(answer)
    case Show     => RunInfo.detail(answer)
    case State    => RunInfo.markdown(answer)
    case Compare  => RunInfo.status(answer)
    case Status   => RunInfo.status(answer)
    case Counts   => RunInfo.counted(answer)

  private def supplied[A](values: List[A]): Option[Vector[A]] = Option.when(values.nonEmpty)(values.toVector)

  private def listInput: Input[RunInfo.ListQuery] = Input
    .quadruple(
      Input.quadruple(
        Input.query(query[List[RunInfo.Status]]("status")),
        Input.query(query[List[RunInfo.Pipeline]]("pipeline")),
        Input.query(query[List[RunInfo.Manager]]("manager")),
        Input.query(query[Option[RunInfo.Goal]]("goal"))
      ),
      Input.quadruple(
        Input.query(query[List[RunInfo.Model]]("model")),
        Input.query(query[List[RunInfo.Provider]]("provider")),
        Input.query(query[List[RunInfo.Origin]]("origin")),
        Input.query(query[Option[RunInfo.TimeBound]]("since"))
      ),
      Input.quadruple(
        Input.query(query[Option[RunInfo.TimeBound]]("until")),
        Input.query(query[Option[RunInfo.Subject]]("subject")),
        Input.query(query[Option[RunInfo.Count]]("limit")),
        Input.query(query[Option[RunInfo.Id]]("before"))
      ),
      Input.query(query[Option[RunInfo.Id]]("upTo"))
    )
    .map {
      case (
            (status, pipeline, manager, goal),
            (model, provider, origin, since),
            (until, subject, limit, before),
            upTo
          ) =>
        RunInfo.ListQuery(
          supplied(status),
          supplied(pipeline),
          supplied(manager),
          goal,
          supplied(model),
          supplied(provider),
          supplied(origin),
          since = since,
          until = until,
          subject,
          limit,
          before = before,
          upTo = upTo
        )
    } { asked =>
      (
        (asked.status.toList.flatten, asked.pipeline.toList.flatten, asked.manager.toList.flatten, asked.goal),
        (asked.model.toList.flatten, asked.provider.toList.flatten, asked.origin.toList.flatten, asked.since),
        (asked.until, asked.subject, asked.limit, asked.before),
        asked.upTo
      )
    }

  private def id: Input[RunInfo.Id] = Input.capture(path[RunInfo.Id]("id")).at("api", "agents", "runs")
  private def readSurfaces: Surfaces = Surfaces.Only(
    NonEmptyVector.of(Surface.Rest, Surface.Cli),
    Rationale("master exposes the combined run_status MCP tool")
  )

  def operation[I, O](declared: RunOperations[I, O]): Operation[I, O] = declared match
    case Start =>
      Operation(
        Operation.Id("start_run"),
        Operation.Summary(
          "Queue a registered server pipeline and return its durable run id immediately. Params is a JSON document as text. Unknown pipelines are refused."
        ),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[RunInfo.Start]).at("api", "agents", "runs"),
          Output.body(Operation.json[RunInfo])
        )
      )
    case ListRuns =>
      Operation(
        Operation.Id("agent_runs"),
        Operation.Summary(
          "List durable runs newest first, filtered by status, pipeline, manager, goal, model, provider, origin, time and target text; returns bounded keyset pages and counts under every filter but each count's own dimension."
        ),
        readSurfaces,
        Exchange.get(
          listInput.at("api", "agents", "runs"),
          Output.body(Operation.json[RunInfo.Listed])
        )
      )
    case Show =>
      Operation(
        Operation.Id("agent_show"),
        Operation.Summary("Read a durable run with every checkpoint attempt and its ordered trace."),
        readSurfaces,
        Exchange.get(id, Output.body(Operation.json[RunInfo.Detail]))
      )
    case State =>
      Operation(
        Operation.Id("agent_status"),
        Operation.Summary("Read a run's current state, context, usage and observations without checkpoint traces."),
        readSurfaces,
        Exchange.get(id.followedBy("status"), Output.body(Operation.json[RunInfo]))
      )
    case Compare =>
      Operation(
        Operation.Id("agent_compare"),
        Operation.Summary(
          "Compare at least two distinct runs of the same pipeline on the same target, including all attempts and outputs."
        ),
        readSurfaces,
        Exchange.get(
          Input.query(query[List[RunInfo.Id]]("id")).at("api", "agents", "compare"),
          Output.body(Operation.json[RunInfo.StatusReply])
        )
      )
    case Pause =>
      Operation(
        Operation.Id("agent_pause"),
        Operation.Summary("Pause a queued run or request a running run to pause after its current step."),
        readSurfaces,
        Exchange.post(id.followedBy("pause"), Output.body(Operation.json[RunInfo]))
      )
    case Resume =>
      Operation(
        Operation.Id("agent_resume"),
        Operation.Summary(
          "Queue a paused run again, optionally replacing its token and USD budgets; completed checkpoints are reused."
        ),
        readSurfaces,
        Exchange.post(
          Input.pair(id.followedBy("resume"), Input.body(Operation.json[RunInfo.Resume])),
          Output.body(Operation.json[RunInfo])
        )
      )
    case Cancel =>
      Operation(
        Operation.Id("agent_cancel"),
        Operation.Summary("Cancel a run; a running step loses its authority before its owned processes are stopped."),
        readSurfaces,
        Exchange.post(id.followedBy("cancel"), Output.body(Operation.json[RunInfo]))
      )
    case Status =>
      Operation(
        Operation.Id("run_status"),
        Operation.Summary(
          "Read one durable run by id, compare runs by compare, or list newest runs using status, pipeline and goal. Checkpoints, usage, costs, warnings and ordered traces are included."
        ),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale("the CLI has dedicated runs, show and compare commands")
        ),
        Exchange.post(
          Input.body(Operation.json[RunInfo.StatusQuery]).at("api", "agents", "run-status"),
          Output.body(Operation.json[RunInfo.StatusReply])
        )
      )
    case Counts =>
      Operation(
        Operation.Id("run_counts"),
        Operation.Summary(
          "Count durable runs in the given states (every state when none is given) without reading the runs themselves."
        ),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale("the CLI's agent runs command lists the runs with their counts")
        ),
        Exchange.get(
          Input.query(query[List[RunInfo.Status]]("status")).at("api", "agents", "run-counts"),
          Output.body(Operation.json[RunInfo.Counts])
        )
      )
