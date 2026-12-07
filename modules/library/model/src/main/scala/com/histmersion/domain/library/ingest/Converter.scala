package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.sources.Body
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import scala.caps.SharedCapability
import hearth.kindlings.optics.syntax.*
import com.histmersion.util.http.Url as HttpUrl

trait Converter extends SharedCapability:
  def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document]

object Converter:
  enum Quality derives CanEqual:
    case Fast, High

  final case class Document(body: Body.Text, pages: Pages, images: Images)
  type Pages = Pages.T
  object Pages extends Newtype[Int, Pure]
  type Images = Images.T
  object Images extends Newtype[Int, Pure]

  final case class Settings(
      url: Url,
      timeoutSeconds: Seconds,
      secondsPerPage: Seconds,
      secondsPerPageQuality: Seconds,
      secondsPerScannedPage: Seconds,
      dpi: Dpi,
      maxImagePx: Pixels
  ):
    def at(address: HttpUrl): Settings = this.modify(_.url).setTo(Url.lift.carried(address))
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Positive]
  type Dpi = Dpi.T
  object Dpi extends Newtype[Int, Positive]
  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Positive]

  enum Problem extends KernelProblem derives CanEqual:
    case Refused
    case Unreadable
    case OriginalMissing
    def outcome: Outcome = Outcome.Unavailable
