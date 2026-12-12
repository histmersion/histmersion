package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

enum Identifier derives CanEqual:
  case Doi(doi: Work.Doi)
  case Arxiv(id: Work.ArxivId)
  case Named(name: Identifier.Name)

  def resolved: Option[Work.Doi] = this match
    case Doi(doi)  => Some(doi)
    case Arxiv(id) => Some(id.doi)
    case Named(_)  => None

object Identifier:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[Identifier] def of(written: Work.Written): Option[Name] =
      val text: Name = lift.carried(written)
      val raw = unwrap(text)
      Option.when(raw.headOption.exists(_.isLetter) && !raw.exists(_.isWhitespace) && !raw.contains("/"))(text)

    extension (name: Name) def citekey: Option[Citekey] = Citekey.lift.parsed(name).toOption

  enum Purpose derives CanEqual:
    case Lookup, References, Assessment, Citations

  enum Problem extends KernelProblem derives CanEqual:
    case Blank
    case Unrecognised(written: Work.Written)
    case NoDoi(name: Work.Written, purpose: Purpose)
    case Unknown(name: Name)

    def outcome: Outcome = this match
      case Blank | Unrecognised(_) | NoDoi(_, _) => Outcome.Usage
      case Unknown(_)                            => Outcome.NotFound

  def parse(written: Work.Written): Either[Problems, Identifier] =
    written.present match
      case None          => Left(NonEmptyVector.one(Problem.Blank))
      case Some(trimmed) =>
        Work.Doi
          .parsed(trimmed)
          .map(Doi(_))
          .orElse(Work.ArxivId.parsed(trimmed).map(Arxiv(_)))
          .orElse(Name.of(trimmed).map(Named(_)))
          .toRight(NonEmptyVector.one(Problem.Unrecognised(written)))
