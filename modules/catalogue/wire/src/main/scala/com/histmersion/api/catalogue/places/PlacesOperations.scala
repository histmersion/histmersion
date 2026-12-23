package com.histmersion
package api.catalogue.places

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
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query, stringBody, EndpointIO}

sealed trait PlacesOperations[I, O]

object PlacesOperations extends Catalogue[PlacesOperations], Rendered[PlacesOperations]:
  case object Search
      extends PlacesOperations[(Option[Query], Option[Year], Option[Limit]), Vector[Place.Hit]]
      with Requires[Permission.CatalogueRead]
  case object Geo
      extends PlacesOperations[
        (Option[Place.Kind], Option[Year], Option[Limit], Option[Year], Option[Year], Option[Pick]),
        GeoJson
      ]
      with Requires[Permission.CatalogueRead]
  case object Names
      extends PlacesOperations[Option[Place.Id], Vector[Place.ManualName]]
      with Requires[Permission.CatalogueRead]
  case object Overrides
      extends PlacesOperations[Option[Place.Id], Vector[Place.Override]]
      with Requires[Permission.CatalogueRead]
  case object Show
      extends PlacesOperations[(Place.Id, Option[Year], Option[Boolean]), Place.Detail]
      with Requires[Permission.CatalogueRead]
  case object Children
      extends PlacesOperations[(Place.Id, Option[Year]), Vector[Place.Summary]]
      with Requires[Permission.CatalogueRead]
  case object Tree
      extends PlacesOperations[(Place.Id, Option[Year], Option[Depth]), Vector[Place.TreeRow]]
      with Requires[Permission.CatalogueRead]
  case object Footprints
      extends PlacesOperations[(Place.Id, Option[Year]), Vector[Place.Footprint]]
      with Requires[Permission.CatalogueRead]
  case object Links extends PlacesOperations[Place.Id, Vector[Place.Link]] with Requires[Permission.CatalogueRead]
  case object AddPlace extends PlacesOperations[Place.AddBody, Place.Summary] with Requires[Permission.CatalogueWrite]
  case object NameAdd
      extends PlacesOperations[(Place.Id, Place.NameBody), Place.NameChanged]
      with Requires[Permission.CatalogueWrite]
  case object NameRemove
      extends PlacesOperations[(Place.Id, Place.NameBody), Place.NameChanged]
      with Requires[Permission.CatalogueWrite]
  case object Override
      extends PlacesOperations[(Place.Id, Place.OverrideBody), Place.OverrideChanged]
      with Requires[Permission.CatalogueWrite]
  case object Merge
      extends PlacesOperations[(Place.Id, Place.MergeBody), Place.Gone]
      with Requires[Permission.CatalogueWrite]
  case object Remove
      extends PlacesOperations[(Place.Id, Place.RemoveBody), Place.Gone]
      with Requires[Permission.CatalogueWrite]
  case object Rename
      extends PlacesOperations[(Place.Id, Place.RenameBody), Place.Renamed]
      with Requires[Permission.CatalogueWrite]
  case object SiteTypesRefine
      extends PlacesOperations[Place.RefineBody, JobInfo]
      with Requires[Permission.CatalogueWrite]

  override def words[I, O](declared: PlacesOperations[I, O]): Vector[Command.Word] = declared match
    case Search          => Vector(Command.Word("places"), Command.Word("search"))
    case Geo             => Vector(Command.Word("places"), Command.Word("geo"))
    case Names           => Vector(Command.Word("places"), Command.Word("names"))
    case Overrides       => Vector(Command.Word("places"), Command.Word("overrides"))
    case Show            => Vector(Command.Word("places"), Command.Word("show"))
    case Children        => Vector(Command.Word("places"), Command.Word("children"))
    case Tree            => Vector(Command.Word("places"), Command.Word("tree"))
    case Footprints      => Vector(Command.Word("places"), Command.Word("footprints"))
    case Links           => Vector(Command.Word("places"), Command.Word("links"))
    case AddPlace        => Vector(Command.Word("places"), Command.Word("add"))
    case NameAdd         => Vector(Command.Word("places"), Command.Word("name"), Command.Word("add"))
    case NameRemove      => Vector(Command.Word("places"), Command.Word("name"), Command.Word("rm"))
    case Override        => Vector(Command.Word("places"), Command.Word("set"))
    case Merge           => Vector(Command.Word("places"), Command.Word("merge"))
    case Remove          => Vector(Command.Word("places"), Command.Word("rm"))
    case Rename          => Vector(Command.Word("places"), Command.Word("rename"))
    case SiteTypesRefine =>
      Vector(Command.Word("places"), Command.Word("site-types"))

  override def guidance[I, O](declared: PlacesOperations[I, O]): Option[Operation.Guidance] = declared match
    case Names =>
      Some(
        Operation.Guidance(
          "Names ADDED BY HAND to gazetteer places — list them (of `place`, or of every place), or add one " +
            "(`place_name_add`) or remove one (`place_name_remove`); find the place id with `places` first."
        )
      )
    case AddPlace =>
      Some(
        Operation.Guidance(
          "Add a POINT place to the gazetteer that it does not have — only after `places` found nothing under " +
            "any of its names (otherwise give the existing place a name with `place_name_add`). The write's JSON " +
            "body carries `label`, `kind`, `lon`, `lat` and `source` (all required; `source` says where the " +
            "coordinates come from: never estimate a point) plus `id`, `names`, `lang`, `periodStart`, `periodEnd`; " +
            "the creator is the authenticated principal, not a call argument."
        )
      )
    case Override =>
      Some(
        Operation.Guidance(
          "Curate a gazetteer place by hand, over what its source says — the `id` argument is the place, the " +
            "write's JSON body carries `kind` and/or `periodStart`/`periodEnd` (signed years, BCE negative; one " +
            "side alone leaves the other open) and/or `pointLat`/`pointLon` with a `reason` naming where the point " +
            "comes from, or `reset: true` to drop the override. `place_overrides` lists them."
        )
      )
    case Merge =>
      Some(
        Operation.Guidance(
          "Merge a duplicate gazetteer place into the place it is the same as — the `id` argument is the duplicate, " +
            "the write's JSON body carries `into` (the place that stays) and an optional `reason`. Its findings, " +
            "links, children and references move, and its id resolves to `into` from then on."
        )
      )
    case Remove =>
      Some(
        Operation.Guidance(
          "Remove a gazetteer place nothing refers to — the `id` argument is the place, the write's JSON body an " +
            "optional `reason`. Refused while an event, attestation, child, hand-added name or a finding with no " +
            "other place names it: merge it with `place_merge` instead."
        )
      )
    case Search | Geo | Overrides | Show | Children | Tree | Footprints | Links => None
    case NameAdd | NameRemove | Rename | SiteTypesRefine                        => None

  def operations: Vector[Catalogue.Declared[PlacesOperations, ?, ?]] =
    val search: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Search)
    val geo: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Geo)
    val names: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Names)
    val overrides: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Overrides)
    val show: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Show)
    val children: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Children)
    val tree: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Tree)
    val footprints: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Footprints)
    val links: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Links)
    val addPlace: Catalogue.Declared[PlacesOperations, ?, ?] = declare(AddPlace)
    val nameAdd: Catalogue.Declared[PlacesOperations, ?, ?] = declare(NameAdd)
    val nameRemove: Catalogue.Declared[PlacesOperations, ?, ?] = declare(NameRemove)
    val overrideOp: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Override)
    val merge: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Merge)
    val remove: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Remove)
    val rename: Catalogue.Declared[PlacesOperations, ?, ?] = declare(Rename)
    val siteTypesRefine: Catalogue.Declared[PlacesOperations, ?, ?] = declare(SiteTypesRefine)
    Vector(
      search,
      geo,
      names,
      overrides,
      show,
      children,
      tree,
      footprints,
      links,
      addPlace,
      nameAdd,
      nameRemove,
      overrideOp,
      merge,
      remove,
      rename,
      siteTypesRefine
    )

  def markdown[I, O](declared: PlacesOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Search          => Place.markdownHits(answer, asked._2)
    case Geo             => Markdown.lines(Vector(answer.shown))
    case Names           => Place.markdownNames(answer)
    case Overrides       => Place.markdownOverrides(answer)
    case Show            => Place.markdownDetail(answer)
    case Children        => Place.markdownSummaries(answer, asked._2)
    case Tree            => Place.markdownTree(answer)
    case Footprints      => Place.markdownFootprints(answer)
    case Links           => Place.markdownLinks(answer)
    case AddPlace        => Place.markdownAdded(answer)
    case NameAdd         => Place.markdownNameChanged(answer)
    case NameRemove      => Place.markdownNameChanged(answer)
    case Override        => Place.markdownOverrideChanged(answer)
    case Merge           => Place.markdownGone(answer)
    case Remove          => Place.markdownGone(answer)
    case Rename          => Place.markdownRenamed(answer)
    case SiteTypesRefine =>
      Markdown.lines(
        Vector(
          s"${answer.id.shown}: ${answer.kind.shown} ${answer.status.shown}"
        )
      )

  private def hitsCodec: JsonValueCodec[Vector[Place.Hit]] = summon[KindlingsJsonValueCodec[Vector[Place.Hit]]]
  private def hitsShape: KindlingsSchema[Vector[Place.Hit]] = summon[KindlingsSchema[Vector[Place.Hit]]]
  private def summariesCodec: JsonValueCodec[Vector[Place.Summary]] =
    summon[KindlingsJsonValueCodec[Vector[Place.Summary]]]
  private def summariesShape: KindlingsSchema[Vector[Place.Summary]] = summon[KindlingsSchema[Vector[Place.Summary]]]
  private def treeCodec: JsonValueCodec[Vector[Place.TreeRow]] = summon[KindlingsJsonValueCodec[Vector[Place.TreeRow]]]
  private def treeShape: KindlingsSchema[Vector[Place.TreeRow]] = summon[KindlingsSchema[Vector[Place.TreeRow]]]
  private def footprintsCodec: JsonValueCodec[Vector[Place.Footprint]] =
    summon[KindlingsJsonValueCodec[Vector[Place.Footprint]]]
  private def footprintsShape: KindlingsSchema[Vector[Place.Footprint]] =
    summon[KindlingsSchema[Vector[Place.Footprint]]]
  private def linksCodec: JsonValueCodec[Vector[Place.Link]] = summon[KindlingsJsonValueCodec[Vector[Place.Link]]]
  private def linksShape: KindlingsSchema[Vector[Place.Link]] = summon[KindlingsSchema[Vector[Place.Link]]]
  private def namesCodec: JsonValueCodec[Vector[Place.ManualName]] =
    summon[KindlingsJsonValueCodec[Vector[Place.ManualName]]]
  private def namesShape: KindlingsSchema[Vector[Place.ManualName]] = summon[KindlingsSchema[Vector[Place.ManualName]]]
  private def overridesCodec: JsonValueCodec[Vector[Place.Override]] =
    summon[KindlingsJsonValueCodec[Vector[Place.Override]]]
  private def overridesShape: KindlingsSchema[Vector[Place.Override]] = summon[KindlingsSchema[Vector[Place.Override]]]

  def operation[I, O](declared: PlacesOperations[I, O]): Operation[I, O] = declared match
    case Search =>
      Operation(
        id = Operation.Id("places"),
        summary = Operation.Summary("search the gazetteer by label or name, optionally read at a year (asOf)"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(
                query[Option[Query]]("q")
                  .description("label or name substring, case-insensitive; under 3 chars matches the folded key")
              ),
              Input.query(
                query[Option[Year]]("asOf").description("signed year the gazetteer is read at (BCE negative)")
              ),
              Input.query(query[Option[Limit]]("limit").description("how many hits to return"))
            )
            .at("api", "places"),
          Output.body(Operation.json[Vector[Place.Hit]](using hitsCodec, hitsShape))
        )
      )
    case Geo =>
      Operation(
        id = Operation.Id("places_geo"),
        summary = Operation.Summary("the gazetteer as GeoJSON features, optionally clipped to a time window"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .sextuple(
              Input.query(
                query[Option[Place.Kind]]("kind").description("only places of this kind, e.g. region or site")
              ),
              Input.query(
                query[Option[Year]]("asOf").description("signed year the shapes are shown at (BCE negative)")
              ),
              Input.query(query[Option[Limit]]("limit").description("how many features to return")),
              Input.query(query[Option[Year]]("from").description("signed window start (BCE negative)")),
              Input.query(query[Option[Year]]("to").description("signed window end (BCE negative)")),
              Input.query(
                query[Option[Pick]]("pick")
                  .description("which moment of the window to show: mid, start, end, earliest, latest")
              )
            )
            .at("api", "places", "geo"),
          Output.body(GeoJson.body)
        )
      )
    case Names =>
      Operation(
        id = Operation.Id("place_names"),
        summary = Operation.Summary("the names added by hand to the gazetteer, all of them or one place's"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[Place.Id]]("place").description("only this place's names added by hand"))
            .at("api", "places", "names"),
          Output.body(Operation.json[Vector[Place.ManualName]](using namesCodec, namesShape))
        )
      )
    case Overrides =>
      Operation(
        id = Operation.Id("place_overrides"),
        summary =
          Operation.Summary("the kind, period or point set by hand over the gazetteer, all of them or one place's"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[Place.Id]]("place").description("only this place's override"))
            .at("api", "places", "overrides"),
          Output.body(Operation.json[Vector[Place.Override]](using overridesCodec, overridesShape))
        )
      )
    case Show =>
      Operation(
        id = Operation.Id("place"),
        summary =
          Operation.Summary("one place: its record, hierarchy, footprints, links and what the corpus holds for it"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.triple(
            Input.capture(path[Place.Id]("id")).at("api", "places"),
            Input.query(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)")),
            Input.query(
              query[Option[Boolean]]("counts")
                .description("also answer what the corpus holds for the place and its descendants")
            )
          ),
          Output.body(Operation.json[Place.Detail])
        )
      )
    case Children =>
      Operation(
        id = Operation.Id("place_children"),
        summary = Operation.Summary("the places directly under one place in the hierarchy"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("children"),
            Input.query(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)"))
          ),
          Output.body(Operation.json[Vector[Place.Summary]](using summariesCodec, summariesShape))
        )
      )
    case Tree =>
      Operation(
        id = Operation.Id("place_tree"),
        summary = Operation.Summary("one place and its descendants as an indented tree, up to depth levels"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.triple(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("tree"),
            Input.query(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)")),
            Input.query(query[Option[Depth]]("depth").description("how many levels of descendants to include"))
          ),
          Output.body(Operation.json[Vector[Place.TreeRow]](using treeCodec, treeShape))
        )
      )
    case Footprints =>
      Operation(
        id = Operation.Id("place_footprints"),
        summary = Operation.Summary("the dated footprints (Pleiades locations) of one place"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("footprints"),
            Input.query(
              query[Option[Year]]("asOf").description("only footprints covering this signed year (BCE negative)")
            )
          ),
          Output.body(Operation.json[Vector[Place.Footprint]](using footprintsCodec, footprintsShape))
        )
      )
    case Links =>
      Operation(
        id = Operation.Id("place_links"),
        summary = Operation.Summary("the external links (Wikidata, Pleiades, …) of one place"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("links"),
          Output.body(Operation.json[Vector[Place.Link]](using linksCodec, linksShape))
        )
      )
    case AddPlace =>
      Operation(
        id = Operation.Id("add_place"),
        summary = Operation.Summary(
          "add a point place of this collection's own (never touched by a re-seed); --source says where the point comes from"
        ),
        surfaces = writableAsMaster,
        exchange = Exchange.post(
          Input.body(Operation.json[Place.AddBody]).at("api", "places"),
          Output.body(Operation.json[Place.Summary])
        )
      )
    case NameAdd =>
      Operation(
        id = Operation.Id("place_name_add"),
        summary = Operation.Summary(
          "give a place a further name added by hand (kept by every re-seed); an imported name becomes hand-added, not removed"
        ),
        surfaces = writableAsMaster,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("names"),
            Input.body(Operation.json[Place.NameBody])
          ),
          Output.body(Operation.json[Place.NameChanged])
        )
      )
    case NameRemove =>
      Operation(
        id = Operation.Id("place_name_remove"),
        summary = Operation.Summary(
          "remove a name added by hand (a name the seed or an import gives is refused)"
        ),
        surfaces = writableAsMaster,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("names", "remove"),
            Input.body(Operation.json[Place.NameBody])
          ),
          Output.body(Operation.json[Place.NameChanged])
        )
      )
    case Override =>
      Operation(
        id = Operation.Id("place_override"),
        summary = Operation.Summary(
          "set what a place IS over what its source says — kind, period and/or point; kept by every re-seed, its findings matched again"
        ),
        surfaces = writableAsMaster,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("override"),
            Input.body(Operation.json[Place.OverrideBody])
          ),
          Output.body(Operation.json[Place.OverrideChanged])
        )
      )
    case Merge =>
      Operation(
        id = Operation.Id("place_merge"),
        summary = Operation.Summary(
          "merge a place into the one it is the same as — findings, links, children and references move; its id resolves there, and no re-seed brings it back"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("merge"),
            Input.body(Operation.json[Place.MergeBody])
          ),
          Output.body(Operation.json[Place.Gone])
        )
      )
    case Remove =>
      Operation(
        id = Operation.Id("place_remove"),
        summary = Operation.Summary(
          "remove a place nothing refers to (refused while an event, attestation, child, hand-added name or a finding with no other place does); no re-seed brings it back"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("remove"),
            Input.body(Operation.json[Place.RemoveBody])
          ),
          Output.body(Operation.json[Place.Gone])
        )
      )
    case Rename =>
      Operation(
        id = Operation.Id("place_rename"),
        summary = Operation.Summary(
          "give a place a new id; the old one stays an alias and every reference is rewritten"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Place.Id]("id")).at("api", "places").followedBy("rename"),
            Input.body(Operation.json[Place.RenameBody])
          ),
          Output.body(Operation.json[Place.Renamed])
        )
      )
    case SiteTypesRefine =>
      Operation(
        id = Operation.Id("site_types_refine"),
        summary = Operation.Summary(
          "refine the type (settlement, fortification, burial…) of the Wikidata sites on the map from their items"
        ),
        surfaces = writable,
        exchange = Exchange.post(
          Input.body(Operation.json[Place.RefineBody]).at("api", "site-types", "refine"),
          JobInfo.started
        )
      )

  private def writable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the gazetteer is read with catalogue.read; the hand-curated writes need catalogue.write")
    )

  private def writableAsMaster: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli, Surface.Mcp),
      Rationale(
        "the gazetteer is read with catalogue.read; the hand-curated writes need catalogue.write — " +
          "master exposed add_place, the name writes and the override over MCP too"
      )
    )

  type Query = Query.T
  object Query extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  type Pick = Pick.T
  object Pick extends Newtype[String, Pure]

  type GeoJson = GeoJson.T
  object GeoJson extends Newtype[String, Pure]:
    def body: EndpointIO.Body[String, GeoJson] =
      stringBody.map((text: String) => carry(text))((json: GeoJson) => unwrap(json))
