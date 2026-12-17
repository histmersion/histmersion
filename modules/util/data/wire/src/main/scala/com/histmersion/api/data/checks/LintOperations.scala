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
  case object Tool extends LintOperations[Lint.Asked, Lint.Answer] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[LintOperations, ?, ?]] =
    val report: Catalogue.Declared[LintOperations, ?, ?] = declare(Report)
    val fix: Catalogue.Declared[LintOperations, ?, ?] = declare(Fix)
    val tool: Catalogue.Declared[LintOperations, ?, ?] = declare(Tool)
    Vector(tool, report, fix)

  override def words[I, O](declared: LintOperations[I, O]): Vector[Command.Word] = declared match
    case Report => Vector(Command.Word("lint"))
    case Fix    => Vector(Command.Word("lint"), Command.Word("fix"))
    case Tool   => Vector(Command.Word("lint"), Command.Word("tool"))

  override def guidance[I, O](declared: LintOperations[I, O]): Option[Operation.Guidance] = declared match
    case Report | Fix | Tool => None

  def markdown[I, O](declared: LintOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Report => Lint.markdown(answer)
    case Fix    => Lint.Fixed.markdown(answer)
    case Tool   => answer.markdown.markdown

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
        id = Operation.Id("lint_report"),
        summary = Operation.Summary(
          "health-check the corpus: every owner's lint rules, or the named ones, each with its true count and the first items"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("MCP reaches the corpus report through the combined lint tool, as master's did")
        ),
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
          Rationale("MCP repairs through the combined lint tool's fix flag, as master's did")
        ),
        exchange = Exchange.post(rules.at("api", "lint", "fix"), Output.body(Operation.json[Lint.Fixed]))
      )
    case Tool =>
      Operation(
        id = Operation.Id("lint"),
        summary = Operation.Summary(
          "health-check the corpus by rule (rules; none runs every rule), or one article (a slug) or source (a citekey) for formatting problems; fix applies the safe repairs first"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale(
            "master's lint tool dispatches corpus, article and source subjects in one tool; MCP answers through its REST route"
          )
        ),
        exchange = Exchange.post(
          Input
            .quadruple(
              Input.query(query[List[Lint.Name]]("rules").description("The rules to run; none runs every rule")),
              Input.query(query[Option[Lint.Repair]]("fix").description("Apply the safe repairs first")),
              Input.query(query[Option[Lint.Subject]]("article").description("One article's slug to check")),
              Input.query(query[Option[Lint.Subject]]("source").description("One source's citekey to check"))
            )
            .map(value =>
              Lint.Asked(
                rules = Option(value._1.toVector).filter(_.nonEmpty),
                fix = value._2,
                article = value._3,
                source = value._4
              )
            )(value => (value.rules.fold(List.empty)(_.toList), value.fix, value.article, value.source))
            .at("api", "lint", "tool"),
          Output.body(Operation.json[Lint.Answer])
        )
      )
