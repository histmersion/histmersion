package com.histmersion
package util.plugins

import domain.kernel.rights.{Attribution, Licence as DomainLicence}
import plugin.api.{Licence, LicenceReader, MediaRights}

final class HostLicences extends LicenceReader:
  def readName(statement: Licence): Licence.Read =
    HostLicences.read(DomainLicence.classify(DomainLicence.Statement.lift.carried(statement)))

  def readUrl(url: Licence): Licence.Read =
    val statement = DomainLicence.Statement.lift.carried(url)
    HostLicences.read(DomainLicence.Url.from(url.plain).fold(DomainLicence.unknown(statement))(DomainLicence.ofUrl))

  def readFirst(statements: Vector[Licence]): Licence.Read =
    HostLicences.read(
      DomainLicence.firstKnown(statements.toList.map(statement => DomainLicence.Statement.lift.carried(statement)))
    )

  def stated(rights: MediaRights): Either[Attribution.Problem, Attribution] =
    Attribution.Credit
      .from(rights.credit.plain)
      .map(credit =>
        Attribution.stated(
          DomainLicence.Statement.lift.carried(rights.licence),
          rights.url.flatMap(url => DomainLicence.Url.from(url.plain)),
          rights.author.flatMap(author => Attribution.Author.from(author.plain)),
          credit
        )
      )

object HostLicences:
  private def read(licence: DomainLicence): Licence.Read =
    Licence.Read(
      licence.id.map(Licence.lift.carried),
      Licence.Read.Family.lift.carried(DomainLicence.Family.wire(licence.family)),
      if licence.family.needsAttribution then Licence.Read.Attribution.Required
      else Licence.Read.Attribution.NotRequired
    )
