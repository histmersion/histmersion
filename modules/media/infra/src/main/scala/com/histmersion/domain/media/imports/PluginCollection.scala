package com.histmersion
package domain.media.imports

import domain.catalogue.places.{PictureCategoryService, Place}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import kernel.Newtype
import plugin.api.{Http, MediaEvent, MediaFound, MediaItem, MediaMatchRule, MediaPlace, MediaTarget, MediaUse, Plugin}
import util.nonempty.NonEmptyVector
import util.plugins.guard.{MediaCall, PluginCall}

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import java.util.concurrent.ConcurrentHashMap

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class PluginCollection(
    plugin: Plugin.Info.Id,
    called: MediaCall,
    description: MediaCall.Description,
    http: Http^,
    facts: PluginCollection.Facts,
    renditions: PluginCollection.Renditions^
) extends CollectionImport.Collection:
  import PluginCollection.*

  private val items = ConcurrentHashMap[Asset.Key, MediaItem]()

  def search(targets: Vector[ImportTarget]): Either[Problems, CollectionImport.Found] =
    val places = targets.flatMap(target => facts.places.get(target.target))
    val events = targets.flatMap(target => facts.events.get(target.target))
    val missing =
      targets.filterNot(target => facts.places.contains(target.target) || facts.events.contains(target.target))
    missing.headOption match
      case Some(value) => Left(NonEmptyVector.one(Problem.Missing(value.target)))
      case None        =>
        called.check.flatMap { _ =>
          description.matchRule match
            case MediaMatchRule.Own => called.searchTargets(places, events, http).map(found(_, targets))
            case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) =>
              Right(searched(targets))
        }

  private def searched(targets: Vector[ImportTarget]): CollectionImport.Found =
    @tailrec def next(
        rest: List[ImportTarget],
        before: MediaFound,
        errors: Vector[CollectionImport.Failure]
    ): CollectionImport.Found = rest match
      case Nil            => found(before, targets, errors)
      case target :: tail =>
        val answer = facts.places.get(target.target) match
          case Some(place) => called.search(place, http)
          case None        =>
            facts.events.get(target.target) match
              case Some(event) => called.searchEvent(event, http)
              case None        => Left(NonEmptyVector.one(Problem.Missing(target.target)))
        val id = targetId(target.target)
        val entries = answer.toOption.getOrElse(Vector.empty)
        val failures = entries.collect { case Left(failure) => failure }
        val refused = failures.exists(accessRefused) || answer.left.toOption.exists(_.exists {
          case PluginCall.Problem.Failed(_, failure) => accessRefused(failure)
          case _                                     => false
        })
        val problems =
          failures.map(failure => MediaFound.Failed(MediaFound.Failed.About.lift.carried(target.target.key), failure))
        val uses = if refused then Vector.empty
        else
          entries.collect { case Right(item) => item }.zipWithIndex.map { (item, rank) =>
            MediaUse(id, item, MediaUse.Rank.of(rank))
          }
        val current = MediaFound(
          before.uses ++ uses,
          before.asked :+ id,
          before.unanswered ++ Option.when(answer.isLeft || refused)(id),
          MediaFound.Read.of(before.read.plain + entries.size),
          before.failed ++ problems
        )
        val failed = errors ++ answer.left.toOption.map(problems => CollectionImport.Failure.Operation(None, problems))
        if refused then found(current, targets, failed)
        else next(tail, current, failed)
    next(targets.toList, MediaFound(Vector.empty, Vector.empty), Vector.empty)

  private def found(
      answer: MediaFound,
      targets: Vector[ImportTarget],
      errors: Vector[CollectionImport.Failure] = Vector.empty
  ): CollectionImport.Found =
    val statements = answer.uses.map { use =>
      val _ = items.put(Asset.Key.lift.carried(use.item.key), use.item)
      for
        selected <- role(use.item.role.getOrElse(description.role))
        value <- record(plugin, use.item)
      yield CollectionImport.Statement(
        MediaImporter.Use(
          target(use.target),
          value,
          selected,
          use.basis.map(MediaMatch.Basis.lift.carried(_)),
          use.note.map(MediaImporter.Note.lift.carried(_))
        ),
        use.statement.map(DisplayedPicture.Property.lift.carried(_)),
        use.wikidata.map(DisplayedPicture.Item.lift.carried(_)),
        DisplayedPicture.Rank.lift.carried(use.rank)
      )
    }
    val answered = answer.asked.filterNot(answer.unanswered).flatMap(id => targets.find(_.target == target(id)))
    CollectionImport.Found(
      statements.flatMap(_.toOption),
      answered.map(value =>
        MediaStore.Check(
          value.target,
          description.matchRule match
            case MediaMatchRule.Own                                                         => value.qid
            case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) => None
        )
      ),
      errors ++ answer.failed.map(entry => failure(entry)) ++
        statements.flatMap(_.left.toOption).map(problems => CollectionImport.Failure.Operation(None, problems)),
      answer.categories.flatMap { (place, name) =>
        answered.find(_.target == PictureTarget.Place(PictureTarget.Id.lift.carried(place))).flatMap { selected =>
          selected.qid.map(qid =>
            PictureCategoryService.Category(
              Place.Id.lift.carried(place),
              PictureCategoryService.Name.lift.carried(name),
              PictureCategoryService.Qid.lift.carried(qid)
            )
          )
        }
      },
      answer.asked.flatMap(id => targets.find(_.target == target(id))),
      CollectionImport.Read.lift.carried(answer.read),
      answer.notTaken.map(CollectionImport.NotTaken.lift.carried(_))
    )

  def complete(records: Vector[MediaRecord]): Either[Problems, CollectionImport.Completed] =
    val selected = records.flatMap(record => Option(items.get(record.key)))
    called.completeAll(selected, http).map { answer =>
      val completed = records.flatMap(value => answer.items.get(MediaItem.Key.lift.carried(value.key))).map { item =>
        val key = item.key
        val _ = items.put(Asset.Key.lift.carried(key), item)
        record(plugin, item).map(value => Asset.Key.lift.carried(key) -> value)
      }
      CollectionImport.Completed(
        completed.flatMap(_.toOption).toMap,
        answer.failed.map(failure) ++ completed
          .flatMap(_.left.toOption)
          .map(problems => CollectionImport.Failure.Operation(None, problems))
      )
    }

  def download(record: MediaRecord): Either[Problems, CollectionImport.Downloaded] =
    Option(items.get(record.key))
      .toRight(NonEmptyVector.one(Problem.Uncompleted(record.key)))
      .flatMap(renditions.download)

  private def failure(entry: MediaFound.Failed): CollectionImport.Failure =
    CollectionImport.Failure.Collection(
      CollectionImport.Failure.About.lift.carried(entry.about),
      NonEmptyVector.one(PluginCall.Problem.Failed(plugin, entry.problem))
    )

