package com.histmersion.api.plugins

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import com.histmersion.kernel.boundary.text.Show.shown

sealed trait PluginsOperations[I, O]

object PluginsOperations extends Catalogue[PluginsOperations], Rendered[PluginsOperations]:
  case object List extends PluginsOperations[Unit, PluginsReport] with Requires[Permission.InstanceRead]

  def operations: Vector[Catalogue.Declared[PluginsOperations, ?, ?]] = Vector(declare(List))

  def operation[I, O](declared: PluginsOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("plugins"),
        summary = Operation.Summary("the plugins and the kinds they registered in this generation"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "plugins"), Output.body(Operation.json[PluginsReport]))
      )

  def markdown[I, O](declared: PluginsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List =>
      Markdown.lines(
        Vector(s"SPI ${answer.spiVersion.shown}") ++ answer.plugins.map(entry =>
          s"${entry.id.shown}: ${entry.state.shown} · ${entry.provides.map(_.shown).mkString(", ")}"
        )
      )
