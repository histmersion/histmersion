package com.histmersion
package domain.media.assets

import domain.catalogue.places.{PictureEquivalentsService, Place}
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.database.{SharedState, SharedTransactor}

trait CardService:
  def cards(
      target: PictureTarget,
      distance: PictureEquivalentsService.Kilometres,
      limit: Paging.Size
  ): Either[Problems, Vector[CardPicture]]

object CardService:
  trait Repository:
    def cards(query: CardPicture.Query)(using ReadTx): Either[Problems, Vector[CardPicture]]

  private def query(
      target: PictureTarget,
      distance: PictureEquivalentsService.Kilometres,
      limit: Paging.Size,
      catalogue: PictureEquivalentsService
  ): Either[Problems, CardPicture.Query] = target match
    case PictureTarget.Place(id) =>
      catalogue
        .equivalents(Place.Id.lift.carried(id), distance)
        .map(found =>
          CardPicture.Query(
            target,
            found.places.map(PictureTarget.Id.lift.carried(_)),
            found.items.map(DisplayedPicture.Item.lift.carried(_)),
            limit
          )
        )
    case PictureTarget.Source(_) | PictureTarget.Event(_) =>
      Right(CardPicture.Query(target, Vector.empty, Vector.empty, limit))

  def apply(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      catalogue: PictureEquivalentsService
  ): CardService =
    Implementation(transactor, repository, catalogue)

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      catalogue: PictureEquivalentsService
  ) extends CardService:
    def cards(
        target: PictureTarget,
        distance: PictureEquivalentsService.Kilometres,
        limit: Paging.Size
    ): Either[Problems, Vector[CardPicture]] =
      transactor.readOnly {
        query(target, distance, limit, catalogue).flatMap(asked => transactor.read(repository.cards(asked)))
      }

  final class InMemory[S](
      transactions: SharedTransactor,
      state: SharedState[S],
      memory: AssetService.Memory[S],
      catalogue: PictureEquivalentsService
  ) extends CardService:
    def cards(
        target: PictureTarget,
        distance: PictureEquivalentsService.Kilometres,
        limit: Paging.Size
    ): Either[Problems, Vector[CardPicture]] =
      transactions.readOnly {
        query(target, distance, limit, catalogue).map { asked =>
          val kept = memory.media(state.get())
          CardPicture.selected(kept.assets.values.toVector, kept.pictures, asked)
        }
      }
