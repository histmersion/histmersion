package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.{FindingPlaces, PictureCatalogue, Place}
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.media.assets.{Asset, PictureTarget}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final case class ImportSnapshot private (candidates: Vector[ImportTarget], context: CollectionImport.Context):
  def jobs: MediaJobs.Snapshot = this.transformInto[MediaJobs.Snapshot]

object ImportSnapshot:
  private given [From, To, A]
    => (from: Newtype.Lift[From, A, Pure], to: Newtype.Lift[To, A, Pure]) => Transformer[From, To]:
    def transform(value: From): To = to.rewrapped(value)

  final case class Evidence(finding: FindingPlaces.Finding.Id, source: Asset.Source, period: Option[Period])
  final case class Facts(
      label: Label,
      qid: Option[ImportCheck.Qid],
      point: Option[Place.Point],
      period: Option[Period],
      ids: Vector[MediaRecord.ExternalId]
  )
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  def from(catalogue: PictureCatalogue, evidence: Vector[Evidence]): Either[Problems, ImportSnapshot] =
    val byFinding = evidence.map(value => value.finding -> value).toMap
    val located = catalogue.placements.groupMap(_.place)(_.finding)
    val named = catalogue.names.groupMap(_.place)(_.name)
    val linked = catalogue.links.groupBy(_.place)
    val places = catalogue.places.map { site =>
      val target = PictureTarget.Place(PictureTarget.Id.lift.carried(site.id))
      val facts = located.getOrElse(site.id, Vector.empty).flatMap(byFinding.get)
      val links = linked.getOrElse(site.id, Vector.empty)
      val exact = links.filter(_.relation == Place.Link.Relation("exact_match"))
      val own = MediaRecord.ExternalId.ofPlace(target.key)
      val ids = (own.toVector ++ exact
        .filter(link =>
          Set(Place.Link.Scheme("pleiades"), Place.Link.Scheme("geonames"), Place.Link.Scheme("wikidata"))(link.scheme)
        )
        .map(link =>
          link
            .into[MediaRecord.ExternalId]
            .withFieldRenamed(_.externalId, _.id)
            .withFieldUnused(_.place)
            .withFieldUnused(_.relation)
            .transform
        )).distinct
      val qid = links
        .filter(_.scheme == Place.Link.Scheme("wikidata"))
        .sortBy(link => (link.relation != Place.Link.Relation("exact_match"), link.externalId))
        .flatMap(link => ImportCheck.Qid.valid(ImportCheck.Qid.lift.carried(link.externalId)))
        .headOption
        .orElse(
          own
            .filter(_.scheme == MediaRecord.ExternalId.Scheme("wikidata"))
            .map(id => ImportCheck.Qid.lift.carried(id.id))
        )
      val range = site.period.start.zip(site.period.end).orElse {
        val dated = facts.flatMap(_.period)
        dated.map(_.start).minOption.zip(dated.map(_.end).maxOption)
      }
      val period = range.fold[Either[Problems, Option[Period]]](Right(None))((start, end) =>
        Period.from(start = start, end = end).map(Some(_))
      )
      val keys = (Vector(site.label) ++ named.getOrElse(site.id, Vector.empty).map(Place.Label.lift.carried(_)))
        .map(Geocode.Key.ofLabel)
        .flatMap(Geocode.Key.present)
        .toSet
      period.map { span =>
        val candidate = ImportTarget(
          target,
          qid,
          sources = ImportTarget.Count.of(facts.map(_.source)),
          findings = ImportTarget.Count.of(facts.map(_.finding)),
          if Set(Place.Kind("site"), Place.Kind("feature"))(site.kind) then ImportTarget.Preference.Site
          else ImportTarget.Preference.Other,
          if facts.nonEmpty then ImportTarget.Mapped.Yes else ImportTarget.Mapped.No,
          ids.toSet
        )
        (
          candidate,
          MediaMatch.Place(target.key, keys, span),
          Facts(Label.lift.carried(site.label), qid, site.point, span, ids)
        )
      }
    }
    val events = catalogue.events.map { event =>
      val target = PictureTarget.Event(PictureTarget.Id.lift.carried(event.id))
      val qid = event.wikidata.map(ImportCheck.Qid.lift.carried(_))
      val span = event.period.start
        .zip(event.period.end)
        .fold[Either[Problems, Option[Period]]](Right(None))((start, end) =>
          Period.from(start = start, end = end).map(Some(_))
        )
      span.map { period =>
        val candidate = ImportTarget(
          target,
          qid,
          ImportTarget.Count(0),
          ImportTarget.Count(0),
          ImportTarget.Preference.Other,
          ImportTarget.Mapped.No,
          Set.empty
        )
        (candidate, Facts(Label.lift.carried(event.label), qid, None, period, Vector.empty))
      }
    }
    (places.flatMap(_.left.toOption) ++ events.flatMap(_.left.toOption)).headOption.toLeft {
      val sites = places.flatMap(_.toOption)
      val occurrences = events.flatMap(_.toOption)
      val mapped = sites.filter(_._1.mapped == ImportTarget.Mapped.Yes)
      val names = mapped
        .flatMap((candidate, place, _) => place.keys.toVector.map(_ -> candidate.target.key))
        .groupMap(_._1)(_._2)
        .view
        .mapValues(_.toSet)
        .toMap
      val ids = mapped
        .flatMap((candidate, _, facts) => facts.ids.map(_ -> candidate.target.key))
        .groupMap(_._1)(_._2)
        .view
        .mapValues(_.toSet)
        .toMap
      ImportSnapshot(
        sites.map(_._1) ++ occurrences.map(_._1),
        CollectionImport.Context(
          sites.map((candidate, place, _) => candidate.target -> place).toMap,
          names,
          ids,
          sites.map((candidate, _, facts) => candidate.target -> facts).toMap ++ occurrences.map((candidate, facts) =>
            candidate.target -> facts
          )
        )
      )
    }
