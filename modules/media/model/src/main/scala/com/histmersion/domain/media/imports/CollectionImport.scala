package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.PictureCategoryService
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, DisplayedPicture, NewFigure, PictureTarget, ProviderAsset, Rights}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class CollectionImport(
    importer: MediaImporter,
    collection: CollectionImport.Collection^,
    store: MediaStore,
    provider: Asset.Provider,
    checkProvider: Asset.Provider
) extends SharedCapability:
  import CollectionImport.*

  def run(
      targets: Vector[ImportTarget],
      context: Context,
      dryRun: DryRun,
      refresh: ImportTarget.Refresh,
      creator: Creator
  )(using
      Granted.MediaWrite
  ): Either[Problems, Report] =
    collection.search(targets).flatMap { found =>
      val plan = importer.plan(found.statements.map(_.use), context.places, context.names, context.ids)
      if dryRun == DryRun.Preview then Right(Report(found, plan, None, Vector.empty, found.failed))
      else
        store.known(provider, found.statements.map(_.use.record.key).distinct).flatMap { known =>
          val fresh = plan.kept.filterNot(item => known.contains(item.use.record.key))
          val byKey = fresh.map(_.use.record).distinctBy(_.key)
          val records = importer.rule match
            case MediaImporter.Rule.Own =>
              val indexed = byKey.map(record => record.key -> record).toMap
              Asset.Key.ordered(byKey.map(_.key)).flatMap(indexed.get)
            case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) => byKey
          val completed = importer.rule match
            case MediaImporter.Rule.Own => completion(records)
            case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
              Completed(Map.empty, Vector.empty)
          val prepared = prepare(plan, found, known, completed, context, refresh)
          store
            .commit(
              MediaStore.Part(checkProvider, prepared.pictures, prepared.links, found.answered, found.categories),
              creator
            )
            .map { written =>
              Report(found, plan, Some(written), plan.revoked(known.keySet), prepared.failed)
            }
        }
    }

  private def completion(records: Vector[MediaRecord]): Completed = collection.complete(records) match
    case Right(answer)  => answer
    case Left(problems) => Completed(Map.empty, Vector(Failure.Operation(None, problems)))

  private def prepare(
      plan: MediaImporter.Plan,
      found: Found,
      known: Map[Asset.Key, Asset.Known],
      completed: Completed,
      context: Context,
      refresh: ImportTarget.Refresh
  ): Prepared =
    val kept = plan.kept.groupBy(_.use.record.key)
    val ranks = plan.kept.groupBy(_.use.target).view.mapValues(_.map(_.use.record.key).distinct).toMap
    @tailrec def loop(rest: List[Asset.Key], before: Prepared): Prepared = rest match
      case Nil         => before
      case key :: tail =>
        val next = importer.rule match
          case MediaImporter.Rule.Own                                                                 => completed
          case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
            if known.contains(key) then Completed(Map.empty, Vector.empty)
            else completion(kept.getOrElse(key, Vector.empty).map(_.use.record).distinctBy(_.key))
        val current = importer.rule match
          case MediaImporter.Rule.Own                                                                 => before
          case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
            Prepared(before.pictures, before.links, before.failed ++ next.failed)
        loop(tail, prepareOne(key, current, kept, ranks, found, known, next, context, refresh))
    val files = importer.rule match
      case MediaImporter.Rule.Own => Asset.Key.ordered(plan.files)
      case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) => plan.files
    loop(files.toList, Prepared(Vector.empty, Vector.empty, found.failed ++ completed.failed))

  private def prepareOne(
      key: Asset.Key,
      before: Prepared,
      kept: Map[Asset.Key, Vector[MediaImporter.Accepted]],
      ranks: Map[PictureTarget, Vector[Asset.Key]],
      found: Found,
      known: Map[Asset.Key, Asset.Known],
      completed: Completed,
      context: Context,
      refresh: ImportTarget.Refresh
  ): Prepared =
    val accepted = kept.getOrElse(key, Vector.empty)
    known.get(key) match
      case Some(existing) =>
        val writing = accepted.headOption.map { first =>
          if refresh == ImportTarget.Refresh.Refresh then
            MediaStore.Picture.Refresh(key, existing.uid, existing.revision, rights(first))
          else MediaStore.Picture.Reuse(key, existing.uid)
        }.toVector
        Prepared(before.pictures ++ writing, before.links ++ links(found, accepted, ranks), before.failed)
      case None =>
        completed.records.get(key) match
          case None         => Prepared(before.pictures, before.links, before.failed :+ Failure.Uncompleted(key))
          case Some(record) =>
            val judged = accepted.map { previous =>
              val place = context.places.getOrElse(
                previous.use.target,
                MediaMatch.Place(previous.use.target.key, Set.empty, None)
              )
              importer.completed(previous, record, place, context.names, context.ids)
            }
            val passed = judged.flatMap(_.toOption)
            val failures = judged.flatMap(_.left.toOption).map(reason => Failure.Rejected(key, reason))
            passed.headOption match
              case None        => Prepared(before.pictures, before.links, before.failed ++ failures)
              case Some(first) =>
                collection.download(record) match
                  case Left(problems) =>
                    Prepared(
                      before.pictures,
                      before.links,
                      before.failed ++ failures :+ Failure.Operation(Some(key), problems)
                    )
                  case Right(downloaded) =>
                    val picture = ProviderAsset(
                      provider,
                      key,
                      downloaded.figure,
                      downloaded.thumbnail,
                      rights(first),
                      record.page,
                      record.original,
                      Some(first.use.role.kind)
                    )
                    Prepared(
                      before.pictures :+ MediaStore.Picture.Save(picture, first.use.target),
                      before.links ++ links(found, passed, ranks),
                      before.failed ++ failures
                    )
  private def rights(accepted: MediaImporter.Accepted): Rights =
    accepted.rights
      .into[Rights]
      .withFieldComputed(_.statement, _.licence.id.map(Licence.Statement.lift.carried(_)))
      .withFieldRenamed(_.licenceUrl, _.url)
      .withFieldComputed(_.credit, rights => Some(rights.credit))
      .withFieldUnused(_.licence)
      .transform

  private def links(
      found: Found,
      accepted: Vector[MediaImporter.Accepted],
      ranks: Map[PictureTarget, Vector[Asset.Key]]
  ): Vector[MediaStore.Link] =
    val statements = importer.rule match
      case MediaImporter.Rule.Own                                                                 => found.statements
      case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
        found.statements.distinctBy(statement => (statement.use.target, statement.use.record.key))
    statements.flatMap { statement =>
      accepted
        .find(item =>
          statement.use.target == item.use.target && statement.use.record.key == item.use.record.key && statement.use.role == item.use.role
        )
        .map(item =>
          MediaStore.Link(
            item.use.record.key,
            item.use.target,
            item.use.role,
            statement.property,
            statement.item,
            importer.rule match
              case MediaImporter.Rule.Own => statement.rank
              case MediaImporter.Rule.Museum | MediaImporter.Rule.Map(_) | MediaImporter.Rule.PlaceIds(_) =>
                DisplayedPicture.Rank.in(ranks.getOrElse(item.use.target, Vector.empty), item.use.record.key),
            item.basis.map(basis => DisplayedPicture.Basis.lift.carried(basis))
          )
        )
    }

