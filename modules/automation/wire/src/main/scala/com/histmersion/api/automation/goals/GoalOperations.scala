package com.histmersion
package api.automation.goals

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.{stringBodyUtf8AnyFormat, Codec, CodecFormat, EndpointIO}

sealed trait GoalOperations[I, O]

object GoalOperations extends Catalogue[GoalOperations], Rendered[GoalOperations]:
  case object ExportGoals extends GoalOperations[Unit, Markdown] with Requires[Permission.ResearchRead]

  def operations: Vector[Catalogue.Declared[GoalOperations, ?, ?]] =
    val exported: Catalogue.Declared[GoalOperations, ?, ?] = declare(ExportGoals)
    Vector(exported)

  def markdown[I, O](declared: GoalOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ExportGoals => answer

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  def operation[I, O](declared: GoalOperations[I, O]): Operation[I, O] = declared match
    case ExportGoals =>
      Operation(
        id = Operation.Id("goals_export"),
        summary = Operation.Summary(
          "every goal rendered as the meta file GOALS.md: the tree, the summary, the links with their titles " +
            "and the approved plans; an export only, never read back"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale(
            "the CLI writes GOALS.md through export's meta folder, as master's queue export did; " +
              "master exposes no MCP tool"
          )
        ),
        exchange = Exchange.get(Input.empty.at("api", "export", "goals"), Output.body(text))
      )
