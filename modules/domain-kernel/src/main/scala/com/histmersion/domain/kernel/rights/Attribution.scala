package com.histmersion
package domain.kernel.rights

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype

final case class Attribution private (
    licence: Licence,
    licenceUrl: Option[Licence.Url],
    author: Option[Attribution.Author],
    credit: Attribution.Credit
) derives CanEqual

object Attribution:
  type Author = Author.T
  object Author extends Newtype[String, Nonblank]:
    def from(text: String): Option[Author] = refine(text.trim).toOption

  type Credit = Credit.T
  object Credit extends Newtype[String, Nonblank]:
    def from(text: String): Either[Problem, Credit] =
      refine(text.trim).left.map(_ => Problem.CreditRequired)

  enum Problem extends KernelProblem derives CanEqual:
    case CreditRequired
    def outcome: Outcome = Outcome.Usage

  def stated(
      statement: Licence.Statement,
      licenceUrl: Option[Licence.Url],
      author: Option[Author],
      credit: Credit
  ): Attribution =
    val stated = Licence.ofStatement(statement)
    val licence =
      if stated.family != Licence.Family.Unknown then stated
      else licenceUrl.map(Licence.ofUrl).filter(_.family != Licence.Family.Unknown).getOrElse(stated)
    new Attribution(licence, licenceUrl, author, credit)

  def cc0(author: Option[Author], credit: Credit, url: Licence.Url): Attribution =
    new Attribution(Licence.classify(Licence.Statement("cc0")), Some(url), author, credit)

  def publicDomain(author: Option[Author], credit: Credit, url: Option[Licence.Url]): Attribution =
    new Attribution(Licence.classify(Licence.Statement("public-domain")), url, author, credit)
