package com.histmersion
package plugins.events

import plugin.api.{EventCatalogue, Http, Plugin, Settings, SiteTypeRefiner, WikidataId}
import upstreams.wikidata.{SiteKinds, WikidataEntities, WikidataStatement}

import scala.annotation.tailrec

final class SiteRefinement(
    api: Settings.Text,
    maxlag: Settings.Number,
    batch: Settings.Number,
    depth: Settings.Number,
    interval: Settings.Number
) extends SiteTypeRefiner:
  def requestIntervalMs: EventCatalogue.RequestIntervalMs = EventCatalogue.RequestIntervalMs.of(interval.plain.toInt)
  def refine(sites: Vector[SiteTypeRefiner.Site], http: Http^): Either[Plugin.Failure, Vector[SiteTypeRefiner.Result]] =
    def claims(
        ids: Vector[WikidataId],
        property: WikidataStatement.Property
    ): Either[Plugin.Failure, Map[WikidataId, Vector[WikidataId]]] =
      @tailrec def read(
          rest: List[Vector[WikidataId]],
          found: Map[WikidataId, Vector[WikidataId]]
      ): Either[Plugin.Failure, Map[WikidataId, Vector[WikidataId]]] = rest match
        case Nil           => Right(found)
        case group :: tail =>
          val result = for
            answer <- http.get(
              WikidataEntities.url(
                WikidataEntities.Api.of(api.plain),
                group,
                WikidataEntities.Maxlag.of(maxlag.plain.toInt)
              ),
              Vector.empty
            )
            parsed <- WikidataEntities.claims(answer.body, property)
          yield parsed
          result match
            case Left(failure) => Left(failure)
            case Right(parsed) => read(tail, found ++ parsed)
      read(ids.distinct.grouped(batch.plain.toInt).toList, Map.empty)

    @tailrec def ancestors(
        left: Int,
        frontier: Vector[WikidataId],
        seen: Set[WikidataId],
        graph: Map[WikidataId, Vector[WikidataId]]
    ): Either[Plugin.Failure, Map[WikidataId, Vector[WikidataId]]] =
      val ask = frontier.filterNot(id => seen(id) || SiteKinds.classes.contains(id)).distinct
      if left <= 0 || ask.isEmpty then Right(graph)
      else
        claims(ask, WikidataStatement.Property("P279")) match
          case Left(failure) => Left(failure)
          case Right(parsed) =>
            ancestors(left - 1, parsed.valuesIterator.flatten.toVector, seen ++ ask, graph ++ parsed)

    def supers(own: Vector[WikidataId], graph: Map[WikidataId, Vector[WikidataId]]): Vector[WikidataId] =
      @tailrec def walk(left: Int, frontier: Vector[WikidataId], found: Vector[WikidataId]): Vector[WikidataId] =
        if left <= 0 || frontier.isEmpty then found
        else
          val next = frontier
            .filterNot(SiteKinds.classes.contains)
            .flatMap(id => graph.getOrElse(id, Vector.empty))
            .distinct
            .filterNot(found.contains)
          walk(left - 1, frontier = next, found = found ++ next)
      walk(depth.plain.toInt, frontier = own, found = Vector.empty)

    for
      own <- claims(sites.map(_.item), WikidataStatement.Property("P31"))
      graph <- ancestors(depth.plain.toInt, own.valuesIterator.flatten.toVector, Set.empty, Map.empty)
    yield sites.flatMap { site =>
      own
        .get(site.item)
        .map(classes =>
          SiteTypeRefiner.Result(
            site.item,
            SiteKinds.choose(own = classes, supers = supers(classes, graph), imported = site.imported)
          )
        )
    }
