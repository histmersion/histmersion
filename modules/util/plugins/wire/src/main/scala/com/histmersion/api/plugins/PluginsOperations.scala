package com.histmersion
package api.plugins

import api.kernel.Markdown
import api.kernel.operation.{Catalogue, Exchange, Input, Operation, Output, Permission, Rendered, Requires, Surfaces}
import kernel.boundary.text.Show.shown

sealed trait PluginsOperations[I, O]

object PluginsOperations extends Catalogue[PluginsOperations], Rendered[PluginsOperations]:
  case object List extends PluginsOperations[Unit, PluginsReport] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[PluginsOperations, ?, ?]] = Vector(declare(List))

  def operation[I, O](declared: PluginsOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("plugins"),
        summary =
          Operation.Summary("the plugins, the kinds they registered in this generation and the plugin set linked in"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "plugins"), Output.body(Operation.json[PluginsReport]))
      )

  def markdown[I, O](declared: PluginsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List =>
      Markdown.lines(
        Vector(
          s"SPI ${answer.spiVersion.shown}",
          s"plugin set: ${PluginsReport.Installed.describe(answer.set).shown}"
        ) ++
          answer.set.toVector.flatMap(set =>
            set.jars.map(jar =>
              s"- ${jar.file.shown} sha256:${jar.sha256.shown}${
                  if jar.plugins.isEmpty then "" else jar.plugins.map(_.shown).mkString(" provides ", ", ", "")
                }"
            ) ++ set.dependencies.map(dependency =>
              s"- lib/${dependency.file.shown} sha256:${dependency.sha256.shown}"
            ) ++ set.kit.map(kit => s"relink kit ${kit.shown}").toVector ++
              set.linkedAt.map(at => s"linked ${at.shown}").toVector
          ) ++ answer.plugins.map(entry =>
            s"${entry.id.shown}: ${entry.state.wire.shown} · ${entry.provides.map(_.shown).mkString(", ")}"
          ) ++ Option.when(answer.notInstalled.nonEmpty)("named but not installed:").toVector ++
          answer.notInstalled.map(named => s"- ${named.id.shown}: in ${named.where.map(_.word).mkString(", ")}")
      )
