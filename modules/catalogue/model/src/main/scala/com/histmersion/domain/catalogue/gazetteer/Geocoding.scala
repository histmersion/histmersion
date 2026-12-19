package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.gazetteer.Geocode.{Attempt, Candidate, KindHint, Resolution}
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec
import scala.util.matching.Regex

object Geocoding:
  private def Pair = """(-?[0-9]+(?:\.[0-9]+)?)[\s,]+(-?[0-9]+(?:\.[0-9]+)?)""".r

  private def coordinates(found: Regex.Match): Option[(Double, Double)] =
    for
      first <- Option(found.group(1))
      second <- Option(found.group(2))
    yield (first.toDouble, second.toDouble)

  private def overlaps(a: String, b: String): Boolean =
    def box(text: String): Option[(Double, Double, Double, Double)] =
      val pts: Vector[(Double, Double)] =
        Pair.findAllMatchIn(text).flatMap(coordinates).toVector
      if pts.isEmpty then None
      else
        val xs = pts.map(_._1)
        val ys = pts.map(_._2)
        Some((xs.min, ys.min, xs.max, ys.max))
    (box(a), box(b)) match
      case (Some((ax0, ay0, ax1, ay1)), Some((bx0, by0, bx1, by1))) =>
        ax0 <= bx1 && bx0 <= ax1 && ay0 <= by1 && by0 <= ay1
      case _ => false
  def resolve(
      repository: GazetteerService.Repository,
      name: Attempt.Name,
      hint: KindHint,
      at: Option[Place.Period],
      placeholderMin: Geocode.PlaceholderMin
  )(using ReadTx): Either[Problems, Option[Resolution]] =
    Right(remembering(repository, Remembered.empty, name, hint, at, placeholderMin).resolution)

  final case class Remembered(candidates: Map[(Geocode.Key, Option[Place.Id]), Vector[Candidate]])

  object Remembered:
    def empty: Remembered = Remembered(Map.empty)

    def prefetched(
        repository: GazetteerService.Repository,
        asked: Vector[(Attempt.Name, Option[Place.Period])],
        min: Geocode.PlaceholderMin
    )(using ReadTx): Either[Problems, Remembered] =
      val attempts = asked.flatMap(named => Geocode.attempts(named._1).map(_ -> named._2))
      val keys = attempts.flatMap(attempt =>
        attempt._1.key +: attempt._1.within.map(in => Geocode.key(Attempt.Within.rawOf(in))).toVector
      )
      for
        plain <- repository.geocodeCandidatesOf(keys.toSet)
        pairs = attempts.flatMap(attempt =>
          attempt._1.within.toVector.flatMap { in =>
            val around = plain
              .getOrElse(Geocode.key(Attempt.Within.rawOf(in)), Vector.empty)
              .toList
              .filter(c => Geocode.Candidate.Dimension.rawOf(c.dimension) == 2)
            Geocode.rank(around, KindHint.Region, attempt._2, min).headOption.map(w => (attempt._1.key, w.id))
          }
        )
        inside <- repository.geocodeCandidatesWithin(pairs.toSet)
      yield
        val unbounded = plain.foldLeft(Map.empty[(Geocode.Key, Option[Place.Id]), Vector[Candidate]])((known, pair) =>
          known.updated((pair._1, None), pair._2)
        )
        Remembered(inside.foldLeft(unbounded)((known, pair) => known.updated((pair._1._1, Some(pair._1._2)), pair._2)))

  final case class Resolved(resolution: Option[Resolution], remembered: Remembered)

  def remembering(
      repository: GazetteerService.Repository,
      remembered: Remembered,
      name: Attempt.Name,
      hint: KindHint,
      at: Option[Place.Period],
      min: Geocode.PlaceholderMin
  )(using ReadTx): Resolved =
    val asked = Resolution.Asked.lifted(Attempt.Name.rawOf(name).trim)
    @tailrec def loop(attempts: List[Attempt], known: Remembered): Resolved = attempts match
      case Nil       => Resolved(None, known)
      case a :: rest =>
        val h = if a.approx.exists(_.isOnlyWithin) then KindHint.Region else hint
        val picked = chosen(repository, asked, a, h, at, min, known)
        picked.resolution match
          case Some(found) => Resolved(toward(repository, found, a), picked.remembered)
          case None        => loop(rest, picked.remembered)
    loop(Geocode.attempts(name).toList, remembered)

  private def candidatesOf(
      repository: GazetteerService.Repository,
      key: Geocode.Key,
      within: Option[Place.Id],
      known: Remembered
  )(using ReadTx): (Vector[Candidate], Remembered) =
    known.candidates.get((key, within)) match
      case Some(found) => (found, known)
      case None        =>
        val found = repository.geocodeCandidates(key, within).getOrElse(Vector.empty)
        (found, Remembered(known.candidates.updated((key, within), found)))

  private def toward(repository: GazetteerService.Repository, r: Resolution, a: Attempt)(using
      ReadTx
  ): Option[Resolution] =
    a.approx
      .collectFirst { case Geocode.Approximation.Qualifier(d) => d }
      .flatMap(Geocode.compassBox) match
      case None                       => Some(r)
      case Some((fx0, fy0, fx1, fy1)) =>
        repository
          .geocodeToward(r.placeId, box = (fx0, fy0, fx1, fy1))
          .toOption
          .flatten
          .fold[Option[Resolution]](Some(r))((lon, lat) => Some(r.modify(_.lon).setTo(lon).modify(_.lat).setTo(lat)))

  private def chosen(
      repository: GazetteerService.Repository,
      asked: Resolution.Asked,
      a: Attempt,
      h: KindHint,
      at: Option[Place.Period],
      min: Geocode.PlaceholderMin,
      known: Remembered
  )(using ReadTx): Resolved =
    a.within match
      case None =>
        val (found, next) = candidatesOf(repository, a.key, None, known)
        Resolved(Geocode.choose(asked, a, Geocode.rank(found.toList, h, at, min), min), next)
      case Some(in) =>
        val (around, next) = candidatesOf(repository, Geocode.key(Attempt.Within.rawOf(in)), None, known)
        val within = around.toList.filter(c => Geocode.Candidate.Dimension.rawOf(c.dimension) == 2)
        Geocode.rank(within, KindHint.Region, at, min).headOption match
          case None    => Resolved(None, next)
          case Some(w) =>
            val (found, last) = candidatesOf(repository, a.key, Some(w.id), next)
            Resolved(Geocode.choose(asked, a, Geocode.rank(found.toList, h, at, min), min), last)

  def inMemoryResolve(
      state: CatalogueState,
      name: Attempt.Name,
      hint: KindHint,
      at: Option[Place.Period],
      placeholderMin: Geocode.PlaceholderMin
  ): Option[Resolution] =
    def candidates(key: Geocode.Key, within: Option[Place.Id]): Vector[Candidate] =
      val wanted = Geocode.Key.rawOf(key)
      if wanted.isEmpty then Vector.empty
      else
        val byLabel =
          state.places.values.filter(p => Geocode.Key.rawOf(Geocode.key(Place.Label.rawOf(p.label))) == wanted)
        val byName = state.names.filter(n => Geocode.Key.rawOf(Geocode.key(Place.Name.Value.rawOf(n.name))) == wanted)
        val places = (byLabel.map(p => p.id -> true).toList ++ byName.map(n => n.placeId -> false).toList).distinct
        places.toVector.flatMap { case (id, byLabelHit) =>
          state.places.get(id).flatMap { p =>
            val geom = p.geometry.filter(g =>
              within.forall(w =>
                state.places
                  .get(w)
                  .exists(wp =>
                    wp.geometry.exists(wg => overlaps(a = Place.Geometry.rawOf(wg), b = Place.Geometry.rawOf(g)))
                  )
              )
            )
            geom.map { g =>
              val pts: Vector[(Double, Double)] =
                Pair
                  .findAllMatchIn(Place.Geometry.rawOf(g))
                  .flatMap(coordinates)
                  .toVector
              val (lon, lat) = pts.headOption.getOrElse((0.0, 0.0))
              val dimension = if Place.Geometry.rawOf(g).contains("Polygon") then 2 else 0
              val area = if dimension == 2 then pts.map(p => p._1 * p._2).sum(using Numeric.DoubleIsFractional) else 0.0
              val shared = state.places.values
                .count(q => q.geometry.exists(g2 => Place.Geometry.rawOf(g2) == Place.Geometry.rawOf(g)))
              Candidate(
                id = p.id,
                label = p.label,
                kind = Candidate.Kind.lifted(Place.Kind.rawOf(p.kind)),
                byLabel = if byLabelHit then Candidate.ByLabel.ByLabel else Candidate.ByLabel.ByPosition,
                from = p.period.start,
                to = p.period.end,
                dimension = Candidate.Dimension.lifted(dimension),
                area = Candidate.Area.lifted(area),
                shared = Geocode.Approximation.Rough.Places.lifted(shared),
                lon = Place.Lon.lifted(lon),
                lat = Place.Lat.lifted(lat),
                tier = Geocode.tierOf(p.importSource),
                gridCell = Candidate.GridCell.Exact
              )
            }
          }
        }
    Geocode
      .attempts(name)
      .iterator
      .flatMap { a =>
        val h = if a.approx.exists(_.isOnlyWithin) then KindHint.Region else hint
        a.within match
          case None =>
            Geocode.choose(
              Resolution.Asked.lifted(Attempt.Name.rawOf(name).trim),
              a,
              Geocode.rank(candidates(a.key, None).toList, h, at, placeholderMin),
              placeholderMin
            )
          case Some(in) =>
            val withinCandidates = candidates(Geocode.key(Attempt.Within.rawOf(in)), None)
              .filter(c => Geocode.Candidate.Dimension.rawOf(c.dimension) == 2)
            Geocode.rank(withinCandidates.toList, KindHint.Region, at, placeholderMin).headOption.flatMap { w =>
              Geocode.choose(
                Resolution.Asked.lifted(Attempt.Name.rawOf(name).trim),
                a,
                Geocode.rank(candidates(a.key, Some(w.id)).toList, h, at, placeholderMin),
                placeholderMin
              )
            }
      }
      .nextOption()
