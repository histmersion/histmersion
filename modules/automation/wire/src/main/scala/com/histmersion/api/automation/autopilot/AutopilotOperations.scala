package com.histmersion
package api.automation.autopilot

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

import io.github.iltotore.iron.constraint.any.Pure

sealed trait AutopilotOperations[I, O]

object AutopilotOperations extends Catalogue[AutopilotOperations], Rendered[AutopilotOperations]:
  case object ShowAutopilot extends AutopilotOperations[Unit, AutopilotInfo] with Requires[Permission.ResearchRead]
  case object SetMode
      extends AutopilotOperations[AutopilotInfo.Choice, AutopilotInfo]
      with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[AutopilotOperations, ?, ?]] =
    val shown: Catalogue.Declared[AutopilotOperations, ?, ?] = declare(ShowAutopilot)
    val mode: Catalogue.Declared[AutopilotOperations, ?, ?] = declare(SetMode)
    Vector(shown, mode)

  override def words[I, O](declared: AutopilotOperations[I, O]): Vector[Command.Word] = declared match
    case ShowAutopilot => Vector(Command.Word("agent"), Command.Word("autopilot"))
    case SetMode       => Vector(Command.Word("agent"), Command.Word("autopilot"), Command.Word("mode"))

  private object ProjectionText extends Newtype[String, Pure]:
    private[AutopilotOperations] def of(text: String): T = carry(text)

  private def field(same: String): Projection.Field =
    val name = Command.Parameter.Name.lift.carried(ProjectionText.of(same))
    Projection.Field(name, Vector(name), Projection.Encoding.Text)

  override def projection[I, O](declared: AutopilotOperations[I, O]): Option[Projection] = declared match
    case SetMode       => Some(Projection(fields = Vector(field("mode"), field("by")), confirmation = None, job = None))
    case ShowAutopilot => None

  def markdown[I, O](declared: AutopilotOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ShowAutopilot => AutopilotInfo.markdown(answer)
    case SetMode       => AutopilotInfo.markdown(answer)

  def operation[I, O](declared: AutopilotOperations[I, O]): Operation[I, O] = declared match
    case ShowAutopilot =>
      Operation(
        id = Operation.Id("autopilot"),
        summary = Operation.Summary(
          "the autopilot: its mode (working, finish = draining, pause), who changed it, the drain, the managers it " +
            "paused, its housework's last runs, and the approvals its checks decide with today's caps"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "agents", "autopilot"),
          Output.body(Operation.json[AutopilotInfo])
        )
      )
    case SetMode =>
      Operation(
        id = Operation.Id("autopilot_mode"),
        summary = Operation.Summary(
          "set the autopilot's mode: working (on, not draining), finish (drain: nothing new starts, no approval is " +
            "decided by code, drained is recorded once nothing runs) or pause (off: the goal managers it runs are " +
            "paused and remembered; working resumes exactly those)"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[AutopilotInfo.Choice]).at("api", "agents", "autopilot", "mode"),
          Output.body(Operation.json[AutopilotInfo])
        )
      )
