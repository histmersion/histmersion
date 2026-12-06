package com.histmersion.plugin.api

trait SourceFetcher:
  def access: SourceFetcher.Access

  def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched

@scala.caps.assumeSafe
object SourceFetcher:
  enum Access derives CanEqual:
    case Open, Subscription, Unauthorised

  final case class Work(
      doi: Option[Work.Doi],
      arxiv: Option[Work.Arxiv],
      pmid: Option[Work.Pmid],
      pmcid: Option[Work.Pmcid],
      archive: Option[Work.Archive],
      isbn: Option[Work.Isbn],
      title: Option[Work.Title],
      authors: Vector[Work.Author],
      year: Option[Work.Year]
  ) derives CanEqual

  object Work:
    type Doi = Doi.T
    object Doi extends Plugin.Value[String]

    type Arxiv = Arxiv.T
    object Arxiv extends Plugin.Value[String]

    type Pmid = Pmid.T
    object Pmid extends Plugin.Value[String]

    type Pmcid = Pmcid.T
    object Pmcid extends Plugin.Value[String]

    type Archive = Archive.T
    object Archive extends Plugin.Value[String]

    type Isbn = Isbn.T
    object Isbn extends Plugin.Value[String]

    type Title = Title.T
    object Title extends Plugin.Value[String]

    type Author = Author.T
    object Author extends Plugin.Value[String]

    type Year = Year.T
    object Year extends Plugin.Value[Int]

  trait Context:
    def log: Log

  enum Fetched derives CanEqual:
    case Found(file: File)
    case Miss(absence: Absence, failure: Plugin.Failure)
    case Refused(refusal: Refusal, failure: Plugin.Failure)

  enum Absence derives CanEqual:
    case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured

  enum Refusal derives CanEqual:
    case BotChallenge, LendingOnly, NoEntitlement, LicenceForbids

  final case class File(
      source: File.Source,
      url: Option[File.Url],
      bytes: File.Bytes,
      extension: File.Extension,
      licence: Option[File.Licence]
  )

  object File:
    type Source = Source.T
    object Source extends Plugin.Value[String]

    type Url = Url.T
    object Url extends Plugin.Value[String]

    type Bytes = Bytes.T
    object Bytes extends Plugin.Value[IArray[Byte]]

    type Extension = Extension.T
    object Extension extends Plugin.Value[String]

    type Licence = Licence.T
    object Licence extends Plugin.Value[String]
