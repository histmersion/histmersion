package com.histmersion
package domain.library.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.{Assessment, AssessmentService}
import domain.library.citations.Edge
import domain.library.data.LibraryProtocol
import domain.library.findings.Finding
import domain.library.sources.{Body, Source, SourceService}
import domain.library.sources.exchange.SourceExchange
import domain.library.stored.exchange.{FindingLine, LibraryLine, SourceLine}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  Entry,
  ImportBindings,
  Kind,
  MergePlanner,
  PlanMerge,
  PlanRelabels
}
import util.data.registry.Contribution
import util.identity.{Alias, IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector
import util.storage.{Files, Key}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.util.Locale

import scala.caps.SharedCapability

object LibraryImports:
  trait Derived extends SharedCapability:
    def rebuilt(sources: Vector[Id[Record]])(using WriteTx): Either[Problems, Unit]

  private enum Change:
    case Ready(command: SourceExchange.Import)
    case Scan(citekey: Citekey, digest: Bundle.Digest, local: Option[Citekey], renames: Vector[PlanMerge.BodyRename])

  final private case class Batch(
      commands: Map[ImportBindings.Dispatch, Vector[Change]],
      checks: Vector[(Assessment.Recorded, Creator)],
      originals: Vector[ImportBindings.Original],
      removedSources: Map[Citekey, Tombstone],
      removedFindings: Map[Id[Record], Tombstone],
      blobs: Set[Bundle.Digest],
      touched: Vector[Id[Record]],
      size: Body.Length
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = LibraryProtocol.contribution.owner
    def entries: Vector[Entry] = LibraryProtocol.contribution.carried

  final class Preparation(sources: SourceService, originals: Files, size: Body.Length, site: Carried.Site)
      extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = creator
      val written = plan.rows
        .filter(row => row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
        .map(_.line.uid)
        .toSet
      val removed = plan.rows.filter(_.decision == BundlePlan.Decision.Delete)
      for
        incoming <- read[SourceLine](plan.preview, Kind.Source.entry)
        findings <- read[FindingLine](plan.preview, Kind.Finding.entry)
        edges <- read[LibraryLine.Resolved](plan.preview, Entry.Name("entities/edges.ndjson"))
        unresolved <- read[LibraryLine.Unresolved](plan.preview, Entry.Name("entities/unresolved-edges.ndjson"))
        aliases <- read[LibraryLine.Alias](plan.preview, Entry.Name("entities/aliases.ndjson"))
        checked <- read[LibraryLine.Checked](plan.preview, Entry.Name("entities/assessments.ndjson"))
        known <- sources.known(
          unresolved.flatMap(_.dst.target).toSet,
          (incoming.map(_.uid) ++ findings.map(_.sourceUid) ++ edges.flatMap(row => Vector(row.srcUid, row.dstUid)) ++
            unresolved.map(_.srcUid) ++ aliases.map(_.sourceUid) ++ checked.map(_.sourceUid) ++
            removed.map(_.line.uid) ++ plan.merge.effects.bodyRenames.keys).toSet
        )
        previousAliases <- sources.aliases
        keys = known.sources.map(source => source.uid -> source.citekey).toMap ++ incoming.map(row =>
          row.uid -> row.citekey
        )
        leaving = removed.filter(_.line.kind == Kind.Source).flatMap(row => keys.get(row.line.uid)).toSet
        targets = (known.renamed ++ keys.values.map(key => key -> key)).filterNot((_, key) => leaving(key))
        models <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[Source]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              source <- row.model(Bundle.File.Lines(1))
            yield found :+ source
          }
        localKeys = known.sources.map(source => source.uid -> source.citekey).toMap
        scans <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[Change]]](Right(Vector.empty)) { (done, row) =>
            row.bodySha256 match
              case None => done.map(_ :+ Change.Ready(SourceExchange.Import.Scanned(row.citekey, None, Body.empty)))
              case Some(digest) =>
                val local = localKeys.get(row.uid)
                for
                  found <- done
                  _ <- blobs.describe(digest) match
                    case Right(_)                  => Right(())
                    case Left(_) if local.nonEmpty => Right(())
                    case Left(problems)            => Left(problems)
                yield found :+ Change.Scan(
                  row.citekey,
                  digest,
                  local,
                  plan.merge.effects.bodyRenames.getOrElse(row.uid, Vector.empty)
                )
          }
        renamedScans <- plan.merge.effects.bodyRenames.toVector
          .filterNot((uid, _) => incoming.exists(row => row.uid == uid && written(uid)))
          .sortWith((one, other) => one._1.precedes(other._1))
          .foldLeft[Either[Problems, Vector[SourceExchange.Import]]](Right(Vector.empty)) { (done, changed) =>
            for
              found <- done
              key <- keys.get(changed._1).toRight(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
              previous <- sources.scan(key)
            yield previous.fold(found) { value =>
              val renamed = Text.renamed(value, changed._2)
              found :+ SourceExchange.Import.Scanned(key, Some(renamed), Body.cut(renamed, size))
            }
          }
        found <- findings
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[SourceExchange.Import]]](Right(Vector.empty)) { (done, row) =>
            for
              selected <- done
              key <- keys.get(row.sourceUid).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              model <- row.model(key, Bundle.File.Lines(1))
            yield selected :+ SourceExchange.Import.Found(
              model
                .modify(_.created)
                .setTo(Some(Finding.Time.lift.carried(Bundle.Time.now(site.clock))))
            )
          }
        named <- aliases
          .filterNot(row => plan.skippedAliases(PlanRelabels.Label.lift.carried(row.alias)))
          .filterNot(row => previousAliases.exists(_.former == row.alias))
          .foldLeft[Either[Problems, Vector[SourceExchange.Import]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              key <- keys.get(row.sourceUid).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
            yield found :+ SourceExchange.Import.Aliased(
              SourceExchange.Alias(
                Source.Alias(former = row.alias, current = key),
                row.sourceUid,
                Source.Time.lift.carried(row.createdAt)
              )
            )
          }
        checks <- checked.foldLeft[Either[Problems, Vector[(Assessment.Recorded, Creator)]]](Right(Vector.empty)) {
          (done, row) =>
            for
              found <- done
              key <- keys.get(row.sourceUid).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              verdict <- Assessment.Verdict.values
                .find(_.wire == row.verdict)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              by <- row.creator
                .fold(Some(Creator.unrecorded))(_.creator)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
            yield found :+ Assessment.Recorded(
              Assessment.Record(
                key,
                verdict,
                row.notices.retractionWatch.map(_.transformInto[Assessment.Notice]),
                row.notices.crossrefUpdates.map(_.transformInto[Assessment.Update]),
                row.citedBy,
                row.influential,
                if row.retracted then Assessment.Flag.Flagged else Assessment.Flag.Clear
              ),
              row.checkedAt
            ) -> by
        }
        existing <- originals.list(Key.Root)
        reserved <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[ImportBindings.Original]]](Right(Vector.empty)) { (done, row) =>
            row.carriedOriginal.fold(done) { digest =>
              for
                found <- done
                blob <- blobs.describe(digest)
                requested <- Text.original(digest, row.originalExt)
                pending <- Text.pending(plan.manifest, digest)
              yield found :+ ImportBindings.Original(
                originals.path(Key.Root),
                key = existing.filter(key => Text.matches(digest, key)).sorted.headOption.getOrElse(requested),
                pending = pending,
                blob
              )
            }
          }
      yield
        val stored = models.map(source =>
          SourceExchange.Import.Stored(
            source,
            known.sources.find(_.uid == source.uid).map(_.updated),
            incoming.find(_.uid == source.uid).flatMap(_.isbns).getOrElse(Vector.empty)
          )
        )
        val deleted = removed.flatMap { row =>
          row.line.kind match
            case Kind.Source  => keys.get(row.line.uid).map(SourceExchange.Import.RemovedSource(_)).toVector
            case Kind.Finding => Vector(SourceExchange.Import.RemovedFinding(row.line.uid))
            case Kind.Article | Kind.ArticleVersion | Kind.Asset | Kind.AssetLink | Kind.Attestation | Kind.Event |
                Kind.Goal | Kind.QueueItem | Kind.Place | Kind.Period =>
              Vector.empty
        }
        val wired = models.map { source =>
          val resolved = edges
            .filter(_.srcUid == source.uid)
            .flatMap(row =>
              for
                key <- keys.get(row.dstUid)
                kind <- row.kind.kind
              yield Edge(
                from = source.citekey,
                to = key,
                kind,
                Creator.unrecorded,
                Some(Edge.Time.lift.carried(Bundle.Time.now(site.clock)))
              )
            )
          val parked = unresolved
            .filter(_.srcUid == source.uid)
            .flatMap(row =>
              row.kind.kind.map(kind => Edge.Unresolved(source.citekey, row.dst, kind, Creator.unrecorded))
            )
          val promoted = Edge.Unresolved.moved(
            parked,
            targets,
            Creator.unrecorded,
            Edge.Time.lift.carried(Bundle.Time.now(site.clock))
          )
          val moved = promoted.map(_.parked).toSet
          SourceExchange.Import.Rewired(
            source.citekey,
            Edge.Wired(resolved = (resolved ++ promoted.map(_.resolved)).distinct, parked = parked.filterNot(moved)),
            source.updated
          )
        }
        val commands = LibraryProtocol.contribution.carried.flatMap { entry =>
          entry.steps.map { step =>
            val selected: Vector[Change] =
              if entry.record.contains(Kind.Source) then
                step.stage match
                  case Entry.Stage.Rows       => (stored ++ deleted).map(Change.Ready(_))
                  case Entry.Stage.AfterBlobs => Vector.empty
                  case Entry.Stage.Derived    => scans ++ renamedScans.map(Change.Ready(_))
              else if entry.record.contains(Kind.Finding) then found.map(Change.Ready(_))
              else if entry.name == Entry.Name("entities/edges.ndjson") then wired.map(Change.Ready(_))
              else if entry.name == Entry.Name("entities/aliases.ndjson") then named.map(Change.Ready(_))
              else Vector.empty
            ImportBindings.Dispatch(LibraryProtocol.contribution.owner, entry.name, step) -> selected
          }
        }.toMap
        val tombstones = plan.tombstones.filter(value => removed.exists(_.line.uid == value.record))
        Batch(
          commands,
          checks,
          reserved,
          tombstones
            .filter(_.kind == Kind.Source.record)
            .flatMap(value => keys.get(value.record).map(_ -> value))
            .toMap,
          tombstones.filter(_.kind == Kind.Finding.record).map(value => value.record -> value).toMap,
          incoming.filter(row => written(row.uid)).flatMap(row => row.bodySha256.toVector ++ row.carriedOriginal).toSet,
          (models.map(_.uid) ++ findings.filter(row => written(row.uid)).map(_.sourceUid)).distinct,
          size
        )

  final class Writer(
      sources: SourceService,
      assessments: AssessmentService,
      identity: IdentityExchange,
      derived: Derived
  ) extends ImportBindings.Writer:
    def owner: Contribution.Owner = LibraryProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      given Creator = creator
      batch match
        case prepared: Batch =>
          prepared.commands
            .getOrElse(dispatch, Vector.empty)
            .foldLeft[Either[Problems, Unit]](Right(())) { (done, pending) =>
              done.flatMap(_ => command(pending, prepared.size, blobs)).flatMap(change => carry(change, prepared))
            }
            .flatMap { _ =>
              if dispatch.entry != Entry.Name("entities/assessments.ndjson") then Right(())
              else
                prepared.checks.foldLeft[Either[Problems, Unit]](Right(())) { (done, check) =>
                  done.flatMap(_ => assessments.imported(check._1.record, check._1.checked, check._2))
                }
            }
            .flatMap { _ =>
              if dispatch.entry == Kind.Source.entry && dispatch.step.stage == Entry.Stage.Derived then
                derived.rebuilt(prepared.touched)
              else Right(())
            }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

    private def command(
        pending: Change,
        size: Body.Length,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, SourceExchange.Import] =
      pending match
        case Change.Ready(command)                        => Right(command)
        case Change.Scan(citekey, digest, local, renames) =>
          blobs
            .texts(Set(digest))
            .flatMap(texts =>
              texts.get(digest) match
                case Some(value) => Right(Body.Text.lift.carried(value))
                case None        =>
                  local
                    .fold[Either[Problems, Option[Body.Text]]](Right(None))(sources.scan)
                    .flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.MissingBlob(digest))))
            )
            .map { body =>
              val renamed = Text.renamed(body, renames)
              SourceExchange.Import.Scanned(citekey, Some(renamed), Body.cut(renamed, size))
            }

    private def carry(change: SourceExchange.Import, prepared: Batch)(using
        WriteTx,
        Granted.SettingsWrite,
        Creator
    ): Either[Problems, Unit] =
      val creator = summon[Creator]
      val by = change match
        case SourceExchange.Import.Stored(_, _, _) => Creator.unrecorded
        case SourceExchange.Import.Scanned(_, _, _) | SourceExchange.Import.Rewired(_, _, _) |
            SourceExchange.Import.Aliased(_) | SourceExchange.Import.Found(_) | SourceExchange.Import.RemovedSource(_) |
            SourceExchange.Import.RemovedFinding(_) =>
          creator
      sources.carried(change, by).flatMap { _ =>
        change match
          case SourceExchange.Import.Stored(source, _, _) => identity.revive(source.uid)
          case SourceExchange.Import.Found(finding)       => identity.revive(finding.uid)
          case SourceExchange.Import.Aliased(alias)       =>
            identity.reviveAlias(Alias.Name.lift.carried(alias.value.former))
          case SourceExchange.Import.RemovedSource(key) =>
            prepared.removedSources
              .get(key)
              .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(identity.bury)
          case SourceExchange.Import.RemovedFinding(uid) =>
            prepared.removedFindings
              .get(uid)
              .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(identity.bury)
          case SourceExchange.Import.Scanned(_, _, _) | SourceExchange.Import.Rewired(_, _, _) => Right(())
      }

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch
      case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def renamed(value: Body.Text, renames: Vector[PlanMerge.BodyRename]): Body.Text = Body.Text.lift.carried(
      carry(
        renames.foldLeft(unwrap(lift.carried(value)))((body, rename) =>
          body.replace(
            "assets/" + unwrap(lift.carried(rename.from)),
            "assets/" + unwrap(lift.carried(rename.to))
          )
        )
      )
    )
    def matches(digest: Bundle.Digest, key: Key): Boolean =
      unwrap(lift.carried(key)).startsWith(unwrap(lift.carried(digest)) + ".")
    def original(digest: Bundle.Digest, extension: Option[String]): Either[Problems, Key] =
      val suffix = extension.getOrElse("bin").trim.toLowerCase(Locale.ROOT)
      if !suffix.matches("[a-z0-9]+") then
        Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Source.entry, Bundle.File.Lines(1))))
      else
        Key.lift
          .parsed(carry(unwrap(lift.carried(digest)) + "." + suffix))
          .left
          .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage))
    def pending(manifest: Bundle.Manifest, digest: Bundle.Digest): Either[Problems, Key] =
      Key.lift
        .parsed(carry(".pending-" + manifest.bundleId.toString + "-" + unwrap(lift.carried(digest)) + ".part"))
        .left
        .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage))
