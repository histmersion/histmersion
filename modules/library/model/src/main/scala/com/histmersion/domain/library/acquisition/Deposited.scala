package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Deposited(
    title: Option[Work.Title],
    authors: Vector[Work.Author],
    year: Option[Year],
    doi: Option[Work.Doi],
    raw: Option[Deposited.Raw]
)

object Deposited:
  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]:
    def cut(written: Work.Written, length: Length): Raw = carry(written.text.take(Length.chars(length)))

  type Length = Length.T
  object Length extends Newtype[Int, Pure]:
    private[acquisition] def chars(length: Length): Int = unwrap(length)

  enum Backend derives CanEqual:
    case Crossref, Openalex

  final case class Listed(backend: Backend, references: Vector[Deposited])

  final case class Resolved(reference: Deposited, citekey: Option[Citekey])

  def resolved(references: Vector[Deposited], byDoi: Map[Work.Doi, Citekey], citekeys: Set[Citekey]): Vector[Resolved] =
    references.map { reference =>
      val guesses = Work.Proposal.candidates(reference.authors, reference.year, reference.title)
      val byKey = guesses.find(citekeys.contains)
      val byPrefix = guesses.iterator
        .map { guess =>
          val hits = citekeys.filter(_.prefixedBy(guess))
          Option.when(hits.size == 1)(hits.head)
        }
        .collectFirst { case Some(citekey) => citekey }
      Resolved(reference, reference.doi.flatMap(byDoi.get).orElse(byKey).orElse(byPrefix))
    }
