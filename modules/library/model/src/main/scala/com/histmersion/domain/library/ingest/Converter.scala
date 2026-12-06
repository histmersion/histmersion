package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.sources.Body
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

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

  enum Problem extends KernelProblem derives CanEqual:
    case Refused
    case Unreadable
    case OriginalMissing
    def outcome: Outcome = Outcome.Unavailable
