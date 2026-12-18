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
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

sealed trait AgentOperations[I, O]

object AgentOperations extends Catalogue[AgentOperations], Rendered[AgentOperations]:
  case object Generate extends AgentOperations[AgentTrees.Generate, AgentTrees] with Requires[Permission.SettingsWrite]

  def operations: Vector[Catalogue.Declared[AgentOperations, ?, ?]] =
    val generated: Catalogue.Declared[AgentOperations, ?, ?] = declare(Generate)
    Vector(generated)

  override def words[I, O](declared: AgentOperations[I, O]): Vector[Command.Word] = declared match
    case Generate => Vector(Command.Word("agent"), Command.Word("generate"))

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[AgentOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  override def projection[I, O](declared: AgentOperations[I, O]): Option[Projection] = declared match
    case Generate =>
      Some(
        Projection(
          fields = Vector(
            Projection.Field(name("runtime"), Vector(name("runtimes")), Projection.Encoding.Repeated),
            Projection.Field(name("out"), Vector(name("out")), Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )

  def markdown[I, O](declared: AgentOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Generate => answer.markdown

  def operation[I, O](declared: AgentOperations[I, O]): Operation[I, O] = declared match
    case Generate =>
      Operation(
        id = Operation.Id("agents_generate"),
        summary = Operation.Summary(
          "write the per-runtime agent definitions (Claude Code plugins, Codex home, opencode config) from the " +
            "server's bundled agents and skills, on the server's disk: runtimes claude-code, codex or opencode " +
            "(default all three), out a directory on the server instead of its runtimes directory"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("it writes files on the server's disk; master exposes no MCP tool")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[AgentTrees.Generate]).at("api", "agents", "generate"),
          Output.body(Operation.json[AgentTrees])
        )
      )
