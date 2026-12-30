package com.histmersion
package domain.media.data

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.assets.{Asset, Bytes, NewFigure, Rights}
import domain.media.links.{AssetLink, MediaReferences}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine, DisplayLine, PictureLine}
import kernel.Newtype
import util.data.exchange.{Bundle, BundlePlan, Carried, Entry, ImportBindings, Kind, MergePlanner, PlanMerge}
import util.data.registry.Contribution
import util.identity.{IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq

object MediaImports:
  final private case class Local(figures: Vector[MediaExchange.Figure], links: Vector[MediaExchange.Link])
  final private case class Incoming(
      uid: Id[Asset],
      source: Asset.Source,
      row: AssetLine,
      blob: Bundle.Blob,
      geometry: Option[Asset.Geometry],
      period: Asset.Period,
      by: Creator,
      created: Asset.Time
  ):
    def asset(content: Bytes): Asset =
      val at = Asset.Time.lift.carried(row.updatedAt)
      Asset(
        uid,
        Asset.revision(at),
        Asset.Origin.Source(source, page = row.sourceUrl, original = row.originalUrl),
        NewFigure(row.name, row.mime, content, row.width, row.height),
        row.kind.flatMap(_.model),
        row.caption,
        Rights(statement = row.license, url = row.licenseUrl, author = row.author, credit = row.credit),
        period,
        geometry,
        None,
        row.retrievedAt,
        Asset.Provenance(by, created = Some(created), updated = at, row.origin)
      )

  final private case class Batch(
      assets: Vector[(Incoming, Option[Revision[Asset]])],
      links: Vector[(AssetLink.Prepared, Option[Bundle.Time])],
      removed: Vector[(Tombstone, Bundle.Time)],
      blobs: Set[Bundle.Digest],
      limit: Bytes.Limit,
      pictures: Vector[(PictureLine, Bundle.Blob, Option[Revision[Asset]])],
      displays: Vector[MediaExchange.Display]
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = MediaProtocol.contribution.owner
    def entries: Vector[Entry] = MediaProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty

  final class Preparation(
      reader: MediaCarried.Reader,
      exchange: MediaExchange,
      references: MediaReferences.Import,
      limit: Bytes.Limit,
      page: Bundle.PageSize,
      site: Carried.Site
  ) extends ImportBindings.Preparation:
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
      val unchanged = plan.rows.filter(_.decision == BundlePlan.Decision.Unchanged).map(_.line.uid).toSet
      val labels = plan.lines.map(line => (line.kind, line.uid) -> line.label).toMap
      for
        local <- reader.snapshot(snapshot(exchange, page))
        figures = local.figures.map(value => value.mark.uid -> value).toMap
        kept = local.links.map(value => Id.lift[Record].carried(value.prepared.uid) -> value).toMap
        incoming <- read[AssetLine](plan.preview, Kind.Asset.entry)
        links <- read[AssetLinkLine](plan.preview, Kind.AssetLink.entry)
        offered <- read[PictureLine](plan.preview, PictureLine.entry)
        shown <- read[DisplayLine](plan.preview, MediaCarried.displays)
        held <- reader.snapshot(pictures(exchange, page))
        pictured <- offered
          .flatMap(row =>
            val kept = held.find(_.mark.uid == row.uid)
            Option.when(kept.forall(value => Bundle.Time.newer(row, row.updatedAt, Some(value.mark.updated)).nonEmpty))(
              row -> kept.map(value => Asset.revision(Asset.Time.lift.carried(value.mark.updated)))
            )
          )
          .foldLeft[Either[Problems, Vector[(PictureLine, Bundle.Blob, Option[Revision[Asset]])]]](
            Right(Vector.empty)
          ) { (done, pair) =>
            for
              found <- done
              blob <- blobs.describe(pair._1.sha256)
              _ <- Either.cond(
                Number.size(blob.bytes) <= Number.limit(limit) && Number.size(blob.bytes) <= Int.MaxValue.toLong,
                (),
                NonEmptyVector.one(Bundle.Refused.SizeExceeded)
              )
            yield found :+ (pair._1, blob, pair._2)
          }
        displays <- shown.foldLeft[Either[Problems, Vector[MediaExchange.Display]]](Right(Vector.empty)) { (done, row) =>
          done.flatMap(found =>
            row.model
              .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(MediaCarried.displays, Bundle.File.Lines(1))))
              .map(found :+ _)
          )
        }
        sources <- incoming.foldLeft[Either[Problems, Map[Id[Record], Asset.Source]]](Right(Map.empty)) { (done, row) =>
          for
            found <- done
            source <- labels.get((Kind.Source, row.sourceUid)) match
              case Some(label) => Right(Some(Asset.Source.lift.carried(label)))
              case None        => references.source(row.sourceUid)
            key <- source.toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
          yield found.updated(row.sourceUid, key)
        }
        assets <- incoming
          .filter(row =>
            written(row.uid) || (unchanged(row.uid) && figures
              .get(row.uid)
              .exists(value => Bundle.Time.newer(row, row.updatedAt, Some(value.mark.updated)).nonEmpty))
          )
          .foldLeft[Either[Problems, Vector[Incoming]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              _ <- row.checked(Bundle.File.Lines(1))
              source <- sources.get(row.sourceUid).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              blob <- blobs.describe(row.sha256)
              _ <- Either.cond(
                Number.size(blob.bytes) <= Number.limit(limit) && Number.size(blob.bytes) <= Int.MaxValue.toLong,
                (),
                NonEmptyVector.one(Bundle.Refused.SizeExceeded)
              )
              geometry <- row.geom.fold[Either[Problems, Option[Asset.Geometry]]](Right(None))(value =>
                AssetLine.Geometry.geometry(value).map(Some(_))
              )
              period <- row.period.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(value =>
                Asset.Period.stated(start = value.start, end = value.end).left.map(NonEmptyVector.one)
              )
              by <- row.creator
                .fold(Some(Creator.unrecorded))(_.creator)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
            yield found :+ Incoming(
              Id.lift[Asset].carried(row.uid),
              source,
              row,
              blob,
              geometry,
              period,
              by,
              Asset.Time.lift.carried(Bundle.Time.now(site.clock))
            )
          }
        locations = local.figures.map(value => value.mark.uid -> (value.source -> value.name)).toMap ++
          assets.map(asset => Id.lift[Record].carried(asset.uid) -> (asset.source -> asset.row.name))
        prepared <- links
          .filter(row =>
            written(row.uid) || (unchanged(row.uid) && kept
              .get(row.uid)
              .exists(value =>
                Bundle.Time
                  .newer(row, row.updatedAt, Some(Bundle.Time.lift.carried(value.prepared.provenance.updated)))
                  .nonEmpty
              ))
          )
          .foldLeft[Either[Problems, Vector[AssetLink.Prepared]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              _ <- row.checked(Bundle.File.Lines(1))
              location <- locations.get(row.assetUid).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              relation <- AssetLink.Relation.from(row.relation).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              kind <- AssetLink.Kind.from(row.targetType).toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
              key <- row.targetUid match
                case None      => Right(row.targetId)
                case Some(uid) =>
                  val record = kind match
                    case AssetLink.Kind.Source  => Kind.Source
                    case AssetLink.Kind.Article => Kind.Article
                    case AssetLink.Kind.Finding => Kind.Finding
                    case AssetLink.Kind.Place   => Kind.Place
                    case AssetLink.Kind.Event   => Kind.Event
                  labels.get((record, uid)) match
                    case Some(label) => Right(AssetLink.Key.lift.carried(label))
                    case None        => references.target(kind, uid).map(_.getOrElse(row.targetId))
              by <- row.creator
                .fold(Some(Creator.unrecorded))(_.creator)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
            yield found :+ AssetLink.Prepared(
              Id.lift[AssetLink].carried(row.uid),
              AssetLink.Input(location._1, location._2, relation, AssetLink.Target(kind, key), row.xywh, row.notes),
              Asset.Provenance(
                by,
                created = Some(Asset.Time.lift.carried(Bundle.Time.now(site.clock))),
                updated = Asset.Time.lift.carried(row.updatedAt),
                row.origin
              )
            )
          }
      yield
        val removed = plan.rows.filter(_.decision == BundlePlan.Decision.Delete).map(_.line.uid).toSet
        val timestamps = local.figures.map(value => value.mark.uid -> value.mark.updated).toMap ++
          local.links.map(value =>
            Id.lift[Record].carried(value.prepared.uid) -> Bundle.Time.lift.carried(value.prepared.provenance.updated)
          )
        Batch(
          assets.map(asset =>
            asset -> figures
              .get(Id.lift[Record].carried(asset.uid))
              .map(value => Asset.revision(Asset.Time.lift.carried(value.mark.updated)))
          ),
          prepared.map(value =>
            value -> kept
              .get(Id.lift[Record].carried(value.uid))
              .map(old => Bundle.Time.lift.carried(old.prepared.provenance.updated))
          ),
          plan.tombstones
            .filter(value => removed(value.record))
            .flatMap(value => timestamps.get(value.record).map(value -> _)),
          incoming.filter(row => written(row.uid)).map(_.sha256).toSet ++ pictured.map(_._1.sha256),
          limit,
          pictured, {
            val present = local.figures.map(_.mark.uid).toSet ++ held.map(_.mark.uid) ++ incoming.map(_.uid) ++
              offered.map(_.uid)
            displays.filter(value => present(Id.lift[Record].carried(value.picture.asset)))
          }
        )

  final class Writer(exchange: MediaExchange, identity: IdentityExchange) extends ImportBindings.Writer:
    def owner: Contribution.Owner = MediaProtocol.contribution.owner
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
          val stored =
            if dispatch.entry == Kind.Asset.entry then
              prepared.assets.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                done
                  .flatMap(_ => blobs.blob(row._1.blob)(input => bytes(input, row._1.blob, prepared.limit)))
                  .flatMap(content => exchange.store(row._1.asset(content), row._2, creator))
                  .flatMap(_ => identity.revive(Id.lift[Record].carried(row._1.uid)))
              }
            else if dispatch.entry == PictureLine.entry then
              prepared.pictures.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                val (line, blob, expected) = row
                done
                  .flatMap(_ => blobs.blob(blob)(input => bytes(input, blob, prepared.limit)))
                  .flatMap(content => line.asset(content, Bundle.File.Lines(1)))
                  .flatMap(asset => exchange.picture(asset, expected))
              }
            else if dispatch.entry == MediaCarried.displays then
              prepared.displays.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                done.flatMap(_ => exchange.display(row))
              }
            else
              prepared.links.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                done
                  .flatMap(_ => exchange.link(row._1, row._2, creator))
                  .flatMap(_ => identity.revive(Id.lift[Record].carried(row._1.uid)))
              }
          stored.flatMap { _ =>
            prepared.removed
              .filter(value => Kind.fromRecord(value._1.kind).exists(_.entry == dispatch.entry))
              .foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                done.flatMap(_ => exchange.remove(row._1, row._2, creator)).flatMap(_ => identity.bury(row._1))
              }
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private def snapshot(exchange: MediaExchange, page: Bundle.PageSize)(using ReadTx): Either[Problems, Local] =
    var figures = Vector.empty[MediaExchange.Figure]
    var links = Vector.empty[MediaExchange.Link]
    var after = Option.empty[Id[Record]]
    var ended = false
    var result: Either[Problems, Unit] = Right(())
    while !ended && result.isRight do
      result = exchange.figures(Bundle.Scope(None), after, page).map { found =>
        figures ++= found
        after = found.lastOption.map(_.mark.uid)
        ended = found.size < Count.page(page)
      }
    ended = false
    after = None
    while !ended && result.isRight do
      result = exchange.links(Bundle.Scope(None), after, page).map { found =>
        links ++= found
        after = found.lastOption.map(value => Id.lift[Record].carried(value.prepared.uid))
        ended = found.size < Count.page(page)
      }
    result.map(_ => Local(figures, links))

  private def pictures(exchange: MediaExchange, page: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Picture]] =
    @tailrec def next(
        after: Option[Id[Record]],
        done: Vector[MediaExchange.Picture]
    ): Either[Problems, Vector[MediaExchange.Picture]] =
      exchange.pictures(Bundle.Scope(None), after, page) match
        case Left(problems) => Left(problems)
        case Right(found)   =>
          if found.size < Count.page(page) then Right(done ++ found)
          else next(found.lastOption.map(_.mark.uid), done ++ found)
    next(None, Vector.empty)

  private def bytes(input: Bundle.Input^, blob: Bundle.Blob, limit: Bytes.Limit): Either[Problems, Bytes] =
    val expected = Number.size(blob.bytes)
    if expected > Number.limit(limit) || expected > Int.MaxValue.toLong then
      Left(NonEmptyVector.one(Bundle.Refused.SizeExceeded))
    else
      val held = ArraySeq.newBuilder[Byte]
      held.sizeHint(expected.toInt)
      var size = 0L
      var ended = false
      var result: Either[Problems, Unit] = Right(())
      while !ended && result.isRight do
        result = input.next().flatMap {
          case None                                                             => ended = true; Right(())
          case Some(part) if Bundle.Part.content(part).length > expected - size =>
            Left(NonEmptyVector.one(Bundle.Refused.Checksum(Entry.Name.lift.carried(blob.sha256))))
          case Some(part) =>
            val content = Bundle.Part.content(part)
            held ++= content
            size += content.length
            Right(())
        }
      result.flatMap { _ =>
        val content = Bytes.of(held.result())
        if size != expected || !Bundle.Digest.lift.parsed(Bytes.sha256(content)).toOption.contains(blob.sha256)
        then Left(NonEmptyVector.one(Bundle.Refused.Checksum(Entry.Name.lift.carried(blob.sha256))))
        else Right(content)
      }

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch
      case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))

  private object Number extends Newtype[Long, Pure]:
    def size(value: Bundle.Bytes): Long = unwrap(lift.carried(value))
    def limit(value: Bytes.Limit): Long = unwrap(lift.carried(value))
  private object Count extends Newtype[Int, Pure]:
    def page(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
