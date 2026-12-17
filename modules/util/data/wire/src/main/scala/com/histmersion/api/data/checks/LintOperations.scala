package com.histmersion
package api.data.checks

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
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

import sttp.tapir.query

sealed trait LintOperations[I, O]

object LintOperations extends Catalogue[LintOperations], Rendered[LintOperations]:
  case object Report extends LintOperations[Vector[Lint.Name], Lint] with Requires[Permission.SettingsRead]
  case object Fix extends LintOperations[Vector[Lint.Name], Lint.Fixed] with Requires[Permission.SettingsWrite]

  def operations: Vector[Catalogue.Declared[LintOperations, ?, ?]] =
    val report: Catalogue.Declared[LintOperations, ?, ?] = declare(Report)
    val fix: Catalogue.Declared[LintOperations, ?, ?] = declare(Fix)
    Vector(report, fix)

  override def words[I, O](declared: LintOperations[I, O]): Vector[Command.Word] = declared match
    case Report => Vector(Command.Word("lint"))
    case Fix    => Vector(Command.Word("lint"), Command.Word("fix"))

  override def guidance[I, O](declared: LintOperations[I, O]): Option[Operation.Guidance] = declared match
    case Report | Fix => None

  def markdown[I, O](declared: LintOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Report => Lint.markdown(answer)
    case Fix    => Lint.Fixed.markdown(answer)

  private def rules: Input[Vector[Lint.Name]] =
    Input
      .query(
        query[List[Lint.Name]]("rule")
          .description("A rule to run, repeated; none runs every rule. Names ignore case and surrounding blanks")
      )
      .map(_.toVector)(_.toList)

  def operation[I, O](declared: LintOperations[I, O]): Operation[I, O] = declared match
    case Report =>
      Operation(
        id = Operation.Id("lint"),
        summary = Operation.Summary(
          "health-check the corpus: every owner's lint rules, or the named ones, each with its true count and the first items"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(rules.at("api", "lint"), Output.body(Operation.json[Lint]))
      )
    case Fix =>
      Operation(
        id = Operation.Id("lint_fix"),
        summary = Operation.Summary(
          "apply the repairs that are safe without a person: the ones every call runs, and those of the named rules; remaining > 0 means call again"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("master's lint tool repairs through its fix flag; the corpus repair is a REST and CLI write")
        ),
        exchange = Exchange.post(rules.at("api", "lint", "fix"), Output.body(Operation.json[Lint.Fixed]))
      )
