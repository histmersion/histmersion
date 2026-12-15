package com.histmersion
package domain.media.assets

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.{Id, IdSource, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.MediaState
import kernel.Newtype
import util.database.SharedState
import util.identity.Origin
import util.identity.{Record, Referable}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec

trait AssetService:
  def admitted(source: Asset.Source): Either[Problems, Asset.Source]
  def locked(source: Asset.Source)(using Granted.MediaWrite): Either[Problems, Asset.Source]
  def figures(source: Asset.Source): Either[Problems, Vector[Asset]]
  def detail(source: Asset.Source, name: Name): Either[Problems, Asset]
  def show(uid: Id[Asset]): Either[Problems, Asset]
  def addFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, AssetService.Count]
  def replaceFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, AssetService.Count]
  def converted(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, AssetService.Count]
  def patch(source: Asset.Source, name: Name, patch: Asset.Patch, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, Asset]

object AssetService:
  final case class Count(accepted: Count.Accepted)
  object Count:
    type Accepted = Accepted.T
    object Accepted extends Newtype[Int, Pure]:
      private[assets] def of(figures: Vector[NewFigure]): Accepted = carry(figures.size)

  final case class Site(clock: Clock, ids: IdSource, origin: Id[Origin]):
    private[assets] def figure(source: Asset.Source, figure: NewFigure, creator: Creator): Asset =
      val at = Asset.Time.of(clock)
      Asset(
        uid = ids.next[Asset](),
        revision = Asset.revision(at),
        origin = Asset.Origin.Source(source),
        figure = figure,
        kind = None,
        caption = None,
        rights = Rights.empty,
        period = Asset.Period.open,
        geometry = None,
        thumbnail = None,
        retrieved = None,
        provenance = Asset.Provenance(creator = creator, created = Some(at), updated = at, origin = origin)
      )

  trait Memory[S]:
    def media(state: S): MediaState
    def updated(state: S, media: MediaState): S
    def current(state: S, source: Asset.Source): Either[Problems, Asset.Source]
    def admitted(state: S, source: Asset.Source): Either[Problems, Asset.Source] = current(state, source)
    def touched(state: S, source: Asset.Source, at: Asset.Time): Either[Problems, S]

  def apply(transactor: Transactor, repository: Asset.Repository, sources: SourceFacts, site: Site): AssetService =
    Implementation(transactor = transactor, repository = repository, sources = sources, site = site)

  private def missing(problem: Asset.Problem): Problems = NonEmptyVector.one(problem)

  private def patched(source: Asset.Source, asset: Asset, patch: Asset.Patch, at: Asset.Time): Either[Problems, Asset] =
    if asset.revision != patch.revision then Left(missing(Asset.Problem.Conflict(asset.uid)))
    else
      val start = patch.start.getOrElse(asset.period.start)
      val end = patch.end.getOrElse(asset.period.end)
      val bounds = (start, end) match
        case (Some(start), Some(end)) if start.follows(end) =>
          Left(Asset.Problem.InvertedFigurePeriod(source = source, name = asset.figure.name, start = start, end = end))
        case _ if patch.start.isEmpty && patch.end.isEmpty => Right(asset.period)
        case _                                             => Asset.Period.from(start = start, end = end)
      bounds.left
        .map(missing)
        .map(period =>
          asset
            .modify(_.kind)
            .using(previous => patch.kind.getOrElse(previous))
            .modify(_.caption)
            .using(previous => patch.caption.getOrElse(previous))
            .modify(_.rights.statement)
            .using(previous => patch.statement.getOrElse(previous))
            .modify(_.geometry)
            .using(previous => patch.geometry.getOrElse(previous))
            .modify(_.period)
            .setTo(period)
            .modify(_.revision)
            .setTo(asset.revision.next)
            .modify(_.provenance.updated)
            .setTo(Asset.Time.advanced(stored = asset.provenance.updated, offered = at))
        )

  private def ordered(figures: Vector[Asset]): Vector[Asset] =
    val byName = figures.map(asset => asset.figure.name -> asset).toMap
    Name.ordered(figures.map(_.figure.name)).flatMap(byName.get)

  final private class Implementation(
      transactor: Transactor,
      repository: Asset.Repository,
      sources: SourceFacts,
      site: Site
  ) extends AssetService:
    def admitted(source: Asset.Source): Either[Problems, Asset.Source] = transactor.read(sources.admitted(source))

    def locked(source: Asset.Source)(using Granted.MediaWrite): Either[Problems, Asset.Source] =
      transactor.write(sources.locked(source))

    def figures(source: Asset.Source): Either[Problems, Vector[Asset]] =
      transactor.read(sources.current(source).flatMap(repository.figures))

    def detail(source: Asset.Source, name: Name): Either[Problems, Asset] =
      transactor.read(
        sources
          .current(source)
          .flatMap(key => repository.named(key, name))
          .flatMap(_.toRight(missing(Asset.Problem.MissingFigure(source, name))))
      )

    def show(uid: Id[Asset]): Either[Problems, Asset] =
      transactor.read(repository.find(uid)).flatMap(_.toRight(missing(Asset.Problem.Missing(uid))))

    def addFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Count] =
      written(source, NewFigure.dedupe(figures), creator, replace = false)

    def replaceFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Count] =
      written(source, NewFigure.dedupe(figures), creator, replace = true)

    def converted(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Count] =
      written(source, NewFigure.dedupe(figures), creator, replace = true)

    private def written(source: Asset.Source, incoming: Vector[NewFigure], creator: Creator, replace: Boolean): Either[
      Problems,
      Count
    ] =
      val prepared = incoming.map(site.figure(source, _, creator))
      val at = Asset.Time.of(site.clock)
      transactor.write { (transaction: WriteTx) ?=>
        for
          key <- sources.current(source).flatMap(sources.locked)
          stored <- repository.figures(key)
          _ <- if replace then replaced(key, stored, incoming) else Right(())
          current <- repository.figures(key)
          _ <- incoming.foldLeft[Either[Problems, Unit]](Right(())) { (before, figure) =>
            before.flatMap { _ =>
              current.find(_.figure.name == figure.name) match
                case Some(asset) if replace && asset.figure != figure =>
                  repository.rewrite(asset.modify(_.figure).setTo(figure), asset.revision).map(_ => ())
                case Some(asset) => repository.retain(asset)
                case None        =>
                  prepared
                    .find(_.figure.name == figure.name)
                    .toRight(missing(Asset.Problem.MissingFigure(source = key, name = figure.name)))
                    .flatMap(asset => repository.insert(asset.modify(_.origin).setTo(Asset.Origin.Source(key))))
                    .map(_ => ())
            }
          }
          _ <- sources.touch(key, at)
        yield Count(Count.Accepted.of(incoming))
      }

    private def replaced(source: Asset.Source, stored: Vector[Asset], incoming: Vector[NewFigure])(using
        WriteTx
    ): Either[
      Problems,
      Unit
    ] =
      val plan = Reconciled.of(
        existing = stored.map(a => a.figure.name -> a.figure.sha256),
        incoming = incoming.map(f => f.name -> f.sha256)
      )
      for
        _ <- stored
          .filter(a => plan.deletes.contains(a.figure.name))
          .foldLeft[Either[Problems, Unit]](Right(()))((before, asset) => before.flatMap(_ => repository.remove(asset)))
        _ <- plan.renames.foldLeft[Either[Problems, Unit]](Right(())) { (before, rename) =>
          before.flatMap(_ =>
            stored
              .find(_.figure.name == rename._1)
              .toRight(missing(Asset.Problem.MissingFigure(source = source, name = rename._1)))
              .flatMap(asset =>
                repository.rewrite(asset.modify(_.figure.name).setTo(rename._2), asset.revision).map(_ => ())
              )
          )
        }
      yield ()

    def patch(source: Asset.Source, name: Name, patch: Asset.Patch, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      val at = Asset.Time.of(site.clock)
      transactor.write {
        for
          key <- sources.current(source).flatMap(sources.locked)
          asset <- repository.named(key, name).flatMap(_.toRight(missing(Asset.Problem.MissingFigure(source, name))))
          next <- patched(key, asset, patch, at)
          saved <- repository.rewrite(next, asset.revision)
        yield saved
      }

  final class InMemory[S](state: SharedState[S], memory: Memory[S], site: Site) extends AssetService:
    def admitted(source: Asset.Source): Either[Problems, Asset.Source] =
      memory.admitted(state.get(), source)

    def locked(source: Asset.Source)(using Granted.MediaWrite): Either[Problems, Asset.Source] =
      state.atomically(memory.admitted(state.get(), source))

    private def mine(current: MediaState, source: Asset.Source): Vector[Asset] =
      ordered(current.assets.values.filter(_.origin.belongsTo(source)).toVector)

    def figures(source: Asset.Source): Either[Problems, Vector[Asset]] = {
      val current = state.get()
      memory.current(current, source).map(key => mine(memory.media(current), key))
    }

    def detail(source: Asset.Source, name: Name): Either[Problems, Asset] =
      figures(source).flatMap(
        _.find(_.figure.name == name).toRight(missing(Asset.Problem.MissingFigure(source, name)))
      )

    def show(uid: Id[Asset]): Either[Problems, Asset] =
      memory.media(state.get()).assets.get(uid).toRight(missing(Asset.Problem.Missing(uid)))

    @tailrec private def changed[A](change: S => Either[Problems, (S, A)]): Either[Problems, A] =
      val before = state.get()
      change(before) match
        case Left(problems)         => Left(problems)
        case Right((after, result)) =>
          if state.compareAndSet(before = before, after = after) then Right(result) else changed(change)

    def addFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Count] = state.joined {
      written(source, NewFigure.dedupe(figures), creator, replace = false)
    }

    def replaceFigures(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Count] = state.joined {
      written(source, NewFigure.dedupe(figures), creator, replace = true)
    }

    def converted(source: Asset.Source, figures: Vector[NewFigure], creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Count] = state.joined {
      written(source, NewFigure.dedupe(figures), creator, replace = true)
    }

    private def written(source: Asset.Source, incoming: Vector[NewFigure], creator: Creator, replace: Boolean): Either[
      Problems,
      Count
    ] =
      val prepared = incoming.map(site.figure(source, _, creator))
      val at = Asset.Time.of(site.clock)
      changed { before =>
        for
          key <- memory.current(before, source)
          touched <- memory.touched(before, key, at)
        yield
          val media = memory.media(before)
          val stored = mine(media, key)
          val plan = if replace then
            Reconciled.of(
              existing = stored.map(a => a.figure.name -> a.figure.sha256),
              incoming = incoming.map(f => f.name -> f.sha256)
            )
          else Reconciled(Vector.empty, Vector.empty)
          val removed = stored.filter(a => plan.deletes.contains(a.figure.name)).map(_.uid).toSet
          val removedLinks = media.links
            .filter(link => link.prepared.input.source == key && plan.deletes.contains(link.prepared.input.name))
            .map(_.prepared.uid)
          val kept = media.assets.filterNot((uid, _) => removed(uid)).map { (uid, asset) =>
            val rename = Option
              .when(asset.origin.belongsTo(key))(
                plan.renames.find(_._1 == asset.figure.name).map(_._2)
              )
              .flatten
            uid -> rename.fold(asset)(name =>
              asset
                .modify(_.figure.name)
                .setTo(name)
                .modify(_.thumbnail)
                .using(_.map(_.modify(_.name).setTo(name)))
                .modify(_.revision)
                .setTo(asset.revision.next)
                .modify(_.provenance.updated)
                .setTo(at)
            )
          }
          val added = prepared.foldLeft(kept) { (assets, asset) =>
            assets.values.find(a => a.origin.belongsTo(key) && a.figure.name == asset.figure.name) match
              case Some(existing) if replace && existing.figure != asset.figure =>
                assets.updated(
                  existing.uid,
                  existing
                    .modify(_.figure)
                    .setTo(asset.figure)
                    .modify(_.revision)
                    .setTo(existing.revision.next)
                    .modify(_.provenance.updated)
                    .setTo(at)
                )
              case Some(_) => assets
              case None    => assets.updated(asset.uid, asset.modify(_.origin).setTo(Asset.Origin.Source(key)))
          }
          val after = media
            .modify(_.removed)
            .using(previous =>
              previous ++ removed.map(uid =>
                Id.lift[Record].carried(uid) -> Referable.Removed.lift.carried(at)
              ) ++ removedLinks.map(uid => Id.lift[Record].carried(uid) -> Referable.Removed.lift.carried(at))
            )
            .modify(_.assets)
            .setTo(added)
            .modify(_.pictures)
            .using(_.filterNot(picture => removed(picture.asset)))
            .modify(_.links)
            .using(
              _.filterNot(link => link.prepared.input.source == key && plan.deletes.contains(link.prepared.input.name))
                .map { link =>
                  if link.prepared.input.source != key then link
                  else
                    plan.renames
                      .find(_._1 == link.prepared.input.name)
                      .fold(link)(rename =>
                        link
                          .modify(_.prepared.input.name)
                          .setTo(rename._2)
                          .modify(_.prepared.provenance.updated)
                          .setTo(at)
                      )
                }
            )
          memory.updated(touched, after) -> Count(Count.Accepted.of(incoming))
      }

    def patch(source: Asset.Source, name: Name, patch: Asset.Patch, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      state.joined {
        val at = Asset.Time.of(site.clock)
        changed { before =>
          for
            key <- memory.current(before, source)
            media = memory.media(before)
            asset <- mine(media, key)
              .find(_.figure.name == name)
              .toRight(missing(Asset.Problem.MissingFigure(source, name)))
            next <- patched(key, asset, patch, at)
          yield memory.updated(before, media.modify(_.assets).using(_.updated(asset.uid, next))) -> next
        }
      }
