package com.histmersion
package pluginhost
import com.histmersion.util.problem.Problem

import com.histmersion.plugin as spi
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.plugin.Year
import com.histmersion.domain.DeepTime
import com.histmersion.plugin.Latitude
import com.histmersion.plugin.Longitude
import com.histmersion.domain.library.Doi
import com.histmersion.domain.catalogue.places.Wikidata
import com.histmersion.plugin.WikidataId
import com.histmersion.plugin.Licence
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Spi, "converts values between the plugin API and the host model")
object SpiValues:

  private def yearOfLong(y: Long): Option[Year] = Option.when(y.isValidInt)(Year(y.toInt))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def year(y: com.histmersion.Year): Year = Year(y.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def year(y: DeepTime.SignedYear): Option[Year] = yearOfLong(y.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def yearBound(y: DeepTime.SignedYear): Year = Year(y.value.max(Int.MinValue).min(Int.MaxValue).toInt)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def period(p: Period): Option[spi.Period] = spi.Period.from(year(p.start), year(p.end)).toOption

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def period(a: DeepTime.SignedYear, b: DeepTime.SignedYear): Option[spi.Period] =
    for
      start <- yearOfLong(a.value.min(b.value))
      end <- yearOfLong(a.value.max(b.value))
      period <- spi.Period.from(start, end).toOption
    yield period

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def latitude(l: Latitude): Option[Latitude] = com.histmersion.Latitude.option(l.value).map(_ => l)
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def longitude(l: Longitude): Option[Longitude] = com.histmersion.Longitude.option(l.value).map(_ => l)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def doi(d: Doi): Option[spi.Doi] = Doi.option(d.value.trim).map(ok => spi.Doi(ok.value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def wikidata(q: Wikidata.Id): Option[WikidataId] =
    Wikidata.Id.option(q.value.trim).map(ok => WikidataId(ok.value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def area(
      minLon: Longitude,
      minLat: Latitude,
      maxLon: Longitude,
      maxLat: Latitude
  ): Option[(Longitude, Latitude, Longitude, Latitude)] =
    for
      w <- longitude(minLon)
      s <- latitude(minLat)
      e <- longitude(maxLon)
      n <- latitude(maxLat)
    yield (w, s, e, n)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def yearOf(y: Year): Either[Problem, com.histmersion.Year] = Right(com.histmersion.Year(y.value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def periodOf(p: spi.Period): Either[Problem, Period] =
    for
      a <- yearOf(p.start)
      b <- yearOf(p.end)
      period <- Period
        .from(if a <= b then a else b, if a <= b then b else a)
        .left
        .map(e => e.message)
    yield period

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def latitudeOf(l: Latitude): Either[Problem, com.histmersion.Latitude] =
    com.histmersion.Latitude
      .checked(l.value)
      .left
      .map(Problem.Invalid.malformed)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def longitudeOf(l: Longitude): Either[Problem, com.histmersion.Longitude] =
    com.histmersion.Longitude
      .checked(l.value)
      .left
      .map(Problem.Invalid.malformed)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def doiOf(d: spi.Doi): Either[Problem, Doi] =
    Doi
      .checked(d.value)
      .left
      .map(Problem.Invalid.malformed)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def wikidataOf(q: WikidataId): Either[Problem, Wikidata.Id] =
    Wikidata.Id
      .checked(q.value)
      .left
      .map(Problem.Invalid.malformed)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def licenceOf(l: Licence): domain.Licence.Id = domain.Licence.Id(l.value)

  def kept[A, B](a: Option[A])(f: A => Either[Problem, B]): (Option[B], Option[Problem]) =
    a.map(f) match
      case Some(Right(ok)) => (Some(ok), None)
      case Some(Left(why)) => (None, Some(why))
      case None            => (None, None)

  def optional[A, B](a: Option[A])(f: A => Either[Problem, B]): Either[Problem, Option[B]] =
    a match
      case None    => Right(None)
      case Some(v) => f(v).map(Some(_))
