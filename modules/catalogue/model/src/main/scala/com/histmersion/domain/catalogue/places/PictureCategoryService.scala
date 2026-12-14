package com.histmersion
package domain.catalogue.places

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[histmersion] trait PictureCategoryService:
  def add(category: PictureCategoryService.Category, creator: Creator): Either[Problems, PictureCategoryService.Change]

object PictureCategoryService:
  final case class Category(place: Place.Id, name: Name, qid: Qid)

  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Qid = Qid.T
  object Qid extends Newtype[String, Pure]

  enum Change derives CanEqual:
    case Added, Existing

  trait Repository:
    def add(category: Category)(using WriteTx): Either[Problems, Change]

  def apply(transactor: Transactor, repository: Repository): PictureCategoryService =
    Implementation(transactor, repository)

  private def link(category: Category): Place.Link =
    category
      .into[Place.Link]
      .withFieldRenamed(_.place, _.placeId)
      .withFieldComputed(_.externalId, c => Place.Link.ExternalId.lift.carried(c.name))
      .withFieldComputed(_.importRef, c => Place.Link.ImportRef.lift.carried(c.qid))
      .withFieldConst(_.scheme, Place.Link.Scheme("commons"))
      .withFieldConst(_.relation, Place.Link.Relation("see_also"))
      .withFieldConst(_.importSource, Place.Link.ImportSource("media:wikidata"))
      .withFieldConst(_.importVersion, None)
      .withFieldUnused(_.name)
      .withFieldUnused(_.qid)
      .transform

  final private class Implementation(transactor: Transactor, repository: Repository) extends PictureCategoryService:
    def add(category: Category, creator: Creator): Either[Problems, Change] = transactor.write(repository.add(category))

  final class InMemory(state: SharedState[CatalogueState]) extends PictureCategoryService:
    def add(category: Category, creator: Creator): Either[Problems, Change] = state.joined {
      CatalogueState.changed(state) { before =>
        val incoming = link(category)
        if !before.places.contains(category.place) then Left(NonEmptyVector.one(Place.Problem.Missing(category.place)))
        else if before.links.exists(link =>
            link.placeId == incoming.placeId && link.scheme == incoming.scheme && link.externalId == incoming.externalId
          )
        then Right((before, Change.Existing))
        else Right((before.modify(_.links).using(_ :+ incoming), Change.Added))
      }
    }
