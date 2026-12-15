package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.data.{CataloguePlan, CatalogueProtocol}
import domain.catalogue.events.{EventExchange, EventPlan}
import domain.catalogue.evidence.AttestationPlan
import domain.catalogue.periods.{Dataset, HistoricalPeriod, PeriodPlan, StoredPeriod}
import domain.catalogue.places.{Place, PlaceExchange, PlacePlan}
import domain.catalogue.stored.exchange.{AttestationLine, CatalogueLine, EventLine, GeometryHex, PeriodLine, PlaceLine}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Entry, Kind, MergePlanner, PlanMerge, PlanRelabels, PlanRun, PlanRuns}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final private[exchange] case class CataloguePlanning(
    entries: Vector[PlanMerge.Entry],
    places: Vector[Place],
    periods: Vector[StoredPeriod],
    reference: Option[Bundle.Reference] = None
):
  import CataloguePlanning.*

  def materialized(request: MergePlanner.Request, codec: Bundle.Codec): Either[Problems, PlanRun] =
    def read[A: JsonValueCodec](rows: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
      traverse(rows.filter(_.name == name)) { row =>
        val definition = CatalogueProtocol.contribution.carried.find(_.name == name).get
        codec.checked(definition, row.payload, Bundle.File.Lines(1)).flatMap { _ =>
          try Right(readFromString[A](Text.raw(row.payload)))
          catch
            case _: JsonReaderException =>
              Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))
        }
      }
    for
      localEntries <- traverse(entries) { row =>
        val definition = CatalogueProtocol.contribution.carried.find(_.name == row.name).get
        codec.stamped(definition, row.payload, Bundle.File.Lines(1)).map(payload => PlanMerge.Entry(row.name, payload))
      }
      rightPlaces <- read[PlaceLine](request.entries, Kind.Place.entry)
      leftPlaces <- read[PlaceLine](localEntries, Kind.Place.entry)
      rightPeriods <- read[PeriodLine](request.entries, Kind.Period.entry)
      leftPeriods <- read[PeriodLine](localEntries, Kind.Period.entry)
      rightEvents <- read[EventLine](request.entries, Kind.Event.entry)
      leftEvents <- read[EventLine](localEntries, Kind.Event.entry)
      rightAttestations <- read[AttestationLine](request.entries, Kind.Attestation.entry)
      leftAttestations <- read[AttestationLine](localEntries, Kind.Attestation.entry)
      initial = CatalogueEncoding(codec, leftEvents ++ rightEvents, Map.empty)
      foreignPlaces <- traverse(rightPlaces)(initial.place)
      foreignPeriods <- traverse(rightPeriods)(initial.period)
      placeMatches <- traverse(foreignPlaces) { row =>
        traverse(places) { place =>
          for
            spatial <- GeometryMatch.matches(one = row.value.place.geometry, other = place.geometry, request.settings)
            distance <- GeometryMatch.distance(one = row.value.place.geometry, other = place.geometry)
          yield Option
            .when(row.value.place.matches(place, spatial) == PlaceExchange.Match.Same)(Candidate(place, distance))
        }.map(values =>
          values.flatten
            .sortBy(value =>
              (
                if value.place.dataset.contains(Place.Dataset("local")) then 0 else 1,
                value.distance,
                Bundle.Cursor.lift.carried(value.place.id)
              )
            )(using Ordering.Tuple3(using Ordering.Int, summon[Ordering[GeometryMatch.T]], Bundle.Cursor.codepoint))
            .headOption
            .map(value => row.line.foreign -> value.place.id)
        )
      }
      periodMatches = foreignPeriods.flatMap { row =>
        periods
          .filter(value => row.value.period.matches(value.period) == HistoricalPeriod.Match.Same)
          .sortBy(value =>
            (if value.dataset == Dataset.Local then 0 else 1, Bundle.Cursor.lift.carried(value.period.id))
          )(using Ordering.Tuple2(using Ordering.Int, Bundle.Cursor.codepoint))
          .headOption
          .map(value => row.line.foreign -> value.period.id)
      }.toMap
      placeTargets = placeMatches.flatten.toMap
      parentPlaces = foreignPlaces
        .filterNot(row => leftPlaces.exists(_.uid == row.line.foreign))
        .flatMap(row => placeTargets.get(row.line.foreign).filter(_ != row.value.place.id).map(row.value.place.id -> _))
        .toMap ++
        rightPlaces.flatMap(right =>
          leftPlaces
            .find(left => left.uid == right.uid && left.id != right.id)
            .filter(_ => leftPlaces.exists(left => left.id == right.id && left.uid != right.uid))
            .map(left => right.id -> left.id)
        )
      encoding = CatalogueEncoding(codec, leftEvents ++ rightEvents, parentPlaces)
      localPlaces <- traverse(leftPlaces)(encoding.place)
      localPeriods <- traverse(leftPeriods)(encoding.period)
      foreignEvents <- traverse(rightEvents)(encoding.event)
      localEvents <- traverse(leftEvents)(encoding.event)
      foreignAttestations <- traverse(rightAttestations)(encoding.attestation)
      localAttestations <- traverse(leftAttestations)(encoding.attestation)
      eventMatches <- traverse(foreignEvents) { right =>
        val localized = right.value.modify(_.event.placeId).using(_.map(value => parentPlaces.getOrElse(value, value)))
        traverse(localEvents)(left =>
          localized
            .matches(left.value, GeometryHex)
            .map(result => Option.when(result == EventExchange.Match.Same)(right.line.foreign -> left.line.uid))
        ).map(_.flatten)
      }
      aliases <- read[CatalogueLine.PlaceAlias](localEntries, Entry.Name("entities/place-aliases.ndjson"))
      eventAliases <- read[CatalogueLine.EventAlias](localEntries, Entry.Name("entities/event-aliases.ndjson"))
      auxiliary = request.entries.filter(row =>
        CatalogueProtocol.contribution.carried.exists(entry => entry.name == row.name && entry.record.isEmpty)
      )
      related = CatalogueRelations(codec, leftPlaces, leftEvents, parentPlaces)
      identities <- related.identities(auxiliary)
    yield CataloguePlan(
      PlanRuns(
        Vector(
          EventPlan(
            CataloguePlan.Sides(right = foreignEvents, left = localEvents),
            eventMatches.flatten.toSet,
            encoding
          ),
          PlacePlan(
            CataloguePlan.Sides(right = foreignPlaces, left = localPlaces),
            placeTargets,
            encoding,
            foreignPlaces
          ),
          PeriodPlan(CataloguePlan.Sides(right = foreignPeriods, left = localPeriods), periodMatches, encoding),
          AttestationPlan(
            CataloguePlan.Sides(right = foreignAttestations, left = localAttestations),
            foreignAttestations,
            encoding
          ),
          CataloguePlan.Auxiliary(
            auxiliary,
            identities,
            Map(
              Kind.Place -> (places.map(place => PlanRelabels.Label.lift.carried(place.id)) ++ aliases.map(alias =>
                PlanRelabels.Label.lift.carried(alias.alias)
              )).toSet,
              Kind.Period -> periods.map(value => PlanRelabels.Label.lift.carried(value.period.id)).toSet,
              Kind.Event -> eventAliases.map(alias => PlanRelabels.Label.lift.carried(alias.alias)).toSet
            ),
            related
          )
        )
      ),
      reference
    )

object CataloguePlanning:
  final private case class Candidate(place: Place, distance: GeometryMatch.T)
  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for found <- done; next <- read(value) yield found :+ next
    )
  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
