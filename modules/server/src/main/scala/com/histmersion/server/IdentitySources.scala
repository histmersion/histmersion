package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Body, Deletion, Import, Patch, Put, Rename, Source, SourceService}
import util.database.SharedTransactor
import util.identity.{Alias, IdentityExchange, Origin, OriginService, Record, Tombstone}

import java.time.Clock

final class IdentitySources(
    core: SourceService,
    identity: IdentityExchange,
    shared: SharedTransactor,
    origins: OriginService,
    clock: Clock
) extends SourceService:
  export core.{
    aliases,
    body,
    carried,
    citekeys,
    current,
    edges,
    figures,
    findings,
    get,
    guarded,
    holders,
    holdingDois,
    isbn,
    known,
    licensed,
    linked,
    mentions,
    noting,
    passages,
    read,
    reindexed,
    resolve,
    restored,
    scan,
    unread
  }

  def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
    around(citekey, creator)(core.put(citekey, put, creator))
  def patch(citekey: Citekey, patch: Patch, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
    around(citekey, creator)(core.patch(citekey, patch, creator))
  def converted(citekey: Citekey, scan: Body.Text, sha256: Source.Sha256, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Source] =
    around(citekey, creator)(core.converted(citekey, scan, sha256, creator))
  def imported(asked: Import, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Import.Done] =
    around(asked.citekey, creator)(core.imported(asked, creator))
  def rename(citekey: Citekey, to: Citekey, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, Rename.Done] =
    val at = Record.Time.lift.carried(Source.Time.of(clock))
    shared.atomically {
      for
        before <- core.get(citekey)
        target <- core.current(to)
        result <- around(citekey, creator)(core.rename(citekey = citekey, to = to, creator))
        origin <- origins.here()
        _ <-
          if target.contains(before.citekey) then
            identity.removeAlias(Alias.Removed(Alias.Name.lift.carried(to), before.uid, origin.id, at))(using creator)
          else Right(())
        _ <- identity.reviveAlias(Alias.Name.lift.carried(before.citekey))(using creator)
      yield result
    }
  def delete(citekey: Citekey, mode: Deletion.Mode, creator: Creator, expected: Option[Deletion.Expected])(using
      Granted.LibraryWrite
  ): Either[Problems, Deletion] =
    around(citekey, creator)(core.delete(citekey, mode, creator, expected))

  private def snapshot(citekey: Citekey): Either[Problems, IdentitySources.Snapshot] =
    core.current(citekey).flatMap {
      case None      => Right(IdentitySources.Snapshot(Vector.empty))
      case Some(key) =>
        for
          source <- core.get(key)
          findings <- core.findings(key)
        yield IdentitySources.Snapshot(
          IdentitySources.Row(source.uid, source.origin, Record.Kind("source")) +:
            findings.map(finding => IdentitySources.Row(finding.uid, finding.origin, Record.Kind("finding")))
        )
    }

  private def around[A](citekey: Citekey, creator: Creator)(work: => Either[Problems, A]): Either[Problems, A] =
    val at = Record.Time.lift.carried(Source.Time.of(clock))
    shared.atomically {
      for
        before <- snapshot(citekey)
        result <- work
        after <- snapshot(citekey)
        _ <- sequence(before.rows.filterNot(row => after.rows.exists(_.uid == row.uid)))(row =>
          identity.bury(Tombstone(row.uid, row.kind, row.origin, at))(using creator)
        )
        _ <- sequence(after.rows.filterNot(row => before.rows.exists(_.uid == row.uid)))(row =>
          identity.revive(row.uid)(using creator)
        )
      yield result
    }

  private def sequence[A](values: Vector[A])(write: A => Either[Problems, Unit]): Either[Problems, Unit] =
    values.foldLeft[Either[Problems, Unit]](Right(()))((done, value) => done.flatMap(_ => write(value)))

object IdentitySources:
  final private case class Row(uid: Id[Record], origin: Id[Origin], kind: Record.Kind)
  final private case class Snapshot(rows: Vector[Row])