object PluginCollection:
  private given [From, To, A]
    => (from: Newtype.Lift[From, A, Pure], to: Newtype.Lift[To, A, Pure]) => Transformer[From, To]:
    def transform(value: From): To = to.rewrapped(value)

  final case class Facts(places: Map[PictureTarget, MediaPlace], events: Map[PictureTarget, MediaEvent])

  trait Renditions extends SharedCapability:
    def download(item: MediaItem): Either[Problems, CollectionImport.Downloaded]

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(target: PictureTarget)
    case Role(role: MediaItem.Role)
    case Uncompleted(key: Asset.Key)
    case InvalidPeriod(key: Asset.Key)
    def outcome: Outcome = this match
      case Missing(_)       => Outcome.NotFound
      case Role(_)          => Outcome.Usage
      case Uncompleted(_)   => Outcome.Fault
      case InvalidPeriod(_) => Outcome.Usage

  private def accessRefused(failure: Plugin.Failure): Boolean = failure match
    case Plugin.Failure.Refused(_) => true
    case Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.NotFound |
        Plugin.Failure.Invalid(_) | Plugin.Failure.Broken(_) | Plugin.Failure.Unreadable(_) =>
      false

  private def target(id: MediaTarget.Id): PictureTarget = id.kind match
    case MediaTarget.Places => PictureTarget.Place(PictureTarget.Id.lift.carried(id.id))
    case MediaTarget.Events => PictureTarget.Event(PictureTarget.Id.lift.carried(id.id))

  private def targetId(target: PictureTarget): MediaTarget.Id =
    MediaTarget.Id(
      target match
        case PictureTarget.Event(_)                           => MediaTarget.Events
        case PictureTarget.Place(_) | PictureTarget.Source(_) => MediaTarget.Places,
      MediaTarget.Id.Value.lift.carried(target.key)
    )

  private def role(value: MediaItem.Role): Either[Problems, MediaRole] =
    MediaRole.values.find(_.word == value.plain).toRight(NonEmptyVector.one(Problem.Role(value)))

  private def record(plugin: Plugin.Info.Id, item: MediaItem): Either[Problems, MediaRecord] =
    val dates = item.period.fold[Either[Problems, Option[Period]]](Right(None)) { period =>
      for
        start <- Year
          .fromLong(period.start.plain.toLong)
          .left
          .map(_ => NonEmptyVector.one(Problem.InvalidPeriod(Asset.Key.lift.carried(item.key))))
        end <- Year
          .fromLong(period.end.plain.toLong)
          .left
          .map(_ => NonEmptyVector.one(Problem.InvalidPeriod(Asset.Key.lift.carried(item.key))))
        span <- Period.from(start = start, end = end)
      yield Some(span)
    }
    dates.map { period =>
      item
        .into[MediaRecord]
        .withFieldRenamed(_.pageUrl, _.page)
        .withFieldRenamed(_.imageUrl, _.image)
        .withFieldRenamed(_.thumbUrl, _.thumbnail)
        .withFieldRenamed(_.originalUrl, _.original)
        .withFieldComputed(
          _.rights,
          item =>
            item.rights.left.map[KernelProblem](failure => PluginCall.Problem.Failed(plugin, failure)).flatMap { rights =>
              Attribution.Credit
                .from(rights.credit.plain)
                .map(credit =>
                  Attribution.stated(
                    Licence.Statement.lift.carried(rights.licence),
                    rights.url.map(Licence.Url.lift.carried(_)),
                    rights.author.flatMap(author => Attribution.Author.from(author.plain)),
                    credit
                  )
                )
            }
        )
        .withFieldComputed(
          _.geography,
          _.geography.map(_.transformInto[MediaRecord.Geography])
        )
        .withFieldComputed(
          _.ids,
          _.ids.map(_.transformInto[MediaRecord.ExternalId])
        )
        .withFieldConst(_.period, period)
        .withFieldUnused(_.period)
        .withFieldUnused(_.role)
        .withFieldUnused(_.rendition)
        .transform
    }
