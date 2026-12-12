package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

trait Scholarly extends SharedCapability:
  def search(asked: Scholarly.Search): Either[Problems, Vector[Work]]
  def work(doi: Work.Doi): Either[Problems, Work]
  def references(doi: Work.Doi): Either[Problems, Reference.Listed]
  def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]]
  def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed]
  def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article]
  def retractions(): Either[Problems, Retraction.Csv]

object Scholarly:
  type Query = Query.T
  object Query extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def within(asked: Option[Limit], fallback: Limit, largest: Limit): Limit =
      carry(unwrap(asked.getOrElse(fallback)).max(1).min(unwrap(largest)))
    extension (limit: Limit) private[acquisition] def count: Int = unwrap(limit)

  enum Sort derives CanEqual:
    case Relevance, Cited

  object Sort:
    type Word = Word.T
    object Word extends Newtype[String, Pure]:
      def sort(word: Word): Sort = if unwrap(word).trim.equalsIgnoreCase("cited") then Sort.Cited else Sort.Relevance

  final case class Search(query: Query, since: Year, sort: Sort, limit: Limit)

  enum Upstream derives CanEqual:
    case Openalex, Crossref, SemanticScholar, Wikipedia, RetractionWatch

  type Address = Address.T
  object Address extends Newtype[String, Pure]

  type Contact = Contact.T
  object Contact extends Newtype[String, Pure]:
    def present(contact: Contact): Option[Contact] = Some(unwrap(contact).trim).filter(_.nonEmpty).map(carry)

  final case class Settings(
      openalex: Address,
      crossref: Address,
      unpaywall: Address,
      semantic: Address,
      wikipedia: Address,
      retractions: Address,
      contact: Option[Contact]
  )

  type Status = Status.T
  object Status extends Newtype[Int, Pure]

  type Said = Said.T
  object Said extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Answered(upstream: Upstream, address: Address, status: Status, said: Said)
    case Unreadable(upstream: Upstream, address: Address)
    case Missing(upstream: Upstream, page: Wikirefs.Page)

    def outcome: Outcome = this match
      case Answered(_, _, _, _) => Outcome.Unreachable
      case Unreadable(_, _)     => Outcome.Unreachable
      case Missing(_, _)        => Outcome.NotFound
