package com.histmersion
package domain.library.data

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{Body, Source, SourceService}
import util.data.registry.{Contribution, OwnerPort}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

object ReindexPort:
  final case class Row(source: Source, body: Body, scan: Option[Body.Text]) derives CanEqual
  final case class Snapshot(rows: Vector[Row], aliases: Vector[Source.Alias]) derives CanEqual
  final case class Change(citekeys: Vector[Citekey])

  enum Refusal extends Problem:
    case Stale
    def outcome: Outcome = Outcome.Conflict

  trait Locks:
    def acquire()(using WriteTx): Either[Problems, Unit]

  def apply(
      repository: Source.Repository,
      locks: Locks,
      site: SourceService.Site
  ): OwnerPort[Snapshot, Change, LibraryState] =
    new OwnerPort[Snapshot, Change, LibraryState]:
      def owners: NonEmptyVector[Contribution.Owner] = NonEmptyVector.one(Contribution.Owner("library"))

      def snapshot(using ReadTx): Either[Problems, Snapshot] =
        for
          citekeys <- repository.citekeys
          rows <- citekeys.foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (found, citekey) =>
            for
              kept <- found
              source <- repository.find(citekey).flatMap(_.toRight(NonEmptyVector.one(Source.Problem.Missing(citekey))))
              body <- repository.body(citekey)
              scan <- repository.scan(citekey)
            yield kept :+ Row(source = source, body = body, scan = scan)
          }
          aliases <- repository.aliases
        yield Snapshot(rows = rows, aliases = aliases)

      def write(expected: Snapshot, change: Change, creator: Creator)(using
          WriteTx,
          Granted.SettingsWrite
      ): Either[Problems, Snapshot] =
        for
          _ <- locks.acquire()
          current <- snapshot
          _ <- unchanged(expected, current)
          _ <- change.citekeys.foldLeft[Either[Problems, Unit]](Right(())) { (done, citekey) =>
            done.flatMap { _ =>
              canonical(current, citekey).flatMap { row =>
                repository.rescan(row.source.citekey, row.scan, site.cut(row.scan))
              }
            }
          }
          written <- snapshot
        yield written

      def snapshot(state: LibraryState): Either[Problems, Snapshot] = Right(
        Snapshot(
          rows = state.sources.values.toVector
            .sortBy(_.citekey)
            .map(source =>
              Row(
                source = source,
                body = state.bodies
                  .get(source.citekey)
                  .orElse(state.scans.get(source.citekey).map(Body.whole))
                  .getOrElse(Body.empty),
                scan = state.scans.get(source.citekey)
              )
            ),
          aliases = state.renamed.toVector
            .sortBy(_._1)
            .map((former, current) => Source.Alias(former = former, current = current))
        )
      )

      def changed(state: LibraryState, expected: Snapshot, change: Change, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, OwnerPort.Changed[Snapshot, LibraryState]] =
        for
          current <- snapshot(state)
          _ <- unchanged(expected, current)
          rows <- change.citekeys.foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, citekey) =>
            done.flatMap(kept => canonical(current, citekey).map(kept :+ _))
          }
          next <- rebuilt(state, rows, site)
          written <- snapshot(next)
        yield OwnerPort.Changed(snapshot = written, state = next)

  private def canonical(snapshot: Snapshot, citekey: Citekey): Either[Problems, Row] =
    val key = snapshot.aliases.find(_.former == citekey).fold(citekey)(_.current)
    snapshot.rows.find(_.source.citekey == key).toRight(NonEmptyVector.one(Source.Problem.Missing(citekey)))

  private def unchanged(expected: Snapshot, current: Snapshot): Either[Problems, Unit] =
    Either.cond(expected == current, (), NonEmptyVector.one(Refusal.Stale))

  private def rebuilt(
      state: LibraryState,
      rows: Vector[Row],
      site: SourceService.Site
  ): Either[Problems, LibraryState] =
    Right(
      state
        .modify(_.bodies)
        .using(bodies =>
          rows.foldLeft(bodies) { (kept, row) =>
            val body = site.cut(row.scan)
            if body.chunks.isEmpty then kept - row.source.citekey else kept.updated(row.source.citekey, body)
          }
        )
    )
