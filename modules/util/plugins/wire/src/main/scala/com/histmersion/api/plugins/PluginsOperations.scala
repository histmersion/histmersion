package com.histmersion
package api.plugins

import api.kernel.Markdown
import api.kernel.operation.{Catalogue, Exchange, Input, Operation, Output, Permission, Rendered, Requires, Surfaces}
import kernel.boundary.text.Show.shown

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
          s"${entry.id.shown}: ${entry.state.wire.shown} · ${entry.provides.map(_.shown).mkString(", ")}"
        ) ++ Option.when(answer.notInstalled.nonEmpty)("named but not installed:").toVector ++
          answer.notInstalled.map(named => s"- ${named.id.shown}: in ${named.where.map(_.word).mkString(", ")}")
      )
