package com.histmersion
package domain.media.links

import api.kernel.operation.Surface
import api.media.assets.Asset as WireAsset
import api.media.links.{AssetLink as WireLink, AssetLinkOperations}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Name}
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers as OperationHandlers, RequestedCreator}
import util.nonempty.NonEmptyVector

final class AssetLinkControllers(links: AssetLinkService):
  def list(filters: AssetLinkOperations.Filters): Either[Problems, WireLink.Page] =
    if filters._1.exists(source => WireAsset.Source.unpadded(source).isEmpty) then Right(WireLink.Page.of(Vector.empty))
    else filtered(filters)

  private def filtered(filters: AssetLinkOperations.Filters): Either[Problems, WireLink.Page] =
    links
      .list(
        AssetLink.Query(
          source = filters._1.map(Asset.Source.lift.carried(_)),
          name = filters._2.map(Name.lift.carried(_)),
          kind = filters._3.map(AssetLink.Kind.Word.lift.carried(_)),
          target = filters._4.map(AssetLink.Key.lift.carried(_))
        )
      )
      .map(found => WireLink.Page.of(found.map(AssetLinkControllers.wire)))

  def create(input: WireLink.Create, surface: Surface)(using Granted.MediaWrite): Either[Problems, WireLink] =
    for
      creator <- RequestedCreator.read(input.createdBy, input.via, surface)
      saved <- links.create(
        AssetLink.Input(
          source = Asset.Source.lift.carried(input.citekey),
          name = Name.lift.carried(input.assetName),
          relation = AssetLinkControllers.relation(input.relation),
          target =
            AssetLink.Target(AssetLinkControllers.kind(input.targetType), AssetLink.Key.lift.carried(input.targetId)),
          region = input.xywh.map(AssetLink.Region.lift.carried(_)),
          notes = input.notes.map(AssetLink.Notes.lift.carried(_))
        ),
        creator
      )
    yield AssetLinkControllers.wire(saved)

  def delete(id: WireLink.Id, surface: Surface)(using Granted.MediaWrite): Either[Problems, WireLink.Deleted] =
    val number = AssetLink.Number.lift.carried(id)
    for
      creator <- RequestedCreator.read(None, None, surface)
      deleted <- links.delete(number, creator)
      response <- deleted match
        case AssetLink.Deleted.Removed => Right(WireLink.Deleted(id, WireLink.Deleted.Value(literal = true)))
        case AssetLink.Deleted.Absent  => Left(NonEmptyVector.one(AssetLink.Problem.Missing(number)))
    yield response

object AssetLinkControllers:
  final class Handlers(controllers: AssetLinkControllers, authorizer: Authorizer)
      extends OperationHandlers[AssetLinkOperations]:
    def answer[I, O](operation: AssetLinkOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
      answerFrom(operation, input, Caller(principal, Surface.Rest))

    override def answerFrom[I, O](
        operation: AssetLinkOperations[I, O],
        input: I,
        caller: Caller
    ): Either[Problems, O] = operation match
      case AssetLinkOperations.List =>
        authorizer.lend(Grant.MediaRead, caller.principal)(controllers.list(input)).flatten
      case AssetLinkOperations.Create =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.create(input, caller.surface)).flatten
      case AssetLinkOperations.Delete =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.delete(input, caller.surface)).flatten

  private def relation(wire: WireLink.Relation): AssetLink.Relation = wire match
    case WireLink.Relation.Depicts     => AssetLink.Relation.Depicts
    case WireLink.Relation.TakenAt     => AssetLink.Relation.TakenAt
    case WireLink.Relation.Illustrates => AssetLink.Relation.Illustrates
    case WireLink.Relation.PageOf      => AssetLink.Relation.PageOf

  private def kind(wire: WireLink.Kind): AssetLink.Kind = wire match
    case WireLink.Kind.Place   => AssetLink.Kind.Place
    case WireLink.Kind.Event   => AssetLink.Kind.Event
    case WireLink.Kind.Finding => AssetLink.Kind.Finding
    case WireLink.Kind.Source  => AssetLink.Kind.Source
    case WireLink.Kind.Article => AssetLink.Kind.Article

  private def wire(link: AssetLink): WireLink =
    val input = link.prepared.input
    val relation = input.relation match
      case AssetLink.Relation.Depicts     => WireLink.Relation.Depicts
      case AssetLink.Relation.TakenAt     => WireLink.Relation.TakenAt
      case AssetLink.Relation.Illustrates => WireLink.Relation.Illustrates
      case AssetLink.Relation.PageOf      => WireLink.Relation.PageOf
    val kind = input.target.kind match
      case AssetLink.Kind.Place   => WireLink.Kind.Place
      case AssetLink.Kind.Event   => WireLink.Kind.Event
      case AssetLink.Kind.Finding => WireLink.Kind.Finding
      case AssetLink.Kind.Source  => WireLink.Kind.Source
      case AssetLink.Kind.Article => WireLink.Kind.Article
    WireLink(
      id = WireLink.Id.lift.carried(link.number),
      citekey = WireAsset.Source.lift.carried(input.source),
      assetName = WireAsset.Name.lift.carried(input.name),
      relation = relation,
      targetType = kind,
      targetId = WireLink.Key.lift.carried(input.target.key),
      xywh = input.region.map(WireLink.Region.lift.carried(_)),
      notes = input.notes.map(WireLink.Notes.lift.carried(_))
    )
