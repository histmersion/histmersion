package com.histmersion
package domain.media.imports

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.MediaState
import domain.media.assets.{Asset, AssetService, PictureTarget}
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock

import scala.annotation.tailrec

trait ImportService:
  def checks(provider: Asset.Provider): Either[Problems, Vector[ImportCheck]]
  def checkedProviders: Either[Problems, Vector[(Asset.Provider, ImportCheck.Targets)]]
  def targets(candidates: Vector[ImportTarget], query: ImportTarget.Query): Either[Problems, Vector[ImportTarget]] =
    checks(query.provider).flatMap(found =>
      ImportTarget.selected(candidates, found, query).left.map(NonEmptyVector.one)
    )
  def checked(
      provider: Asset.Provider,
      target: PictureTarget,
      found: ImportCheck.Count,
      qid: Option[ImportCheck.Qid],
      creator: Creator
  )(using Granted.MediaWrite): Either[Problems, Unit]

object ImportService:
  def apply(transactor: Transactor, repository: ImportCheck.Repository, clock: Clock): ImportService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: ImportCheck.Repository, clock: Clock)
      extends ImportService:
    def checks(provider: Asset.Provider): Either[Problems, Vector[ImportCheck]] =
      transactor.read(repository.checks(provider))

    def checkedProviders: Either[Problems, Vector[(Asset.Provider, ImportCheck.Targets)]] =
      transactor.read(repository.providers)

    def checked(
        provider: Asset.Provider,
        target: PictureTarget,
        found: ImportCheck.Count,
        qid: Option[ImportCheck.Qid],
        creator: Creator
    )(using Granted.MediaWrite): Either[Problems, Unit] =
      val check = ImportCheck(provider, target, Asset.Time.of(clock), found, qid)
      transactor.write(repository.record(check))

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S], clock: Clock) extends ImportService:
    def checks(provider: Asset.Provider): Either[Problems, Vector[ImportCheck]] =
      Right(ImportCheck.ordered(memory.media(state.get()).checks.filter(_.provider == provider)))

    def checkedProviders: Either[Problems, Vector[(Asset.Provider, ImportCheck.Targets)]] =
      val checks = memory.media(state.get()).checks
      Right(
        checks
          .map(_.provider)
          .distinct
          .sorted
          .map(provider => provider -> ImportCheck.Targets.counted(checks.count(_.provider == provider).toLong))
      )

    def checked(
        provider: Asset.Provider,
        target: PictureTarget,
        found: ImportCheck.Count,
        qid: Option[ImportCheck.Qid],
        creator: Creator
    )(using Granted.MediaWrite): Either[Problems, Unit] =
      state.joined {
        record(ImportCheck(provider, target, Asset.Time.of(clock), found, qid))
      }

    @tailrec private def record(check: ImportCheck): Either[Problems, Unit] =
      val before = state.get()
      val media = memory.media(before)
      val previous = media.checks.find(_.same(check))
      val next = check.modify(_.qid).setTo(check.qid.orElse(previous.flatMap(_.qid)))
      val after: MediaState = media.modify(_.checks).setTo(media.checks.filterNot(_.same(check)) :+ next)
      if state.compareAndSet(before = before, after = memory.updated(before, after)) then Right(()) else record(check)
