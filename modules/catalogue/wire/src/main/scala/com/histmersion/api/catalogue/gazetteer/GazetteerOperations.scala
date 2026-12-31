package com.histmersion
package api.catalogue.gazetteer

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
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{query, stringBody, EndpointIO}

sealed trait GazetteerOperations[I, O]

object GazetteerOperations extends Catalogue[GazetteerOperations], Rendered[GazetteerOperations]:
  case object Sources
      extends GazetteerOperations[Unit, Vector[Gazetteer.SourceInfo]]
      with Requires[Permission.CatalogueRead]
  case object Init
      extends GazetteerOperations[Option[Gazetteer.Fetch], JobInfo]
      with Requires[Permission.CatalogueWrite]
  case object Load
      extends GazetteerOperations[(Gazetteer.Source, Option[Gazetteer.Apply]), JobInfo]
      with Requires[Permission.CatalogueWrite]
  case object Fetch
      extends GazetteerOperations[(Gazetteer.Source, Option[Gazetteer.DryRun]), JobInfo]
      with Requires[Permission.CatalogueWrite]
  case object Import
      extends GazetteerOperations[
        (Option[Gazetteer.Kind], Option[Gazetteer.Batch], Option[Gazetteer.Dataset], Document),
        Gazetteer.ImportResult
      ]
      with Requires[Permission.CatalogueWrite]
  case object Rebuild
      extends GazetteerOperations[Unit, Gazetteer.RebuildResult]
      with Requires[Permission.CatalogueWrite]
  case object BuildHierarchy
      extends GazetteerOperations[Unit, Gazetteer.HierarchyResult]
      with Requires[Permission.CatalogueWrite]

  override def words[I, O](declared: GazetteerOperations[I, O]): Vector[Command.Word] = declared match
    case Sources        => Vector(Command.Word("places"), Command.Word("sources"))
    case Init           => Vector(Command.Word("init"))
    case Load           => Vector(Command.Word("places"), Command.Word("load"))
    case Fetch          => Vector(Command.Word("places"), Command.Word("fetch"))
    case Import         => Vector(Command.Word("places"), Command.Word("import"))
    case Rebuild        => Vector(Command.Word("places"), Command.Word("rebuild"))
    case BuildHierarchy => Vector(Command.Word("places"), Command.Word("build-hierarchy"))

  override def guidance[I, O](declared: GazetteerOperations[I, O]): Option[Operation.Guidance] = declared match
    case Sources | Init | Load | Fetch | Import | Rebuild | BuildHierarchy => None

  private def bySomeone: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the gazetteer's writes need catalogue.write; they are served over REST and the CLI")
    )

  def operations: Vector[Catalogue.Declared[GazetteerOperations, ?, ?]] =
    val sources: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Sources)
    val init: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Init)
    val load: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Load)
    val fetch: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Fetch)
    val imported: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Import)
    val rebuild: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(Rebuild)
    val hierarchy: Catalogue.Declared[GazetteerOperations, ?, ?] = declare(BuildHierarchy)
    Vector(sources, init, load, fetch, imported, rebuild, hierarchy)

  override def markdown[I, O](declared: GazetteerOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Sources =>
      Markdown.lines(
        answer.map(s =>
          s"${s.key.shown} (${s.kind.shown}) ${if Gazetteer.Present.rawOf(s.present) then "present" else "absent"}" +
            s.pinnedVersion.fold("")(v => s" pinned ${v.shown}")
        )
      )
    case Init   => jobMarkdown(answer)
    case Load   => jobMarkdown(answer)
    case Fetch  => jobMarkdown(answer)
    case Import =>
      Markdown.lines(
        Vector(
          s"imported ${answer.places.shown} place(s), ${answer.names.shown} name(s), ${answer.relations.shown} relation(s)" +
            (if answer.failed.isEmpty then "" else s"; ${answer.failed.size} failed") +
            answer.job.fold("")(j => s" (job ${j.shown})")
        )
      )
    case Rebuild =>
      Markdown.lines(
        Vector(
          s"rebuild: ${answer.links.shown} link(s) (${answer.byGeometry.shown} by geometry, ${answer.byName.shown} by name), " +
            s"${answer.located.shown} located, ${answer.unlocated.shown} unlocated, ${answer.places.shown} place(s)"
        )
      )
    case BuildHierarchy =>
      Markdown.lines(
        Vector(
          s"hierarchy: ${answer.edgesCreated.shown} edge(s) from ${answer.polygonPlaces.shown} polygon(s) × ${answer.pointPlaces.shown} point(s) (job ${answer.job.shown})"
        )
      )

  private def jobMarkdown(job: JobInfo): Markdown =
    Markdown.lines(
      Vector(
        s"job `${job.id.shown}` (${job.kind.shown}) ${job.status.shown}" +
          job.progress.fold("")(p => s" — ${p.shown}")
      )
    )

  private def sourcesCodec: KindlingsJsonValueCodec[Vector[Gazetteer.SourceInfo]] =
    summon[KindlingsJsonValueCodec[Vector[Gazetteer.SourceInfo]]]
  private def sourcesShape: KindlingsSchema[Vector[Gazetteer.SourceInfo]] =
    summon[KindlingsSchema[Vector[Gazetteer.SourceInfo]]]
  private def jobCodec: KindlingsJsonValueCodec[JobInfo] = summon[KindlingsJsonValueCodec[JobInfo]]
  private def jobShape: KindlingsSchema[JobInfo] = summon[KindlingsSchema[JobInfo]]
  private def importCodec: KindlingsJsonValueCodec[Gazetteer.ImportResult] =
    summon[KindlingsJsonValueCodec[Gazetteer.ImportResult]]
  private def importShape: KindlingsSchema[Gazetteer.ImportResult] = summon[KindlingsSchema[Gazetteer.ImportResult]]
  private def rebuildCodec: KindlingsJsonValueCodec[Gazetteer.RebuildResult] =
    summon[KindlingsJsonValueCodec[Gazetteer.RebuildResult]]
  private def rebuildShape: KindlingsSchema[Gazetteer.RebuildResult] =
    summon[KindlingsSchema[Gazetteer.RebuildResult]]
  private def hierarchyCodec: KindlingsJsonValueCodec[Gazetteer.HierarchyResult] =
    summon[KindlingsJsonValueCodec[Gazetteer.HierarchyResult]]
  private def hierarchyShape: KindlingsSchema[Gazetteer.HierarchyResult] =
    summon[KindlingsSchema[Gazetteer.HierarchyResult]]

  def operation[I, O](declared: GazetteerOperations[I, O]): Operation[I, O] = declared match
    case Sources =>
      Operation(
        id = Operation.Id("places_sources"),
        summary =
          Operation.Summary("the external gazetteer sources: the pinned extracts, the drop folder, what was imported"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "places", "sources"),
          Output.body(Operation.json[Vector[Gazetteer.SourceInfo]](using sourcesCodec, sourcesShape))
        )
      )
    case Init =>
      Operation(
        id = Operation.Id("init"),
        summary = Operation.Summary(
          "import the bundled gazetteer and period presets, optionally also fetching the network sources"
        ),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .query(query[Option[Gazetteer.Fetch]]("fetch").description("also download the configured network sources"))
            .at("api", "init"),
          Output.body(Operation.json[JobInfo](using jobCodec, jobShape))
        )
      )
    case Load =>
      Operation(
        id = Operation.Id("places_load"),
        summary = Operation.Summary(
          "load one external gazetteer source (geonames, wikidata, tgn, lpf) as a job; a dry run unless apply is set"
        ),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .pair(
              Input.query(
                query[Gazetteer.Source]("source").description("which external source: geonames, wikidata, tgn or lpf")
              ),
              Input.query(
                query[Option[Gazetteer.Apply]]("apply")
                  .description("import for real (without it: a dry run that reports and keeps nothing)")
              )
            )
            .at("api", "places", "load"),
          Output.body(Operation.json[JobInfo](using jobCodec, jobShape))
        )
      )
    case Fetch =>
      Operation(
        id = Operation.Id("places_fetch"),
        summary = Operation.Summary(
          "download an external gazetteer source's extract and load it (job kind places-fetch); with dryRun, " +
            "report what it would load and keep nothing"
        ),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .pair(
              Input.query(query[Gazetteer.Source]("source").description("which external source to fetch and load")),
              Input.query(
                query[Option[Gazetteer.DryRun]]("dryRun")
                  .description("fetch and count without importing: the job reports and keeps nothing")
              )
            )
            .at("api", "places", "fetch"),
          Output.body(Operation.json[JobInfo](using jobCodec, jobShape))
        )
      )
    case Import =>
      Operation(
        id = Operation.Id("places_import"),
        summary = Operation.Summary("upsert a Linked Places / GeoJSON document into the gazetteer"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .quadruple(
              Input.query(
                query[Option[Gazetteer.Kind]]("kind").description("fallback kind for features that declare none")
              ),
              Input.query(query[Option[Gazetteer.Batch]]("batch").description("features per batch")),
              Input.query(
                query[Option[Gazetteer.Dataset]]("dataset")
                  .description("the dataset the document belongs to (seed or local)")
              ),
              Input.body(Document.body)
            )
            .at("api", "places", "import"),
          Output.body(Operation.json[Gazetteer.ImportResult](using importCodec, importShape))
        )
      )
    case Rebuild =>
      Operation(
        id = Operation.Id("places_rebuild"),
        summary = Operation.Summary("re-materialise which findings fall in which places"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input.empty.at("api", "places", "rebuild"),
          Output.body(Operation.json[Gazetteer.RebuildResult](using rebuildCodec, rebuildShape))
        )
      )
    case BuildHierarchy =>
      Operation(
        id = Operation.Id("places_build_hierarchy"),
        summary =
          Operation.Summary("compute parent-child edges from spatial containment, as a job (kind places-hierarchy)"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input.empty.at("api", "places", "build-hierarchy"),
          Output.body(Operation.json[Gazetteer.HierarchyResult](using hierarchyCodec, hierarchyShape))
        )
      )

  type Document = Document.T
  object Document extends Newtype[String, Pure]:
    def body: EndpointIO.Body[String, Document] =
      stringBody.map((text: String) => carry(text))((document: Document) => unwrap(document))
