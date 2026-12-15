package com.histmersion
package api.catalogue.events

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

sealed trait EventCataloguesOperations[I, O]

object EventCataloguesOperations extends Catalogue[EventCataloguesOperations], Rendered[EventCataloguesOperations]:
  case object List
      extends EventCataloguesOperations[Unit, Vector[CatalogueProvider]]
      with Requires[Permission.CatalogueRead]

  override def words[I, O](declared: EventCataloguesOperations[I, O]): Vector[Command.Word] = declared match
    case List => Vector(Command.Word("events"), Command.Word("catalogues"))

  def operations: Vector[Catalogue.Declared[EventCataloguesOperations, ?, ?]] = Vector(declare(List))

  def operation[I, O](declared: EventCataloguesOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        Operation.Id("event_catalogues"),
        Operation.Summary("the registered event catalogues, their citations and licences"),
        Surfaces.All,
        Exchange.get(
          Input.empty.at("api", "events", "catalogues"),
          Output.body(Operation.json[Vector[CatalogueProvider]](using codec, shape))
        )
      )

  def markdown[I, O](declared: EventCataloguesOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List =>
      Markdown.lines(
        answer.map(info => s"${info.id.shown}: ${info.title.shown} (${info.licence.shown}) — ${info.citation.shown}")
      )

  private def codec: KindlingsJsonValueCodec[Vector[CatalogueProvider]] =
    summon[KindlingsJsonValueCodec[Vector[CatalogueProvider]]]
  private def shape: KindlingsSchema[Vector[CatalogueProvider]] = summon[KindlingsSchema[Vector[CatalogueProvider]]]
