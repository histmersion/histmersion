package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** One way of getting a copy of a work: the host's acquisition chain asks its fetchers in the order of
  * `histmersion.acquire.chain`, stopping at the first that answers [[SourceFetcher.Fetched.Found]], each call through
  * the host's guard and within its time budget. A fetcher answers its absences and refusals as values and never throws
  * to say them.
  */
trait SourceFetcher:
  /** What a found copy is: an open copy, one behind the user's own subscription, or one taken without the
    * rights-holder's leave. The chain skips `Unauthorised` fetchers unless the user allowed them, and always on the
    * legal-only path.
    */
  def access: SourceFetcher.Access

  def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context}

object SourceFetcher:
  enum Access derives CanEqual:
    case Open, Subscription, Unauthorised

  /** What the host knows of the work: its identifiers, and the catalogue data a fetcher that searches by title may
    * match against. Any field may be missing; a fetcher that needs one it lacks answers `Miss(NoIdentifier, …)`.
    * `format` is the kind of copy the person asked for (`pdf`, `epub`), when they asked for one: a fetcher that holds
    * several tries that one first; none is a preference for no kind.
    */
  final case class Work(
      doi: Option[Work.Doi],
      arxiv: Option[Work.Arxiv],
      pmid: Option[Work.Pmid],
      pmcid: Option[Work.Pmcid],
      archive: Option[Work.Archive],
      isbn: Option[Work.Isbn],
      title: Option[Work.Title],
      authors: Vector[Work.Author],
      year: Option[Work.Year],
      format: Option[Work.Format] = None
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

    /** A signed year: negative before the common era. */
    type Year = Year.T
    object Year extends Plugin.Value[Int]

    /** A file kind without the dot, in lower case, as [[File.Extension]] spells it. */
    type Format = Format.T
    object Format extends Plugin.Value[String]

  /** What the host lends one fetch: its log, with the fetcher's id on every line, and its shared upstream budgets. */
  trait Context extends SharedCapability:
    def log: Log^{this}

    def registered: Set[Plugin.Info.Id]

    def memo: Memo^{this}

    def pages: Pages^{this}

    /** The host's upstream budgets, shared across fetches and candidate searches. A missing budget refuses every
      * reservation. The plugin asks the lender for its upstream before making metered requests.
      */
    def budgets: UpstreamBudget.Lender^{this}

  trait Memo extends SharedCapability:
    def apply(url: Http.Url)(load: => Either[Plugin.Failure, Http.Answer]): Either[Plugin.Failure, Http.Answer]

  final case class Page(url: Http.Url, answer: Http.Answer)

  trait Pages extends SharedCapability:
    def read(url: Http.Url): Either[Plugin.Failure, Page]

  object Pages:
    def withheld: Pages = new Pages:
      def read(url: Http.Url): Either[Plugin.Failure, Page] =
        Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))

  /** A fetch's answer. `Miss` says the copy is not to be had here, `Refused` that it is but may not be taken; both
    * carry the failure behind them, which the host reports and the chain weighs when no fetcher finds the work.
    */
  enum Fetched derives CanEqual:
    case Found(file: File)
    case Miss(absence: Absence, failure: Plugin.Failure)
    case Refused(refusal: Refusal, failure: Plugin.Failure)

    /** The copy is on the open web, on a host the plugin's grants need not name: the host downloads it itself, trying
      * `copies` in order and stopping at the first that is a copy, only over https from a public address, within its
      * size limit, each redirect judged the same way. The plugin never reads those bytes. No copies is a
      * `Miss(NotHeld, NotFound)`.
      */
    case Elsewhere(copies: Vector[Copy])
    case AfterCopies(copies: Vector[Copy], fallback: Fallback^)

  trait Fallback:
    def fetch(context: Context^): Fetched^{this, context}

  /** Where the host may download a copy, `source` and `licence` as in [[File]]; a copy whose `extension` is `pdf` and
    * whose bytes are not a PDF is no copy.
    */
  final case class Copy(
      source: File.Source,
      url: File.Url,
      extension: File.Extension,
      licence: Option[File.Licence],
      md5: Option[Copy.Md5] = None
  )

  object Copy:
    type Md5 = Md5.T
    object Md5 extends Plugin.Value[String]

  enum Absence derives CanEqual:
    case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured

  enum Refusal derives CanEqual:
    case BotChallenge, LendingOnly, NoEntitlement, LicenceForbids

  object Refusal:
    /** The refusal an HTTP failure stands for: an upstream that asked for credentials or payment
      * ([[Plugin.Failure.Denial]] `Unauthorized`, `PaymentRequired`) is `NoEntitlement`; a forbidden request, a bot
      * challenge and any other refusal are `BotChallenge`.
      */
    def of(failure: Plugin.Failure): Refusal = Plugin.Failure.Denial.of(failure) match
      case Some(Plugin.Failure.Denial.Unauthorized | Plugin.Failure.Denial.PaymentRequired) => NoEntitlement
      case Some(Plugin.Failure.Denial.Forbidden | Plugin.Failure.Denial.Challenged) | None  => BotChallenge

  /** A found copy. `source` names where it came from for the record (`arxiv`, `pmc`), `url` where it was read, and
    * `extension` its kind (`pdf`, `epub`) without the dot.
    */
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

    /** The licence the upstream names for the copy, as the upstream spells it (`CC-BY-4.0`, a URL). */
    type Licence = Licence.T
    object Licence extends Plugin.Value[String]
