package com.histmersion
package api.automation.scheduler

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
  Rendered,
  Requires,
  Surfaces
}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait SchedulerOperations[I, O]

object SchedulerOperations extends Catalogue[SchedulerOperations], Rendered[SchedulerOperations]:
  case object ShowScheduler
      extends SchedulerOperations[Option[SchedulerInfo.Count], SchedulerInfo]
      with Requires[Permission.ResearchRead]
  case object SetStrategy
      extends SchedulerOperations[SchedulerInfo.Choice, SchedulerInfo]
      with Requires[Permission.ResearchWrite]
  case object WhyItem
      extends SchedulerOperations[SchedulerInfo.Ref, SchedulerInfo.Why]
      with Requires[Permission.ResearchRead]
  case object ShowStalls
      extends SchedulerOperations[Option[SchedulerInfo.Days], SchedulerInfo.Stalls]
      with Requires[Permission.ResearchRead]
  case object ShowFocus extends SchedulerOperations[Unit, SchedulerInfo.Focus] with Requires[Permission.ResearchRead]
  case object SetFocus
      extends SchedulerOperations[SchedulerInfo.FocusSet, SchedulerInfo.Focus]
      with Requires[Permission.ResearchWrite]
  case object ShowSchedule extends SchedulerOperations[Unit, ScheduleInfo] with Requires[Permission.ResearchRead]

  def operations: Vector[Catalogue.Declared[SchedulerOperations, ?, ?]] =
    val shown: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(ShowScheduler)
    val set: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(SetStrategy)
    val why: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(WhyItem)
    val stalls: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(ShowStalls)
    val focus: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(ShowFocus)
    val focused: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(SetFocus)
    val schedule: Catalogue.Declared[SchedulerOperations, ?, ?] = declare(ShowSchedule)
    Vector(shown, set, why, stalls, focus, focused, schedule)

  override def words[I, O](declared: SchedulerOperations[I, O]): Vector[Command.Word] = declared match
    case ShowScheduler => Vector(Command.Word("agent"), Command.Word("scheduler"))
    case SetStrategy   => Vector(Command.Word("agent"), Command.Word("scheduler"), Command.Word("strategy"))
    case WhyItem       => Vector(Command.Word("agent"), Command.Word("scheduler"), Command.Word("why"))
    case ShowStalls    => Vector(Command.Word("agent"), Command.Word("stalls"))
    case ShowFocus     => Vector(Command.Word("agent"), Command.Word("focus"))
    case SetFocus      => Vector(Command.Word("agent"), Command.Word("focus"), Command.Word("set"))
    case ShowSchedule  => Vector(Command.Word("agent"), Command.Word("schedule"))

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[SchedulerOperations] def of(text: String): ProjectionText = carry(text)

  private def field(same: String, encoding: Projection.Encoding): Projection.Field =
    val name = Command.Parameter.Name.lift.carried(ProjectionText.of(same))
    Projection.Field(name, Vector(name), encoding)

  override def projection[I, O](declared: SchedulerOperations[I, O]): Option[Projection] = declared match
    case SetStrategy =>
      Some(
        Projection(
          fields = Vector(field("strategy", Projection.Encoding.Text), field("by", Projection.Encoding.Text)),
          confirmation = None,
          job = None
        )
      )
    case SetFocus =>
      Some(
        Projection(
          fields = Vector(
            field("action", Projection.Encoding.Text),
            field("goal", Projection.Encoding.Text),
            field("value", Projection.Encoding.Json)
          ),
          confirmation = None,
          job = None
        )
      )
    case ShowScheduler | WhyItem | ShowStalls | ShowFocus | ShowSchedule => None

  def markdown[I, O](declared: SchedulerOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ShowScheduler => SchedulerInfo.markdown(answer)
    case SetStrategy   => SchedulerInfo.markdown(answer)
    case WhyItem       => SchedulerInfo.Why.markdown(answer)
    case ShowStalls    => SchedulerInfo.Stalls.markdown(answer)
    case ShowFocus     => SchedulerInfo.Focus.markdown(answer)
    case SetFocus      => SchedulerInfo.Focus.markdown(answer)
    case ShowSchedule  => ScheduleInfo.markdown(answer)

  private def focus: Input[Unit] = Input.empty.at("api", "agents", "autopilot", "focus")

  def operation[I, O](declared: SchedulerOperations[I, O]): Operation[I, O] = declared match
    case ShowScheduler =>
      Operation(
        id = Operation.Id("scheduler"),
        summary = Operation.Summary(
          "the central scheduler: its strategy, the places in use, the job types, what the last pass started and " +
            "the waiting items with why each waits (a dry pass when no real one ran yet), the first limit of them"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[SchedulerInfo.Count]]("limit").description("how many waiting items to show (50)"))
            .at("api", "agents", "scheduler"),
          Output.body(Operation.json[SchedulerInfo])
        )
      )
    case SetStrategy =>
      Operation(
        id = Operation.Id("scheduler_strategy"),
        summary = Operation.Summary(
          "switch the scheduler's strategy live (goal-first or type-balanced; default goes back to the configured " +
            "one); kept in the database with who and when"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[SchedulerInfo.Choice]).at("api", "agents", "scheduler"),
          Output.body(Operation.json[SchedulerInfo])
        )
      )
    case WhyItem =>
      Operation(
        id = Operation.Id("scheduler_why"),
        summary = Operation.Summary(
          "why one manager item is where it is: by its number, or by the target of an open item"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .capture(path[SchedulerInfo.Ref]("item").description("an item's number, or the target of an open item"))
            .at("api", "agents", "scheduler", "why"),
          Output.body(Operation.json[SchedulerInfo.Why])
        )
      )
    case ShowStalls =>
      Operation(
        id = Operation.Id("stalls"),
        summary = Operation.Summary(
          "every unfinished goal with no progress in the given days (agents.autopilot.stall-days), the one reason " +
            "it stands still and what unblocks it"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[SchedulerInfo.Days]]("days").description("days without progress that make a stall"))
            .at("api", "agents", "stalls"),
          Output.body(Operation.json[SchedulerInfo.Stalls])
        )
      )
    case ShowFocus =>
      Operation(
        id = Operation.Id("focus"),
        summary = Operation.Summary(
          "the goal focus: the active goals with why each is active, the goals waiting in the order they would " +
            "become active, the pins, priorities and the most active goals"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(focus, Output.body(Operation.json[SchedulerInfo.Focus]))
      )
    case SetFocus =>
      Operation(
        id = Operation.Id("focus_set"),
        summary = Operation.Summary(
          "change the goal focus: pin or unpin a goal, set its priority (value), or set the most active goals " +
            "(max: value 0 = none, no value = back to agents.autopilot.max-active-goals)"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[SchedulerInfo.FocusSet]).at("api", "agents", "autopilot", "focus"),
          Output.body(Operation.json[SchedulerInfo.Focus])
        )
      )
    case ShowSchedule =>
      Operation(
        id = Operation.Id("schedule"),
        summary = Operation.Summary(
          "what runs next, per goal: the next firing of each of its managers' crons (UTC), what the last pass " +
            "started, the items waiting with their place and the limit each waits on, and when the last real " +
            "scheduler pass ran"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "agents", "schedule"),
          Output.body(Operation.json[ScheduleInfo])
        )
      )
