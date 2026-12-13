package com.histmersion
package domain.media.assets

import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

final case class Asset(
    uid: Id[Asset],
    revision: Revision[Asset],
    origin: Asset.Origin,
    figure: NewFigure,
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    rights: Rights,
    period: Asset.Period,
    geometry: Option[Asset.Geometry],
    thumbnail: Option[NewFigure],
    retrieved: Option[Asset.Retrieved]
)

object Asset:
  enum Origin derives CanEqual:
    case Source(source: Asset.Source)
    case Provider(provider: Asset.Provider, key: Key, page: Option[Url], original: Option[Url])

  enum Kind derives CanEqual:
    case Figure, Photo, Map, Plan, Scan

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]

  type Retrieved = Retrieved.T
  object Retrieved extends Newtype[Instant, Pure]

  final case class Period private (start: Option[Year], end: Option[Year]) derives CanEqual

  object Period:
    def from(start: Option[Year], end: Option[Year]): Either[Problem, Period] =
      if start.exists(a => end.exists(a.follows)) then Left(Problem.InvertedPeriod)
      else Right(new Period(start, end))

    def open: Period = new Period(None, None)

  enum Problem extends KernelProblem derives CanEqual:
    case InvertedPeriod
    def outcome: Outcome = Outcome.Usage
