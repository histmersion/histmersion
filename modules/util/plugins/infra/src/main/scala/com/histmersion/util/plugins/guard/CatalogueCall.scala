package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import domain.kernel.time.Year as HistoricalYear
import plugin.api.{CatalogueEvent, CataloguePage, CatalogueQuery, EventCatalogue, Http, Licence, Plugin, Year}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.PluginGeneration.*

import hearth.kindlings.optics.syntax.*

import java.util.Locale

import scala.annotation.tailrec

final class CatalogueCall private[guard] (catalogue: Staged.Contribution[EventCatalogue], call: PluginCall):
  def describe: Either[Problems, CatalogueCall.Description] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Describe))(
          Right(
            CatalogueCall.Description(
              value.title,
              value.licence,
              value.citation,
              value.home,
              value.requestIntervalMs,
              value.floorYear,
              value.everyPartEachImport
            )
          )
        )
    )

  def parts(query: CatalogueQuery): Either[Problems, Vector[EventCatalogue.ReadPart]] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Parts))(
          valueQuery(query).map(_ => value.parts(query))
        )
    )

  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Problems, CataloguePage] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Read))(
          valueQuery(query).flatMap(_ => value.read(part, query, http))
        )
    )

  def reread(stored: CatalogueEvent): Either[Problems, Option[CatalogueEvent]] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Reread))(Right(value.reread(stored)))
    )

  def checked(input: CatalogueEvent, present: Year): Either[Problems, CatalogueEvent] =
    describe.flatMap(description =>
      call
        .guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Read))(
          CatalogueCall.checked(input, present, description.floorYear)
        )
        .map(_.record)
    )

  def imported(query: CatalogueQuery, http: Http^, present: Year): CatalogueCall.Report =
    val prepared = for
      description <- describe
      parts <- parts(query)
    yield (description, parts.distinct)
    prepared match
      case Left(problems) =>
        CatalogueCall.Report(Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Some(problems))
      case Right((description, parts)) =>
        val pages = Vector.newBuilder[CatalogueCall.Page]
        val accepted = Vector.newBuilder[CatalogueCall.Accepted]
        val refused = Vector.newBuilder[CatalogueCall.Refused]
        val leftOut = Vector.newBuilder[CatalogueCall.LeftOut]
        @tailrec def readPages(waiting: List[EventCatalogue.ReadPart], seen: Set[EventCatalogue.ReadPart]): Unit =
          waiting match
            case Nil                                  => ()
            case part :: later if seen.contains(part) => readPages(later, seen)
            case part :: later                        =>
              val got = read(part, query, http)
              pages += CatalogueCall.Page(part, got.map(page => CatalogueCall.Events.of(page.events.size)))
              got.toOption.foreach(_.events.foreach { input =>
                val checked = call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Read))(
                  CatalogueCall.checked(input, present, description.floorYear)
                )
                checked match
                  case Left(problems) => refused += CatalogueCall.Refused(part, problems)
                  case Right(record)  =>
                    accepted += record
                    leftOut ++= record.leftOut.map(field => CatalogueCall.LeftOut(part, input.id, field))
              })
              val next = got.toOption.flatMap(_.next).map(page => EventCatalogue.ReadPart.of(page.plain))
              readPages(next.toList ++ later, seen + part)
        readPages(parts.toList, Set.empty)
        CatalogueCall.Report(parts, pages.result(), accepted.result(), refused.result(), leftOut.result(), None)

  private def valueQuery(query: CatalogueQuery): Either[Plugin.Failure, Unit] =
    if query.from.exists(_.plain > query.to.plain) then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("from")))
    else Right(())

