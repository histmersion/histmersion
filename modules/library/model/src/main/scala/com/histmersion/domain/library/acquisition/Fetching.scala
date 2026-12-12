package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.ingest.Upload
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

trait Fetching extends SharedCapability:
  def generation: Attempt.Generation
  def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched

object Fetching:
  enum Path derives CanEqual:
    case LegalOnly, AnyAllowed

  final case class Wanted(
      doi: Option[Work.Doi],
      arxiv: Option[Work.ArxivId],
      title: Option[Work.Title],
      authors: Vector[Work.Author],
      year: Option[Year]
  )

  object Wanted:
    def of(doi: Option[Work.Doi], arxiv: Option[Work.ArxivId], work: Option[Work]): Wanted =
      Wanted(
        doi = doi,
        arxiv = arxiv.orElse(work.flatMap(_.arxiv)),
        title = work.flatMap(_.title),
        authors = work.fold(Vector.empty[Work.Author])(_.authors),
        year = work.flatMap(_.year)
      )

  enum Fetched derives CanEqual:
    case Found(copy: Copy)
    case Missing(answers: Vector[Answer])

  final case class Copy(
      source: Source,
      url: Option[Work.Url],
      bytes: Upload.Bytes,
      extension: Upload.Extension,
      licence: Option[Work.Licence]
  ):
    def upload: Upload = Upload(Upload.Name.paper(extension), bytes)
    def host: Option[Host] = url.flatMap(Host.of)

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Fetcher = Fetcher.T
  object Fetcher extends Newtype[String, Pure]

  type Host = Host.T
  object Host extends Newtype[String, Pure]:
    def of(url: Work.Url): Option[Host] =
      val written: Host = lift.carried(url)
      val text = unwrap(written)
      val rest = text.indexOf("://") match
        case -1    => None
        case found => Some(text.drop(found + 3))
      rest
        .map(_.takeWhile(character => character != '/' && character != '?' && character != '#'))
        .map(authority => authority.drop(authority.lastIndexOf('@') + 1))
        .map(authority =>
          if authority.startsWith("[") then authority.takeWhile(_ != ']') + "]"
          else authority.takeWhile(_ != ':')
        )
        .filter(_.nonEmpty)
        .map(carry)

  type Field = Field.T
  object Field extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  final case class Answer(fetcher: Fetcher, said: Said)

  enum Said derives CanEqual:
    case Missed(absence: Absence, failure: Failure)
    case Refused(refusal: Refusal, failure: Failure)
    case Withheld
    case Failed

  enum Absence derives CanEqual:
    case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured

  enum Refusal derives CanEqual:
    case BotChallenge, LendingOnly, NoEntitlement, LicenceForbids

  enum Failure derives CanEqual:
    case Unreachable
    case RateLimited
    case Refused(reason: Reason)
    case NotFound
    case Invalid(field: Field)
    case Broken
