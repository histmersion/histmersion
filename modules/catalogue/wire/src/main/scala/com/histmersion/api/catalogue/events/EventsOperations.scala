package com.histmersion
package api.catalogue.events

import api.catalogue.places.Place
import api.jobs.JobInfo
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
  case object Leads
      extends EventsOperations[EventsOperations.ListInput, Event.Lead.Page]
      with Requires[Permission.CatalogueRead]
  case object Put extends EventsOperations[(Event.Id, Event.Put), Event.Entry] with Requires[Permission.CatalogueWrite]
  case object Patch
      extends EventsOperations[(Event.Id, Event.Patch), Event.Entry]
      with Requires[Permission.CatalogueWrite]
  case object Rename
      extends EventsOperations[(Event.Id, Event.RenameBody), Event.Renamed]
      with Requires[Permission.CatalogueWrite]
  case object Delete extends EventsOperations[Event.Id, Event.Deleted] with Requires[Permission.CatalogueWrite]
  case object Import extends EventsOperations[Event.ImportRequest, JobInfo] with Requires[Permission.CatalogueWrite]
  case object Rederive extends EventsOperations[Event.RederiveRequest, JobInfo] with Requires[Permission.CatalogueWrite]
  case object Candidates
      extends EventsOperations[Event.CandidatesRequest, JobInfo]
      with Requires[Permission.CatalogueWrite]

  override def words[I, O](declared: EventsOperations[I, O]): Vector[Command.Word] = declared match
    case Events      => Vector(Command.Word("events"))
    case Show        => Vector(Command.Word("events"), Command.Word("show"))
    case Geo         => Vector(Command.Word("events"), Command.Word("geo"))
    case Corrections => Vector(Command.Word("events"), Command.Word("corrections"))
    case Leads       => Vector(Command.Word("events"), Command.Word("leads"))
    case Put         => Vector(Command.Word("events"), Command.Word("put"))
    case Patch       => Vector(Command.Word("events"), Command.Word("patch"))
    case Rename      => Vector(Command.Word("events"), Command.Word("rename"))
    case Delete      => Vector(Command.Word("events"), Command.Word("delete"))
    case Import      => Vector(Command.Word("events"), Command.Word("import"))
    case Rederive    => Vector(Command.Word("events"), Command.Word("rederive"))
    case Candidates  => Vector(Command.Word("events"), Command.Word("candidates"))

  def operations: Vector[Catalogue.Declared[EventsOperations, ?, ?]] =
    val events: Catalogue.Declared[EventsOperations, ?, ?] = declare(Events)
    val show: Catalogue.Declared[EventsOperations, ?, ?] = declare(Show)
    val geo: Catalogue.Declared[EventsOperations, ?, ?] = declare(Geo)
    val corrections: Catalogue.Declared[EventsOperations, ?, ?] = declare(Corrections)
    val leads: Catalogue.Declared[EventsOperations, ?, ?] = declare(Leads)
    val put: Catalogue.Declared[EventsOperations, ?, ?] = declare(Put)
    val patch: Catalogue.Declared[EventsOperations, ?, ?] = declare(Patch)
    val rename: Catalogue.Declared[EventsOperations, ?, ?] = declare(Rename)
    val delete: Catalogue.Declared[EventsOperations, ?, ?] = declare(Delete)
    val importOp: Catalogue.Declared[EventsOperations, ?, ?] = declare(Import)
    val rederive: Catalogue.Declared[EventsOperations, ?, ?] = declare(Rederive)
    val candidates: Catalogue.Declared[EventsOperations, ?, ?] = declare(Candidates)
    Vector(
      events,
      geo,
      corrections,
      leads,
      show,
      put,
      patch,
      rename,
      delete,
      importOp,
      rederive,
      candidates
    )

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
    case Leads       => answer.markdown
    case Put         => answer.markdown
    case Patch       => answer.markdown
    case Rename      => answer.markdown
    case Delete      => answer.markdown
    case Import      => jobMarkdown(answer)
    case Rederive    => jobMarkdown(answer)
    case Candidates  => jobMarkdown(answer)

  private def jobMarkdown(job: JobInfo): Markdown =
    val subject = JobInfo.Subject.of(job).map(value => s"subject: ${value.shown}")
    val lines = Vector(s"job ${job.id.shown} · ${job.kind.shown} · ${job.status.shown}") ++
      job.progress.map(note => s"progress: ${note.shown}").toVector ++
      subject.toVector
    Markdown.lines(lines)

  private def pageCodec: JsonValueCodec[Event.Page] = summon[KindlingsJsonValueCodec[Event.Page]]
  private def pageShape: KindlingsSchema[Event.Page] = summon[KindlingsSchema[Event.Page]]
  private def entryCodec: JsonValueCodec[Event.Entry] = summon[KindlingsJsonValueCodec[Event.Entry]]
  private def entryShape: KindlingsSchema[Event.Entry] = summon[KindlingsSchema[Event.Entry]]
  private def geoCodec: JsonValueCodec[Event.Geo.List] = summon[KindlingsJsonValueCodec[Event.Geo.List]]
  private def geoShape: KindlingsSchema[Event.Geo.List] = summon[KindlingsSchema[Event.Geo.List]]
  private def correctionsCodec: JsonValueCodec[Event.Correction.Page] =
    summon[KindlingsJsonValueCodec[Event.Correction.Page]]
  private def correctionsShape: KindlingsSchema[Event.Correction.Page] = summon[KindlingsSchema[Event.Correction.Page]]
  private def leadsCodec: JsonValueCodec[Event.Lead.Page] = summon[KindlingsJsonValueCodec[Event.Lead.Page]]
  private def leadsShape: KindlingsSchema[Event.Lead.Page] = summon[KindlingsSchema[Event.Lead.Page]]
  private def putCodec: JsonValueCodec[Event.Put] = summon[KindlingsJsonValueCodec[Event.Put]]
  private def putShape: KindlingsSchema[Event.Put] = summon[KindlingsSchema[Event.Put]]
  private def patchCodec: JsonValueCodec[Event.Patch] = summon[KindlingsJsonValueCodec[Event.Patch]]
  private def patchShape: KindlingsSchema[Event.Patch] = summon[KindlingsSchema[Event.Patch]]
  private def renameCodec: JsonValueCodec[Event.RenameBody] = summon[KindlingsJsonValueCodec[Event.RenameBody]]
  private def renameShape: KindlingsSchema[Event.RenameBody] = summon[KindlingsSchema[Event.RenameBody]]
  private def renamedCodec: JsonValueCodec[Event.Renamed] = summon[KindlingsJsonValueCodec[Event.Renamed]]
  private def renamedShape: KindlingsSchema[Event.Renamed] = summon[KindlingsSchema[Event.Renamed]]
  private def deletedCodec: JsonValueCodec[Event.Deleted] = summon[KindlingsJsonValueCodec[Event.Deleted]]
  private def deletedShape: KindlingsSchema[Event.Deleted] = summon[KindlingsSchema[Event.Deleted]]
  private def importCodec: JsonValueCodec[Event.ImportRequest] = summon[KindlingsJsonValueCodec[Event.ImportRequest]]
  private def importShape: KindlingsSchema[Event.ImportRequest] = summon[KindlingsSchema[Event.ImportRequest]]
  private def rederiveCodec: JsonValueCodec[Event.RederiveRequest] =
    summon[KindlingsJsonValueCodec[Event.RederiveRequest]]
  private def rederiveShape: KindlingsSchema[Event.RederiveRequest] =
    summon[KindlingsSchema[Event.RederiveRequest]]
  private def candidatesCodec: JsonValueCodec[Event.CandidatesRequest] =
    summon[KindlingsJsonValueCodec[Event.CandidatesRequest]]
  private def candidatesShape: KindlingsSchema[Event.CandidatesRequest] =
    summon[KindlingsSchema[Event.CandidatesRequest]]

  private[catalogue] def listInputs: Input[ListInput] =
    Input
      .quadruple(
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
        ),
        sourceFacets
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
          parts._3._3,
          parts._4
        )
      )(fields =>
        (
          (fields._1, fields._2, fields._3, fields._4, fields._5, fields._6),
          (fields._7, fields._8, fields._9, fields._10, fields._11, fields._12),
          (fields._13, fields._14, fields._15),
          fields._16
        )
      )

  private def sourceFacets: Input[SourceFacets] =
    Input
      .pair(
        Input.sextuple(
          Input.query(
            query[Vector[SourceFacets.Author]]("author")
              .description("only events linked to sources by ANY of these authors (substring, repeatable)")
          ),
          Input.query(
            query[Vector[SourceFacets.Topic]]("topic")
              .description("only events linked to sources on ALL of these topics (repeatable)")
          ),
          Input.query(
            query[Vector[SourceFacets.Status]]("status")
              .description("only events linked to sources of ANY of these statuses (repeatable)")
          ),
          Input.query(
            query[Option[Year]]("yearFrom").description("only events linked to sources published in or after this year")
          ),
          Input.query(
            query[Option[Year]]("yearTo").description("only events linked to sources published in or before this year")
          ),
          Input.query(
            query[Option[SourceFacets.Degrees]]("minLon")
              .description("only events linked to sources with a finding in this box: west longitude")
          )
        ),
        Input.quadruple(
          Input.query(query[Option[SourceFacets.Degrees]]("minLat").description("the findings' box: south latitude")),
          Input.query(query[Option[SourceFacets.Degrees]]("maxLon").description("the findings' box: east longitude")),
          Input.query(query[Option[SourceFacets.Degrees]]("maxLat").description("the findings' box: north latitude")),
          Input.query(
            query[Option[SourceFacets.Goal]]("goal").description("only events linked to this goal's linked sources")
          )
        )
      )
      .map(parts =>
        SourceFacets(
          author = parts._1._1,
          topic = parts._1._2,
          status = parts._1._3,
          yearFrom = parts._1._4,
          yearTo = parts._1._5,
          minLon = parts._1._6,
          minLat = parts._2._1,
          maxLon = parts._2._2,
          maxLat = parts._2._3,
          goal = parts._2._4
        )
      )(facets =>
        (
          (facets.author, facets.topic, facets.status, facets.yearFrom, facets.yearTo, facets.minLon),
          (facets.minLat, facets.maxLon, facets.maxLat, facets.goal)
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
    case Put =>
      Operation(
        id = Operation.Id("put_event"),
        summary = Operation.Summary(
          "create or replace one event (label, kind, four-point time-span, and optionally place, parent, description, " +
            "citekey, scale, geometry, datings, edges, participants); an imported event's differing fields are kept as corrections"
        ),
        surfaces = writable,
        exchange = Exchange.put(
          Input.pair(
            Input.capture(path[Event.Id]("id")).at("api", "events"),
            Input.body(Operation.json[Event.Put](using putCodec, putShape))
          ),
          Output.body(Operation.json[Event.Entry](using entryCodec, entryShape))
        )
      )
    case Patch =>
      Operation(
        id = Operation.Id("patch_event"),
        summary = Operation.Summary(
          "change the given fields of one event (404 when it is not there): its own geometry as GeoJSON or a point as " +
            "lat/lon, scale local|regional|auto (auto forgets the stated scale), wikidata \"\" clears the item; an " +
            "imported event's differing fields are kept as corrections"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.pair(
            Input.capture(path[Event.Id]("id")).at("api", "events"),
            Input.body(Operation.json[Event.Patch](using patchCodec, patchShape))
          ),
          Output.body(Operation.json[Event.Entry](using entryCodec, entryShape))
        )
      )
    case Rename =>
      Operation(
        id = Operation.Id("event_rename"),
        summary = Operation.Summary(
          "give an event a new id; the old one stays an alias and every reference is rewritten"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Event.Id]("id")).at("api", "events").followedBy("rename"),
            Input.body(Operation.json[Event.RenameBody](using renameCodec, renameShape))
          ),
          Output.body(Operation.json[Event.Renamed](using renamedCodec, renamedShape))
        )
      )
    case Delete =>
      Operation(
        id = Operation.Id("event_delete"),
        summary = Operation.Summary("delete one event (404 when it is not there)"),
        surfaces = writable,
        exchange = Exchange.delete(
          Input.capture(path[Event.Id]("id")).at("api", "events"),
          Output.body(Operation.json[Event.Deleted](using deletedCodec, deletedShape))
        )
      )
    case Import =>
      Operation(
        id = Operation.Id("events_import"),
        summary = Operation.Summary(
          "import one event catalogue (a stoppable job, kind events-import): read its parts, keep what passes the years " +
            "and thresholds, create or match events, keep the corrections made by hand over its records"
        ),
        surfaces = writable,
        exchange = Exchange.post(
          Input.body(Operation.json[Event.ImportRequest](using importCodec, importShape)).at("api", "events", "import"),
          JobInfo.started
        )
      )
    case Rederive =>
      Operation(
        id = Operation.Id("events_rederive"),
        summary = Operation.Summary(
          "re-derive the stored catalogue events' dating from their stored records (job events-rederive; nothing is downloaded)"
        ),
        surfaces = writable,
        exchange = Exchange.post(
          Input
            .body(Operation.json[Event.RederiveRequest](using rederiveCodec, rederiveShape))
            .at(
              "api",
              "events",
              "rederive"
            ),
          JobInfo.started
        )
      )
    case Candidates =>
      Operation(
        id = Operation.Id("events_candidates"),
        summary = Operation.Summary(
          "compute the candidate sources of events (job events-candidates): those never checked, or all, through the event source filter"
        ),
        surfaces = writable,
        exchange = Exchange.post(
          Input
            .body(Operation.json[Event.CandidatesRequest](using candidatesCodec, candidatesShape))
            .at(
              "api",
              "events",
              "candidates"
            ),
          JobInfo.started
        )
      )

  private def readable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the events are read with catalogue.read; only the list, the show and the corrections are MCP tools")
    )

  private def writable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale(
        "the event put, delete and the jobs need catalogue.write — master had no MCP tool for them; patch_event and event_rename are"
      )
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
      Option[Area],
      SourceFacets
  )

  final case class SourceFacets(
      author: Vector[SourceFacets.Author],
      topic: Vector[SourceFacets.Topic],
      status: Vector[SourceFacets.Status],
      yearFrom: Option[Year],
      yearTo: Option[Year],
      minLon: Option[SourceFacets.Degrees],
      minLat: Option[SourceFacets.Degrees],
      maxLon: Option[SourceFacets.Degrees],
      maxLat: Option[SourceFacets.Degrees],
      goal: Option[SourceFacets.Goal]
  ) derives CanEqual

  object SourceFacets:
    def none: SourceFacets = SourceFacets(
      author = Vector.empty,
      topic = Vector.empty,
      status = Vector.empty,
      yearFrom = None,
      yearTo = None,
      minLon = None,
      minLat = None,
      maxLon = None,
      maxLat = None,
      goal = None
    )

    type Author = Author.T
    object Author extends Newtype[String, Pure]

    type Topic = Topic.T
    object Topic extends Newtype[String, Pure]

    type Status = Status.T
    object Status extends Newtype[String, Pure]

    type Degrees = Degrees.T
    object Degrees extends Newtype[Double, Pure]

    type Goal = Goal.T
    object Goal extends Newtype[String, Pure]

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
