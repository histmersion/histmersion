package com.histmersion
package api.media.links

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
import api.media.assets.Asset
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import sttp.tapir.{path, query}

sealed trait AssetLinkOperations[I, O]

object AssetLinkOperations extends Catalogue[AssetLinkOperations], Rendered[AssetLinkOperations]:
  type Filters = (Option[Asset.Source], Option[Asset.Name], Option[AssetLink.Filter], Option[AssetLink.Key])

  case object List extends AssetLinkOperations[Filters, AssetLink.Page] with Requires[Permission.MediaRead]
  case object Create extends AssetLinkOperations[AssetLink.Create, AssetLink] with Requires[Permission.MediaWrite]
  case object Delete extends AssetLinkOperations[AssetLink.Id, AssetLink.Deleted] with Requires[Permission.MediaWrite]

  def operations: Vector[Catalogue.Declared[AssetLinkOperations, ?, ?]] =
    val list: Catalogue.Declared[AssetLinkOperations, ?, ?] = declare(List)
    val create: Catalogue.Declared[AssetLinkOperations, ?, ?] = declare(Create)
    val delete: Catalogue.Declared[AssetLinkOperations, ?, ?] = declare(Delete)
    Vector(list, create, delete)

  override def words[I, O](declared: AssetLinkOperations[I, O]): Vector[Command.Word] = declared match
    case List   => Vector(Command.Word("asset-links"), Command.Word("search"))
    case Create => Vector(Command.Word("asset-links"), Command.Word("add"))
    case Delete => Vector(Command.Word("asset-links"), Command.Word("rm"))

  override def toolArgument(parameter: Command.Parameter.Name): Command.Parameter.Name =
    if parameter == Command.Parameter.Name("target_type") then Command.Parameter.Name("targetType")
    else if parameter == Command.Parameter.Name("target_id") then Command.Parameter.Name("targetId")
    else parameter

  def markdown[I, O](declared: AssetLinkOperations[I, O], asked: I, answer: O): Markdown = declared match
    case List   => answer.markdown
    case Create => answer.markdown
    case Delete => Markdown.lines(Vector(s"Deleted asset link #${answer.id.shown}."))

  def operation[I, O](declared: AssetLinkOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("asset_links"),
        summary = Operation.Summary("list semantic figure links by source, file name or target, ordered by id"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quadruple(
              Input.query(query[Option[Asset.Source]]("citekey")),
              Input.query(query[Option[Asset.Name]]("asset")),
              Input.query(query[Option[AssetLink.Filter]]("target_type")),
              Input.query(query[Option[AssetLink.Key]]("target_id"))
            )
            .at("api", "asset-links"),
          Output.body(Operation.json[AssetLink.Page])
        )
      )
    case Create =>
      Operation(
        id = Operation.Id("create_asset_link"),
        summary = Operation.Summary("create a semantic figure link; an identical create retains its id and creator"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[AssetLink.Create]).at("api", "asset-links"),
          Output.body(Operation.json[AssetLink])
        )
      )
    case Delete =>
      Operation(
        id = Operation.Id("delete_asset_link"),
        summary = Operation.Summary("delete a semantic figure link by numeric id; a missing id answers not found"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(
          Input.capture(path[AssetLink.Id]("id")).at("api", "asset-links"),
          Output.body(Operation.json[AssetLink.Deleted])
        )
      )
