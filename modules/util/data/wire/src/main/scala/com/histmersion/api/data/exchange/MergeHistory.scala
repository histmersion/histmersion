package com.histmersion
package api.data.exchange

import api.data.backup.Backup
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

object MergeHistory:
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Reference = Reference.T
  object Reference extends Newtype[String, Pure]
  type Revision = Revision.T
  object Revision extends Newtype[String, Pure]

  enum Action derives KindlingsJsonValueCodec, KindlingsSchema:
    @named("list") case List
    @named("show") case Show
    @named("ledger") case Ledger

  @encodedName("MergesQuery")
  final case class Read(action: Option[Action], id: Option[Reference], uid: Option[Reference], limit: Option[Limit])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum View derives KindlingsJsonValueCodec, KindlingsSchema:
    case List(value: Vector[Info])
    case Show(value: Detail)
    case Ledger(value: MergeHistory.Ledger)

  @encodedName("MergeInfo")
  final case class Info(
      id: Merge.Uid,
      bundleId: Bundle.Id,
      bundleSha256: Bundle.Digest,
      from: Bundle.Instance,
      appliedAt: Bundle.Time,
      planHash: Option[Merge.Hash],
      backup: Option[Backup.File],
      ledgerRows: Merge.Count,
      redirects: Merge.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Info:
    def listingJson: KindlingsJsonValueCodec[Vector[Info]] = summon[KindlingsJsonValueCodec[Vector[Info]]]
    def listingSchema: KindlingsSchema[Vector[Info]] = summon[KindlingsSchema[Vector[Info]]]

  @encodedName("MergeHistoryQuery")
  final case class Query(uid: Option[Reference], merge: Option[Reference], limit: Option[Limit])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeLedgerEntry")
  final case class Entry(
      foreignUid: Merge.Uid,
      kind: Merge.Issue.Entity,
      mergeId: Merge.Uid,
      foreignRev: Revision,
      localUid: Merge.Uid,
      label: Option[Merge.Text],
      localRevAfter: Option[Revision],
      decision: Decision,
      recordedAt: Bundle.Time
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Decision derives KindlingsJsonValueCodec, KindlingsSchema:
    case Insert, FastForward, Unchanged, KeepLocal, Conflict, SkipDeleted, Delete, RecordTombstone, Kept, Skip, Held

  @encodedName("MergeUidRedirect")
  final case class Redirect(aliasUid: Merge.Uid, uid: Merge.Uid, kind: Merge.Text, mergeId: Option[Merge.Uid])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeLedger")
  final case class Ledger(query: Option[Reference], entries: Vector[Entry], redirects: Vector[Redirect])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeKindCounts")
  final case class Counts(
      kind: Merge.Issue.Entity,
      inserted: Merge.Count,
      updated: Merge.Count,
      unchanged: Merge.Count,
      keptLocal: Merge.Count,
      conflicts: Merge.Count,
      deleted: Merge.Count,
      skippedDeleted: Merge.Count,
      held: Merge.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeTally")
  final case class Tally(
      sourcesMerged: Merge.Count,
      sourcesByScore: Merge.Count,
      sourcesRenamed: Merge.Count,
      aliases: Merge.Count,
      findingsMerged: Merge.Count,
      assetsMerged: Merge.Count,
      attestationsReanchored: Merge.Count,
      attestationsDropped: Merge.Count,
      selfLoopsDropped: Merge.Count,
      articlesThreeWay: Merge.Count,
      articlesFastForward: Merge.Count,
      articlesBoth: Merge.Count,
      articlesFromFile: Merge.Count,
      eventsMerged: Merge.Count,
      goalsMerged: Merge.Count,
      queueMerged: Merge.Count,
      redirects: Merge.Count,
      placesMerged: Merge.Count,
      periodsMerged: Merge.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeImportedReport")
  final case class Imported(
      bundleId: Bundle.Id,
      from: Bundle.Instance,
      dryRun: Bundle.Ok,
      applied: Bundle.Ok,
      counts: Vector[Counts],
      blobs: Merge.Count,
      problems: Vector[HistoricalProblem],
      conflicts: Vector[Merge.Text],
      notes: Vector[Merge.Text],
      mergeId: Option[Merge.Uid],
      issues: Option[Vector[Merge.Issue]],
      planHash: Option[Merge.Hash]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeAppliedReport")
  final case class Applied(
      bundleId: Bundle.Id,
      from: Bundle.Instance,
      applied: Bundle.Ok,
      planHash: Merge.Hash,
      mergeId: Option[Merge.Uid],
      backup: Option[Backup.File],
      counts: Vector[Counts],
      tally: Tally,
      reviews: Option[Vector[Merge.Text]],
      logEntry: Option[Merge.Count],
      replanChanges: Option[Merge.Count],
      problems: Vector[HistoricalProblem],
      issues: Option[Vector[Merge.Issue]],
      notes: Vector[Merge.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeDetail")
  final case class Detail(
      merge: Info,
      applied: Option[Applied],
      imported: Option[Imported],
      resolutions: Option[Merge.Resolution],
      remembered: Vector[Merge.Answer]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
