package com.histmersion
package server

import domain.automation.goals.GoalService
import domain.automation.worklists.{QueueItem, QueueService}
import domain.catalogue.events.EventExchange
import domain.catalogue.exchange.CatalogueExchange
import domain.catalogue.periods.PeriodExchange
import domain.catalogue.places.PlaceExchange
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.findings.exchange.FindingExchange
import domain.library.sources.SourceService
import domain.media.assets.IdentityService
import domain.research.articles.ArticleService
import kernel.Newtype
import util.data.exchange.{History, Kind, PlanRelabels, Report}
import util.identity.{Alias, Record}
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

import scala.annotation.tailrec
import scala.util.Try

final class HistoryNames(
    reader: CatalogueExchange.Reader,
    sources: SourceService,
    findings: FindingExchange,
    articles: ArticleService,
    places: PlaceExchange,
    periods: PeriodExchange,
    events: EventExchange,
    pictures: IdentityService,
    goals: GoalService,
    queue: QueueService,
    aliases: Alias.History,
    settings: Live[History.Settings]
) extends History.Labels:
  def target(reference: History.Reference): Either[Problems, Option[Id[Record]]] = Raw.uid(reference) match
    case Some(id) => Right(Some(id))
    case None     =>
      Citekey.lift.parsed(reference).toOption match
        case None      => Right(None)
        case Some(key) => sources.known(Set(key), Set.empty).map(_.sources.headOption.map(_.uid))

  def names(records: Set[History.Key]): Either[Problems, Map[History.Key, PlanRelabels.Label]] =
    @tailrec def loop(
        rest: List[Kind],
        found: Map[History.Key, PlanRelabels.Label]
    ): Either[Problems, Map[History.Key, PlanRelabels.Label]] = rest match
      case Nil          => Right(found)
      case kind :: tail =>
        val selected = records.filter(_.kind == kind).map(_.uid)
        if selected.isEmpty then loop(tail, found)
        else
          labels(kind, selected) match
            case Left(problems) => Left(problems)
            case Right(next)    => loop(tail, found ++ next.map((uid, label) => History.Key(kind, uid) -> label))
    loop(Kind.values.toList, Map.empty)

  def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] = aliases.redirects(record)
  def counts(merges: Set[Id[History.Merge]]): Either[Problems, Map[Id[History.Merge], Report.Count]] =
    aliases
      .counts(merges.map(Id.lift[Alias.Merge].carried(_)))
      .map(_.map { (id, count) =>
        Id.lift[History.Merge].carried(id) -> Report.Count.lift.carried(count)
      })

  private def labels(kind: Kind, uids: Set[Id[Record]]): Either[Problems, Map[Id[Record], PlanRelabels.Label]] =
    kind match
      case Kind.Source =>
        sources
          .known(Set.empty, uids)
          .map(_.sources.map(value => value.uid -> PlanRelabels.Label.lift.carried(value.citekey)).toMap)
      case Kind.Finding =>
        reader.snapshot(findings.labels(uids)).map(_.map((id, label) => id -> PlanRelabels.Label.lift.carried(label)))
      case Kind.Article =>
        articles
          .known(Set.empty, uids)
          .map(_.articles.map(value => value.uid -> PlanRelabels.Label.lift.carried(value.slug)).toMap)
      case Kind.Place =>
        reader.snapshot(places.labels(uids)).map(_.map((id, label) => id -> PlanRelabels.Label.lift.carried(label)))
      case Kind.Period =>
        reader.snapshot(periods.labels(uids)).map(_.map((id, label) => id -> PlanRelabels.Label.lift.carried(label)))
      case Kind.Event =>
        reader.snapshot(events.labels(uids)).map(_.map((id, label) => id -> PlanRelabels.Label.lift.carried(label)))
      case Kind.Asset =>
        pictures
          .known(uids)
          .map(_.pictures.map(value => value.uid -> PlanRelabels.Label.lift.carried(value.name)).toMap)
      case Kind.Goal      => goals.labels(uids).map(_.map((id, label) => id -> PlanRelabels.Label.lift.carried(label)))
      case Kind.QueueItem =>
        queue.labels(uids).map(_.map((id, text) => id -> Raw.clipped(text, settings.current.queueLabelChars)))
      case Kind.ArticleVersion | Kind.AssetLink | Kind.Attestation => Right(Map.empty)

  private object Raw extends Newtype[String, Pure]:
    def uid(reference: History.Reference): Option[Id[Record]] =
      Try(UUID.fromString(unwrap(lift.carried(reference)))).toOption.map(Id.of[Record])
    def clipped(value: QueueItem.Text, size: History.Characters): PlanRelabels.Label =
      val points = History.Characters.first(size, unwrap(lift.carried(value)).codePoints().toArray.toVector)
      PlanRelabels.Label.lift.carried(carry(new String(points.toArray, 0, points.size)))
