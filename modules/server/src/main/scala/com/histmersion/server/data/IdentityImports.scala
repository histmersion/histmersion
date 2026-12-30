package com.histmersion
package server.data

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, BundlePlan, Carried, Entry, ImportBindings, MergePlanner}
import util.data.registry.Contribution
import util.identity.{IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

object IdentityImports:
  final private case class Batch(tombstones: Vector[Tombstone]) extends ImportBindings.Batch:
    def owner: Contribution.Owner = IdentityProtocol.contribution.owner
    def entries: Vector[Entry] = IdentityProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  final class Preparation(site: Carried.Site) extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = creator
      val _ = blobs
      val selected = plan.rows
        .filter(row =>
          row.decision == BundlePlan.Decision.Delete || row.decision == BundlePlan.Decision.RecordTombstone
        )
        .map(_.line.uid)
        .toSet
      val tombstones = plan.tombstones.filter(value => selected(value.record))
      val at = Record.Time.lift.carried(Bundle.Time.now(site.clock))
      val dropped = plan.merge.effects.tombstones
        .filterNot(value => selected(value.uid))
        .distinctBy(_.uid)
        .map(value => Tombstone(value.uid, value.kind.record, value.origin, at))
      if selected != tombstones.map(_.record).toSet then Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
      else Right(Batch(tombstones ++ dropped))

  final class Writer(service: IdentityExchange) extends ImportBindings.Writer:
    def owner: Contribution.Owner = IdentityProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = (dispatch, blobs)
      given Creator = creator
      batch match
        case prepared: Batch =>
          prepared.tombstones.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
            done.flatMap(_ => service.bury(value))
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
