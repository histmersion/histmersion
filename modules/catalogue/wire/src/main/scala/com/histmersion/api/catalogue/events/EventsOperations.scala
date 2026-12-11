package com.histmersion
package api.catalogue.events

import api.catalogue.places.Place
import api.kernel.Markdown
import api.kernel.WireConfig.given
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
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait EventsOperations[I, O]

object EventsOperations extends Catalogue[EventsOperations], Rendered[EventsOperations]:
  case object Events
      extends EventsOperations[EventsOperations.ListInput, Event.Page]
      with Requires[Permission.CatalogueRead]
  case object Geo
      extends EventsOperations[EventsOperations.ListInput, Event.Geo.List]
      with Requires[Permission.CatalogueRead]
  case object Show extends EventsOperations[Event.Id, Event.Entry] with Requires[Permission.CatalogueRead]
  case object Corrections
      extends EventsOperations[
        (
            Option[Event.Id],
            Option[EventsOperations.Status],
            Option[EventsOperations.Limit],
            Option[EventsOperations.Offset]
        ),
        Event.Correction.Page
      ]
      with Requires[Permission.CatalogueRead]
  case object Catalogues
      extends EventsOperations[Unit, Vector[Event.CatalogueInfo]]
      with Requires[Permission.CatalogueRead]
  case object Leads
      extends EventsOperations[EventsOperations.ListInput, Event.Lead.Page]
      with Requires[Permission.CatalogueRead]

  override def words[I, O](declared: EventsOperations[I, O]): Vector[Command.Word] = declared match
    case Events      => Vector(Command.Word("events"))
    case Show        => Vector(Command.Word("events"), Command.Word("show"))
    case Geo         => Vector(Command.Word("events"), Command.Word("geo"))
    case Corrections => Vector(Command.Word("events"), Command.Word("corrections"))
    case Catalogues  => Vector(Command.Word("events"), Command.Word("catalogues"))
    case Leads       => Vector(Command.Word("events"), Command.Word("leads"))

  def operations: Vector[Catalogue.Declared[EventsOperations, ?, ?]] =
    val events: Catalogue.Declared[EventsOperations, ?, ?] = declare(Events)
    val show: Catalogue.Declared[EventsOperations, ?, ?] = declare(Show)
    val geo: Catalogue.Declared[EventsOperations, ?, ?] = declare(Geo)
    val corrections: Catalogue.Declared[EventsOperations, ?, ?] = declare(Corrections)
    val catalogues: Catalogue.Declared[EventsOperations, ?, ?] = declare(Catalogues)
    val leads: Catalogue.Declared[EventsOperations, ?, ?] = declare(Leads)
    Vector(events, geo, corrections, catalogues, leads, show)

  def markdown[I, O](declared: EventsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Events => answer.markdownList()
    case Show   => answer.markdown
    case Geo    =>
      Markdown.lines(
        Vector(
          s"### ${answer.events.size} placed event(s) (${answer.unplaced.shown} unplaced, ${answer.imprecise.shown} imprecise)"
        )
      )
    case Corrections => answer.markdown
    case Catalogues  =>
      Markdown.lines(
        Vector(s"### ${answer.size} catalogue(s)", "") ++
          answer.map(c =>
            s"- **${c.title.shown}** `${c.id.shown}` — ${c.home.shown} · licence: ${c.licence.shown} · cite: ${c.citation.shown}"
          )
      )
    case Leads => answer.markdown

  private def pageCodec: JsonValueCodec[Event.Page] = summon[KindlingsJsonValueCodec[Event.Page]]
  private def pageShape: KindlingsSchema[Event.Page] = summon[KindlingsSchema[Event.Page]]
  private def entryCodec: JsonValueCodec[Event.Entry] = summon[KindlingsJsonValueCodec[Event.Entry]]
  private def entryShape: KindlingsSchema[Event.Entry] = summon[KindlingsSchema[Event.Entry]]
  private def geoCodec: JsonValueCodec[Event.Geo.List] = summon[KindlingsJsonValueCodec[Event.Geo.List]]
  private def geoShape: KindlingsSchema[Event.Geo.List] = summon[KindlingsSchema[Event.Geo.List]]
  private def correctionsCodec: JsonValueCodec[Event.Correction.Page] =
    summon[KindlingsJsonValueCodec[Event.Correction.Page]]
  private def correctionsShape: KindlingsSchema[Event.Correction.Page] = summon[KindlingsSchema[Event.Correction.Page]]
  private def cataloguesCodec: JsonValueCodec[Vector[Event.CatalogueInfo]] =
    summon[KindlingsJsonValueCodec[Vector[Event.CatalogueInfo]]]
  private def cataloguesShape: KindlingsSchema[Vector[Event.CatalogueInfo]] =
    summon[KindlingsSchema[Vector[Event.CatalogueInfo]]]
  private def leadsCodec: JsonValueCodec[Event.Lead.Page] = summon[KindlingsJsonValueCodec[Event.Lead.Page]]
  private def leadsShape: KindlingsSchema[Event.Lead.Page] = summon[KindlingsSchema[Event.Lead.Page]]

  private def listInputs: Input[ListInput] =
    Input
      .triple(
        Input.sextuple(
          Input.query(query[Option[Q]]("q").description("full-text over the sources the events are linked to")),
          Input.query(
            query[Vector[Tags]]("tag").description("only events linked to sources carrying this tag (repeatable)")
          ),
          Input.query(
            query[Vector[Places]]("place").description("only events linked to findings in this place (repeatable)")
          ),
          Input.query(
            query[Option[Year]]("from")
              .description("overlap: the event's outer span reaches at or after this signed year (BCE negative)")
          ),
          Input.query(
            query[Option[Year]]("to")
              .description("overlap: the event's outer span reaches at or before this signed year")
          ),
          Input.query(query[Option[Limit]]("limit").description("how many events to return"))
        ),
        Input.sextuple(
          Input.query(query[Option[Offset]]("offset").description("how many events to skip")),
          Input.query(query[Option[Title]]("title").description("case-insensitive substring of the event's label")),
          Input.query(
            query[Option[Text]]("text").description("case-insensitive substring of the event's label or description")
          ),
          Input.query(
            query[Option[Kind]]("kind").description("a kind (eruption, battle, war, …) or a group: natural | human")
          ),
          Input.query(
            query[Option[Historicity]]("historicity").description("attested|inferred|contested|legendary|mythic")
          ),
          Input.query(query[Option[Place.Id]]("placeId").description("only events at this gazetteer place"))
        ),
        Input.triple(
          Input.query(
            query[Option[Tier]]("tier")
              .description("attested (a source in the corpus attests it) or catalogue (known only from a catalogue)")
          ),
          Input.query(
            query[Option[Boolean]]("context")
              .description("also include catalogue-tier events in the period, not only the source-linked ones")
          ),
          Input.query(
            query[Option[Area]]("area").description("only events in this lon/lat box: minLon,minLat,maxLon,maxLat")
          )
        )
      )
      .map[ListInput](parts =>
        (
          parts._1._1,
          parts._1._2,
          parts._1._3,
          parts._1._4,
          parts._1._5,
          parts._1._6,
          parts._2._1,
          parts._2._2,
          parts._2._3,
          parts._2._4,
          parts._2._5,
          parts._2._6,
          parts._3._1,
          parts._3._2,
          parts._3._3
        )
      )(fields =>
        (
          (fields._1, fields._2, fields._3, fields._4, fields._5, fields._6),
          (fields._7, fields._8, fields._9, fields._10, fields._11, fields._12),
          (fields._13, fields._14, fields._15)
        )
      )

  def operation[I, O](declared: EventsOperations[I, O]): Operation[I, O] = declared match
    case Events =>
      Operation(
        id = Operation.Id("events"),
        summary = Operation.Summary(
          "list the events (CIDOC-CRM records with four-point time-spans), filtered by text, kind, place, period, source set, tier, area"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          listInputs.at("api", "events"),
          Output.body(Operation.json[Event.Page](using pageCodec, pageShape))
        )
      )
    case Show =>
      Operation(
        id = Operation.Id("event"),
        summary = Operation.Summary(
          "one event: its record, geometry, hierarchy, datings, edges, participants, catalogue refs, attesting sources, findings near it, leads and corrections"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[Event.Id]("id")).at("api", "events"),
          Output.body(Operation.json[Event.Entry](using entryCodec, entryShape))
        )
      )
    case Geo =>
      Operation(
        id = Operation.Id("events_geo"),
        summary =
          Operation.Summary("the events as map anchors (lat/lon, outline for regional ones), same filters as the list"),
        surfaces = readable,
        exchange = Exchange.get(
          listInputs.at("api", "events", "geo"),
          Output.body(Operation.json[Event.Geo.List](using geoCodec, geoShape))
        )
      )
    case Corrections =>
      Operation(
        id = Operation.Id("event_corrections"),
        summary = Operation.Summary(
          "the corrections made by hand over catalogue-imported events (active by default; status: active|agreed|conflict)"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quadruple(
              Input.query(query[Option[Event.Id]]("event").description("only this event's corrections")),
              Input.query(
                query[Option[Status]]("status").description("active|agreed|conflict (default: all but agreed)")
              ),
              Input.query(query[Option[Limit]]("limit").description("how many corrections to return")),
              Input.query(query[Option[Offset]]("offset").description("how many corrections to skip"))
            )
            .at("api", "events", "corrections"),
          Output.body(Operation.json[Event.Correction.Page](using correctionsCodec, correctionsShape))
        )
      )
    case Catalogues =>
      Operation(
        id = Operation.Id("events_catalogues"),
        summary = Operation.Summary("the event catalogues the server is configured with, with licence and citation"),
        surfaces = readable,
        exchange = Exchange.get(
          Input.empty.at("api", "events", "catalogues"),
          Output.body(Operation.json[Vector[Event.CatalogueInfo]](using cataloguesCodec, cataloguesShape))
        )
      )
    case Leads =>
      Operation(
        id = Operation.Id("events_leads"),
        summary = Operation.Summary(
          "the research leads: catalogue-tier events no source in the corpus attests, with suggested actions"
        ),
        surfaces = readable,
        exchange = Exchange.get(
          listInputs.at("api", "events", "leads"),
          Output.body(Operation.json[Event.Lead.Page](using leadsCodec, leadsShape))
        )
      )

  private def readable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the events are read with catalogue.read; only the list, the show and the corrections are MCP tools")
    )

  type ListInput = (
      Option[Q],
      Vector[Tags],
      Vector[Places],
      Option[Year],
      Option[Year],
      Option[Limit],
      Option[Offset],
      Option[Title],
      Option[Text],
      Option[Kind],
      Option[Historicity],
      Option[Place.Id],
      Option[Tier],
      Option[Boolean],
      Option[Area]
  )

  type Q = Q.T
  object Q extends Newtype[String, Pure]

  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]

  type Places = Places.T
  object Places extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Historicity = Historicity.T
  object Historicity extends Newtype[String, Pure]

  type Tier = Tier.T
  object Tier extends Newtype[String, Pure]

  type Area = Area.T
  object Area extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]