object CatalogueCall:
  private enum Historicity(val wire: CatalogueEvent.Historicity):
    case Attested extends Historicity(CatalogueEvent.Historicity("attested"))
    case Inferred extends Historicity(CatalogueEvent.Historicity("inferred"))
    case Contested extends Historicity(CatalogueEvent.Historicity("contested"))
    case Legendary extends Historicity(CatalogueEvent.Historicity("legendary"))
    case Mythic extends Historicity(CatalogueEvent.Historicity("mythic"))

  type Events = Events.T
  object Events extends Plugin.Value[Int]

  final case class Page(part: EventCatalogue.ReadPart, result: Either[Problems, Events])
  final case class Refused(part: EventCatalogue.ReadPart, problems: Problems)
  final case class LeftOut(part: EventCatalogue.ReadPart, id: CatalogueEvent.Id, field: Plugin.Failure.Field)
  final case class Accepted(input: CatalogueEvent, record: CatalogueEvent, leftOut: Vector[Plugin.Failure.Field])
  final case class Report(
      parts: Vector[EventCatalogue.ReadPart],
      pages: Vector[Page],
      accepted: Vector[Accepted],
      refused: Vector[Refused],
      leftOut: Vector[LeftOut],
      failure: Option[Problems]
  )

  private[plugins] def checked(
      input: CatalogueEvent,
      present: Year,
      floor: Option[Year]
  ): Either[Plugin.Failure, Accepted] =
    val points = Vector(input.notBefore, input.beginBy, input.endFrom, input.notAfter).flatten
    val invalid =
      if input.id.plain.trim.isEmpty then Some(Plugin.Failure.Field("id"))
      else if input.label.plain.trim.isEmpty then Some(Plugin.Failure.Field("label"))
      else if !Historicity.values.exists(_.wire == input.historicity) then Some(Plugin.Failure.Field("historicity"))
      else if (points ++ input.central).exists(year => HistoricalYear.fromLong(year.plain.toLong).isLeft) then
        Some(Plugin.Failure.Field("year"))
      else if points.zip(points.drop(1)).exists((first, last) => first.plain > last.plain) then
        Some(Plugin.Failure.Field("dating"))
      else None
    invalid match
      case Some(field) => Left(Plugin.Failure.Invalid(field))
      case None        =>
        val lat = input.lat.filter(value => value.plain.isFinite && value.plain >= -90 && value.plain <= 90)
        val lon = input.lon.filter(value => value.plain.isFinite && value.plain >= -180 && value.plain <= 180)
        val complete = lat.isDefined == lon.isDefined
        val wikidata = input.wikidata.filter(_.plain.matches("Q[1-9][0-9]*"))
        val warnings = Vector(
          Option.when(lat != input.lat)(Plugin.Failure.Field("lat")),
          Option.when(lon != input.lon)(Plugin.Failure.Field("lon")),
          Option.when(!complete)(Plugin.Failure.Field("position")),
          Option.when(wikidata != input.wikidata)(Plugin.Failure.Field("wikidata"))
        ).flatten
        val normalized = input
          .modify(_.id)
          .setTo(CatalogueEvent.Id.of(input.id.plain.trim))
          .modify(_.label)
          .setTo(CatalogueEvent.Label.of(input.label.plain.trim))
          .modify(_.url)
          .setTo(CatalogueEvent.Url.of(input.url.plain.trim))
          .modify(_.kind)
          .setTo(canonical(input.kind, input.label))
          .modify(_.lat)
          .setTo(if complete then lat else None)
          .modify(_.lon)
          .setTo(if complete then lon else None)
          .modify(_.wikidata)
          .setTo(wikidata)
          .modify(_.plusMinus)
          .setTo(input.plusMinus.filter(_.plain >= 0L))
          .modify(_.names)
          .setTo(
            input.names
              .map(name => CatalogueEvent.Names.of(name.plain.trim))
              .filter(name => name.plain.nonEmpty && name.plain != input.label.plain.trim)
              .distinct
          )
          .modify(_.description)
          .setTo(input.description.map(text => CatalogueEvent.Description.of(text.plain.trim)).filter(_.plain.nonEmpty))
          .modify(_.group)
          .setTo(input.group.map(text => CatalogueEvent.Group.of(text.plain.trim)).filter(_.plain.nonEmpty))
        Right(Accepted(input = input, record = dated(normalized, present, floor), warnings))

  private def dated(input: CatalogueEvent, present: Year, floor: Option[Year]): CatalogueEvent =
    val undated = Vector(input.notBefore, input.beginBy, input.endFrom, input.notAfter).forall(_.isEmpty)
    def bounded(value: BigInt): Option[Year] =
      val limited = floor.fold(value)(year => value.max(BigInt(year.plain))).min(BigInt(present.plain))
      Option.when(limited.isValidInt)(Year.of(limited.toInt))
    def shifted(central: Year, margin: BigInt): Option[Year] =
      val astronomical = BigInt(central.plain) + (if central.plain < 0 then 1 else 0) + margin
      bounded(if astronomical <= 0 then astronomical - 1 else astronomical)
    val derived = input.central.filter(_ => undated).fold(input) { central =>
      val margin = BigInt(input.plusMinus.fold(0L)(_.plain))
      val lo = shifted(central, -margin)
      val hi = shifted(central, margin)
      input
        .modify(_.notBefore)
        .setTo(lo)
        .modify(_.beginBy)
        .setTo(Option.when(margin == 0)(hi).flatten)
        .modify(_.endFrom)
        .setTo(Option.when(margin == 0)(lo).flatten)
        .modify(_.notAfter)
        .setTo(hi)
    }
    def bound(year: Option[Year]): Option[Year] = year.flatMap(value => bounded(BigInt(value.plain)))
    derived
      .modify(_.notBefore)
      .setTo(bound(derived.notBefore))
      .modify(_.beginBy)
      .setTo(bound(derived.beginBy))
      .modify(_.endFrom)
      .setTo(bound(derived.endFrom))
      .modify(_.notAfter)
      .setTo(bound(derived.notAfter))

  private def canonical(kind: CatalogueEvent.Kind, label: CatalogueEvent.Label): CatalogueEvent.Kind =
    val normalized = kind.plain.trim.toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", "_")
    val aliases = Map(
      "rebellion" -> "revolt",
      "uprising" -> "revolt",
      "sea_battle" -> "naval_battle",
      "volcanic_eruption" -> "eruption",
      "plague" -> "epidemic",
      "pandemic" -> "epidemic",
      "climate_change" -> "climate_event",
      "climatic_event" -> "climate_event",
      "reign" -> "era",
      "period" -> "era"
    )
    val base = aliases.getOrElse(normalized, if normalized.endsWith("_era") then "era" else normalized)
    val refined = if base != "natural_disaster" then base
    else
      Vector(
        "erupt|volcan" -> "eruption",
        "earthquake|seism|quake" -> "earthquake",
        "tsunami" -> "tsunami",
        "flood|deluge" -> "flood",
        "drought|aridi" -> "drought",
        "kiloyear|climat|cooling|warming" -> "climate_event",
        "plague|epidemic|pandemic|pestilence" -> "epidemic",
        "famine" -> "famine"
      )
        .collectFirst {
          case (pattern, value) if pattern.r.findFirstIn(label.plain.toLowerCase(Locale.ROOT)).isDefined => value
        }
        .getOrElse(base)
    CatalogueEvent.Kind.of(refined)

  final case class Description(
      title: EventCatalogue.Title,
      licence: Licence,
      citation: EventCatalogue.Citation,
      home: EventCatalogue.Home,
      requestIntervalMs: EventCatalogue.RequestIntervalMs,
      floorYear: Option[Year],
      everyPartEachImport: EventCatalogue.EveryPartEachImport
  ) derives CanEqual
