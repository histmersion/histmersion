package com.histmersion
package api.research.resolve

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
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import sttp.tapir.path

sealed trait ResolveOperations[I, O]

object ResolveOperations extends Catalogue[ResolveOperations], Rendered[ResolveOperations]:
  case object Resolve extends ResolveOperations[Resolution.Id, Resolution] with Requires[Permission.ResearchRead]

  def markdown[I, O](declared: ResolveOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Resolve =>
      val line = (answer.source, answer.article) match
        case (Some(source), _)     => s"`${answer.id.shown}` is the source ${source.title.shown}"
        case (None, Some(article)) =>
          s"`${answer.id.shown}` is the article [${article.title.shown}](/article/${article.slug.shown})"
        case (None, None) => s"`${answer.id.shown}` names no source and no article"
      Markdown.lines(Vector(line))

  def operations: Vector[Catalogue.Declared[ResolveOperations, ?, ?]] = Vector(declare(Resolve))

  def operation[I, O](declared: ResolveOperations[I, O]): Operation[I, O] = declared match
    case Resolve =>
      Operation(
        id = Operation.Id("resolve"),
        summary = Operation.Summary("what an identifier names: a source first, else an article, else nothing"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the page's identifier links ask it; agents read a source or an article by its own tool")
        ),
        exchange = Exchange.get(
          Input.capture(path[Resolution.Id]("id")).at("api", "resolve"),
          Output.body(Operation.json[Resolution])
        )
      )