object CollectionImport:
  enum DryRun derives CanEqual:
    case Preview, Apply

  trait Collection extends SharedCapability:
    def search(targets: Vector[ImportTarget]): Either[Problems, Found]
    def complete(records: Vector[MediaRecord]): Either[Problems, Completed]
    def download(record: MediaRecord): Either[Problems, Downloaded]

  final case class Statement(
      use: MediaImporter.Use,
      property: Option[DisplayedPicture.Property],
      item: Option[DisplayedPicture.Item],
      rank: DisplayedPicture.Rank
  )
  final case class Found(
      statements: Vector[Statement],
      answered: Vector[MediaStore.Check],
      failed: Vector[Failure],
      categories: Vector[PictureCategoryService.Category] = Vector.empty,
      asked: Vector[ImportTarget] = Vector.empty,
      read: Read = Read(0),
      notTaken: Vector[NotTaken] = Vector.empty
  )
  type Read = Read.T
  object Read extends Newtype[Int, Pure]:
    def total(values: Vector[Read]): Read = carry(values.map(unwrap).sum)
  type NotTaken = NotTaken.T
  object NotTaken extends Newtype[String, Pure]
  final case class Completed(records: Map[Asset.Key, MediaRecord], failed: Vector[Failure])
  final case class Downloaded(figure: NewFigure, thumbnail: Option[NewFigure])
  final case class Context(
      places: Map[PictureTarget, MediaMatch.Place],
      names: Map[Geocode.Key, Set[PictureTarget.Id]],
      ids: Map[MediaRecord.ExternalId, Set[PictureTarget.Id]],
      facts: Map[PictureTarget, ImportSnapshot.Facts] = Map.empty
  )

  enum Failure:
    case Operation(key: Option[Asset.Key], problems: Problems)
    case Collection(about: Failure.About, problems: Problems)
    case Rejected(key: Asset.Key, reason: MediaImporter.Rejection)
    case Uncompleted(key: Asset.Key)

  object Failure:
    type About = About.T
    object About extends Newtype[String, Pure]

  final case class Report(
      found: Found,
      plan: MediaImporter.Plan,
      written: Option[MediaStore.Written],
      revoked: Vector[MediaImporter.Decision],
      failed: Vector[Failure]
  )

  final private case class Prepared(
      pictures: Vector[MediaStore.Picture],
      links: Vector[MediaStore.Link],
      failed: Vector[Failure]
  )
