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
      extends EventCataloguesOperations[Unit, Vector[Event.CatalogueInfo]]
      with Requires[Permission.CatalogueRead]

  override def words[I, O](declared: EventCataloguesOperations[I, O]): Vector[Command.Word] = declared match
    case List => Vector(Command.Word("events"), Command.Word("catalogues"))

  def operations: Vector[Catalogue.Declared[EventCataloguesOperations, ?, ?]] = Vector(declare(List))

  def operation[I, O](declared: EventCataloguesOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        Operation.Id("event_catalogues"),
        Operation.Summary(
          "the installed and configured event catalogues and every catalogue with stored records, with licence, citation, record count, whether it is configured and plugin standing"
        ),
        Surfaces.All,
        Exchange.get(
          Input.empty.at("api", "events", "catalogues"),
          Output.body(Operation.json[Vector[Event.CatalogueInfo]](using codec, shape))
        )
      )

  def markdown[I, O](declared: EventCataloguesOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List =>
      Markdown.lines(
        Vector(s"### ${answer.size} catalogue(s)", "") ++
          answer.map(c =>
            s"- **${c.title.shown}** `${c.id.shown}`${c.standing.note}" +
              (if Event.CatalogueConfigured.rawOf(c.configured) then "" else " · not configured") +
              c.home.fold("")(home => s" — ${home.shown}") +
              s" · ${c.records.shown} record(s) · licence: ${c.licence.shown} · cite: ${c.citation.shown}"
          )
      )

  private def codec: KindlingsJsonValueCodec[Vector[Event.CatalogueInfo]] =
    summon[KindlingsJsonValueCodec[Vector[Event.CatalogueInfo]]]
  private def shape: KindlingsSchema[Vector[Event.CatalogueInfo]] =
    summon[KindlingsSchema[Vector[Event.CatalogueInfo]]]
