package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.problem.Problems
import domain.library.sources.Source
import util.nonempty.NonEmptyVector

final class EventSources(goals: Search.Goals):
  def asked(filter: Event.Query.Filter, scope: Place.Scope): Either[Problems, Option[EventSources.Asked]] =
    EventSources
      .filterOf(filter)
      .flatMap(_.narrowing match
        case None          => Right(None)
        case Some(sources) =>
          goals
            .restriction(sources.goal)
            .map(linked => Some(EventSources.Asked(sources, EventSources.scopeOf(filter, scope, linked)))))

object EventSources:
  final case class Asked(filter: Filter, scope: Search.Scope)

  def filterOf(asked: Event.Query.Filter): Either[Problems, Filter] =
    for
      statuses <- statusesOf(asked.statuses)
      box <- asked.box.fold[Either[Problems, Option[Filter.Box]]](Right(None))(area => boxOf(area).map(Some(_)))
    yield Filter.normalised(
      Filter(
        words = asked.q.map(Filter.Words.lift.carried(_)).flatMap(Filter.Words.trimmed),
        title = None,
        tags = asked.tags.map(Filter.Tag.lift.carried(_)).flatMap(Filter.Tag.listed),
        authors = asked.authors.map(Filter.AuthorPart.lift.carried(_)).flatMap(Filter.AuthorPart.listed),
        places = asked.places.map(Filter.PlaceWord.lift.carried(_)).flatMap(Filter.PlaceWord.listed),
        topics = asked.topics.map(Filter.Topic.lift.carried(_)).flatMap(Filter.Topic.listed),
        statuses = statuses,
        years = Filter.Bounds(lower = asked.published.from, upper = asked.published.to),
        span = Filter.Bounds.open,
        box = box,
        goal = asked.goal.map(Filter.Goal.lift.carried(_)).flatMap(Filter.Goal.trimmed),
        sort = Filter.Sort.Relevance
      )
    )

  def scopeOf(asked: Event.Query.Filter, scope: Place.Scope, linked: Search.Linked): Search.Scope =
    Search.Scope(
      places = asked.places
        .map(Filter.PlaceWord.lift.carried(_))
        .flatMap(Filter.PlaceWord.listed)
        .flatMap { word =>
          scope.within(Place.Id.lift.carried(word)) match
            case Some(ids) =>
              val label = scope.labelOf(Place.Id.lift.carried(word)).getOrElse(Place.Label.lift.carried(word))
              Some(word -> Search.Reach.Within(label = label, ids = ids))
            case None =>
              asked.namedPlaces
                .get(Place.Name.Value.lift.carried(word))
                .filter(_.nonEmpty)
                .map(ids => word -> Search.Reach.Named(ids))
        }
        .toMap,
      linked = linked
    )

  private def statusesOf(
      asked: Vector[Event.Query.Filter.Status]
  ): Either[Problems, Vector[Source.Status]] =
    val words = asked.map(Filter.StatusWord.lift.carried(_)).flatMap(Filter.StatusWord.listed)
    val unknown = words.filter(word => Filter.StatusWord.status(word).isEmpty)
    NonEmptyVector
      .from(unknown)
      .fold[Either[Problems, Vector[Source.Status]]](
        Right(words.flatMap(Filter.StatusWord.status))
      )(refused =>
        Left(
          refused.map(word =>
            Event.Problem.UnknownStatus(
              Event.Malformed.lift.carried(word),
              Filter.StatusWord.known.map(Event.Malformed.lift.carried(_))
            )
          )
        )
      )

  private def boxOf(area: Event.Query.Area): Either[Problems, Filter.Box] =
    val box = for
      west <- Longitude.lift.parsed(area.minLon).toOption
      south <- Latitude.lift.parsed(area.minLat).toOption
      east <- Longitude.lift.parsed(area.maxLon).toOption
      north <- Latitude.lift.parsed(area.maxLat).toOption
    yield Filter.Box(west = west, south = south, east = east, north = north)
    box.toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))
