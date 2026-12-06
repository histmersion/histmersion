package com.histmersion.api.catalogue.places

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{Catalogue, Command, Operation, Permission, Rendered, Requires, Surfaces}
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query, stringBody, stringToPath, EndpointIO}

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

  override def words[I, O](declared: PlacesOperations[I, O]): Vector[Command.Word] = declared match
    case Search     => Vector(Command.Word("places"), Command.Word("search"))
    case Geo        => Vector(Command.Word("places"), Command.Word("geo"))
    case Names      => Vector(Command.Word("places"), Command.Word("names"))
    case Overrides  => Vector(Command.Word("places"), Command.Word("overrides"))
    case Show       => Vector(Command.Word("places"), Command.Word("show"))
    case Children   => Vector(Command.Word("places"), Command.Word("children"))
    case Tree       => Vector(Command.Word("places"), Command.Word("tree"))
    case Footprints => Vector(Command.Word("places"), Command.Word("footprints"))
    case Links      => Vector(Command.Word("places"), Command.Word("links"))

  override def guidance[I, O](declared: PlacesOperations[I, O]): Option[Operation.Guidance] = declared match
    case Names =>
      Some(
        Operation.Guidance(
          "Names ADDED BY HAND to gazetteer places — next lists them (of `place`, or of every place) and adds or " +
            "removes none until the place writes come (S3); find the place id with `places` first."
        )
      )
    case Search | Geo | Overrides | Show | Children | Tree | Footprints | Links => None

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
    Vector(search, geo, names, overrides, show, children, tree, footprints, links)

  def markdown[I, O](declared: PlacesOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Search     => Place.markdownHits(answer, asked._2)
    case Geo        => Markdown.lines(Vector(answer.shown))
    case Names      => Place.markdownNames(answer)
    case Overrides  => Place.markdownOverrides(answer)
    case Show       => Place.markdownDetail(answer)
    case Children   => Place.markdownSummaries(answer, asked._2)
    case Tree       => Place.markdownTree(answer)
    case Footprints => Place.markdownFootprints(answer)
    case Links      => Place.markdownLinks(answer)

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
        endpoint = Operation.answering.get
          .in("api" / "places")
          .in(
            query[Option[Query]]("q")
              .description("label or name substring, case-insensitive; under 3 chars matches the folded key")
          )
          .in(query[Option[Year]]("asOf").description("signed year the gazetteer is read at (BCE negative)"))
          .in(query[Option[Limit]]("limit").description("how many hits to return"))
          .out(Operation.json[Vector[Place.Hit]](using hitsCodec, hitsShape))
      )
    case Geo =>
      Operation(
        id = Operation.Id("places_geo"),
        summary = Operation.Summary("the gazetteer as GeoJSON features, optionally clipped to a time window"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / "geo")
          .in(query[Option[Place.Kind]]("kind").description("only places of this kind, e.g. region or site"))
          .in(query[Option[Year]]("asOf").description("signed year the shapes are shown at (BCE negative)"))
          .in(query[Option[Limit]]("limit").description("how many features to return"))
          .in(query[Option[Year]]("from").description("signed window start (BCE negative)"))
          .in(query[Option[Year]]("to").description("signed window end (BCE negative)"))
          .in(
            query[Option[Pick]]("pick")
              .description("which moment of the window to show: mid, start, end, earliest, latest")
          )
          .out(GeoJson.body)
      )
    case Names =>
      Operation(
        id = Operation.Id("place_names"),
        summary = Operation.Summary("the names added by hand to the gazetteer, all of them or one place's"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / "names")
          .in(query[Option[Place.Id]]("place").description("only this place's names added by hand"))
          .out(Operation.json[Vector[Place.ManualName]](using namesCodec, namesShape))
      )
    case Overrides =>
      Operation(
        id = Operation.Id("place_overrides"),
        summary =
          Operation.Summary("the kind, period or point set by hand over the gazetteer, all of them or one place's"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / "overrides")
          .in(query[Option[Place.Id]]("place").description("only this place's override"))
          .out(Operation.json[Vector[Place.Override]](using overridesCodec, overridesShape))
      )
    case Show =>
      Operation(
        id = Operation.Id("place"),
        summary =
          Operation.Summary("one place: its record, hierarchy, footprints, links and what the corpus holds for it"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / path[Place.Id]("id"))
          .in(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)"))
          .in(
            query[Option[Boolean]]("counts")
              .description("also answer what the corpus holds for the place and its descendants")
          )
          .out(Operation.json[Place.Detail])
      )
    case Children =>
      Operation(
        id = Operation.Id("place_children"),
        summary = Operation.Summary("the places directly under one place in the hierarchy"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / path[Place.Id]("id") / "children")
          .in(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)"))
          .out(Operation.json[Vector[Place.Summary]](using summariesCodec, summariesShape))
      )
    case Tree =>
      Operation(
        id = Operation.Id("place_tree"),
        summary = Operation.Summary("one place and its descendants as an indented tree, up to depth levels"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / path[Place.Id]("id") / "tree")
          .in(query[Option[Year]]("asOf").description("signed year the hierarchy is read at (BCE negative)"))
          .in(query[Option[Depth]]("depth").description("how many levels of descendants to include"))
          .out(Operation.json[Vector[Place.TreeRow]](using treeCodec, treeShape))
      )
    case Footprints =>
      Operation(
        id = Operation.Id("place_footprints"),
        summary = Operation.Summary("the dated footprints (Pleiades locations) of one place"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / path[Place.Id]("id") / "footprints")
          .in(query[Option[Year]]("asOf").description("only footprints covering this signed year (BCE negative)"))
          .out(Operation.json[Vector[Place.Footprint]](using footprintsCodec, footprintsShape))
      )
    case Links =>
      Operation(
        id = Operation.Id("place_links"),
        summary = Operation.Summary("the external links (Wikidata, Pleiades, …) of one place"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "places" / path[Place.Id]("id") / "links")
          .out(Operation.json[Vector[Place.Link]](using linksCodec, linksShape))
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
