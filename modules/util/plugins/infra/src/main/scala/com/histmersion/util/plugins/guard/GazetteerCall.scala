package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import domain.kernel.time.Year as HistoricalYear
import plugin.api.{GazetteerOpenSide, GazetteerPlace, GazetteerRights, GazetteerSource, Http, Json, Period, Plugin}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.PluginGeneration.*

import hearth.kindlings.optics.syntax.*

final class GazetteerCall private[guard] (gazetteer: Staged.Contribution[GazetteerSource], call: PluginCall):
  def describe: Either[Problems, GazetteerCall.Description] =
    gazetteer.lend([C^] =>
      (value: GazetteerSource^{C}) =>
        call.guarded(ProviderCalled.Operation.gazetteer(ProviderCalled.Gazetteer.Describe))(
          Right(GazetteerCall.Description(value.title, value.description, value.rights))
        )
    )

  def fetch(http: Http^): Either[Problems, Vector[GazetteerPlace]] =
    gazetteer.lend([C^] =>
      (value: GazetteerSource^{C}) =>
        call.guarded(ProviderCalled.Operation.gazetteer(ProviderCalled.Gazetteer.Fetch))(value.fetch(http))
    )

  def read(http: Http^): GazetteerCall.Report =
    val fetched = for
      description <- describe
      places <- fetch(http)
    yield places.map { place =>
      call.guarded(ProviderCalled.Operation.gazetteer(ProviderCalled.Gazetteer.Fetch))(
        GazetteerCall.checked(place, description.rights.credit)
      )
    }
    fetched match
      case Left(problems) => GazetteerCall.Report(Vector.empty, Vector.empty, Some(problems))
      case Right(places)  =>
        GazetteerCall.Report(
          places.collect { case Right(place) => place },
          places.collect { case Left(problems) => problems },
          None
        )

object GazetteerCall:
  final case class Report(
      accepted: Vector[GazetteerPlace],
      refused: Vector[Problems],
      failure: Option[Problems]
  )

  private[plugins] def checked(
      place: GazetteerPlace,
      credit: GazetteerRights.Credit
  ): Either[Plugin.Failure, GazetteerPlace] =
    for
      _ <- nonblank(place.id.plain, Plugin.Failure.Field("id"))
      _ <- nonblank(place.kind.plain, Plugin.Failure.Field("kind"))
      _ <- json(place.geometry.map(_.plain), Plugin.Failure.Field("geometry"))
      _ <- json(place.properties.map(_.plain), Plugin.Failure.Field("properties"))
      _ <- period(place.period, place.open)
      _ <- place.names.iterator
        .map(name => period(name.period, name.open))
        .collectFirst { case Left(why) => why }
        .toLeft(())
      _ <- place.relations.iterator
        .map { relation =>
          for
            _ <- nonblank(relation.childId.plain, Plugin.Failure.Field("childId"))
            _ <- nonblank(relation.parentId.plain, Plugin.Failure.Field("parentId"))
            _ <- nonblank(relation.kind.plain, Plugin.Failure.Field("kind"))
            _ <- period(relation.period, relation.open)
          yield ()
        }
        .collectFirst { case Left(why) => why }
        .toLeft(())
    yield place
      .modify(_.source)
      .setTo(
        place.source.orElse(
          Option.when(credit.plain.trim.nonEmpty)(GazetteerPlace.Source.of(credit.plain.trim))
        )
      )

  private def nonblank(text: String, field: Plugin.Failure.Field): Either[Plugin.Failure, Unit] =
    Either.cond(text.trim.nonEmpty, (), Plugin.Failure.Invalid(field))

  private def json(text: Option[String], field: Plugin.Failure.Field): Either[Plugin.Failure, Unit] =
    text match
      case None        => Right(())
      case Some(value) =>
        Json
          .parse(value)
          .flatMap(parsed => Either.cond(parsed.asObject.isDefined, (), Plugin.Failure.Invalid(field)))
          .left
          .map(_ => Plugin.Failure.Invalid(field))

  private def period(value: Option[Period], open: Option[GazetteerOpenSide]): Either[Plugin.Failure, Unit] =
    val valid = value match
      case None       => open.isEmpty
      case Some(span) =>
        HistoricalYear.fromLong(span.start.plain.toLong).isRight && HistoricalYear
          .fromLong(span.end.plain.toLong)
          .isRight
    Either.cond(valid, (), Plugin.Failure.Invalid(Plugin.Failure.Field("period")))

  final case class Description(
      title: GazetteerSource.Title,
      description: GazetteerSource.Description,
      rights: GazetteerRights
  ) derives CanEqual
