package com.histmersion
package domain.catalogue.places

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems

private[histmersion] trait PictureSiteService:
  def canonical(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, PictureSite.Id]
  def find(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, Option[PictureSite]]

object PictureSiteService:
  def apply(transactor: Transactor, repository: PictureSite.Repository): PictureSiteService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: PictureSite.Repository)
      extends PictureSiteService:
    def canonical(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, PictureSite.Id] =
      transactor.read(repository.canonical(kind, id))
    def find(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, Option[PictureSite]] =
      transactor.read(repository.find(kind, id))

  final class InMemory(
      aliases: Map[(PictureSite.Kind, PictureSite.Id), PictureSite.Id],
      sites: Map[(PictureSite.Kind, PictureSite.Id), PictureSite] = Map.empty
  ) extends PictureSiteService:
    def canonical(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, PictureSite.Id] =
      Right(aliases.getOrElse((kind, id), id))
    def find(kind: PictureSite.Kind, id: PictureSite.Id): Either[Problems, Option[PictureSite]] =
      Right(sites.get((kind, id)))
