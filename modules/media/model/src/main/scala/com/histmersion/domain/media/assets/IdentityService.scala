package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.{Record, Referable}

import java.util.concurrent.atomic.AtomicReference

trait IdentityService:
  def known(uids: Set[Id[Record]]): Either[Problems, IdentityService.Known]

object IdentityService:
  final case class Known(pictures: Vector[Asset.Identity], fates: Record.Fates)

  trait Repository:
    def known(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Vector[Asset.Identity]]
    def fates(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Record.Fates]

  def apply(transactor: Transactor, repository: Repository): IdentityService = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends IdentityService:
    def known(uids: Set[Id[Record]]): Either[Problems, Known] = transactor.read {
      for
        fates <- repository.fates(uids)
        pictures <- repository.known(uids ++ uids.map(Referable.Records.followed(fates.redirects, _)))
      yield Known(pictures, fates)
    }

  final class InMemory[S](state: AtomicReference[S], memory: AssetService.Memory[S]) extends IdentityService:
    def known(uids: Set[Id[Record]]): Either[Problems, Known] =
      val media = memory.media(state.get())
      val pictures = media.assets.values.toVector.flatMap { asset =>
        val uid: Id[Record] = Id.lift[Record].carried(asset.uid)
        Option.when(uids(uid))(Asset.Identity(uid, asset.figure.name, asset.caption))
      }
      Right(
        Known(pictures, Record.Fates(redirects = Map.empty, tombstones = media.removed.filter((uid, _) => uids(uid))))
      )
