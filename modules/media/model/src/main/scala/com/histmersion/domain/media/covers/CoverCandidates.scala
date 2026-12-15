package com.histmersion
package domain.media.covers

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import domain.media.MediaState
import domain.media.assets.{Asset, MediaRole, Mime, Name, PictureTarget}
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}

import io.github.iltotore.iron.constraint.any.Pure

trait CoverCandidates:
  def calibre(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]]
  def covers(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]]
  def illustrations(query: CoverCandidates.Query): Either[Problems, Vector[Asset.Source]]

object CoverCandidates:
  enum Refresh derives CanEqual:
    case Reuse, Refresh

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[covers] def first[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(unwrap(limit).max(1))

  type Calibre = Calibre.T
  object Calibre extends Newtype[String, Pure]:
    def numeric(id: Calibre): Option[Calibre] =
      Option.when(unwrap(id).nonEmpty && unwrap(id).forall(character => character >= '0' && character <= '9'))(id)

  final case class Query(only: Option[Asset.Source], refresh: Refresh, limit: Limit)
  final case class Keys(
      source: Asset.Source,
      isbn: Option[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      calibre: Option[Calibre]
  )
  final case class Snapshot(
      figures: Set[Asset.Source],
      covers: Set[Asset.Source],
      illustrations: Set[Asset.Source],
      checked: Set[Asset.Source]
  )

  trait Sources:
    def keys(only: Option[Asset.Source])(using ReadTx): Either[Problems, Vector[Keys]]

  trait Repository:
    def snapshot(only: Option[Asset.Source])(using ReadTx): Either[Problems, Snapshot]

  trait Memory[S]:
    def media(state: S): MediaState
    def keys(state: S): Vector[Keys]

  def apply(transactor: Transactor & SharedTransactor, repository: Repository, sources: Sources): CoverCandidates =
    Implementation(transactor, repository, sources)

  private def ordered(keys: Vector[Keys]): Vector[Keys] =
    val bySource = keys.map(key => Name.lift.carried(key.source) -> key).toMap
    Name.ordered(bySource.keys.toVector).flatMap(bySource.get)

  private def covers(keys: Vector[Keys], state: Snapshot, query: Query): Vector[Keys] =
    Limit.first(
      query.limit,
      ordered(keys).filter(key =>
        query.only.forall(_ == key.source) && (key.isbn.nonEmpty || key.oclc.nonEmpty) &&
          (query.refresh == Refresh.Refresh ||
            (!state.covers(key.source) && (query.only.nonEmpty || !state.checked(key.source))))
      )
    )

  private def calibre(keys: Vector[Keys], state: Snapshot, query: Query): Vector[Keys] =
    Limit.first(
      query.limit,
      ordered(keys).filter(key =>
        query.only.forall(_ == key.source) && key.calibre.flatMap(Calibre.numeric).nonEmpty &&
          (query.refresh == Refresh.Refresh || !state.covers(key.source))
      )
    )

  private def illustrations(keys: Vector[Keys], state: Snapshot, query: Query): Vector[Asset.Source] =
    Limit.first(
      query.limit,
      ordered(keys)
        .map(_.source)
        .filter(source =>
          query.only.forall(_ == source) && state.figures(source) &&
            (query.refresh == Refresh.Refresh || !state.illustrations(source))
        )
    )

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      sources: Sources
  ) extends CoverCandidates:
    def calibre(query: Query): Either[Problems, Vector[Keys]] = transactor.readOnly(transactor.read {
      for
        keys <- sources.keys(query.only)
        state <- repository.snapshot(query.only)
      yield CoverCandidates.calibre(keys, state, query)
    })

    def covers(query: Query): Either[Problems, Vector[Keys]] = transactor.readOnly(transactor.read {
      for
        keys <- sources.keys(query.only)
        state <- repository.snapshot(query.only)
      yield CoverCandidates.covers(keys, state, query)
    })

    def illustrations(query: Query): Either[Problems, Vector[Asset.Source]] = transactor.readOnly(transactor.read {
      for
        keys <- sources.keys(query.only)
        state <- repository.snapshot(query.only)
      yield CoverCandidates.illustrations(keys, state, query)
    })

  final class InMemory[S](state: SharedState[S], memory: Memory[S]) extends CoverCandidates:
    def calibre(query: Query): Either[Problems, Vector[Keys]] = state.readOnly {
      val current = state.get()
      Right(CoverCandidates.calibre(memory.keys(current), snapshot(current), query))
    }

    private def snapshot(current: S): Snapshot =
      val media = memory.media(current)
      def selected(role: MediaRole): Set[Asset.Source] = media.pictures
        .collect {
          case picture if picture.role == role => picture.target
        }
        .collect { case PictureTarget.Source(source) => source }
        .toSet
      Snapshot(
        figures = media.assets.valuesIterator
          .collect {
            case asset if Mime.image(asset.figure.mime) => asset.origin
          }
          .collect { case Asset.Origin.Source(source, _, _) => source }
          .toSet,
        covers = selected(MediaRole.Cover),
        illustrations = selected(MediaRole.Illustration),
        checked = media.checks
          .filter(_.provider == Asset.Provider("open-library"))
          .map(_.target)
          .collect { case PictureTarget.Source(source) => source }
          .toSet
      )

    def covers(query: Query): Either[Problems, Vector[Keys]] = state.readOnly {
      val current = state.get()
      Right(CoverCandidates.covers(memory.keys(current), snapshot(current), query))
    }

    def illustrations(query: Query): Either[Problems, Vector[Asset.Source]] = state.readOnly {
      val current = state.get()
      Right(CoverCandidates.illustrations(memory.keys(current), snapshot(current), query))
    }
